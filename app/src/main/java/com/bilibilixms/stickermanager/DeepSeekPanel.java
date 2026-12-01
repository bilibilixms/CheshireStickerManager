package com.bilibilixms.stickermanager;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Build;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.security.GeneralSecurityException;

final class DeepSeekPanel extends LinearLayout {
    private final DeepSeekSettings settings;
    private final Switch enabled;
    private final TextView status;
    private final Button change;
    private final Button remove;
    private AlertDialog dialog;

    DeepSeekPanel(Context context, DeepSeekSettings settings) {
        super(context);
        this.settings = settings;
        setOrientation(VERTICAL);
        int padding = Ui.dp(context, 14);
        setPaddingRelative(padding, Ui.dp(context, 10), padding, padding);
        setBackground(Ui.surface(context, Ui.SURFACE, 14));

        enabled = new Switch(context);
        enabled.setText("DeepSeek 自动整理");
        enabled.setTextSize(16);
        enabled.setTextColor(context.getColor(Ui.INK));
        enabled.setMinHeight(Ui.dp(context, 48));
        enabled.setShowText(false);
        addView(enabled, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        TextView description = Ui.text(context,
                "开启后，导入时会把缩小后的画面发给 DeepSeek，用当前 API Key 的额度提取图片文字、识别角色并补充标签。",
                14, Ui.MUTED, false);
        description.setLineSpacing(Ui.dp(context, 2), 1f);
        addView(description);

        status = Ui.text(context, "", 14, Ui.MUTED, false);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LayoutParams statusLayout = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        statusLayout.topMargin = Ui.dp(context, 12);
        addView(status, statusLayout);

        LinearLayout actions = new LinearLayout(context);
        actions.setBaselineAligned(false);
        LayoutParams actionsLayout = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        actionsLayout.topMargin = Ui.dp(context, 8);
        addView(actions, actionsLayout);

        change = Ui.button(context, "填写 API Key", Ui.ACCENT_SURFACE, Ui.PRIMARY);
        change.setOnClickListener(view -> edit());
        actions.addView(change, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));

        remove = Ui.button(context, "删除 Key", Ui.PAGE, Ui.RED);
        remove.setOnClickListener(view -> confirmRemoval());
        LayoutParams removeLayout = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1);
        removeLayout.setMarginStart(Ui.dp(context, 8));
        actions.addView(remove, removeLayout);
        refresh();
    }

    private void refresh() {
        boolean exists = settings.hasKey();
        enabled.setOnCheckedChangeListener(null);
        enabled.setEnabled(exists);
        enabled.setChecked(settings.isEnabled());
        enabled.setOnCheckedChangeListener((button, checked) -> settings.setEnabled(checked));
        status.setText(exists ? "API Key 已在本机加密保存" : "填写 API Key 后可开启");
        change.setText(exists ? "替换 API Key" : "填写 API Key");
        remove.setVisibility(exists ? View.VISIBLE : View.GONE);
    }

    private void edit() {
        Context context = getContext();
        EditText input = new EditText(context);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setHint("DeepSeek API Key");
        input.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_ACTION_DONE);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        input.setSaveEnabled(false);
        if (Build.VERSION.SDK_INT >= 34) {
            input.setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES);
        }
        FrameLayout field = new FrameLayout(context);
        field.setPaddingRelative(Ui.dp(context, 24), Ui.dp(context, 8), Ui.dp(context, 24), 0);
        field.addView(input, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        AlertDialog editor = new AlertDialog.Builder(context)
                .setTitle(settings.hasKey() ? "替换 DeepSeek API Key" : "填写 DeepSeek API Key")
                .setView(field)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .create();
        editor.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog = editor;
        editor.setOnDismissListener(ignored -> {
            input.getText().clear();
            dialog = null;
        });
        editor.show();
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                settings.saveKey(input.getText());
                editor.dismiss();
                refresh();
            } catch (IllegalArgumentException error) {
                input.setError("请填写有效的 API Key");
            } catch (GeneralSecurityException | IOException | RuntimeException error) {
                Toast.makeText(context, "无法加密保存 API Key，请重试。", Toast.LENGTH_SHORT).show();
            }
        });
        input.setOnEditorActionListener((view, action, event) -> {
            if (action == EditorInfo.IME_ACTION_DONE) {
                editor.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                return true;
            }
            return false;
        });
    }

    private void confirmRemoval() {
        Context context = getContext();
        dialog = new AlertDialog.Builder(context)
                .setTitle("删除 DeepSeek API Key？")
                .setMessage("删除后将关闭 DeepSeek 自动整理。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (ignored, button) -> {
                    try {
                        settings.removeKey();
                        refresh();
                    } catch (GeneralSecurityException | IOException | RuntimeException error) {
                        Toast.makeText(context, "无法删除 API Key，请重试。", Toast.LENGTH_SHORT).show();
                    }
                })
                .create();
        dialog.setOnDismissListener(ignored -> dialog = null);
        dialog.show();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (dialog != null) {
            dialog.dismiss();
        }
        super.onDetachedFromWindow();
    }
}
