package com.bilibilixms.stickermanager;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.UriPermission;
import android.net.Uri;
import android.util.AtomicFile;
import android.util.Log;

import org.json.JSONException;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

final class ImportProcessor {
    private static final int MAX_PARALLEL = 3;
    private final LibraryStore store;
    private final DeepSeekSettings settings;
    private final ContentResolver resolver;
    private final File referenceRoot;

    ImportProcessor(Context context, LibraryStore store) {
        this.store = store;
        settings = new DeepSeekSettings(context);
        resolver = context.getContentResolver();
        referenceRoot = new File(context.getFilesDir(), "import-references");
    }

    // Copy temporary grants before they can expire, even when another batch is ahead in the queue.
    void saveTemporarySources(ImportQueue.Batch batch, Set<Uri> temporary) {
        if (temporary.isEmpty()) {
            return;
        }
        for (ImportQueue.Item item : ImportQueue.items(store.getReadableDatabase(), batch.id, ImportQueue.SOURCE)) {
            if (temporary.contains(item.uri)) {
                saveOriginal(item);
            }
        }
        try {
            List<ImportReferenceGroup> groups = ImportQueue.decodeGuides(batch.guides);
            for (int group = 0; group < groups.size(); group++) {
                List<Uri> images = groups.get(group).images;
                for (int photo = 0; photo < images.size(); photo++) {
                    Uri uri = images.get(photo);
                    if (temporary.contains(uri)) {
                        try {
                            savePreview(referenceFile(batch, group, photo), uri);
                        } catch (IOException | RuntimeException error) {
                            Log.w("StickerImport", "Could not save temporary reference image", error);
                        }
                    }
                }
            }
        } catch (JSONException error) {
            Log.w("StickerImport", "Could not read import reference settings", error);
        }
    }

    ImportService.Progress run(Consumer<ImportService.Progress> publish) throws Exception {
        ImportService.Progress result = null;
        ImportQueue.Batch batch;
        while ((batch = storage(() -> ImportQueue.first(store.getReadableDatabase()))) != null) {
            result = process(batch, publish);
            if (result.paused) {
                break;
            }
            String batchId = batch.id;
            storage(() -> {
                ImportQueue.remove(store.getWritableDatabase(), batchId);
                try {
                    releaseUnusedGrants();
                } catch (Exception error) {
                    Log.w("StickerImport", "Could not release import media grants", error);
                }
                return null;
            });
            removeReferenceCache(batchId);
            publish.accept(result);
        }
        return result;
    }

    private ImportService.Progress process(ImportQueue.Batch batch, Consumer<ImportService.Progress> publish)
            throws Exception {
        ImportQueue.Stats stats = storage(() -> ImportQueue.stats(store.getReadableDatabase(), batch.id));
        boolean useAi = batch.useAi && settings.isEnabled();
        List<ImportQueue.Item> originals = storage(() -> ImportQueue.items(store.getReadableDatabase(),
                batch.id, ImportQueue.SOURCE));
        if (!originals.isEmpty()) {
            publish.accept(ImportService.Progress.running("正在保存原图", stats.total - stats.states[ImportQueue.SOURCE],
                    stats.total, false));
            for (ImportQueue.Item item : originals) {
                int result = storage(() -> saveOriginal(item));
                stats.move(ImportQueue.SOURCE, result);
                publish.accept(ImportService.Progress.running("正在保存原图", stats.total - stats.states[ImportQueue.SOURCE],
                        stats.total, false));
            }
        }

        extractText(batch, useAi, stats, publish);

        int missingReferences = 0;
        List<ImportQueue.Item> pendingAi = storage(() -> ImportQueue.items(store.getReadableDatabase(),
                batch.id, ImportQueue.AI));
        if (!pendingAi.isEmpty()) {
            publish.accept(ImportService.Progress.running("正在进行 AI 识别", stats.processed(), stats.total, true));
            if (useAi) {
                List<DeepSeekTagger.Guide> guides = new ArrayList<>();
                missingReferences = prepareGuides(batch, guides);
                String error = recognize(batch, pendingAi, guides, stats, publish);
                if (error != null) {
                    return ImportService.Progress.paused(error + " 原图已保存，可继续识别。",
                            stats.processed(), stats.total);
                }
            } else {
                for (ImportQueue.Item item : pendingAi) {
                    complete(item, null, ImportQueue.SAVED);
                    stats.move(ImportQueue.AI, ImportQueue.SAVED);
                }
            }
        }
        int duplicates = stats.states[ImportQueue.DUPLICATE] + batch.duplicateUris;
        StringBuilder message = new StringBuilder("已导入 ").append(stats.saved()).append(" 张");
        appendCount(message, duplicates, " 张重复图片已跳过");
        appendCount(message, stats.states[ImportQueue.FAILED], " 张未能读取，请重新选择图片后导入");
        appendCount(message, stats.states[ImportQueue.AI_INCOMPLETE], " 张 AI 结果不完整，可在详情重试");
        appendCount(message, stats.states[ImportQueue.REVIEW], " 张已标为「待确认」");
        appendCount(message, missingReferences, " 张参考图无法读取");
        appendCount(message, batch.overflow, " 张超出本批上限，请分批导入");
        return ImportService.Progress.finished(message.toString() + "。", duplicates);
    }

    private int saveOriginal(ImportQueue.Item item) {
        try {
            return store.importOriginal(item);
        } catch (IOException | IllegalArgumentException | SecurityException error) {
            Log.w("StickerImport", "Could not read selected image", error);
            ImportQueue.mark(store.getWritableDatabase(), item, ImportQueue.FAILED, null);
            return ImportQueue.FAILED;
        }
    }

    private void extractText(ImportQueue.Batch batch, boolean useAi, ImportQueue.Stats stats,
            Consumer<ImportService.Progress> publish) throws Exception {
        List<ImportQueue.Item> pending = storage(() -> ImportQueue.items(store.getReadableDatabase(),
                batch.id, ImportQueue.OCR));
        if (pending.isEmpty()) {
            return;
        }
        publish.accept(ImportService.Progress.running("正在离线识字", stats.total - pending.size(), stats.total, true));
        int nextState = useAi ? ImportQueue.AI : ImportQueue.SAVED;
        try (StickerTextRecognizer recognizer = new StickerTextRecognizer()) {
            for (ImportQueue.Item item : pending) {
                File source = storage(() -> store.ocrSource(item.digest));
                String text = source == null ? "" : recognizer.recognize(source);
                storage(() -> {
                    store.completeImportOcr(item, text, nextState);
                    return null;
                });
                stats.move(ImportQueue.OCR, nextState);
                publish.accept(ImportService.Progress.running("正在离线识字", stats.total - stats.states[ImportQueue.OCR],
                        stats.total, false));
            }
        }
    }

    private String recognize(ImportQueue.Batch batch, List<ImportQueue.Item> items,
            List<DeepSeekTagger.Guide> guides, ImportQueue.Stats stats, Consumer<ImportService.Progress> publish)
            throws Exception {
        List<Sticker> library = storage(store::listAll);
        Map<String, Sticker> stickers = new HashMap<>();
        library.forEach(sticker -> stickers.put(sticker.digest, sticker));
        DeepSeekReferences references = null;
        if (batch.compareSamples) {
            Set<String> owned = storage(() -> ImportQueue.ownedDigests(store.getReadableDatabase(), batch.id));
            library.removeIf(sticker -> owned.contains(sticker.digest));
            references = new DeepSeekReferences(storage(store::listCategories), library);
        }
        DeepSeekReferences sampleSet = references;
        int images = guides.stream().mapToInt(guide -> guide.images.size()).sum();
        int parallel = Math.min(items.size(), images > 12 ? 2 : MAX_PARALLEL);
        ExecutorService requests = Executors.newFixedThreadPool(parallel);
        ExecutorCompletionService<AiOutcome> completion = new ExecutorCompletionService<>(requests);
        String retry = null;
        int next = 0;
        int active = 0;
        try {
            while (next < items.size() || active > 0) {
                while (retry == null && next < items.size() && active < parallel) {
                    ImportQueue.Item item = items.get(next++);
                    completion.submit(() -> recognizeItem(item, stickers.get(item.digest), guides, sampleSet));
                    active++;
                }
                if (active == 0) {
                    break;
                }
                AiOutcome outcome = completion.take().get();
                active--;
                if (outcome.retry != null) {
                    retry = outcome.retry;
                } else {
                    complete(outcome.item, outcome.result, outcome.status);
                    stats.move(ImportQueue.AI, outcome.status);
                    publish.accept(ImportService.Progress.running("正在进行 AI 识别",
                            stats.processed(), stats.total, false));
                }
            }
        } finally {
            requests.shutdownNow();
        }
        return retry;
    }

    private AiOutcome recognizeItem(ImportQueue.Item item, Sticker sticker,
            List<DeepSeekTagger.Guide> guides, DeepSeekReferences references) throws InterruptedException {
        if (sticker == null) {
            return new AiOutcome(item, null, ImportQueue.AI_INCOMPLETE, null);
        }
        DeepSeekTagger tagging = new DeepSeekTagger(settings, guides, references);
        DeepSeekTagger.Result result = tagging.classify(sticker.file, sticker.animated, sticker.recognizedText);
        int status = tagging.reviewCount() > 0 ? ImportQueue.REVIEW
                : tagging.incomplete() > 0 ? ImportQueue.AI_INCOMPLETE : ImportQueue.SAVED;
        return new AiOutcome(item, result, status, tagging.batchError());
    }

    private void complete(ImportQueue.Item item, DeepSeekTagger.Result result, int status) throws Exception {
        storage(() -> {
            store.completeImportAi(item, result, status);
            return null;
        });
    }

    private int prepareGuides(ImportQueue.Batch batch, List<DeepSeekTagger.Guide> guides) throws Exception {
        List<ImportReferenceGroup> groups = ImportQueue.decodeGuides(batch.guides);
        int missing = 0;
        for (int groupIndex = 0; groupIndex < groups.size(); groupIndex++) {
            ImportReferenceGroup group = groups.get(groupIndex);
            List<String> previews = new ArrayList<>();
            for (int photo = 0; photo < group.images.size(); photo++) {
                AtomicFile saved = referenceFile(batch, groupIndex, photo);
                try {
                    String preview = saved.getBaseFile().isFile()
                            ? new String(saved.readFully(), StandardCharsets.US_ASCII)
                            : savePreview(saved, group.images.get(photo));
                    previews.add(preview);
                } catch (IOException | RuntimeException error) {
                    missing++;
                }
            }
            if (!group.prompt.isEmpty() || !previews.isEmpty()) {
                guides.add(new DeepSeekTagger.Guide(group.prompt, previews));
            }
        }
        return missing;
    }

    private AtomicFile referenceFile(ImportQueue.Batch batch, int group, int photo) {
        return new AtomicFile(new File(new File(referenceRoot, batch.id), group + "-" + photo));
    }

    private String savePreview(AtomicFile file, Uri uri) throws IOException {
        String preview = DeepSeekImages.reference(resolver, uri);
        FileOutputStream output = file.startWrite();
        try {
            output.write(preview.getBytes(StandardCharsets.US_ASCII));
            file.finishWrite(output);
            return preview;
        } catch (IOException | RuntimeException error) {
            file.failWrite(output);
            throw error;
        }
    }

    private void releaseUnusedGrants() throws Exception {
        Set<Uri> remaining = ImportQueue.sourcesInUse(store.getReadableDatabase());
        for (UriPermission grant : resolver.getPersistedUriPermissions()) {
            if (grant.isReadPermission() && !remaining.contains(grant.getUri())) {
                try {
                    resolver.releasePersistableUriPermission(grant.getUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (SecurityException ignored) {
                    // The provider can revoke a grant before the batch completes.
                }
            }
        }
    }

    private void removeReferenceCache(String batchId) {
        File folder = new File(referenceRoot, batchId);
        File[] files = folder.listFiles();
        if (files != null) {
            for (File file : files) {
                new AtomicFile(file).delete();
            }
            folder.delete();
        }
    }

    private static void appendCount(StringBuilder message, int count, String label) {
        if (count > 0) {
            message.append("，").append(count).append(label);
        }
    }

    private static <T> T storage(Callable<T> operation) throws Exception {
        try {
            return LibraryStore.STORAGE.submit(operation).get();
        } catch (ExecutionException error) {
            Throwable cause = error.getCause();
            if (cause instanceof Exception) {
                throw (Exception) cause;
            }
            throw error;
        }
    }

    private static final class AiOutcome {
        final ImportQueue.Item item;
        final DeepSeekTagger.Result result;
        final int status;
        final String retry;

        AiOutcome(ImportQueue.Item item, DeepSeekTagger.Result result, int status, String retry) {
            this.item = item;
            this.result = result;
            this.status = status;
            this.retry = retry;
        }
    }
}
