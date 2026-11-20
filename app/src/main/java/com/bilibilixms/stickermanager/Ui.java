package com.bilibilixms.stickermanager;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

final class Ui {
    static final int PAGE = 0xFFF5F4FA;
    static final int WHITE = Color.WHITE;
    static final int INK = 0xFF272047;
    static final int MUTED = 0xFF625B78;
    static final int PRIMARY = 0xFF5143C6;
    static final int LAVENDER = 0xFFE7E2FF;
    static final int BORDER = 0xFFE3DFED;
    static final int RED = 0xFFA23C57;

    private Ui() {}

    static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable surface(Context context, int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(context, radius));
        return shape;
    }

    static GradientDrawable outlined(Context context, int color, int radius) {
        GradientDrawable shape = surface(context, color, radius);
        shape.setStroke(dp(context, 1), BORDER);
        return shape;
    }

    static RippleDrawable pressable(Context context, int color, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x265143C6),
                surface(context, color, radius), surface(context, WHITE, radius));
    }

    static TextView text(Context context, CharSequence value, int size, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) {
            view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        }
        return view;
    }

    static ImageButton iconButton(Context context, int icon, String label, int fill) {
        ImageButton view = new ImageButton(context);
        view.setImageResource(icon);
        view.setContentDescription(label);
        view.setTooltipText(label);
        view.setBackground(pressable(context, fill, 13));
        view.setPadding(0, 0, 0, 0);
        return view;
    }

    static Button button(Context context, CharSequence value, int fill, int color) {
        Button view = new Button(context);
        view.setText(value);
        view.setAllCaps(false);
        view.setTextSize(14);
        view.setTextColor(color);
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
