package com.bilibilixms.stickermanager;

import android.content.ContentResolver;
import android.net.Uri;

import java.util.ArrayList;
import java.util.List;

final class ImportReferenceGroup {
    static final int MAX_GROUPS = 6;
    static final int MAX_IMAGES = 5;
    static final int MAX_PROMPT_CHARACTERS = 500;

    String prompt = "";
    final List<Uri> images = new ArrayList<>();

    void addImages(List<Uri> selected) {
        for (Uri image : selected) {
            if (images.size() == MAX_IMAGES) {
                break;
            }
            if (ContentResolver.SCHEME_CONTENT.equals(image.getScheme()) && !images.contains(image)) {
                images.add(image);
            }
        }
    }

    ImportReferenceGroup snapshot() {
        ImportReferenceGroup copy = new ImportReferenceGroup();
        copy.prompt = prompt.trim();
        copy.images.addAll(images);
        return copy;
    }
}
