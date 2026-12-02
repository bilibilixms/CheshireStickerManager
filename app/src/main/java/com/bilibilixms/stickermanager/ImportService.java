package com.bilibilixms.stickermanager;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import androidx.activity.ComponentActivity;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.MutableLiveData;

import org.json.JSONException;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class ImportService extends Service {
    private static final String CHANNEL = "sticker_import";
    private static final int NOTIFICATION = 24;
    private static final String SOURCE_COUNT = "sourceCount";
    private static final String DUPLICATES = "duplicates";
    private static final String OVERFLOW = "overflow";
    private static final String USE_AI = "useAi";
    private static final String COMPARE = "compare";
    private static final String GUIDES = "guides";
    static final MutableLiveData<Progress> progress = new MutableLiveData<>();
    private static boolean requested;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private LibraryStore store;
    private ImportProcessor processor;
    private NotificationManager notifications;
    private boolean foreground;
    private boolean working;
    private boolean stopping;
    private int lastStartId;
    private long lastUpdate;
    private long lastNotification;

    static final class Progress {
        final boolean running;
        final boolean paused;
        final boolean refresh;
        final String message;
        final int processed;
        final int total;
        private int duplicates;

        private Progress(boolean running, boolean paused, boolean refresh, String message,
                int processed, int total, int duplicates) {
            this.running = running;
            this.paused = paused;
            this.refresh = refresh;
            this.message = message;
            this.processed = processed;
            this.total = total;
            this.duplicates = duplicates;
        }

        static Progress running(String message, int processed, int total, boolean refresh) {
            return new Progress(true, false, refresh, message, processed, total, 0);
        }

        static Progress paused(String message, int processed, int total) {
            return new Progress(false, true, true, message, processed, total, 0);
        }

        static Progress finished(String message, int duplicates) {
            return new Progress(false, false, true, message, 0, 0, duplicates);
        }

        int takeDuplicates() {
            int count = duplicates;
            duplicates = 0;
            return count;
        }
    }

    static void enqueue(Context context, List<Uri> selected, List<ImportReferenceGroup> groups,
            boolean useAi, boolean compareSamples) {
        List<Uri> unique = new ArrayList<>(new LinkedHashSet<>(selected));
        unique.removeIf(uri -> !ContentResolver.SCHEME_CONTENT.equals(uri.getScheme()));
        int count = Math.min(unique.size(), LibraryStore.MAX_IMPORT_COUNT);
        if (count == 0) {
            return;
        }
        ClipData sources = ClipData.newRawUri("表情包导入", unique.get(0));
        for (int index = 1; index < count; index++) {
            sources.addItem(new ClipData.Item(unique.get(index)));
        }
        for (ImportReferenceGroup group : groups) {
            for (Uri uri : group.images) {
                sources.addItem(new ClipData.Item(uri));
            }
        }
        try {
            Intent request = new Intent(context, ImportService.class)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    .putExtra(SOURCE_COUNT, count)
                    .putExtra(DUPLICATES, selected.size() - new LinkedHashSet<>(selected).size())
                    .putExtra(OVERFLOW, unique.size() - count)
                    .putExtra(USE_AI, useAi)
                    .putExtra(COMPARE, compareSamples)
                    .putExtra(GUIDES, ImportQueue.encodeGuides(groups));
            request.setClipData(sources);
            launch(context, request);
        } catch (JSONException error) {
            progress.setValue(Progress.finished("无法保存本批导入设置，请重新选择。", 0));
        }
    }

    static void resumeIfPending(ComponentActivity activity) {
        if (requested) {
            return;
        }
        Context app = activity.getApplicationContext();
        LibraryStore.STORAGE.execute(() -> {
            try (LibraryStore queue = new LibraryStore(app)) {
                if (ImportQueue.first(queue.getReadableDatabase()) != null) {
                    activity.runOnUiThread(() -> {
                        if (!requested && !activity.isFinishing() && !activity.isDestroyed()
                                && activity.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)) {
                            resume(activity);
                        }
                    });
                }
            } catch (RuntimeException error) {
                Log.w("StickerImport", "Could not check pending imports", error);
            }
        });
    }

    static void resume(Context context) {
        if (!requested) {
            launch(context, new Intent(context, ImportService.class));
        }
    }

    private static void launch(Context context, Intent request) {
        try {
            context.startForegroundService(request);
            requested = true;
            Progress current = progress.getValue();
            if (current == null || !current.running) {
                progress.setValue(Progress.running("正在准备导入…", 0, 0, false));
            }
        } catch (RuntimeException error) {
            Log.w("StickerImport", "Could not start import service", error);
            Progress status = request.getClipData() == null
                    ? Progress.paused("导入暂未启动，请再试一次。", 0, 0)
                    : Progress.finished("无法开始后台导入，请重新选择图片。", 0);
            progress.setValue(status);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        store = new LibraryStore(this);
        processor = new ImportProcessor(this, store);
        notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(
                new NotificationChannel(CHANNEL, "表情包导入进度", NotificationManager.IMPORTANCE_LOW));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        requested = true;
        lastStartId = startId;
        if (!foreground) {
            Progress initial = Progress.running("正在准备导入…", 0, 0, false);
            try {
                startForeground(NOTIFICATION, notification(initial));
                foreground = true;
                progress.setValue(initial);
            } catch (RuntimeException error) {
                Log.w("StickerImport", "Could not activate foreground import", error);
                progress.setValue(Progress.paused("后台导入暂未启动，打开应用后可继续。", 0, 0));
                stopSelf(startId);
                return START_NOT_STICKY;
            }
        }
        if (intent != null && intent.getClipData() != null) {
            LibraryStore.STORAGE.execute(() -> accept(intent));
        }
        if (!working && !stopping) {
            startWorker();
        }
        return START_STICKY;
    }

    private void accept(Intent intent) {
        try {
            ClipData sources = intent.getClipData();
            int count = intent.getIntExtra(SOURCE_COUNT, 0);
            ImportQueue.Batch batch = new ImportQueue.Batch(UUID.randomUUID().toString(),
                    intent.getBooleanExtra(USE_AI, false), intent.getBooleanExtra(COMPARE, false),
                    intent.getStringExtra(GUIDES), intent.getIntExtra(DUPLICATES, 0),
                    intent.getIntExtra(OVERFLOW, 0));
            List<Uri> originals = new ArrayList<>();
            for (int index = 0; index < count; index++) {
                originals.add(sources.getItemAt(index).getUri());
            }
            ImportQueue.add(store.getWritableDatabase(), batch, originals);
            ContentResolver resolver = getContentResolver();
            Set<Uri> temporary = new LinkedHashSet<>();
            for (int index = 0; index < sources.getItemCount(); index++) {
                Uri uri = sources.getItemAt(index).getUri();
                try {
                    resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (SecurityException ignored) {
                    temporary.add(uri);
                }
            }
            processor.saveTemporarySources(batch, temporary);
        } catch (RuntimeException error) {
            Log.w("StickerImport", "Could not save import request", error);
            post(Progress.finished("无法保存本批导入任务，请重新选择图片。", 0));
        }
    }

    private void startWorker() {
        working = true;
        int startedFor = lastStartId;
        worker.execute(() -> {
            Progress finalProgress;
            try {
                finalProgress = processor.run(this::post);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception error) {
                Log.w("StickerImport", "Import paused", error);
                finalProgress = Progress.paused("导入已暂停，已完成的进度已保存。", 0, 0);
            }
            Progress result = finalProgress;
            main.post(() -> drained(startedFor, result));
        });
    }

    private void post(Progress update) {
        main.post(() -> {
            if (stopping) {
                return;
            }
            long now = SystemClock.elapsedRealtime();
            Progress previous = progress.getValue();
            if (!update.running || update.refresh || previous == null || !previous.message.equals(update.message)
                    || update.processed == update.total || now - lastUpdate >= 120) {
                lastUpdate = now;
                progress.setValue(update);
            }
            if (notifications.areNotificationsEnabled()
                    && update.running && (update.refresh || now - lastNotification >= 400)) {
                lastNotification = now;
                notifications.notify(NOTIFICATION, notification(update));
            }
        });
    }

    private void drained(int startId, Progress result) {
        if (stopping) {
            return;
        }
        working = false;
        if ((result == null || !result.paused) && lastStartId != startId) {
            startWorker();
            return;
        }
        if (result != null && result.paused) {
            progress.setValue(result);
        } else if (result == null && progress.getValue() != null && progress.getValue().running) {
            progress.setValue(Progress.finished("", 0));
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        foreground = false;
        if (result != null && result.paused && notifications.areNotificationsEnabled()) {
            notifications.notify(NOTIFICATION, notification(result));
        }
        stopSelf(lastStartId);
    }

    private Notification notification(Progress update) {
        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent content = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String message = update.message;
        if (update.total > 0) {
            message += " " + update.processed + " / " + update.total + " 张";
        }
        return new Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("柴郡表情包").setContentText(message).setContentIntent(content)
                .setCategory(Notification.CATEGORY_PROGRESS).setOnlyAlertOnce(true).setOngoing(update.running)
                .setAutoCancel(update.paused)
                .setProgress(update.total, update.processed, update.running && update.total == 0).build();
    }

    @Override
    public void onTimeout(int startId, int foregroundServiceType) {
        stopping = true;
        worker.shutdownNow();
        Progress current = progress.getValue();
        progress.setValue(Progress.paused("后台运行时间已到，打开应用可从已保存的进度继续。",
                current == null ? 0 : current.processed, current == null ? 0 : current.total));
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        requested = false;
        Progress current = progress.getValue();
        if (working && !stopping && current != null && current.running) {
            progress.setValue(Progress.paused("导入已中断，已完成的进度已保存。",
                    current.processed, current.total));
        }
        stopping = true;
        worker.shutdownNow();
        LibraryStore.STORAGE.execute(store::close);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
