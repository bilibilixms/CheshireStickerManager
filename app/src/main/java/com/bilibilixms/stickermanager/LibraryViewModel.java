package com.bilibilixms.stickermanager;

import android.app.Application;
import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.util.Log;
import android.widget.Toast;

import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

public final class LibraryViewModel extends AndroidViewModel {
    private static final ExecutorService STORAGE = LibraryStore.STORAGE;
    private static final String ZIP_ALL = "all";
    private static final String ZIP_SELECTION = "selection";
    private final LibraryStore store;
    private final DeepSeekSettings deepSeek;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final MutableLiveData<State> state = new MutableLiveData<>(State.loading());
    private final MutableLiveData<ExportStatus> zipExport = new MutableLiveData<>(ExportStatus.done(""));
    private final ArrayDeque<Consumer<State>> pendingOperations = new ArrayDeque<>();
    private final ArrayDeque<ImportDraft> pendingImportDrafts = new ArrayDeque<>();
    private final SharedPreferences exportRequest;
    private final Set<String> exportPickerSelection = new LinkedHashSet<>();
    private int pendingDuplicateCount;
    private State libraryState = State.loading();
    private ImportService.Progress importProgress;
    private final Observer<ImportService.Progress> importObserver = this::onImportProgress;

    static final class ImportDraft {
        final List<Uri> images;
        final List<ImportReferenceGroup> groups = new ArrayList<>();
        ImportReferenceGroup pickingFor;
        int activeGroup;
        boolean compareSamples = true;

        ImportDraft(List<Uri> images) {
            this.images = new ArrayList<>(images);
            groups.add(new ImportReferenceGroup());
        }
    }

    static final class ImportInstructions {
        final List<ImportReferenceGroup> groups = new ArrayList<>();
        final boolean compareSamples;

        ImportInstructions(List<ImportReferenceGroup> groups, boolean compareSamples) {
            for (ImportReferenceGroup group : groups) {
                ImportReferenceGroup copy = group.snapshot();
                if (!copy.prompt.isEmpty() || !copy.images.isEmpty()) {
                    this.groups.add(copy);
                }
            }
            this.compareSamples = compareSamples;
        }
    }

    static final class State {
        final List<Sticker> stickers;
        final List<LibraryCategory> categories;
        final boolean busy;
        final int processed;
        final int total;
        final String message;

        State(List<Sticker> stickers, List<LibraryCategory> categories, boolean busy,
                int processed, int total, String message) {
            this.stickers = stickers;
            this.categories = categories;
            this.busy = busy;
            this.processed = processed;
            this.total = total;
            this.message = message;
        }

        static State loading() {
            return new State(Collections.emptyList(), Collections.emptyList(), true, 0, 0,
                    "正在载入表情包…");
        }

        State withStatus(boolean busy, int processed, int total, String message) {
            return new State(stickers, categories, busy, processed, total, message);
        }
    }

    static final class ExportStatus {
        final boolean busy;
        final int completed;
        final int total;
        final String message;

        ExportStatus(boolean busy, int completed, int total, String message) {
            this.busy = busy;
            this.completed = completed;
            this.total = total;
            this.message = message;
        }

        static ExportStatus done(String message) {
            return new ExportStatus(false, 0, 0, message);
        }
    }

    public LibraryViewModel(Application application) {
        super(application);
        store = new LibraryStore(application);
        deepSeek = new DeepSeekSettings(application);
        exportRequest = application.getSharedPreferences("zip_export_request", Context.MODE_PRIVATE);
        STORAGE.execute(() -> {
            State initial;
            try {
                store.reconcile();
                initial = readLibrary("");
            } catch (RuntimeException error) {
                Log.e("StickerLibrary", "Could not load library", error);
                initial = State.loading().withStatus(false, 0, 0, "无法读取表情包库，请重新打开应用。");
            }
            publishResult(initial);
        });
        ImportService.progress.observeForever(importObserver);
    }

    LiveData<State> state() {
        return state;
    }

    DeepSeekSettings deepSeek() {
        return deepSeek;
    }

    LiveData<ExportStatus> zipExport() {
        return zipExport;
    }

    Set<String> exportPickerSelection() {
        return exportPickerSelection;
    }

    // Keep the selection across the system save picker without putting a large list into a Bundle.
    boolean prepareZipExport(Set<String> selection) {
        return exportRequest.edit().putBoolean(ZIP_ALL, selection == null)
                .putStringSet(ZIP_SELECTION, selection == null ? Collections.emptySet() : new HashSet<>(selection))
                .commit();
    }

    void finishZipExport(Uri destination) {
        boolean pending = exportRequest.contains(ZIP_ALL);
        boolean all = exportRequest.getBoolean(ZIP_ALL, false);
        Set<String> selected = all ? Collections.emptySet()
                : new HashSet<>(exportRequest.getStringSet(ZIP_SELECTION, Collections.emptySet()));
        exportRequest.edit().clear().apply();
        if (destination == null) {
            return;
        }
        Application app = getApplication();
        if (!DocumentsContract.isDocumentUri(app, destination)) {
            zipExport.setValue(ExportStatus.done("无法写入该位置，请重新选择保存位置。"));
            return;
        }

        zipExport.setValue(new ExportStatus(true, 0, 0, "正在准备 ZIP…"));
        STORAGE.execute(() -> writeZip(app.getContentResolver(), destination, pending, all, selected));
    }

    private void writeZip(ContentResolver resolver, Uri destination, boolean pending, boolean all,
            Set<String> selected) {
        String message = "无法导出 ZIP，请检查保存位置和剩余空间后重试。";
        try {
            List<Sticker> entries = new ArrayList<>();
            for (Sticker sticker : store.listAll()) {
                if (all || selected.contains(sticker.digest)) {
                    entries.add(sticker);
                }
            }
            if (!pending || entries.isEmpty() || (!all && entries.size() != selected.size())) {
                message = "可导出的表情已变化，请重新选择。";
                throw new IOException("Export selection unavailable");
            }

            int total = entries.size();
            zipExport.postValue(new ExportStatus(true, 0, total, "正在打包 ZIP…"));
            OutputStream output = resolver.openOutputStream(destination, "wt");
            if (output == null) {
                throw new IOException("Cannot open ZIP destination");
            }
            StickerZip.write(output, entries,
                    completed -> zipExport.postValue(new ExportStatus(true, completed, total, "正在打包 ZIP…")));
            message = "已导出 " + total + " 张表情到 ZIP。";
        } catch (IOException | RuntimeException error) {
            Log.w("StickerLibrary", "Could not export sticker archive", error);
            try {
                DocumentsContract.deleteDocument(resolver, destination);
            } catch (IOException | RuntimeException cleanupError) {
                Log.w("StickerLibrary", "Could not remove unfinished ZIP", cleanupError);
            }
        }
        zipExport.postValue(ExportStatus.done(message));
    }

    int takeDuplicateCount() {
        int count = pendingDuplicateCount;
        pendingDuplicateCount = 0;
        return count;
    }

    void addImportDraft(List<Uri> selected) {
        pendingImportDrafts.addLast(new ImportDraft(selected));
    }

    ImportDraft nextImportDraft() {
        return pendingImportDrafts.peekFirst();
    }

    void finishImportDraft() {
        pendingImportDrafts.pollFirst();
    }

    void importImages(List<Uri> selected, ImportInstructions instructions) {
        List<ImportReferenceGroup> groups = instructions == null ? Collections.emptyList() : instructions.groups;
        ImportService.enqueue(getApplication(), selected, groups,
                instructions != null, instructions != null && instructions.compareSamples);
    }

    boolean importPaused() {
        return importProgress != null && importProgress.paused;
    }

    private void onImportProgress(ImportService.Progress update) {
        importProgress = update;
        pendingDuplicateCount += update.takeDuplicates();
        if (update.refresh) {
            if (!update.running && !update.paused) {
                libraryState = libraryState.withStatus(libraryState.busy, 0, 0, update.message);
            }
            STORAGE.execute(this::refreshImportLibrary);
        }
        renderState();
        startNextOperation();
    }

    private void refreshImportLibrary() {
        try {
            State content = readLibrary("");
            main.post(() -> {
                libraryState = new State(content.stickers, content.categories, libraryState.busy,
                        libraryState.processed, libraryState.total, libraryState.message);
                renderState();
            });
        } catch (RuntimeException error) {
            Log.w("StickerLibrary", "Could not refresh library after import", error);
        }
    }

    private void renderState() {
        ImportService.Progress update = importProgress;
        if (update != null && (update.running || update.paused)) {
            state.setValue(libraryState.withStatus(libraryState.busy || update.running,
                    update.processed, update.total, update.message));
        } else {
            state.setValue(libraryState);
        }
    }

    private void startNextOperation() {
        State previous = state.getValue();
        if (previous == null || previous.busy) {
            return;
        }
        Consumer<State> next = pendingOperations.pollFirst();
        if (next != null) {
            next.accept(previous);
        }
    }

    void setCategories(List<Sticker> stickers, List<LibraryCategory> categories) {
        update(() -> store.setCategories(stickers, categories), "正在保存分类…", "无法保存分类，请重试。");
    }

    void addCategory(String title) {
        update(() -> store.addCategory(title), "正在新增分类…", "无法新增分类，请重试。");
    }

    void deleteCategory(LibraryCategory category) {
        update(() -> store.deleteCategory(category), "正在删除分类…", "无法删除分类，请重试。");
    }

    void delete(Sticker sticker) {
        delete(Collections.singletonList(sticker));
    }

    void delete(List<Sticker> stickers) {
        update(() -> store.delete(stickers), "正在删除…", "无法删除表情包，请重试。");
    }

    void toggleFavorite(Sticker sticker) {
        update(() -> store.setFavorite(sticker, !sticker.favorite), "正在保存收藏…", "无法保存收藏，请重试。");
    }

    void setTags(Sticker sticker, List<String> tags) {
        update(() -> store.setTags(sticker, tags), "正在保存标签…", "无法保存标签，请重试。");
    }

    void setImageText(Sticker sticker, String text) {
        update(() -> store.setImageText(sticker, text), "正在保存图片文字…", "无法保存图片文字，请重试。");
    }

    void organizeSticker(Sticker sticker) {
        pendingOperations.addLast(previous -> {
            libraryState = previous.withStatus(true, 0, 0, "正在使用 DeepSeek 整理表情包…");
            renderState();
            STORAGE.execute(() -> {
                DeepSeekTagger tagging = new DeepSeekTagger(deepSeek);
                String message = "请在设置中开启 DeepSeek 整理。";
                try {
                    DeepSeekTagger.Result result = tagging.classify(sticker.file, sticker.animated);
                    if (result != null) {
                        store.applySuggestedMetadata(sticker, result);
                        if (tagging.reviewCount() > 0) {
                            message = "这张表情的 AI 识别未获结果，已添加「待确认」。";
                        } else {
                            message = result.tags.isEmpty() && result.roleNames.isEmpty() && result.imageText.isEmpty()
                                    ? "未识别到可补充的文字或标签。" : "DeepSeek 整理完成。";
                        }
                    } else if (tagging.errorMessage() != null) {
                        message = tagging.errorMessage();
                    }
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    message = "DeepSeek 整理已中断，请重试。";
                } catch (RuntimeException error) {
                    message = "无法保存 DeepSeek 识别结果，请重试。";
                }
                finishUpdate(previous, message);
            });
        });
        startNextOperation();
    }

    void recordShare(Sticker sticker) {
        long sharedAt = System.currentTimeMillis();
        update(() -> store.recordShare(sticker, sharedAt), "正在记录分享…", "无法保存分享记录。");
    }

    void saveAnimation(Uri source, Uri destination) {
        Application app = getApplication();
        ContentResolver resolver = app.getContentResolver();
        STORAGE.execute(() -> {
            String message = "已保存原动图";
            try (InputStream input = resolver.openInputStream(source);
                    OutputStream output = resolver.openOutputStream(destination, "wt")) {
                if (input == null || output == null) {
                    throw new IOException("Cannot open animation or destination");
                }
                byte[] buffer = new byte[64 * 1024];
                int size;
                while ((size = input.read(buffer)) != -1) {
                    output.write(buffer, 0, size);
                }
            } catch (IOException | RuntimeException error) {
                Log.w("StickerLibrary", "Could not save original animation", error);
                message = "无法保存原动图，请换一个位置后重试。";
                try {
                    DocumentsContract.deleteDocument(resolver, destination);
                } catch (IOException | RuntimeException cleanupError) {
                    Log.w("StickerLibrary", "Could not remove unfinished export", cleanupError);
                }
            }
            String result = message;
            main.post(() -> Toast.makeText(app, result, Toast.LENGTH_SHORT).show());
        });
    }

    private void update(Runnable operation, String busyMessage, String errorMessage) {
        pendingOperations.addLast(previous -> runUpdate(previous, operation, busyMessage, errorMessage));
        startNextOperation();
    }

    private void runUpdate(State previous, Runnable operation, String busyMessage, String errorMessage) {
        libraryState = previous.withStatus(true, 0, 0, busyMessage);
        renderState();
        STORAGE.execute(() -> {
            try {
                operation.run();
            } catch (RuntimeException error) {
                Log.w("StickerLibrary", "Could not update library", error);
                publishResult(previous.withStatus(false, 0, 0, errorMessage));
                return;
            }
            finishUpdate(previous, "");
        });
    }

    private State readLibrary(String message) {
        return new State(store.listAll(), store.listCategories(), false, 0, 0, message);
    }

    private void finishUpdate(State previous, String message) {
        try {
            publishResult(readLibrary(message));
        } catch (RuntimeException error) {
            Log.e("StickerLibrary", "Could not refresh library", error);
            publishResult(previous.withStatus(false, 0, 0, "无法刷新表情包库，请重新打开应用。"));
        }
    }

    private void publishResult(State result) {
        main.post(() -> {
            libraryState = result;
            renderState();
            startNextOperation();
        });
    }

    @Override
    protected void onCleared() {
        ImportService.progress.removeObserver(importObserver);
        pendingOperations.clear();
        STORAGE.execute(store::close);
    }
}
