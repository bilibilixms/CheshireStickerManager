package com.bilibilixms.stickermanager;

import android.content.Context;
import android.content.res.ColorStateList;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.graphics.Insets;

import java.util.EnumMap;
import java.util.function.Consumer;

final class NavigationDrawer extends ScrollView {
    enum Destination {
        HOME("主页", R.drawable.ic_nav_home),
        CATEGORIES("分类管理", R.drawable.ic_nav_categories),
        SETTINGS("设置", R.drawable.ic_nav_settings),
        TUTORIAL("教程", R.drawable.ic_nav_tutorial),
        INFO("信息", R.drawable.ic_nav_info);

        final String title;
        final int icon;

        Destination(String title, int icon) {
            this.title = title;
            this.icon = icon;
        }
    }

    private final EnumMap<Destination, Button> buttons = new EnumMap<>(Destination.class);
    private final LinearLayout content;

    NavigationDrawer(Context context, Runnable close, Consumer<Destination> navigate) {
        super(context);
        setBackgroundColor(context.getColor(Ui.PAGE));
        applyInsets(Insets.NONE);
        content = Ui.column(context);
        addView(content, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        LinearLayout heading = new LinearLayout(context);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        content.addView(heading, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        TextView title = Ui.text(context, context.getText(R.string.app_name), 22, Ui.INK, true);
        title.setAccessibilityHeading(true);
        title.setPaddingRelative(dp(4), 0, dp(8), 0);
        heading.addView(title, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        Button closeButton = Ui.button(context, "×", Ui.ACCENT_SURFACE, Ui.PRIMARY);
        closeButton.setTextSize(23);
        closeButton.setContentDescription("关闭导航侧边栏");
        closeButton.setOnClickListener(view -> close.run());
        heading.addView(closeButton, new LinearLayout.LayoutParams(dp(48), dp(48)));

        addDestination(Destination.HOME, navigate);
        addDestination(Destination.CATEGORIES, navigate);
        addDestination(Destination.SETTINGS, navigate);
        addDestination(Destination.TUTORIAL, navigate);
        addDestination(Destination.INFO, navigate);
    }

    void applyInsets(Insets safe) {
        int edge = getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? safe.right : safe.left;
        setPaddingRelative(edge + dp(16), safe.top + dp(18), dp(16), safe.bottom + dp(12));
    }

    void select(Destination active) {
        buttons.forEach((destination, button) -> style(button, destination == active));
    }

    private void addDestination(Destination destination, Consumer<Destination> navigate) {
        Button button = Ui.button(getContext(), destination.title, Ui.PAGE, Ui.INK);
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(destination.icon, 0, 0, 0);
        button.setCompoundDrawablePadding(dp(12));
        button.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        button.setTextSize(16);
        button.setSingleLine(true);
        button.setEllipsize(TextUtils.TruncateAt.END);
        button.setOnClickListener(view -> navigate.accept(destination));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(50));
        params.topMargin = dp(buttons.isEmpty() ? 16 : 4);
        content.addView(button, params);
        buttons.put(destination, button);
    }

    private void style(Button button, boolean active) {
        int text = getContext().getColor(active ? Ui.PRIMARY : Ui.INK);
        int fill = active ? Ui.ACCENT_SURFACE : android.R.color.transparent;
        button.setTextColor(text);
        button.setCompoundDrawableTintList(ColorStateList.valueOf(text));
        button.setSelected(active);
        button.setBackground(Ui.pressable(getContext(), fill, 13));
    }

    private int dp(int value) {
        return Ui.dp(getContext(), value);
    }
}
