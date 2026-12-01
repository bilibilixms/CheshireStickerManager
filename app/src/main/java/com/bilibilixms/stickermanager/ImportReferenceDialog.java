package com.bilibilixms.stickermanager;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.drawable.InsetDrawable;
import android.net.Uri;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.Spanned;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.IOException;
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

final class ImportReferenceDialog {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private final Activity activity;
    private final LibraryViewModel.ImportDraft draft;
    private final ExecutorService images;
    private final AlertDialog dialog;
    private final LinearLayout tabs;
    private final HorizontalScrollView tabScroll;
    private final EditText prompt;
    private final TextView count;
    private final Button addGroup;
    private final Button deleteGroup;
    private final Button addImages;
    private final LinearLayout attachments;

    ImportReferenceDialog(Activity activity, LibraryViewModel.ImportDraft draft, ExecutorService images,
            Consumer<ImportReferenceGroup> pickImages, Consumer<LibraryViewModel.ImportInstructions> start,
            Runnable onDismiss) {
        this.activity = activity;
        this.draft = draft;
        this.images = images;

        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        LinearLayout content = Ui.column(activity);
        content.setPaddingRelative(dp(24), dp(8), dp(24), dp(12));
        content.setFocusableInTouchMode(true);
        scroll.addView(content);

        tabScroll = horizontalScroll();
        tabs = new LinearLayout(activity);
        tabScroll.addView(tabs);
        content.addView(tabScroll, row(0));

        LinearLayout actions = new LinearLayout(activity);
        addGroup = Ui.button(activity, "新增一组", Ui.SURFACE, Ui.PRIMARY);
        addGroup.setOnClickListener(view -> {
            draft.groups.add(new ImportReferenceGroup());
            draft.activeGroup = draft.groups.size() - 1;
            showGroup();
        });
        actions.addView(addGroup);
        deleteGroup = Ui.button(activity, "删除本组", Ui.SURFACE, Ui.MUTED);
        deleteGroup.setOnClickListener(view -> {
            draft.groups.remove(draft.activeGroup);
            draft.activeGroup = Math.min(draft.activeGroup, draft.groups.size() - 1);
            showGroup();
        });
        actions.addView(deleteGroup);
        content.addView(actions, row(4));

        LinearLayout promptHeader = new LinearLayout(activity);
        promptHeader.setGravity(Gravity.CENTER_VERTICAL);
        promptHeader.addView(Ui.text(activity, "提示词", 14, Ui.INK, true),
                new LinearLayout.LayoutParams(0, WRAP, 1));
        count = Ui.text(activity, "", 12, Ui.MUTED, false);
        promptHeader.addView(count);
        content.addView(promptHeader, row(6));

        prompt = new EditText(activity);
        prompt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        prompt.setGravity(Gravity.TOP | Gravity.START);
        prompt.setMinLines(3);
        prompt.setMaxLines(4);
        prompt.setTextSize(15);
        prompt.setTextColor(activity.getColor(Ui.INK));
        prompt.setHintTextColor(activity.getColor(Ui.MUTED));
        prompt.setHint("例如：戴蓝色蝴蝶结、和参考图相似时，打上「柴郡」。");
        prompt.setContentDescription("本组分类提示词");
        prompt.setBackground(Ui.outlined(activity, Ui.PAGE, 12));
        prompt.setPaddingRelative(dp(12), dp(9), dp(12), dp(9));
        prompt.setFilters(new InputFilter[] { ImportReferenceDialog::limitPrompt });
        prompt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                activeGroup().prompt = s.toString();
                updateCount();
            }
            @Override public void afterTextChanged(Editable text) {}
        });
        content.addView(prompt, row(6));

        LinearLayout imageHeader = new LinearLayout(activity);
        imageHeader.setGravity(Gravity.CENTER_VERTICAL);
        imageHeader.addView(Ui.text(activity, "参考图", 14, Ui.INK, true),
                new LinearLayout.LayoutParams(0, WRAP, 1));
        addImages = Ui.button(activity, "添加参考图", Ui.ACCENT_SURFACE, Ui.PRIMARY);
        addImages.setOnClickListener(view -> pickImages.accept(activeGroup()));
        imageHeader.addView(addImages);
        content.addView(imageHeader, row(10));

        HorizontalScrollView imageScroll = horizontalScroll();
        attachments = new LinearLayout(activity);
        imageScroll.addView(attachments);
        content.addView(imageScroll, row(8));

        CheckBox compare = new CheckBox(activity);
        compare.setText("用已有分类的样图核对");
        compare.setTextColor(activity.getColor(Ui.INK));
        compare.setChecked(draft.compareSamples);
        compare.setOnCheckedChangeListener((button, checked) -> draft.compareSamples = checked);
        content.addView(compare, row(8));
        content.addView(Ui.text(activity, "参考图会以缩略图发送给 DeepSeek，仅用于本次导入。",
                12, Ui.MUTED, false), row(4));

        dialog = new AlertDialog.Builder(activity)
                .setTitle("本批分类参考（可选）")
                .setView(scroll)
                .setNegativeButton("取消", null)
                .setNeutralButton("跳过参考", (ignored, button) -> start.accept(
                        new LibraryViewModel.ImportInstructions(Collections.emptyList(), false)))
                .setPositiveButton("开始导入", (ignored, button) -> start.accept(
                        new LibraryViewModel.ImportInstructions(draft.groups, draft.compareSamples)))
                .create();
        dialog.setCanceledOnTouchOutside(false);
        dialog.setOnDismissListener(ignored -> onDismiss.run());
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        showGroup();
        content.requestFocus();
    }

    void show() {
        dialog.show();
    }

    void dismissSilently() {
        dialog.setOnDismissListener(null);
        dialog.dismiss();
    }

    void refreshImages() {
        ImportReferenceGroup group = activeGroup();
        int size = group.images.size();
        addImages.setText("添加参考图 " + size + " / " + ImportReferenceGroup.MAX_IMAGES);
        addImages.setEnabled(size < ImportReferenceGroup.MAX_IMAGES);
        addImages.setAlpha(addImages.isEnabled() ? 1f : 0.55f);
        attachments.removeAllViews();
        attachments.setVisibility(size == 0 ? View.GONE : View.VISIBLE);
        for (int index = 0; index < size; index++) {
            Uri image = group.images.get(index);
            FrameLayout tile = new FrameLayout(activity);
            tile.setBackground(Ui.outlined(activity, Ui.PAGE, 12));
            tile.setClipToOutline(true);
            ImageView preview = new ImageView(activity);
            preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
            preview.setContentDescription("参考图 " + (index + 1));
            tile.addView(preview, new FrameLayout.LayoutParams(MATCH, MATCH));
            ImageButton remove = Ui.iconButton(activity, android.R.drawable.ic_menu_close_clear_cancel,
                    "移除参考图 " + (index + 1), Ui.SURFACE);
            remove.setBackground(new InsetDrawable(Ui.pressable(activity, Ui.SURFACE, 14),
                    dp(18), dp(3), dp(3), dp(18)));
            remove.setPadding(dp(22), dp(7), dp(7), dp(22));
            remove.setColorFilter(activity.getColor(Ui.INK));
            remove.setOnClickListener(view -> {
                group.images.remove(image);
                refreshImages();
            });
            FrameLayout.LayoutParams removeParams = new FrameLayout.LayoutParams(dp(48), dp(48),
                    Gravity.END | Gravity.TOP);
            tile.addView(remove, removeParams);
            LinearLayout.LayoutParams tileParams = new LinearLayout.LayoutParams(dp(72), dp(72));
            tileParams.setMarginEnd(dp(8));
            attachments.addView(tile, tileParams);
            loadPreview(image, tile, preview);
        }
    }

    private void showGroup() {
        tabs.removeAllViews();
        for (int index = 0; index < draft.groups.size(); index++) {
            int groupIndex = index;
            boolean active = index == draft.activeGroup;
            Button tab = Ui.button(activity, "第 " + (index + 1) + " 组",
                    active ? Ui.ACCENT_SURFACE : Ui.SURFACE, active ? Ui.PRIMARY : Ui.INK);
            tab.setSelected(active);
            tab.setOnClickListener(view -> {
                draft.activeGroup = groupIndex;
                showGroup();
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(WRAP, WRAP);
            params.setMarginEnd(dp(6));
            tabs.addView(tab, params);
            if (active) {
                tab.post(() -> tabScroll.smoothScrollTo(Math.max(0,
                        tab.getRight() - tabScroll.getWidth()), 0));
            }
        }
        addGroup.setEnabled(draft.groups.size() < ImportReferenceGroup.MAX_GROUPS);
        addGroup.setAlpha(addGroup.isEnabled() ? 1f : 0.55f);
        deleteGroup.setVisibility(draft.groups.size() > 1 ? View.VISIBLE : View.GONE);
        prompt.setText(activeGroup().prompt);
        prompt.setSelection(prompt.length());
        updateCount();
        refreshImages();
    }

    private void loadPreview(Uri image, FrameLayout tile, ImageView preview) {
        images.execute(() -> {
            try {
                Bitmap thumbnail = StickerImages.thumbnail(activity.getContentResolver(), image, 144);
                activity.runOnUiThread(() -> {
                    if (dialog.isShowing() && tile.getParent() == attachments) {
                        preview.setImageBitmap(thumbnail);
                    } else {
                        thumbnail.recycle();
                    }
                });
            } catch (IOException | RuntimeException error) {
                // The reference can still be removed when its thumbnail is unavailable.
            }
        });
    }

    private void updateCount() {
        String value = activeGroup().prompt;
        count.setText(value.codePointCount(0, value.length()) + " / "
                + ImportReferenceGroup.MAX_PROMPT_CHARACTERS + " 字");
    }

    private ImportReferenceGroup activeGroup() {
        return draft.groups.get(draft.activeGroup);
    }

    private HorizontalScrollView horizontalScroll() {
        HorizontalScrollView scroll = new HorizontalScrollView(activity);
        scroll.setHorizontalScrollBarEnabled(false);
        return scroll;
    }

    private LinearLayout.LayoutParams row(int margin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
        params.topMargin = dp(margin);
        return params;
    }

    private int dp(int value) {
        return Ui.dp(activity, value);
    }

    static CharSequence limitPrompt(CharSequence source, int start, int end, Spanned destination,
            int replaceStart, int replaceEnd) {
        int kept = Character.codePointCount(destination, 0, replaceStart)
                + Character.codePointCount(destination, replaceEnd, destination.length());
        int allowed = ImportReferenceGroup.MAX_PROMPT_CHARACTERS - kept;
        if (end == start || Character.codePointCount(source, start, end) <= allowed) {
            return null;
        }
        return allowed <= 0 ? "" : source.subSequence(start, Character.offsetByCodePoints(source, start, allowed));
    }
}
