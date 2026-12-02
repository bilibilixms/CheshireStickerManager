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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class LibraryStore extends SQLiteOpenHelper {
    static final int MAX_IMPORT_COUNT = 1000;
    static final ExecutorService STORAGE = Executors.newSingleThreadExecutor();
    private static final long MAX_IMAGE_BYTES = 40L * 1024 * 1024;
    private static final String TABLE = "stickers";
    private static final String CATEGORIES = "categories";
    private static final String STICKER_CATEGORIES = "sticker_categories";
    private static final String TAGS = "sticker_tags";
    private static final String LEGACY_CATEGORY_IDS = "('ANIMATED','ANIMAL','PEOPLE','ILLUSTRATION','CAPTION','OTHER')";
    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private final ContentResolver resolver;
    private final File originals;
    private final File incoming;

    LibraryStore(Context context) {
        super(context, "library.db", null, 6);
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
        createCategoryAssignments(db);
        createImportQueue(db);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (newVersion != 6 || oldVersion < 1) {
            throw new IllegalStateException("Missing library database migration");
        }
        if (oldVersion < 5) {
            if (oldVersion == 1) {
                createCategories(db);
            }
            if (oldVersion < 3) {
                createStickerMetadata(db);
            }
            if (oldVersion < 4) {
                migrateDefaultCategories(db);
            } else {
                ensureOtherCategory(db);
            }
            createCategoryAssignments(db);
            db.execSQL("INSERT INTO sticker_categories (digest, category_id) "
                    + "SELECT s.digest, c.id FROM stickers s JOIN categories c ON s.category = c.id "
                    + "WHERE c.title_key != ?", new Object[] { LibraryCategory.titleKey(LibraryCategory.OTHER.title) });
        }
        createImportQueue(db);
    }

    private static void createImportQueue(SQLiteDatabase db) {
        db.execSQL("ALTER TABLE stickers ADD COLUMN category_edited INTEGER NOT NULL DEFAULT 0");
        ImportQueue.create(db);
    }

    private void createCategoryAssignments(SQLiteDatabase db) {
        db.execSQL("ALTER TABLE stickers ADD COLUMN text_edited INTEGER NOT NULL DEFAULT 0");
        db.execSQL("CREATE TABLE sticker_categories ("
                + "digest TEXT NOT NULL REFERENCES stickers(digest) ON DELETE CASCADE, "
                + "category_id TEXT NOT NULL REFERENCES categories(id) ON DELETE CASCADE, "
                + "PRIMARY KEY (digest, category_id))");
        db.execSQL("CREATE INDEX sticker_categories_category ON sticker_categories(category_id)");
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
        String otherId = ensureOtherCategory(db);
        ContentValues assignment = new ContentValues();
        assignment.put("category", otherId);
        String[] keepOther = { otherId };
        db.update(TABLE, assignment, "category IN " + LEGACY_CATEGORY_IDS + " AND category != ?", keepOther);
        db.delete(CATEGORIES, "id IN " + LEGACY_CATEGORY_IDS + " AND id != ?", keepOther);
    }

    private String ensureOtherCategory(SQLiteDatabase db) {
        LibraryCategory other = findCategory(db, "title_key = ?", LibraryCategory.titleKey(LibraryCategory.OTHER.title));
        String otherId = other == null ? null : other.id;
        if (otherId == null) {
            otherId = LibraryCategory.OTHER.id;
            ContentValues title = new ContentValues();
            title.put("title", LibraryCategory.OTHER.title);
            title.put("title_key", LibraryCategory.titleKey(LibraryCategory.OTHER.title));
            if (db.update(CATEGORIES, title, "id = ?", new String[] { otherId }) == 0) {
                insertCategory(db, otherId, LibraryCategory.OTHER.title);
            }
        }

        return otherId;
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
        Map<String, List<LibraryCategory>> assigned = new HashMap<>();
        try (Cursor rows = db.rawQuery("SELECT a.digest, c.id, c.title FROM sticker_categories a "
                + "JOIN categories c ON c.id = a.category_id ORDER BY a.rowid", null)) {
            while (rows.moveToNext()) {
                assigned.computeIfAbsent(rows.getString(0), ignored -> new ArrayList<>())
                        .add(new LibraryCategory(rows.getString(1), rows.getString(2)));
            }
        }
        LibraryCategory other = findCategory(db, "title_key = ?", LibraryCategory.titleKey(LibraryCategory.OTHER.title));
        List<LibraryCategory> fallback = Collections.singletonList(other == null ? LibraryCategory.OTHER : other);
        try (Cursor rows = db.rawQuery(
                "SELECT digest, filename, name, mime, recognized_text, animated, favorite, shared_at "
                + "FROM stickers ORDER BY imported_at DESC, rowid DESC", null)) {
            while (rows.moveToNext()) {
                String digest = rows.getString(0);
                entries.add(new Sticker(digest, new File(originals, rows.getString(1)),
                        rows.getString(2), rows.getString(3), assigned.getOrDefault(digest, fallback),
                        rows.getString(4), rows.getInt(5) != 0, rows.getInt(6) != 0, rows.getLong(7),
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
        getWritableDatabase().delete(CATEGORIES, "id = ? AND title_key != ?",
                new String[] { category.id, LibraryCategory.titleKey(LibraryCategory.OTHER.title) });
    }

    int importOriginal(ImportQueue.Item item) throws IOException {
        ensureDirectory(originals);
        ensureDirectory(incoming);
        File temporary = File.createTempFile("import-", ".part", incoming);
        try {
            String digest = copyOriginal(item.uri, temporary);
            if (hasImage(digest)) {
                ImportQueue.mark(getWritableDatabase(), item, ImportQueue.DUPLICATE, null);
                return ImportQueue.DUPLICATE;
            }

            StickerImages.Scan scan = StickerImages.scan(temporary);
            String extension = extensionFor(scan.mimeType);
            File image = new File(originals, digest + "." + extension);
            String name = displayName(item.uri, "表情包-" + digest.substring(0, 8) + "." + extension);
            save(temporary, image, digest, name, scan, item);
            return ImportQueue.OCR;
        } finally {
            removeFile(temporary);
        }
    }

    void setCategories(List<Sticker> stickers, List<LibraryCategory> categories) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            Set<String> available = new LinkedHashSet<>();
            for (LibraryCategory choice : categories) {
                LibraryCategory category = findCategory(db, "id = ?", choice.id);
                if (category != null && !category.isOther()) {
                    available.add(category.id);
                }
            }
            if (available.size() > LibraryCategory.MAX_PER_STICKER) {
                throw new IllegalArgumentException("Too many categories");
            }
            ContentValues edited = new ContentValues();
            edited.put("category_edited", 1);
            for (Sticker sticker : stickers) {
                db.delete(STICKER_CATEGORIES, "digest = ?", new String[] { sticker.digest });
                insertCategories(db, sticker.digest, available);
                db.update(TABLE, edited, "digest = ?", new String[] { sticker.digest });
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private static void insertCategories(SQLiteDatabase db, String digest, Iterable<String> categories) {
        ContentValues row = new ContentValues();
        row.put("digest", digest);
        for (String id : categories) {
            row.put("category_id", id);
            db.insertOrThrow(STICKER_CATEGORIES, null, row);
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

    void setImageText(Sticker sticker, String text) {
        ContentValues row = new ContentValues();
        row.put("recognized_text", Sticker.normalizeImageText(text));
        row.put("text_edited", 1);
        getWritableDatabase().update(TABLE, row, "digest = ?", new String[] { sticker.digest });
    }

    void applySuggestedMetadata(Sticker sticker, DeepSeekTagger.Result result) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            insertTags(db, sticker.digest, suggestedTags(result, matchedCategories(db, result)),
                    SQLiteDatabase.CONFLICT_IGNORE);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    File ocrSource(String digest) {
        try (Cursor row = getReadableDatabase().query(TABLE, new String[] { "filename" },
                "digest = ? AND text_edited = 0", new String[] { digest }, null, null, null)) {
            return row.moveToFirst() ? new File(originals, row.getString(0)) : null;
        }
    }

    void completeImportOcr(ImportQueue.Item item, String text, int nextState) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            if (!text.isEmpty()) {
                ContentValues row = new ContentValues();
                row.put("recognized_text", text);
                db.update(TABLE, row, "digest = ? AND text_edited = 0", new String[] { item.digest });
            }
            ImportQueue.mark(db, item, nextState, item.digest);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    void completeImportAi(ImportQueue.Item item, DeepSeekTagger.Result result, int status) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            int edited;
            try (Cursor row = db.query(TABLE, new String[] { "category_edited" }, "digest = ?",
                    new String[] { item.digest }, null, null, null)) {
                edited = row.moveToFirst() ? row.getInt(0) : -1;
            }
            if (edited >= 0 && result != null) {
                List<LibraryCategory> matches = matchedCategories(db, result);
                if (edited == 0) {
                    List<String> ids = new ArrayList<>();
                    matches.forEach(category -> ids.add(category.id));
                    insertCategories(db, item.digest, ids);
                }
                insertTags(db, item.digest, suggestedTags(result, matches), SQLiteDatabase.CONFLICT_IGNORE);
            }
            ImportQueue.mark(db, item, status, item.digest);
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

    private static List<LibraryCategory> matchedCategories(SQLiteDatabase db, DeepSeekTagger.Result result) {
        List<LibraryCategory> categories = new ArrayList<>();
        for (String id : result.verifiedCategoryIds) {
            LibraryCategory category = findCategory(db, "id = ?", id);
            if (category != null && !category.isOther()) {
                categories.add(category);
            }
        }
        if (categories.isEmpty()) {
            for (String role : result.roleNames) {
                LibraryCategory category = findCategory(db, "title_key = ?", LibraryCategory.titleKey(role));
                if (category != null && !category.isOther()) {
                    categories.add(category);
                    break;
                }
            }
        }
        return categories;
    }

    private static LibraryCategory findCategory(SQLiteDatabase db, String condition, String value) {
        try (Cursor row = db.query(CATEGORIES, new String[] { "id", "title" }, condition,
                new String[] { value }, null, null, null)) {
            return row.moveToFirst() ? new LibraryCategory(row.getString(0), row.getString(1)) : null;
        }
    }

    private static List<String> suggestedTags(DeepSeekTagger.Result result, List<LibraryCategory> categories) {
        List<String> tags = new ArrayList<>();
        if (!categories.isEmpty()) {
            categories.forEach(category -> tags.add(category.title));
        } else if (!result.roleNames.isEmpty()) {
            tags.add(result.roleNames.get(0));
        }
        tags.addAll(result.tags);
        return tags;
    }

    private void save(File temporary, File image, String digest, String name, StickerImages.Scan scan,
            ImportQueue.Item item) throws IOException {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put("digest", digest);
        values.put("filename", image.getName());
        values.put("name", name);
        values.put("mime", scan.mimeType);
        // Existing databases still require the legacy category column on insert.
        values.put("category", "");
        values.put("recognized_text", "");
        values.put("animated", scan.animated ? 1 : 0);
        values.put("imported_at", System.currentTimeMillis());
        Files.move(temporary.toPath(), image.toPath(), StandardCopyOption.ATOMIC_MOVE);
        try {
            db.beginTransaction();
            try {
                db.insertOrThrow(TABLE, null, values);
                ImportQueue.mark(db, item, ImportQueue.OCR, digest);
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        } catch (RuntimeException error) {
            removeFile(image);
            throw error;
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
