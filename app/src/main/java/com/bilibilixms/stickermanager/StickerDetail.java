package com.bilibilixms.stickermanager;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;

final class StickerDetail {
    private final Activity activity;
    private final Sticker sticker;
    private final List<LibraryCategory> categories;
    private final LibraryViewModel model;
    private final Dialog dialog;
    private final ImageView image;
    private final ProgressBar loading;
    private final TextView broken;
    private AlertDialog confirmation;

    StickerDetail(Activity activity, Sticker sticker, List<LibraryCategory> categories,
            LibraryViewModel model, boolean editable, Runnable saveAnimation) {
        this.activity = activity;
        this.sticker = sticker;
        this.categories = categories;
        this.model = model;
        dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));

        ScrollView scroll = new ScrollView(activity);
        scroll.setBackground(Ui.surface(activity, Ui.SURFACE, 24));
        scroll.setClipToOutline(true);
        LinearLayout body = Ui.column(activity);
        int space = Ui.dp(activity, 16);
        body.setPadding(space, space, space, space);
        scroll.addView(body);
        dialog.setContentView(scroll);

        FrameLayout preview = new FrameLayout(activity);
        preview.setBackground(Ui.surface(activity, Ui.PAGE, 16));
        preview.setClipToOutline(true);
        int screenHeight = activity.getResources().getConfiguration().screenHeightDp;
        body.addView(preview, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                Ui.dp(activity, Math.max(140, Math.min(300, screenHeight * 0.38f)))));

        image = new ImageView(activity);
        image.setContentDescription("表情包预览");
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int padding = Ui.dp(activity, 8);
        image.setPadding(padding, padding, padding, padding);
        preview.addView(image, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        loading = new ProgressBar(activity);
        loading.setContentDescription("正在加载预览");
        preview.addView(loading, new FrameLayout.LayoutParams(
                Ui.dp(activity, 28), Ui.dp(activity, 28), Gravity.CENTER));

        broken = Ui.text(activity, "无法预览图片", 14, Ui.MUTED, false);
        broken.setVisibility(View.GONE);
        preview.addView(broken, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        TextView name = text(body, sticker.name, 18, Ui.INK, true, 14);
        name.setAccessibilityHeading(true);
        String category = sticker.category.title;
        if (sticker.animated) {
            category += "（动图）";
        }
        text(body, category, 14, Ui.PRIMARY, true, 4);
        if (!sticker.tags.isEmpty()) {
            text(body, "#" + String.join("  #", sticker.tags), 14, Ui.PRIMARY, false, 6);
        }
        if (!sticker.recognizedText.isEmpty()) {
            text(body, "图片文字", 13, Ui.MUTED, true, 12);
            TextView recognized = text(body, sticker.recognizedText, 14, Ui.INK, false, 2);
            recognized.setTextIsSelectable(true);
        }

        LinearLayout shares = row(body, 16);
        action(shares, "分享到微信", Ui.PRIMARY, Ui.ON_PRIMARY,
                () -> share(StickerSharing.Target.WECHAT));
        action(shares, "分享到 QQ", Ui.ACCENT_SURFACE, Ui.INK,
                () -> share(StickerSharing.Target.QQ));

        if (sticker.animated) {
            LinearLayout files = row(body, 8);
            action(files, "按文件分享", Ui.PAGE, Ui.INK, () -> share(null));
            action(files, "保存原动图", Ui.PAGE, Ui.INK, saveAnimation);
        }
        LinearLayout management = row(body, 8);
        if (!sticker.animated) {
            action(management, "系统分享", Ui.PAGE, Ui.INK, () -> share(null));
        }
        action(management, "修改分类", Ui.PAGE, Ui.INK, this::chooseCategory).setEnabled(editable);
        action(management, "移除", Ui.PAGE, Ui.RED, this::confirmRemoval).setEnabled(editable);

        LinearLayout organization = row(body, 8);
        action(organization, sticker.favorite ? "取消收藏" : "收藏", Ui.ACCENT_SURFACE, Ui.PRIMARY, () -> {
            dialog.dismiss();
            model.toggleFavorite(sticker);
        }).setEnabled(editable);
        action(organization, "编辑标签", Ui.PAGE, Ui.INK, this::editTags).setEnabled(editable);
        if (model.deepSeek().isEnabled()) {
            action(organization, "AI 补标签", Ui.ACCENT_SURFACE, Ui.PRIMARY, () -> {
                dialog.dismiss();
                model.organizeSticker(sticker);
            }).setEnabled(editable);
        }
    }

    private void share(StickerSharing.Target target) {
        if (StickerSharing.send(activity, sticker, target)) {
            model.recordShare(sticker);
        }
    }

    private void editTags() {
        EditText input = new EditText(activity);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMaxLines(4);
        input.setHint("例如 猫猫，晚安");
        input.setText(String.join("，", sticker.tags));
        input.setSelection(input.length());
        FrameLayout field = new FrameLayout(activity);
        field.setPadding(Ui.dp(activity, 24), 0, Ui.dp(activity, 24), 0);
        field.addView(input, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        confirmation = new AlertDialog.Builder(activity)
                .setTitle("编辑标签")
                .setMessage("用逗号或换行分隔标签。")
                .setView(field)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (ignored, which) -> {
                    List<String> tags = StickerSearch.parseTags(input.getText().toString());
                    dialog.dismiss();
                    model.setTags(sticker, tags);
                })
                .show();
    }

    Dialog show(ExecutorService images, Runnable onDismiss) {
        dialog.show();
        int available = activity.getResources().getConfiguration().screenWidthDp;
        dialog.getWindow().setLayout(Ui.dp(activity, Math.min(480, available - 28)),
                ViewGroup.LayoutParams.WRAP_CONTENT);
        Future<?> decode = images.submit(() -> {
            Drawable drawable;
            try {
                drawable = StickerImages.preview(sticker.file, sticker.animated ? 720 : 1200);
            } catch (IOException | RuntimeException error) {
                drawable = null;
            }
            Drawable result = drawable;
            activity.runOnUiThread(() -> {
                if (!dialog.isShowing()) {
                    return;
                }
                loading.setVisibility(View.GONE);
                if (result == null) {
                    broken.setVisibility(View.VISIBLE);
                } else {
                    image.setImageDrawable(result);
                    if (result instanceof Animatable) {
                        ((Animatable) result).start();
                    }
                }
            });
        });
        dialog.setOnDismissListener(ignored -> {
            if (confirmation != null) {
                confirmation.dismiss();
            }
            decode.cancel(true);
            if (image.getDrawable() instanceof Animatable) {
                ((Animatable) image.getDrawable()).stop();
            }
            image.setImageDrawable(null);
            onDismiss.run();
        });
        return dialog;
    }

    private void chooseCategory() {
        List<LibraryCategory> choices = new ArrayList<>(categories);
        choices.add(LibraryCategory.UNASSIGNED);
        String[] titles = new String[choices.size()];
        int checked = -1;
        for (int index = 0; index < choices.size(); index++) {
            LibraryCategory choice = choices.get(index);
            titles[index] = choice.title;
            if (sticker.category.id.equals(choice.id)) {
                checked = index;
            }
        }
        confirmation = new AlertDialog.Builder(activity)
                .setTitle("修改分类")
                .setSingleChoiceItems(titles, checked, (picker, index) -> {
                    picker.dismiss();
                    dialog.dismiss();
                    LibraryCategory choice = choices.get(index);
                    if (!sticker.category.id.equals(choice.id)) {
                        model.setCategory(sticker, choice);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void confirmRemoval() {
        confirmation = new AlertDialog.Builder(activity)
                .setTitle("移除这张表情包？")
                .setMessage("将从表情包库移除这张图片，相册里的原图会保留。")
                .setNegativeButton("取消", null)
                .setPositiveButton("移除", (ignored, which) -> {
                    dialog.dismiss();
                    model.delete(sticker);
                })
                .show();
    }

    private TextView text(LinearLayout parent, String value, int size, int color,
            boolean bold, int top) {
        TextView view = Ui.text(activity, value, size, color, bold);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = Ui.dp(activity, top);
        parent.addView(view, params);
        return view;
    }

    private LinearLayout row(LinearLayout parent, int top) {
        LinearLayout row = new LinearLayout(activity);
        row.setBaselineAligned(false);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = Ui.dp(activity, top);
        parent.addView(row, params);
        return row;
    }

    private Button action(LinearLayout row, String title, int fill, int color, Runnable click) {
        Button button = Ui.button(activity, title, fill, color);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
        if (row.getChildCount() > 0) {
            params.setMarginStart(Ui.dp(activity, 6));
        }
        button.setPadding(Ui.dp(activity, 6), Ui.dp(activity, 4), Ui.dp(activity, 6), Ui.dp(activity, 4));
        button.setOnClickListener(view -> click.run());
        row.addView(button, params);
        return button;
    }
}
