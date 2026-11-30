package com.bilibilixms.stickermanager;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class LibraryStore extends SQLiteOpenHelper {
    static final int MAX_IMPORT_COUNT = 1000;
    private static final long MAX_IMAGE_BYTES = 40L * 1024 * 1024;
    private static final String TABLE = "stickers";
    private static final String CATEGORIES = "categories";
    private static final String TAGS = "sticker_tags";
    private static final String LEGACY_CATEGORY_IDS = "('ANIMATED','ANIMAL','PEOPLE','ILLUSTRATION','CAPTION','OTHER')";
    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private final ContentResolver resolver;
    private final File originals;
    private final File incoming;

    enum ImportResult { SAVED, DUPLICATE, PARTIAL_RECOGNITION }

    LibraryStore(Context context) {
        super(context, "library.db", null, 4);
        resolver = context.getContentResolver();
        originals = new File(context.getFilesDir(), "stickers");
        incoming = new File(context.getFilesDir(), "importing");
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE stickers ("
                + "digest TEXT PRIMARY KEY NOT NULL, filename TEXT NOT NULL, name TEXT NOT NULL, "
                + "mime TEXT NOT NULL, category TEXT NOT NULL, recognized_text TEXT NOT NULL, "
                + "animated INTEGER NOT NULL, imported_at INTEGER NOT NULL)");
        createCategories(db);
        insertCategory(db, LibraryCategory.OTHER.id, LibraryCategory.OTHER.title);
        createStickerMetadata(db);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (newVersion != 4 || oldVersion < 1) {
            throw new IllegalStateException("Missing library database migration");
        }
        if (oldVersion == 1) {
            createCategories(db);
        }
        if (oldVersion < 3) {
            createStickerMetadata(db);
        }
        migrateDefaultCategories(db);
    }

    private void createStickerMetadata(SQLiteDatabase db) {
        db.execSQL("ALTER TABLE stickers ADD COLUMN favorite INTEGER NOT NULL DEFAULT 0");
        db.execSQL("ALTER TABLE stickers ADD COLUMN shared_at INTEGER NOT NULL DEFAULT 0");
        db.execSQL("CREATE TABLE sticker_tags (digest TEXT NOT NULL REFERENCES stickers(digest) "
                + "ON DELETE CASCADE, title TEXT NOT NULL, title_key TEXT NOT NULL, "
                + "PRIMARY KEY (digest, title_key))");
    }

    private void createCategories(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE categories (id TEXT PRIMARY KEY NOT NULL, "
                + "title TEXT NOT NULL, title_key TEXT NOT NULL UNIQUE)");
    }

    private void migrateDefaultCategories(SQLiteDatabase db) {
        String otherId = findOtherCategoryId(db);
        if (otherId == null) {
            otherId = LibraryCategory.OTHER.id;
            ContentValues title = new ContentValues();
            title.put("title", LibraryCategory.OTHER.title);
            title.put("title_key", LibraryCategory.titleKey(LibraryCategory.OTHER.title));
            if (db.update(CATEGORIES, title, "id = ?", new String[] { otherId }) == 0) {
                insertCategory(db, otherId, LibraryCategory.OTHER.title);
            }
        }

        ContentValues assignment = new ContentValues();
        assignment.put("category", otherId);
        String[] keepOther = { otherId };
        db.update(TABLE, assignment, "category IN " + LEGACY_CATEGORY_IDS + " AND category != ?", keepOther);
        db.delete(CATEGORIES, "id IN " + LEGACY_CATEGORY_IDS + " AND id != ?", keepOther);
    }

    private String findOtherCategoryId(SQLiteDatabase db) {
        try (Cursor row = db.query(CATEGORIES, new String[] { "id" }, "title_key = ?",
                new String[] { LibraryCategory.titleKey(LibraryCategory.OTHER.title) }, null, null, null)) {
            return row.moveToFirst() ? row.getString(0) : null;
        }
    }

    void reconcile() {
        ensureDirectory(originals);
        ensureDirectory(incoming);
        Set<String> indexedFiles = new HashSet<>();
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (Sticker sticker : listAll()) {
                if (sticker.file.isFile()) {
                    indexedFiles.add(sticker.file.getName());
                } else {
                    db.delete(TABLE, "digest = ?", new String[] { sticker.digest });
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        cleanDirectory(originals, indexedFiles);
        cleanDirectory(incoming, Collections.emptySet());
    }

    List<Sticker> listAll() {
        List<Sticker> entries = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        Map<String, List<String>> tags = new HashMap<>();
        try (Cursor rows = db.query(TAGS, new String[] { "digest", "title" },
                null, null, null, null, "rowid")) {
            while (rows.moveToNext()) {
                tags.computeIfAbsent(rows.getString(0), ignored -> new ArrayList<>()).add(rows.getString(1));
            }
        }
        try (Cursor rows = db.rawQuery(
                "SELECT s.digest, s.filename, s.name, s.mime, c.id, c.title, s.recognized_text, "
                + "s.animated, s.favorite, s.shared_at "
                + "FROM stickers s LEFT JOIN categories c ON s.category = c.id "
                + "ORDER BY s.imported_at DESC, s.rowid DESC", null)) {
            while (rows.moveToNext()) {
                LibraryCategory category = rows.isNull(4) ? LibraryCategory.UNASSIGNED
                        : new LibraryCategory(rows.getString(4), rows.getString(5));
                String digest = rows.getString(0);
                entries.add(new Sticker(digest, new File(originals, rows.getString(1)),
                        rows.getString(2), rows.getString(3), category,
                        rows.getString(6), rows.getInt(7) != 0, rows.getInt(8) != 0, rows.getLong(9),
                        tags.getOrDefault(digest, Collections.emptyList())));
            }
        }
        return entries;
    }

    List<LibraryCategory> listCategories() {
        List<LibraryCategory> categories = new ArrayList<>();
        try (Cursor rows = getReadableDatabase().rawQuery("SELECT id, title FROM " + CATEGORIES
                + " ORDER BY CASE WHEN title_key = ? THEN 0 ELSE 1 END, rowid",
                new String[] { LibraryCategory.titleKey(LibraryCategory.OTHER.title) })) {
            while (rows.moveToNext()) {
                categories.add(new LibraryCategory(rows.getString(0), rows.getString(1)));
            }
        }
        return categories;
    }

    void addCategory(String title) {
        insertCategory(getWritableDatabase(), UUID.randomUUID().toString(), title);
    }

    private void insertCategory(SQLiteDatabase db, String id, String title) {
        ContentValues values = new ContentValues();
        values.put("id", id);
        values.put("title", title);
        values.put("title_key", LibraryCategory.titleKey(title));
        db.insertOrThrow(CATEGORIES, null, values);
    }

    void deleteCategory(LibraryCategory category) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues unassigned = new ContentValues();
            unassigned.put("category", LibraryCategory.UNASSIGNED.id);
            db.update(TABLE, unassigned, "category = ?", new String[] { category.id });
            db.delete(CATEGORIES, "id = ?", new String[] { category.id });
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    ImportResult importImage(Uri uri, StickerTextRecognizer recognizer, DeepSeekTagger tagging)
            throws IOException, InterruptedException {
        ensureDirectory(originals);
        ensureDirectory(incoming);
        File temporary = File.createTempFile("import-", ".part", incoming);
        try {
            String digest = copyOriginal(uri, temporary);
            if (hasImage(digest)) {
                return ImportResult.DUPLICATE;
            }

            StickerImages.Scan scan = StickerImages.forRecognition(temporary);
            String text = recognizer == null ? null : recognizer.recognize(scan.bitmap);
            String extension = extensionFor(scan.mimeType);
            String recognized = text == null ? "" : text;
            DeepSeekTagger.Result classified = tagging == null ? null : tagging.classify(temporary, scan.animated, recognized);

            File image = new File(originals, digest + "." + extension);
            String name = displayName(uri, "表情包-" + digest.substring(0, 8) + "." + extension);
            save(temporary, image, digest, name, scan, recognized, classified);
            return text == null ? ImportResult.PARTIAL_RECOGNITION : ImportResult.SAVED;
        } finally {
            removeFile(temporary);
        }
    }

    void setCategory(List<Sticker> stickers, LibraryCategory category) {
        ContentValues changes = new ContentValues();
        SQLiteDatabase db = getWritableDatabase();
        changes.put("category", availableCategory(db, category.id));
        db.beginTransaction();
        try {
            for (Sticker sticker : stickers) {
                db.update(TABLE, changes, "digest = ?", new String[] { sticker.digest });
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    void delete(List<Sticker> stickers) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (Sticker sticker : stickers) {
                db.delete(TABLE, "digest = ?", new String[] { sticker.digest });
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        for (Sticker sticker : stickers) {
            removeFile(sticker.file);
        }
    }

    void setFavorite(Sticker sticker, boolean favorite) {
        ContentValues changes = new ContentValues();
        changes.put("favorite", favorite ? 1 : 0);
        getWritableDatabase().update(TABLE, changes, "digest = ?", new String[] { sticker.digest });
    }

    void recordShare(Sticker sticker, long sharedAt) {
        ContentValues changes = new ContentValues();
        changes.put("shared_at", sharedAt);
        getWritableDatabase().update(TABLE, changes, "digest = ?", new String[] { sticker.digest });
    }

    void setTags(Sticker sticker, List<String> tags) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete(TAGS, "digest = ?", new String[] { sticker.digest });
            insertTags(db, sticker.digest, tags, SQLiteDatabase.CONFLICT_NONE);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    void addSuggestedTags(Sticker sticker, DeepSeekTagger.Result result) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            LibraryCategory category = roleCategory(db, result);
            insertTags(db, sticker.digest, suggestedTags(result, category), SQLiteDatabase.CONFLICT_IGNORE);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private void insertTags(SQLiteDatabase db, String digest, List<String> tags, int conflict) {
        ContentValues row = new ContentValues();
        row.put("digest", digest);
        for (String tag : tags) {
            row.put("title", tag);
            row.put("title_key", StickerSearch.tagKey(tag));
            db.insertWithOnConflict(TAGS, null, row, conflict);
        }
    }

    private static LibraryCategory roleCategory(SQLiteDatabase db, DeepSeekTagger.Result result) {
        if (result != null) {
            if (result.verifiedCategoryId != null) {
                return findCategory(db, "id = ?", result.verifiedCategoryId);
            }
            for (String role : result.roleNames) {
                LibraryCategory category = findCategory(db, "title_key = ?", LibraryCategory.titleKey(role));
                if (category != null) {
                    return category;
                }
            }
        }
        return null;
    }

    private static LibraryCategory findCategory(SQLiteDatabase db, String condition, String value) {
        try (Cursor row = db.query(CATEGORIES, new String[] { "id", "title" }, condition,
                new String[] { value }, null, null, null)) {
            return row.moveToFirst() ? new LibraryCategory(row.getString(0), row.getString(1)) : null;
        }
    }

    private static List<String> suggestedTags(DeepSeekTagger.Result result, LibraryCategory category) {
        List<String> tags = new ArrayList<>(result.tags);
        if (category != null) {
            tags.add(0, category.title);
        } else if (!result.roleNames.isEmpty()) {
            tags.add(0, result.roleNames.get(0));
        }
        return tags;
    }

    private void save(File temporary, File image, String digest, String name, StickerImages.Scan scan,
            String recognizedText, DeepSeekTagger.Result result) throws IOException {
        SQLiteDatabase db = getWritableDatabase();
        LibraryCategory role = roleCategory(db, result);
        String category = role == null ? findOtherCategoryId(db) : role.id;
        ContentValues values = new ContentValues();
        values.put("digest", digest);
        values.put("filename", image.getName());
        values.put("name", name);
        values.put("mime", scan.mimeType);
        values.put("category", category == null ? LibraryCategory.UNASSIGNED.id : category);
        values.put("recognized_text", recognizedText);
        values.put("animated", scan.animated ? 1 : 0);
        values.put("imported_at", System.currentTimeMillis());
        Files.move(temporary.toPath(), image.toPath(), StandardCopyOption.ATOMIC_MOVE);
        try {
            db.beginTransaction();
            try {
                db.insertOrThrow(TABLE, null, values);
                if (result != null) {
                    insertTags(db, digest, suggestedTags(result, role), SQLiteDatabase.CONFLICT_IGNORE);
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        } catch (RuntimeException error) {
            removeFile(image);
            throw error;
        }
    }

    private String availableCategory(SQLiteDatabase db, String id) {
        if (id.isEmpty()) {
            return id;
        }
        try (Cursor row = db.query(CATEGORIES, new String[] { "id" }, "id = ?",
                new String[] { id }, null, null, null)) {
            return row.moveToFirst() ? id : LibraryCategory.UNASSIGNED.id;
        }
    }

    private boolean hasImage(String digest) {
        try (Cursor rows = getReadableDatabase().query(TABLE, new String[] { "filename" }, "digest = ?",
                new String[] { digest }, null, null, null)) {
            if (!rows.moveToFirst()) {
                return false;
            }
            if (new File(originals, rows.getString(0)).isFile()) {
                return true;
            }
        }
        getWritableDatabase().delete(TABLE, "digest = ?", new String[] { digest });
        return false;
    }

    private String displayName(Uri uri, String fallback) {
        try (Cursor row = resolver.query(uri, new String[] { OpenableColumns.DISPLAY_NAME },
                null, null, null)) {
            if (row != null && row.moveToFirst() && !row.isNull(0)) {
                String name = row.getString(0).trim();
                if (!name.isEmpty()) {
                    return name.length() <= 255 ? name : fallback;
                }
            }
        } catch (RuntimeException error) {
            Log.w("LibraryStore", "Could not read image name", error);
        }
        return fallback;
    }

    private String copyOriginal(Uri uri, File destination) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }

        try (InputStream input = resolver.openInputStream(uri);
                FileOutputStream output = new FileOutputStream(destination)) {
            if (input == null) {
                throw new IOException("Cannot open selected image");
            }
            byte[] buffer = new byte[64 * 1024];
            long total = 0;
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > MAX_IMAGE_BYTES) {
                    throw new IOException("Image exceeds the import limit");
                }
                digest.update(buffer, 0, read);
                output.write(buffer, 0, read);
            }
            output.getFD().sync();
        }

        byte[] hash = digest.digest();
        char[] chars = new char[hash.length * 2];
        for (int index = 0; index < hash.length; index++) {
            chars[index * 2] = HEX[(hash[index] & 0xff) >> 4];
            chars[index * 2 + 1] = HEX[hash[index] & 0x0f];
        }
        return new String(chars);
    }

    private static String extensionFor(String mime) throws IOException {
        switch (mime) {
            case "image/jpeg": return "jpg";
            case "image/png": return "png";
            case "image/gif": return "gif";
            case "image/webp": return "webp";
            case "image/heif": case "image/heic": return "heic";
            case "image/avif": return "avif";
            case "image/bmp": case "image/x-ms-bmp": return "bmp";
            case "image/x-icon": case "image/vnd.microsoft.icon": return "ico";
            default: throw new IOException("Unsupported image type");
        }
    }

    private static void ensureDirectory(File directory) {
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IllegalStateException("Cannot create image storage");
        }
    }

    private static void cleanDirectory(File directory, Set<String> keep) {
        File[] files = directory.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (!keep.contains(file.getName())) {
                removeFile(file);
            }
        }
    }

    private static void removeFile(File file) {
        if (file.exists() && !file.delete()) {
            Log.w("LibraryStore", "Could not remove an unindexed file");
        }
    }
}
