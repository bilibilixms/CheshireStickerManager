package com.bilibilixms.stickermanager;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class StickerSearch {
    private static final Pattern TAG = Pattern.compile("(?<![^\\s\\p{Z}])#(?:\"([^\"]+)\"|([^\\s\\p{Z}\"]+))");
    private static final Pattern WHITESPACE = Pattern.compile("[\\s\\p{Z}]+");
    private final Set<String> tags = new LinkedHashSet<>();
    private final String text;

    StickerSearch(CharSequence input) {
        Matcher matcher = TAG.matcher(input);
        StringBuffer words = new StringBuffer();
        while (matcher.find()) {
            String tag = matcher.group(1) == null ? matcher.group(2) : matcher.group(1);
            tags.add(tagKey(tag));
            matcher.appendReplacement(words, " ");
        }
        matcher.appendTail(words);
        String query = tags.isEmpty() ? words.toString().trim() : normalize(words.toString());
        text = query.toLowerCase(Locale.ROOT);
    }

    boolean matches(Sticker sticker) {
        return sticker.hasTags(tags) && sticker.matches(text, tags.isEmpty());
    }

    boolean isEmpty() {
        return text.isEmpty() && tags.isEmpty();
    }

    static List<String> parseTags(String input) {
        Map<String, String> tags = new LinkedHashMap<>();
        for (String part : input.split("[,，\\r\\n]+")) {
            String tag = normalize(part);
            if (tag.startsWith("#")) {
                tag = normalize(tag.substring(1));
            }
            if (!tag.isEmpty()) {
                tags.putIfAbsent(tagKey(tag), tag);
            }
        }
        return new ArrayList<>(tags.values());
    }

    static String tagKey(String tag) {
        return normalize(tag).toLowerCase(Locale.ROOT);
    }

    private static String normalize(String text) {
        return WHITESPACE.matcher(text).replaceAll(" ").trim();
    }
}
