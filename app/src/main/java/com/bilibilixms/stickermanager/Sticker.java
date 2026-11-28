package com.bilibilixms.stickermanager;

import java.io.File;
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
    final LibraryCategory category;
    final String recognizedText;
    final boolean animated;
    final boolean favorite;
    final long sharedAt;
    final List<String> tags;
    private final Set<String> tagKeys;
    private final String searchText;

    Sticker(String digest, File file, String name, String mimeType, LibraryCategory category,
            String recognizedText, boolean animated, boolean favorite, long sharedAt, List<String> tags) {
        this.digest = digest;
        this.file = file;
        this.name = name;
        this.mimeType = mimeType;
        this.category = category;
        this.recognizedText = recognizedText;
        this.animated = animated;
        this.favorite = favorite;
        this.sharedAt = sharedAt;
        this.tags = Collections.unmodifiableList(tags);
        tagKeys = new HashSet<>();
        tags.forEach(tag -> tagKeys.add(StickerSearch.tagKey(tag)));
        searchText = (name + "\n" + category.title + "\n" + recognizedText).toLowerCase(Locale.ROOT);
    }

    boolean matches(String query, boolean includeTags) {
        return searchText.contains(query)
                || (includeTags && tagKeys.stream().anyMatch(tag -> tag.contains(query)));
    }

    boolean hasTags(Set<String> keys) {
        return tagKeys.containsAll(keys);
    }
}
