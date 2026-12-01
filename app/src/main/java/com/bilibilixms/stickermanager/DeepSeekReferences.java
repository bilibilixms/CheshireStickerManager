package com.bilibilixms.stickermanager;

import android.util.LruCache;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class DeepSeekReferences {
    static final int MAX_CATEGORIES = LibraryCategory.MAX_PER_STICKER;
    private static final int SAMPLES_PER_CATEGORY = 2;
    private static final int CANDIDATES_PER_CATEGORY = 5;

    static final class Group {
        final LibraryCategory category;
        final List<String> images;

        Group(LibraryCategory category, List<String> images) {
            this.category = category;
            this.images = images;
        }

        String sampleId(int index) {
            return category.id + ":" + (index + 1);
        }
    }

    private final Map<String, List<Sticker>> candidates = new LinkedHashMap<>();
    private final Map<String, LibraryCategory> categories = new LinkedHashMap<>();
    private final Set<String> libraryTitles = new HashSet<>();
    private final LruCache<String, String> previews = new LruCache<String, String>(2 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, String value) {
            return value.length() * 2;
        }
    };

    DeepSeekReferences(List<LibraryCategory> categories, List<Sticker> stickers) {
        for (LibraryCategory category : categories) {
            libraryTitles.add(StickerSearch.tagKey(category.title));
            if (!category.isOther()) {
                this.categories.put(category.id, category);
            }
        }
        // Fix the examples at the start of the batch and prefer the user's favorites.
        collect(stickers, true);
        collect(stickers, false);
        this.categories.keySet().retainAll(candidates.keySet());
    }

    private void collect(List<Sticker> stickers, boolean favorite) {
        for (Sticker sticker : stickers) {
            if (sticker.favorite != favorite || !sticker.file.isFile()) {
                continue;
            }
            for (LibraryCategory category : sticker.categories) {
                if (categories.containsKey(category.id)) {
                    List<Sticker> entries = candidates.computeIfAbsent(category.id, ignored -> new ArrayList<>());
                    if (entries.size() < CANDIDATES_PER_CATEGORY) {
                        entries.add(sticker);
                    }
                }
            }
        }
    }

    List<LibraryCategory> categories() {
        return new ArrayList<>(categories.values());
    }

    boolean containsCategory(String id) {
        return categories.containsKey(id);
    }

    List<String> preferred(String prompt) {
        if (categories.size() <= MAX_CATEGORIES) {
            return new ArrayList<>(categories.keySet());
        }
        String normalized = StickerSearch.tagKey(prompt);
        List<LibraryCategory> mentioned = new ArrayList<>();
        for (LibraryCategory category : categories.values()) {
            if (normalized.contains(StickerSearch.tagKey(category.title))) {
                mentioned.add(category);
            }
        }
        if (mentioned.size() > MAX_CATEGORIES) {
            return Collections.emptyList();
        }
        List<String> ids = new ArrayList<>();
        mentioned.forEach(category -> ids.add(category.id));
        return ids;
    }

    List<Group> samples(List<String> ids) {
        List<Group> groups = new ArrayList<>();
        for (String id : ids) {
            List<Sticker> entries = candidates.get(id);
            if (entries == null || groups.size() == MAX_CATEGORIES) {
                continue;
            }
            List<String> images = new ArrayList<>();
            for (Sticker sticker : entries) {
                String preview = previews.get(sticker.digest);
                if (preview == null) {
                    try {
                        preview = DeepSeekImages.reference(sticker.file);
                        previews.put(sticker.digest, preview);
                    } catch (IOException | RuntimeException error) {
                        continue;
                    }
                }
                images.add(preview);
                if (images.size() == SAMPLES_PER_CATEGORY) {
                    break;
                }
            }
            if (!images.isEmpty()) {
                groups.add(new Group(categories.get(id), images));
            }
        }
        return groups;
    }

    List<String> descriptiveTags(List<String> tags) {
        List<String> safe = new ArrayList<>();
        for (String tag : tags) {
            if (!libraryTitles.contains(StickerSearch.tagKey(tag))) {
                safe.add(tag);
            }
        }
        return safe;
    }
}
