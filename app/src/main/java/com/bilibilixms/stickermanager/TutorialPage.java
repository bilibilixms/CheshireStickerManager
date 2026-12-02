package com.bilibilixms.stickermanager;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

final class TutorialPage extends LinearLayout {
    private static final int MATCH = LayoutParams.MATCH_PARENT;
    private static final int WRAP = LayoutParams.WRAP_CONTENT;
    private static final Uri KEY_PAGE = Uri.parse("https://platform.deepseek.com/api_keys");

    private final Activity activity;
    private final Button apiTab;
    private final Button imagesTab;
    private final ScrollView apiGuide;
    private final ScrollView imageGuide;

    TutorialPage(Activity activity) {
        super(activity);
        this.activity = activity;
        setOrientation(VERTICAL);

        LinearLayout tabs = new LinearLayout(activity);
        tabs.setPadding(dp(4), dp(4), dp(4), dp(4));
        tabs.setBackground(Ui.surface(activity, Ui.SURFACE, 16));
        LayoutParams tabRow = new LayoutParams(MATCH, WRAP);
        tabRow.setMargins(dp(20), dp(18), dp(20), dp(6));
        addView(tabs, tabRow);
        apiTab = Ui.button(activity, "API 导入", Ui.SURFACE, Ui.INK);
        apiTab.setOnClickListener(view -> showImageGuide(false));
        tabs.addView(apiTab, new LayoutParams(0, MATCH, 1));
        imagesTab = Ui.button(activity, "图片导入与提示词", Ui.SURFACE, Ui.INK);
        imagesTab.setOnClickListener(view -> showImageGuide(true));
        LayoutParams rightTab = new LayoutParams(0, MATCH, 1);
        rightTab.setMarginStart(dp(4));
        tabs.addView(imagesTab, rightTab);

        FrameLayout content = new FrameLayout(activity);
        addView(content, new LayoutParams(MATCH, 0, 1));
        apiGuide = scroll(buildApiGuide());
        imageGuide = scroll(buildImageGuide());
        content.addView(apiGuide, new FrameLayout.LayoutParams(MATCH, MATCH));
        content.addView(imageGuide, new FrameLayout.LayoutParams(MATCH, MATCH));
        showImageGuide(false);
    }

    void showImageGuide(boolean selected) {
        selectTab(apiTab, !selected);
        selectTab(imagesTab, selected);
        apiGuide.setVisibility(selected ? View.GONE : View.VISIBLE);
        imageGuide.setVisibility(selected ? View.VISIBLE : View.GONE);
    }

    boolean isImageGuideShown() {
        return imageGuide.getVisibility() == View.VISIBLE;
    }

    private void selectTab(Button tab, boolean selected) {
        tab.setSelected(selected);
        tab.setTextColor(activity.getColor(selected ? Ui.PRIMARY : Ui.INK));
        tab.setBackground(Ui.pressable(activity, selected ? Ui.ACCENT_SURFACE : Ui.SURFACE, 13));
    }

    private LinearLayout buildApiGuide() {
        LinearLayout guide = Ui.column(activity);
        LinearLayout create = step(guide, "1. 获取 DeepSeek API Key",
                "登录 DeepSeek 开放平台，在「API Keys」创建密钥并复制。已经有密钥的话，可以直接看下一步。");
        Button open = Ui.button(activity, "打开 DeepSeek 密钥页面", Ui.ACCENT_SURFACE, Ui.PRIMARY);
        open.setOnClickListener(view -> openKeyPage());
        create.addView(open, row(12));

        LinearLayout save = step(guide, "2. 在应用里粘贴并保存",
                "打开侧栏「设置」，找到「DeepSeek 自动整理」。点「填写 API Key」，粘贴你自己的密钥，再点「保存」。");
        addPicture(save, R.drawable.tutorial_api_key,
                "应用设置里的 DeepSeek 自动整理开关和填写 API Key 按钮");

        step(guide, "3. 开启自动整理",
                "保存后，打开「DeepSeek 自动整理」开关。图片文字在手机本地提取。联网时，DeepSeek 根据图片和已识别的文字补标签、核对分类，费用由该密钥对应的账户承担。");
        return guide;
    }

    private LinearLayout buildImageGuide() {
        LinearLayout guide = Ui.column(activity);
        LinearLayout select = step(guide, "1. 选择要入库的图片",
                "在主页点「导入」，选「系统照片」或「文件目录」。也可以在相册选图后，用系统「分享」发送到「柴郡表情包」。");
        addPicture(select, R.drawable.tutorial_import_source, "导入图片窗口中的系统照片和文件目录选项");

        LinearLayout references = step(guide, "2. 按识别规则分组",
                "开启 DeepSeek 后，选完图会出现「本批分类参考」。点上方的「第 1 组」或「第 2 组」切换要编辑的组。点「新增一组」可以再写一条规则。每批最多 "
                        + ImportReferenceGroup.MAX_GROUPS + " 组，每组最多 " + ImportReferenceGroup.MAX_PROMPT_CHARACTERS
                        + " 字，最多可附 " + ImportReferenceGroup.MAX_IMAGES + " 张同类参考图。");
        addPicture(references, R.drawable.tutorial_reference_groups,
                "本批分类参考窗口，选中了第 1 组，填写了柴郡提示词并添加了一张参考图");
        addExample(references, "第 1 组  认角色",
                "角色和参考图里的柴郡相似时，优先核对「柴郡」分类。拿不准就跳过这个分类。",
                "参考图可以放几张确认是柴郡的不同表情。");
        addExample(references, "第 2 组  认文字",
                "图片里写着「晚安」或「早点睡」时，加上「晚安」标签。",
                "文字规则写清楚后，也可以只填提示词。");

        LinearLayout submit = step(guide, "3. 确定这批要用哪些组",
                "点「开始导入」会提交所有已添加内容的组，DeepSeek 根据每张图片的内容参考符合的规则。只想使用某一组时，这批只保留那组。完全不填时，可点「跳过参考」直接识别。");
        paragraph(submit, "想归入已有分类，可先把几张确认过的样图放进该分类，再勾选「用已有分类的样图核对」。符合样图时才会归类。参考图仅供这次识别使用。", 10);
        paragraph(submit, "确认后会先保存原图，切到其他应用也能继续处理。识别中断时，可回到主页点「继续导入」。", 10);

        LinearLayout after = step(guide, "入库后的操作",
                "详情里可编辑图中文字、标签和分类。每张表情最多选 5 个分类，长按多选后可批量改分类。");
        paragraph(after, "动图可以先点「保存原动图」，再从微信或 QQ 聊天里的「文件」入口发送。批量备份可在「设置」里导出 ZIP。", 10);
        return guide;
    }

    private ScrollView scroll(LinearLayout guide) {
        ScrollView scroll = new ScrollView(activity);
        guide.setPaddingRelative(dp(20), dp(8), dp(20), dp(24));
        scroll.addView(guide, new ScrollView.LayoutParams(MATCH, WRAP));
        return scroll;
    }

    private LinearLayout step(LinearLayout guide, String title, String description) {
        LinearLayout section = Ui.column(activity);
        section.setPaddingRelative(dp(14), dp(14), dp(14), dp(14));
        section.setBackground(Ui.surface(activity, Ui.SURFACE, 14));
        guide.addView(section, row(guide.getChildCount() == 0 ? 0 : 12));
        TextView heading = Ui.text(activity, title, 17, Ui.INK, true);
        heading.setAccessibilityHeading(true);
        section.addView(heading);
        paragraph(section, description, 7);
        return section;
    }

    private TextView paragraph(LinearLayout parent, String words, int margin) {
        TextView body = Ui.text(activity, words, 15, Ui.MUTED, false);
        body.setLineSpacing(dp(3), 1f);
        parent.addView(body, row(margin));
        return body;
    }

    private void addPicture(LinearLayout parent, int resource, String description) {
        ImageView preview = new ImageView(activity);
        preview.setImageResource(resource);
        preview.setContentDescription(description);
        preview.setAdjustViewBounds(true);
        preview.setMaxHeight(dp(500));
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.setBackground(Ui.outlined(activity, Ui.SURFACE, 11));
        preview.setClipToOutline(true);
        preview.setPadding(dp(1), dp(1), dp(1), dp(1));
        parent.addView(preview, row(12));
    }

    private void addExample(LinearLayout parent, String label, String prompt, String tip) {
        LinearLayout example = Ui.column(activity);
        example.setBackground(Ui.surface(activity, Ui.ACCENT_SURFACE, 12));
        example.setPadding(dp(12), dp(11), dp(12), dp(11));
        parent.addView(example, row(10));
        example.addView(Ui.text(activity, label, 14, Ui.PRIMARY, true));
        TextView words = paragraph(example, prompt, 5);
        words.setTextColor(activity.getColor(Ui.INK));
        words.setTextIsSelectable(true);
        paragraph(example, tip, 5);
    }

    private void openKeyPage() {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, KEY_PAGE));
        } catch (ActivityNotFoundException error) {
            Toast.makeText(activity, "找不到浏览器，请在 DeepSeek 开放平台创建密钥。", Toast.LENGTH_LONG).show();
        }
    }

    private LayoutParams row(int top) {
        LayoutParams layout = new LayoutParams(MATCH, WRAP);
        layout.topMargin = dp(top);
        return layout;
    }

    private int dp(int value) {
        return Ui.dp(activity, value);
    }
}
