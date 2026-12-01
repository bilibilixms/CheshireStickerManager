package com.bilibilixms.stickermanager;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.SystemClock;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

final class DeepSeekImages {
    private static final int EDGE = 512;
    private static final int MAX_SAMPLES = 3;
    private static final int MAX_SAMPLE_MS = 450;

    private DeepSeekImages() {}

    static String reference(File file) throws IOException {
        return encodeReference(StickerImages.thumbnail(file, 320));
    }

    static String reference(ContentResolver resolver, Uri uri) throws IOException {
        return encodeReference(StickerImages.thumbnail(resolver, uri, 256));
    }

    private static String encodeReference(Bitmap preview) throws IOException {
        try {
            return asDataUrl(preview);
        } finally {
            preview.recycle();
        }
    }

    static List<String> samples(File file, boolean animated) throws IOException, InterruptedException {
        Bitmap cover = StickerImages.thumbnail(file, EDGE);
        List<String> images = new ArrayList<>();
        try {
            images.add(asDataUrl(cover));
        } finally {
            cover.recycle();
        }
        if (animated) {
            try {
                sampleAnimation(file, images);
            } catch (IOException | RuntimeException ignored) {
                // Keep the first frame if the platform cannot render the animation offscreen.
            }
        }
        return images;
    }

    private static void sampleAnimation(File file, List<String> images) throws IOException, InterruptedException {
        Drawable preview = StickerImages.preview(file, EDGE);
        if (!(preview instanceof AnimatedImageDrawable)) {
            return;
        }
        AnimatedImageDrawable animation = (AnimatedImageDrawable) preview;
        Bitmap frame = Bitmap.createBitmap(preview.getIntrinsicWidth(), preview.getIntrinsicHeight(),
                Bitmap.Config.ARGB_8888);
        final long[] next = { 0L };
        animation.setCallback(new Drawable.Callback() {
            @Override
            public void invalidateDrawable(Drawable who) {}

            @Override
            public void scheduleDrawable(Drawable who, Runnable what, long when) {
                next[0] = when;
            }

            @Override
            public void unscheduleDrawable(Drawable who, Runnable what) {
                next[0] = 0L;
            }
        });
        try {
            animation.setBounds(0, 0, frame.getWidth(), frame.getHeight());
            Canvas canvas = new Canvas(frame);
            long end = SystemClock.uptimeMillis() + MAX_SAMPLE_MS;
            animation.start();
            animation.draw(canvas);
            while (images.size() < MAX_SAMPLES && next[0] > 0 && next[0] < end) {
                Thread.sleep(Math.max(1L, next[0] - SystemClock.uptimeMillis() + 2));
                next[0] = 0L;
                frame.eraseColor(Color.TRANSPARENT);
                animation.draw(canvas);
                String sample = asDataUrl(frame);
                if (!images.contains(sample)) {
                    images.add(sample);
                }
            }
        } finally {
            animation.stop();
            animation.setCallback(null);
            frame.recycle();
        }
    }

    private static String asDataUrl(Bitmap bitmap) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes)) {
            throw new IOException("Could not encode preview");
        }
        return "data:image/png;base64," + Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP);
    }
}
