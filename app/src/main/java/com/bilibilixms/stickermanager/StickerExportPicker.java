package com.bilibilixms.stickermanager;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

final class StickerExportPicker {
    private final Set<String> selected;
    private final AlertDialog dialog;
    private final TextView count;
    private final StickerAdapter adapter;

    static AlertDialog create(Activity activity, List<Sticker> stickers, ExecutorService images,
            Set<String> selected, Consumer<Set<String>> export, Runnable dismissed) {
        return new StickerExportPicker(activity, stickers, images, selected, export, dismissed).dialog;
    }

    private StickerExportPicker(Activity activity, List<Sticker> stickers, ExecutorService images,
            Set<String> selected, Consumer<Set<String>> export, Runnable dismissed) {
        this.selected = selected;
        Set<String> available = new HashSet<>();
        stickers.forEach(sticker -> available.add(sticker.digest));
        selected.retainAll(available);

        LinearLayout content = Ui.column(activity);
        int inset = Ui.dp(activity, 16);
        content.setPadding(inset, 0, inset, 0);
        EditText query = new EditText(activity);
        query.setSingleLine(true);
        query.setHint("搜索表情、文字或 #标签");
        query.setImeOptions(EditorInfo.IME_ACTION_DONE);
        query.setTextSize(15);
        query.setMinHeight(Ui.dp(activity, 48));
        content.addView(query, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        count = Ui.text(activity, "", 14, Ui.MUTED, true);
        count.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        count.setPaddingRelative(Ui.dp(activity, 5), Ui.dp(activity, 8), Ui.dp(activity, 5), Ui.dp(activity, 4));
        content.addView(count);

        int height = activity.getResources().getConfiguration().screenHeightDp;
        int width = activity.getResources().getConfiguration().screenWidthDp;
        RecyclerView choices = new RecyclerView(activity);
        choices.setLayoutManager(new GridLayoutManager(activity, width >= 600 ? 3 : 2));
        choices.setContentDescription("可导出的表情");
        content.addView(choices, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(activity, Math.min(420, height / 2))));

        TextView empty = Ui.text(activity, "没有符合搜索条件的表情。", 14, Ui.MUTED, false);
        empty.setPadding(inset, inset, inset, inset);
        empty.setVisibility(View.GONE);
        content.addView(empty);

        dialog = new AlertDialog.Builder(activity)
                .setTitle("选择要导出的表情")
                .setView(content)
                .setNegativeButton("取消", null)
                .setPositiveButton("导出所选", (ignored, button) -> export.accept(new HashSet<>(selected)))
                .create();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        adapter = new StickerAdapter(images, this::toggle, this::toggle);
        choices.setAdapter(adapter);
        adapter.select(selected);
        adapter.submitList(stickers);
        dialog.setOnShowListener(ignored -> updateSelection());
        dialog.setOnDismissListener(ignored -> {
            choices.setAdapter(null);
            dismissed.run();
        });
        query.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                StickerSearch search = new StickerSearch(s);
                List<Sticker> matches = new ArrayList<>();
                for (Sticker sticker : stickers) {
                    if (search.matches(sticker)) {
                        matches.add(sticker);
                    }
                }
                adapter.submitList(matches);
                empty.setVisibility(matches.isEmpty() ? View.VISIBLE : View.GONE);
                choices.setVisibility(matches.isEmpty() ? View.GONE : View.VISIBLE);
            }
            @Override public void afterTextChanged(Editable text) {}
        });
    }

    private void toggle(Sticker sticker) {
        if (!selected.add(sticker.digest)) {
            selected.remove(sticker.digest);
        }
        updateSelection();
    }

    private void updateSelection() {
        adapter.select(selected);
        count.setText("已选 " + selected.size() + " 张");
        Button export = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (export != null) {
            export.setEnabled(!selected.isEmpty());
        }
    }
}
