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
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

final class LibraryStore extends SQLiteOpenHelper {
    static final int MAX_IMPORT_COUNT = 50;
    private static final long MAX_IMAGE_BYTES = 40L * 1024 * 1024;
    private static final String TABLE = "stickers";
    private static final String CATEGORIES = "categories";
    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private final ContentResolver resolver;
    private final File originals;
    private final File incoming;

    enum ImportResult { SAVED, DUPLICATE, PARTIAL_RECOGNITION }

    LibraryStore(Context context) {
        super(context, "library.db", null, 2);
        resolver = context.getContentResolver();
        originals = new File(context.getFilesDir(), "stickers");
        incoming = new File(context.getFilesDir(), "importing");
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE stickers ("
                + "digest TEXT PRIMARY KEY NOT NULL, filename TEXT NOT NULL, name TEXT NOT NULL, "
                + "mime TEXT NOT NULL, category TEXT NOT NULL, recognized_text TEXT NOT NULL, "
                + "animated INTEGER NOT NULL, imported_at INTEGER NOT NULL)");
        createCategories(db);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion == 1 && newVersion == 2) {
            createCategories(db);
            return;
        }
        throw new IllegalStateException("Missing library database migration");
    }

    private void createCategories(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE categories (id TEXT PRIMARY KEY NOT NULL, "
                + "title TEXT NOT NULL, title_key TEXT NOT NULL UNIQUE)");
        for (Category category : Category.values()) {
            insertCategory(db, category.name(), category.title);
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
        try (Cursor rows = getReadableDatabase().rawQuery(
                "SELECT s.digest, s.filename, s.name, s.mime, c.id, c.title, s.recognized_text, s.animated "
                + "FROM stickers s LEFT JOIN categories c ON s.category = c.id "
                + "ORDER BY s.imported_at DESC, s.rowid DESC", null)) {
            while (rows.moveToNext()) {
                LibraryCategory category = rows.isNull(4) ? LibraryCategory.UNASSIGNED
                        : new LibraryCategory(rows.getString(4), rows.getString(5));
                entries.add(new Sticker(rows.getString(0), new File(originals, rows.getString(1)),
                        rows.getString(2), rows.getString(3), category,
                        rows.getString(6), rows.getInt(7) != 0));
            }
        }
        return entries;
    }

    List<LibraryCategory> listCategories() {
        List<LibraryCategory> categories = new ArrayList<>();
        try (Cursor rows = getReadableDatabase().query(CATEGORIES, new String[] { "id", "title" },
                null, null, null, null, "rowid")) {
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

    ImportResult importImage(Uri uri, StickerClassifier classifier) throws IOException, InterruptedException {
        ensureDirectory(originals);
        ensureDirectory(incoming);
        File temporary = File.createTempFile("import-", ".part", incoming);
        try {
            String digest = copyOriginal(uri, temporary);
            if (hasImage(digest)) {
                return ImportResult.DUPLICATE;
            }

            StickerImages.Scan scan = StickerImages.forRecognition(temporary);
            String extension = extensionFor(scan.mimeType);
            StickerClassifier.Result result = classifier == null
                    ? new StickerClassifier.Result(
                            StickerClassifier.chooseCategory(scan.animated, Category.OTHER, ""), "", true)
                    : classifier.classify(scan);

            File image = new File(originals, digest + "." + extension);
            String name = displayName(uri, "表情包-" + digest.substring(0, 8) + "." + extension);
            save(temporary, image, digest, name, scan, result);
            return result.incomplete ? ImportResult.PARTIAL_RECOGNITION : ImportResult.SAVED;
        } finally {
            removeFile(temporary);
        }
    }

    void setCategory(Sticker sticker, LibraryCategory category) {
        ContentValues changes = new ContentValues();
        SQLiteDatabase db = getWritableDatabase();
        changes.put("category", availableCategory(db, category.id));
        db.update(TABLE, changes, "digest = ?", new String[] { sticker.digest });
    }

    void delete(Sticker sticker) {
        getWritableDatabase().delete(TABLE, "digest = ?", new String[] { sticker.digest });
        removeFile(sticker.file);
    }

    private void save(File temporary, File image, String digest, String name, StickerImages.Scan scan,
            StickerClassifier.Result result) throws IOException {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put("digest", digest);
        values.put("filename", image.getName());
        values.put("name", name);
        values.put("mime", scan.mimeType);
        values.put("category", availableCategory(db, result.category.name()));
        values.put("recognized_text", result.text);
        values.put("animated", scan.animated ? 1 : 0);
        values.put("imported_at", System.currentTimeMillis());
        Files.move(temporary.toPath(), image.toPath(), StandardCopyOption.ATOMIC_MOVE);
        try {
            db.insertOrThrow(TABLE, null, values);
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
