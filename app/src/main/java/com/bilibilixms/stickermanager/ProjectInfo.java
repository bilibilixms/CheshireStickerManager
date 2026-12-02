package com.bilibilixms.stickermanager;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.util.Linkify;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.regex.Pattern;

final class ProjectInfo extends ScrollView {
    private static final String REPOSITORY = "https://github.com/bilibilixms/CheshireStickerManager";
    private static final String FEEDBACK_EMAIL = "19581332645@163.com";
    private static final int MATCH = LayoutParams.MATCH_PARENT;
    private static final int WRAP = LayoutParams.WRAP_CONTENT;

    ProjectInfo(Context context) {
        super(context);
        LinearLayout content = Ui.column(context);
        content.setPadding(dp(20), dp(22), dp(20), dp(24));
        addView(content, new LayoutParams(MATCH, WRAP));

        TextView appName = Ui.text(context, context.getText(R.string.app_name), 20, Ui.INK, true);
        addRow(content, appName, 0);
        addRow(content, Ui.text(context, "当前版本 " + BuildConfig.VERSION_NAME, 14, Ui.MUTED, false), 4);

        addSection(content, "项目仓库");
        TextView address = Ui.text(context, REPOSITORY + ".git", 14, Ui.PRIMARY, false);
        address.setTextIsSelectable(true);
        addRow(content, address, 6);
        Button open = Ui.button(context, "打开 GitHub", Ui.ACCENT_SURFACE, Ui.PRIMARY);
        open.setOnClickListener(view -> openRepository());
        LinearLayout.LayoutParams action = new LinearLayout.LayoutParams(WRAP, WRAP);
        action.topMargin = dp(8);
        content.addView(open, action);

        addSection(content, "使用许可");
        addBody(content, "允许个人非商业使用。除适用法律另有规定或著作权人事先书面许可外，禁止修改本项目、传播修改版、出售源码或安装包，或利用本项目接入广告、收费和盈利。", 6);

        addSection(content, "反馈");
        TextView feedback = addBody(content,
                "如果您对该项目有更好的意见，或者您想定制属于您的专属功能，请您发送到邮箱 "
                        + FEEDBACK_EMAIL + "。您的意见是对我的最大支持。", 6);
        feedback.setLinkTextColor(context.getColor(Ui.PRIMARY));
        Linkify.addLinks(feedback, Pattern.compile(Pattern.quote(FEEDBACK_EMAIL)), "mailto:");

        addSection(content, "更新与修复");
        addRow(content, Ui.text(context, "v" + BuildConfig.VERSION_NAME + " · 本次更新", 14, Ui.INK, true), 8);
        addBody(content, "仅靠 AI 识字时，识别效果和导入效率都不理想。恢复离线 OCR，断网时也能提取并搜索中英文图片文字。", 4);
        addBody(content, "DeepSeek 负责识别角色、补标签和核对分类。离线识字支持后台导入和断点续跑，手动修正的文字会保留。", 6);
        addRow(content, Ui.text(context, "v0.25", 14, Ui.INK, true), 12);
        addBody(content, "导入时先保存原图，再同时识别最多 3 张表情。切到其他应用后仍可继续，允许通知后可查看进度。", 4);
        addBody(content, "逐张保存导入进度。识别中断后可点「继续导入」，系统停止应用后可重新打开恢复。", 6);
        addRow(content, Ui.text(context, "v0.24", 14, Ui.INK, true), 12);
        addBody(content, "一张表情最多可归入 5 个分类。详情页可手动编辑图中文字，升级时保留原有分类和文字。", 4);
        addBody(content, "移除离线 OCR 以缩小安装包。DeepSeek 在联网识别时一并返回文字和标签。", 6);
        addBody(content, "侧栏新增图文教程，介绍 API Key 配置、图片导入和分组提示词。", 6);
        addRow(content, Ui.text(context, "v0.23", 14, Ui.INK, true), 12);
        addBody(content, "导入时可填写最多 6 组 AI 分类参考，每组最多 500 字和 5 张图，也可一键跳过。", 4);
        addBody(content, "优化 AI 标签规则。DeepSeek 对单张图片拒答时，保留原图、添加「待确认」标签，并继续整理同批其他图片。", 6);
        addRow(content, Ui.text(context, "v0.22", 14, Ui.INK, true), 12);
        addBody(content, "新增 DeepSeek 自动整理，支持用已有分类的样图核对。API Key 由用户填写并在本机加密保存。", 4);
        addBody(content, "支持将所选表情或整个表情库导出为 ZIP。动图可以按原文件分享，也可以保存原动图。", 6);
        addBody(content, "支持从系统照片或文件目录导入，多选整理、收藏、最近分享和标签搜索。新增夜间模式、使用许可及反馈入口。", 6);
        addRow(content, Ui.text(context, "v0.1.0 · 首次发布", 14, Ui.INK, true), 12);
        addBody(content, "支持批量导入、自动去重、离线文字识别、分类管理和图片分享。", 4);
    }

    private void addSection(LinearLayout content, String title) {
        TextView heading = Ui.text(getContext(), title, 16, Ui.INK, true);
        heading.setAccessibilityHeading(true);
        addRow(content, heading, 22);
    }

    private TextView addBody(LinearLayout content, String text, int top) {
        TextView body = Ui.text(getContext(), text, 15, Ui.MUTED, false);
        body.setLineSpacing(dp(3), 1f);
        addRow(content, body, top);
        return body;
    }

    private void addRow(LinearLayout content, TextView text, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
        params.topMargin = dp(top);
        content.addView(text, params);
    }

    private void openRepository() {
        Context context = getContext();
        try {
            context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(REPOSITORY)));
        } catch (ActivityNotFoundException error) {
            Toast.makeText(context, "没有可用的浏览器，可以复制仓库地址。", Toast.LENGTH_SHORT).show();
        }
    }

    private int dp(int value) {
        return Ui.dp(getContext(), value);
    }
}
