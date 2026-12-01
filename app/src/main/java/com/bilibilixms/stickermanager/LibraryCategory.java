package com.bilibilixms.stickermanager;

import java.util.Locale;

final class LibraryCategory {
    static final String ALL_TITLE = "全部";
    static final int MAX_PER_STICKER = 5;
    static final LibraryCategory UNASSIGNED = new LibraryCategory("", "未分类");
    static final LibraryCategory OTHER = new LibraryCategory("OTHER", "其它");

    final String id;
    final String title;

    LibraryCategory(String id, String title) {
        this.id = id;
        this.title = title;
    }

    boolean isOther() {
        return OTHER.title.equals(title);
    }

    static String titleKey(String title) {
        return title.toLowerCase(Locale.ROOT);
    }
}
