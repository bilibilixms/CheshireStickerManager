package com.bilibilixms.stickermanager;

enum Category {
    ANIMATED("动图"),
    ANIMAL("动物"),
    PEOPLE("人物"),
    ILLUSTRATION("插画"),
    CAPTION("文字"),
    OTHER("其他");

    final String title;

    Category(String title) {
        this.title = title;
    }
}
