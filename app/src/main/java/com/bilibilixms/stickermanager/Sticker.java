package com.bilibilixms.stickermanager;

import java.io.File;
import java.util.Locale;

final class Sticker {
    final String digest;
    final File file;
    final String name;
    final String mimeType;
    final LibraryCategory category;
    final String recognizedText;
    final boolean animated;
    private final String searchText;

    Sticker(String digest, File file, String name, String mimeType, LibraryCategory category,
            String recognizedText, boolean animated) {
        this.digest = digest;
        this.file = file;
        this.name = name;
        this.mimeType = mimeType;
        this.category = category;
        this.recognizedText = recognizedText;
        this.animated = animated;
        searchText = (name + "\n" + category.title + "\n" + recognizedText).toLowerCase(Locale.ROOT);
    }

    boolean matches(String query) {
        return searchText.contains(query);
    }

    boolean showMotionBadge() {
        return animated && !Category.ANIMATED.name().equals(category.id);
    }
}
