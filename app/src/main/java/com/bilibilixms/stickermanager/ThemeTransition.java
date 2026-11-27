package com.bilibilixms.stickermanager;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.view.View;
import android.view.ViewOverlay;

import androidx.core.view.OneShotPreDrawListener;
import androidx.lifecycle.ViewModel;

public final class ThemeTransition extends ViewModel {
    private static final double MAX_SNAPSHOT_PIXELS = 3_000_000;
    private static final long FADE_DURATION_MS = 220;
    private Bitmap previousFrame;

    void capture(View view) {
        previousFrame = null;
        int width = view.getWidth();
        int height = view.getHeight();
        if (!ValueAnimator.areAnimatorsEnabled() || width <= 0 || height <= 0) {
            return;
        }

        float scale = (float) Math.min(1, Math.sqrt(MAX_SNAPSHOT_PIXELS / ((long) width * height)));
        Bitmap frame = Bitmap.createBitmap(
                Math.max(1, Math.round(width * scale)),
                Math.max(1, Math.round(height * scale)),
                Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(frame);
        canvas.scale(scale, scale);
        view.draw(canvas);
        previousFrame = frame;
    }

    void fadeInto(View view) {
        Bitmap frame = previousFrame;
        previousFrame = null;
        if (frame == null || !ValueAnimator.areAnimatorsEnabled()) {
            return;
        }

        // Cover the first draw of the recreated page with the outgoing colors.
        OneShotPreDrawListener.add(view, () -> {
            BitmapDrawable snapshot = new BitmapDrawable(view.getResources(), frame);
            snapshot.setFilterBitmap(true);
            snapshot.setBounds(0, 0, view.getWidth(), view.getHeight());
            ViewOverlay overlay = view.getOverlay();
            overlay.add(snapshot);

            ValueAnimator fade = ValueAnimator.ofInt(255, 0);
            fade.setDuration(FADE_DURATION_MS);
            fade.addUpdateListener(animation -> snapshot.setAlpha((int) animation.getAnimatedValue()));
            fade.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    overlay.remove(snapshot);
                }
            });
            view.postOnAnimation(fade::start);
        });
    }
}
