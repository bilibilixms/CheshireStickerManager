package com.bilibilixms.stickermanager;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

final class CategorySettings extends LinearLayout {
    private final Activity activity;
    private final Consumer<String> selectCategory;
    private final Consumer<String> createCategory;
    private final Consumer<LibraryCategory> deleteCategory;
    private final Button add;
    private final LinearLayout rows;
    private List<LibraryCategory> categories = Collections.emptyList();
    private String selected;
    private boolean busy;
    private AlertDialog dialog;

    CategorySettings(Activity activity, Consumer<String> selectCategory, Consumer<String> createCategory,
            Consumer<LibraryCategory> deleteCategory) {
        super(activity);
        this.activity = activity;
        this.selectCategory = selectCategory;
        this.createCategory = createCategory;
        this.deleteCategory = deleteCategory;
        setOrientation(VERTICAL);
        setBackgroundColor(activity.getColor(Ui.PAGE));
        setPadding(dp(20), dp(22), dp(20), dp(12));

        add = Ui.button(activity, "＋ 新增分类", Ui.ACCENT_SURFACE, Ui.PRIMARY);
        add.setOnClickListener(view -> promptForName());
        LayoutParams addLayout = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        addLayout.bottomMargin = dp(12);
        addView(add, addLayout);

        ScrollView scroll = new ScrollView(activity);
        scroll.setVerticalScrollBarEnabled(false);
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
        rows = Ui.column(activity);
        scroll.addView(rows);
    }

    void render(List<LibraryCategory> categories, String selected, boolean busy) {
        if (rows.getChildCount() > 0 && this.categories == categories
                && Objects.equals(this.selected, selected) && this.busy == busy) {
            return;
        }
        this.categories = categories;
        this.selected = selected;
        this.busy = busy;
        if (dialog != null) {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(!busy);
        }
        add.setEnabled(!busy);
        add.setAlpha(busy ? 0.55f : 1f);
        rows.removeAllViews();
        addRow(LibraryCategory.ALL_TITLE, null);
        for (LibraryCategory category : categories) {
            addRow(category.title, category);
        }
    }

    private void addRow(String title, LibraryCategory category) {
        LinearLayout row = new LinearLayout(activity);
        LayoutParams rowLayout = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        row.setBackground(Ui.surface(activity, Ui.SURFACE, 13));
        rowLayout.bottomMargin = dp(6);
        rows.addView(row, rowLayout);

        String id = category == null ? null : category.id;
        boolean active = Objects.equals(id, selected);
        Button label = Ui.button(activity, title, active ? Ui.ACCENT_SURFACE : Ui.SURFACE,
                active ? Ui.PRIMARY : Ui.INK);
        label.setTextSize(16);
        label.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        label.setPaddingRelative(dp(14), 0, dp(6), 0);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setSelected(active);
        label.setOnClickListener(view -> selectCategory.accept(id));
        row.addView(label, new LayoutParams(0, dp(52), 1));

        if (category != null && !category.isOther()) {
            ImageButton remove = Ui.iconButton(activity, R.drawable.ic_delete_category,
                    "删除分类 " + title, android.R.color.transparent);
            remove.setEnabled(!busy);
            remove.setAlpha(busy ? 0.55f : 1f);
            remove.setOnClickListener(view -> confirmDeletion(category));
            LayoutParams removeLayout = new LayoutParams(dp(48), dp(52));
            row.addView(remove, removeLayout);
        }
    }

    private void promptForName() {
        EditText name = new EditText(activity);
        name.setSingleLine(true);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.setHint("分类名称");
        name.setFilters(new InputFilter[] { new InputFilter.LengthFilter(30) });
        FrameLayout input = new FrameLayout(activity);
        input.setPadding(dp(24), dp(8), dp(24), 0);
        input.addView(name, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        AlertDialog prompt = new AlertDialog.Builder(activity)
                .setTitle("新增分类")
                .setView(input)
                .setNegativeButton("取消", null)
                .setPositiveButton("新增", null)
                .create();
        name.requestFocus();
        prompt.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        showDialog(prompt);
        prompt.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String title = name.getText().toString().replaceAll("[\\s\\p{Z}]+", " ").trim();
            if (title.isEmpty()) {
                name.setError("请输入分类名称");
            } else if (titleExists(title)) {
                name.setError("这个分类名称已存在");
            } else if (busy) {
                name.setError("图片正在处理中，请稍后再试");
            } else {
                createCategory.accept(title);
                prompt.dismiss();
            }
        });
    }

    private boolean titleExists(String title) {
        if (LibraryCategory.ALL_TITLE.equals(title) || LibraryCategory.UNASSIGNED.title.equals(title)) {
            return true;
        }
        String key = LibraryCategory.titleKey(title);
        return categories.stream().anyMatch(category -> LibraryCategory.titleKey(category.title).equals(key));
    }

    private void confirmDeletion(LibraryCategory category) {
        AlertDialog prompt = new AlertDialog.Builder(activity)
                .setTitle("删除「" + category.title + "」？")
                .setMessage("表情会保留在「全部」和所属的其他分类中。只属于这个分类的表情会移到「其它」。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (ignored, which) -> deleteCategory.accept(category))
                .create();
        showDialog(prompt);
        prompt.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(activity.getColor(Ui.RED));
    }

    private void showDialog(AlertDialog prompt) {
        dialog = prompt;
        prompt.setOnDismissListener(ignored -> dialog = null);
        prompt.show();
    }

    void dismissDialog() {
        if (dialog != null) {
            dialog.dismiss();
        }
    }

    private int dp(int value) {
        return Ui.dp(activity, value);
    }
}
