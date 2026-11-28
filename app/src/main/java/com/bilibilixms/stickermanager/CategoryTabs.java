package com.bilibilixms.stickermanager;

import android.content.Context;
import android.graphics.Rect;
import android.text.TextUtils;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

final class CategoryTabs extends HorizontalScrollView {
    static final String FAVORITES = "@favorites";
    static final String RECENT = "@recent";
    private final LinearLayout row;
    private final Map<String, Button> buttons = new LinkedHashMap<>();
    private final Consumer<String> selectCategory;
    private List<LibraryCategory> categories;
    private String selected;
    private Button pendingReveal;

    CategoryTabs(Context context, Consumer<String> selectCategory) {
        super(context);
        this.selectCategory = selectCategory;
        setId(R.id.home_category_tabs);
        setHorizontalScrollBarEnabled(false);
        setClipToPadding(false);
        setPaddingRelative(dp(20), 0, dp(20), 0);
        row = new LinearLayout(context);
        addView(row);
    }

    void render(List<LibraryCategory> categories, String selected) {
        if (this.categories == categories && Objects.equals(this.selected, selected)) {
            return;
        }
        if (this.categories != categories) {
            this.categories = categories;
            row.removeAllViews();
            buttons.clear();
            addTab(null, LibraryCategory.ALL_TITLE);
            addTab(FAVORITES, shortcutTitle(FAVORITES));
            addTab(RECENT, shortcutTitle(RECENT));
            for (LibraryCategory category : categories) {
                addTab(category.id, category.title);
            }
        }
        this.selected = selected;
        buttons.forEach((id, button) -> {
            boolean active = Objects.equals(id, selected);
            button.setSelected(active);
            button.setTextColor(getContext().getColor(active ? Ui.ON_PRIMARY : Ui.MUTED));
            button.setBackground(Ui.pressable(getContext(), active ? Ui.PRIMARY : Ui.SURFACE, 24));
        });
        pendingReveal = buttons.get(selected);
        if (pendingReveal != null) {
            requestLayout();
        }
    }

    static String shortcutTitle(String id) {
        if (FAVORITES.equals(id)) {
            return "收藏";
        }
        if (RECENT.equals(id)) {
            return "最近分享";
        }
        return null;
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (pendingReveal == null || !isShown()) {
            return;
        }
        Rect bounds = new Rect();
        pendingReveal.getDrawingRect(bounds);
        row.offsetDescendantRectToMyCoords(pendingReveal, bounds);
        bounds.left -= getPaddingLeft();
        bounds.right += getPaddingRight();
        requestChildRectangleOnScreen(row, bounds, true);
        pendingReveal = null;
    }

    private void addTab(String id, String title) {
        Button button = Ui.button(getContext(), title, Ui.SURFACE, Ui.MUTED);
        button.setSingleLine(true);
        button.setEllipsize(TextUtils.TruncateAt.END);
        button.setMaxWidth(dp(160));
        button.setOnClickListener(view -> selectCategory.accept(id));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        if (!buttons.isEmpty()) {
            params.setMarginStart(dp(7));
        }
        row.addView(button, params);
        buttons.put(id, button);
    }

    private int dp(int value) {
        return Ui.dp(getContext(), value);
    }
}
