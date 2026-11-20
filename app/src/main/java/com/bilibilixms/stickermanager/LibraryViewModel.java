package com.bilibilixms.stickermanager;

import android.app.Application;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class LibraryViewModel extends AndroidViewModel {
    private static final ExecutorService STORAGE = Executors.newSingleThreadExecutor();
    private final LibraryStore store;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final MutableLiveData<State> state = new MutableLiveData<>(State.loading());
    private final ArrayDeque<List<Uri>> pendingImports = new ArrayDeque<>();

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

    public LibraryViewModel(Application application) {
        super(application);
        store = new LibraryStore(application);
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
    }

    LiveData<State> state() {
        return state;
    }

    void importImages(List<Uri> selected) {
        if (selected.isEmpty()) {
            return;
        }
        pendingImports.addLast(new ArrayList<>(new LinkedHashSet<>(selected)));
        startNextImport();
    }

    private void startNextImport() {
        State previous = state.getValue();
        if (previous == null || previous.busy) {
            return;
        }
        List<Uri> selected = pendingImports.pollFirst();
        if (selected == null) {
            return;
        }
        int total = Math.min(selected.size(), LibraryStore.MAX_IMPORT_COUNT);
        state.setValue(previous.withStatus(true, 0, total, ""));
        STORAGE.execute(() -> importBatch(selected, total, previous));
    }

    void setCategory(Sticker sticker, LibraryCategory category) {
        update(() -> store.setCategory(sticker, category), "正在保存分类…", "无法保存分类，请重试。");
    }

    void addCategory(String title) {
        update(() -> store.addCategory(title), "正在新增分类…", "无法新增分类，请重试。");
    }

    void deleteCategory(LibraryCategory category) {
        update(() -> store.deleteCategory(category), "正在删除分类…", "无法删除分类，请重试。");
    }

    void delete(Sticker sticker) {
        update(() -> store.delete(sticker), "正在删除…", "无法删除表情包，请重试。");
    }

    private void importBatch(List<Uri> selected, int total, State before) {
        int saved = 0;
        int failed = 0;
        int duplicates = 0;
        int incomplete = 0;
        try (StickerClassifier classifier = openClassifier()) {
            for (int index = 0; index < total; index++) {
                try {
                    LibraryStore.ImportResult result = store.importImage(selected.get(index), classifier);
                    if (result == LibraryStore.ImportResult.DUPLICATE) {
                        duplicates++;
                    } else {
                        saved++;
                        if (result == LibraryStore.ImportResult.PARTIAL_RECOGNITION) {
                            incomplete++;
                        }
                    }
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    failed += total - index;
                    break;
                } catch (IOException | RuntimeException error) {
                    Log.w("StickerLibrary", "Could not import selected image", error);
                    failed++;
                }
                state.postValue(before.withStatus(true, index + 1, total, ""));
            }
        } catch (RuntimeException error) {
            Log.w("StickerLibrary", "Could not release recognizer", error);
        }

        StringBuilder result = new StringBuilder("已导入 ").append(saved).append(" 张");
        if (duplicates > 0) {
            result.append("，已跳过 ").append(duplicates).append(" 张重复图片");
        }
        if (failed > 0) {
            result.append("，").append(failed).append(" 张导入失败"
                    + "（请检查图片格式、文件是否损坏及大小是否超过 40 MB）");
        }
        if (incomplete > 0) {
            result.append("，").append(incomplete).append(" 张未完整识别，可手动修改分类");
        }
        if (selected.size() > total) {
            result.append("。本次最多选 ").append(total).append(" 张，请分批导入其余图片");
        }
        finishUpdate(before, result.toString());
    }

    private static StickerClassifier openClassifier() {
        try {
            return new StickerClassifier();
        } catch (RuntimeException error) {
            Log.e("StickerLibrary", "Could not initialize recognizers", error);
            return null;
        }
    }

    private void update(Runnable operation, String busyMessage, String errorMessage) {
        State previous = state.getValue();
        if (previous == null || previous.busy) {
            return;
        }
        state.setValue(previous.withStatus(true, 0, 0, busyMessage));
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
            state.setValue(result);
            startNextImport();
        });
    }

    @Override
    protected void onCleared() {
        pendingImports.clear();
        STORAGE.execute(store::close);
    }
}
