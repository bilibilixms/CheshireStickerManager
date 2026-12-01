package com.bilibilixms.stickermanager;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

final class Sticker {
    final String digest;
    final File file;
    final String name;
    final String mimeType;
    static final int MAX_IMAGE_TEXT_LENGTH = 1024;
    final List<LibraryCategory> categories;
    final String categoryLabel;
    final String recognizedText;
    final boolean animated;
    final boolean favorite;
    final long sharedAt;
    final List<String> tags;
    private final Set<String> tagKeys;
    private final String searchText;

    Sticker(String digest, File file, String name, String mimeType, List<LibraryCategory> categories,
            String recognizedText, boolean animated, boolean favorite, long sharedAt, List<String> tags) {
        this.digest = digest;
        this.file = file;
        this.name = name;
        this.mimeType = mimeType;
        this.categories = Collections.unmodifiableList(categories);
        List<String> titles = new ArrayList<>();
        categories.forEach(category -> titles.add(category.title));
        categoryLabel = String.join("、", titles);
        this.recognizedText = recognizedText;
        this.animated = animated;
        this.favorite = favorite;
        this.sharedAt = sharedAt;
        this.tags = Collections.unmodifiableList(tags);
        tagKeys = new HashSet<>();
        tags.forEach(tag -> tagKeys.add(StickerSearch.tagKey(tag)));
        searchText = (name + "\n" + String.join("\n", titles) + "\n"
                + recognizedText.replaceAll("[\\s\\p{Z}]+", " ")).toLowerCase(Locale.ROOT);
    }

    boolean belongsTo(String id) {
        return categories.stream().anyMatch(category -> category.id.equals(id));
    }

    static String normalizeImageText(String text) {
        String clean = text.trim();
        int end = Math.min(clean.length(), MAX_IMAGE_TEXT_LENGTH);
        if (end < clean.length() && Character.isHighSurrogate(clean.charAt(end - 1))) {
            end--;
        }
        return clean.substring(0, end);
    }

    boolean matches(String query, boolean includeTags) {
        return searchText.contains(query)
                || (includeTags && tagKeys.stream().anyMatch(tag -> tag.contains(query)));
    }

    boolean hasTags(Set<String> keys) {
        return tagKeys.containsAll(keys);
    }
}
