package com.bilibilixms.stickermanager;

final class StickerTagRules {
    static final String REVIEW_TAG = "待确认";
    static final String PROMPT = "\n标签规则。仅给待识别表情里有画面依据的短中文标签，最多 5 个，可以少给或留空。"
            + "优先使用已有常用词。表情可用脸红、害羞、尴尬、无语、惊讶、开心、委屈、哭泣、生气、困倦。"
            + "动作和互动可用捂脸、挥手、比心、牵手、拥抱、亲吻、对视。"
            + "服装和场景可用泳装、短裙、露肩、睡衣、校服、泳池、海边。"
            + "脸颊发红时用脸红，有躲闪、遮脸等明确情绪线索才加害羞。只在可见嘴唇接触时标亲吻，"
            + "手臂环抱时标拥抱，只有相互眼神或动作与上下文明确传达该氛围时才用暧昧。"
            + "服装、裸露程度或人物距离本身不代表暧昧。选择可见的客观标签，省略擦边、福利等含糊评价。"
            + "角色名填写对应字段，待确认由应用处理。";

    private StickerTagRules() {}

    static String canonical(String tag) {
        switch (StickerSearch.tagKey(tag)) {
            case "害臊":
                return "害羞";
            case "面红":
            case "脸颊泛红":
                return "脸红";
            case "泳衣":
            case "游泳衣":
                return "泳装";
            case "抱抱":
                return "拥抱";
            case "接吻":
                return "亲吻";
            case "擦边":
            case "福利":
                return null;
            default:
                return tag;
        }
    }
}
