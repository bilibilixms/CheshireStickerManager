package com.bilibilixms.stickermanager;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.ColorRes;

final class Ui {
    static final int PAGE = R.color.ui_page;
    static final int SURFACE = R.color.ui_surface;
    static final int INK = R.color.ui_ink;
    static final int MUTED = R.color.ui_muted;
    static final int PRIMARY = R.color.ui_primary;
    static final int ON_PRIMARY = R.color.ui_on_primary;
    static final int ACCENT_SURFACE = R.color.ui_accent_surface;
    static final int RED = R.color.ui_red;

    private Ui() {}

    static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable surface(Context context, @ColorRes int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(context.getColor(color));
        shape.setCornerRadius(dp(context, radius));
        return shape;
    }

    static GradientDrawable outlined(Context context, @ColorRes int color, int radius) {
        GradientDrawable shape = surface(context, color, radius);
        shape.setStroke(dp(context, 1), context.getColor(R.color.ui_border));
        return shape;
    }

    static RippleDrawable pressable(Context context, @ColorRes int color, int radius) {
        return new RippleDrawable(context.getColorStateList(R.color.ui_ripple),
                surface(context, color, radius), surface(context, SURFACE, radius));
    }

    static TextView text(Context context, CharSequence value, int size, @ColorRes int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(context.getColor(color));
        if (bold) {
            view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        }
        return view;
    }

    static ImageButton iconButton(Context context, int icon, String label, @ColorRes int fill) {
        ImageButton view = new ImageButton(context);
        view.setImageResource(icon);
        view.setContentDescription(label);
        view.setTooltipText(label);
        view.setBackground(pressable(context, fill, 13));
        view.setPadding(0, 0, 0, 0);
        return view;
    }

    static Button button(Context context, CharSequence value, @ColorRes int fill, @ColorRes int color) {
        Button view = new Button(context);
        view.setText(value);
        view.setAllCaps(false);
        view.setTextSize(14);
        view.setTextColor(context.getColor(color));
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setGravity(Gravity.CENTER);
        view.setMinWidth(0);
        view.setMinHeight(0);
        view.setMinimumWidth(0);
        view.setMinimumHeight(dp(context, 48));
        view.setPadding(dp(context, 14), dp(context, 4), dp(context, 14), dp(context, 4));
        view.setMaxLines(2);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setBackgroundTintList(null);
        view.setBackground(pressable(context, fill, 14));
        view.setStateListAnimator(null);
        return view;
    }

    static LinearLayout column(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }
}
