package com.bilibilixms.stickermanager;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class ImportQueue {
    static final int SOURCE = 0;
    // Imports awaiting AI in v0.25 resume at local text recognition first.
    static final int OCR = 1;
    static final int SAVED = 2;
    static final int DUPLICATE = 3;
    static final int FAILED = 4;
    static final int AI_INCOMPLETE = 5;
    static final int REVIEW = 6;
    static final int AI = 7;

    private static final String BATCHES = "import_batches";
    private static final String ITEMS = "import_items";

    static final class Batch {
        final String id;
        final boolean useAi;
        final boolean compareSamples;
        final String guides;
        final int duplicateUris;
        final int overflow;

        Batch(String id, boolean useAi, boolean compareSamples, String guides, int duplicateUris, int overflow) {
            this.id = id;
            this.useAi = useAi;
            this.compareSamples = compareSamples;
            this.guides = guides;
            this.duplicateUris = duplicateUris;
            this.overflow = overflow;
        }
    }

    static final class Item {
        final String batchId;
        final int position;
        final Uri uri;
        final String digest;

        Item(String batchId, int position, Uri uri, String digest) {
            this.batchId = batchId;
            this.position = position;
            this.uri = uri;
            this.digest = digest;
        }

        String[] key() {
            return new String[] { batchId, Integer.toString(position) };
        }
    }

    static final class Stats {
        final int[] states = new int[AI + 1];
        int total;

        void move(int from, int to) {
            states[from]--;
            states[to]++;
        }

        int processed() {
            return total - states[SOURCE] - states[OCR] - states[AI];
        }

        int saved() {
            return states[SAVED] + states[OCR] + states[AI] + states[AI_INCOMPLETE] + states[REVIEW];
        }
    }

    private ImportQueue() {}

    static void create(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + BATCHES + " (id TEXT PRIMARY KEY NOT NULL, use_ai INTEGER NOT NULL, "
                + "compare_samples INTEGER NOT NULL, guides TEXT NOT NULL, duplicates INTEGER NOT NULL, "
                + "overflow INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE " + ITEMS + " (batch_id TEXT NOT NULL REFERENCES "
                + BATCHES + "(id) ON DELETE CASCADE, position INTEGER NOT NULL, uri TEXT NOT NULL, "
                + "digest TEXT, state INTEGER NOT NULL DEFAULT 0, PRIMARY KEY (batch_id, position))");
    }

    static void add(SQLiteDatabase db, Batch batch, List<Uri> sources) {
        db.beginTransaction();
        try {
            ContentValues batchRow = new ContentValues();
            batchRow.put("id", batch.id);
            batchRow.put("use_ai", batch.useAi ? 1 : 0);
            batchRow.put("compare_samples", batch.compareSamples ? 1 : 0);
            batchRow.put("guides", batch.guides);
            batchRow.put("duplicates", batch.duplicateUris);
            batchRow.put("overflow", batch.overflow);
            db.insertOrThrow(BATCHES, null, batchRow);

            ContentValues item = new ContentValues();
            item.put("batch_id", batch.id);
            for (int index = 0; index < sources.size(); index++) {
                item.put("position", index);
                item.put("uri", sources.get(index).toString());
                db.insertOrThrow(ITEMS, null, item);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    static Batch first(SQLiteDatabase db) {
        try (Cursor row = db.query(BATCHES, null, null, null, null, null, "rowid", "1")) {
            if (!row.moveToFirst()) {
                return null;
            }
            return new Batch(row.getString(0), row.getInt(1) != 0, row.getInt(2) != 0,
                    row.getString(3), row.getInt(4), row.getInt(5));
        }
    }

    static List<Item> items(SQLiteDatabase db, String batchId, int state) {
        List<Item> results = new ArrayList<>();
        try (Cursor rows = db.query(ITEMS, new String[] { "position", "uri", "digest" },
                "batch_id = ? AND state = ?", new String[] { batchId, Integer.toString(state) },
                null, null, "position")) {
            while (rows.moveToNext()) {
                results.add(new Item(batchId, rows.getInt(0), Uri.parse(rows.getString(1)), rows.getString(2)));
            }
        }
        return results;
    }

    static Stats stats(SQLiteDatabase db, String batchId) {
        Stats result = new Stats();
        try (Cursor rows = db.rawQuery("SELECT state, COUNT(*) FROM " + ITEMS + " WHERE batch_id = ? GROUP BY state",
                new String[] { batchId })) {
            while (rows.moveToNext()) {
                int count = rows.getInt(1);
                result.states[rows.getInt(0)] = count;
                result.total += count;
            }
        }
        return result;
    }

    static Set<String> ownedDigests(SQLiteDatabase db, String batchId) {
        Set<String> digests = new HashSet<>();
        try (Cursor rows = db.query(ITEMS, new String[] { "digest" }, "batch_id = ? AND digest IS NOT NULL",
                new String[] { batchId }, null, null, null)) {
            while (rows.moveToNext()) {
                digests.add(rows.getString(0));
            }
        }
        return digests;
    }

    static Set<Uri> sourcesInUse(SQLiteDatabase db) throws JSONException {
        Set<Uri> sources = new HashSet<>();
        try (Cursor rows = db.query(ITEMS, new String[] { "uri" }, "state = ?",
                new String[] { Integer.toString(SOURCE) }, null, null, null)) {
            while (rows.moveToNext()) {
                sources.add(Uri.parse(rows.getString(0)));
            }
        }
        try (Cursor rows = db.query(BATCHES, new String[] { "guides" }, null, null, null, null, null)) {
            while (rows.moveToNext()) {
                for (ImportReferenceGroup group : decodeGuides(rows.getString(0))) {
                    sources.addAll(group.images);
                }
            }
        }
        return sources;
    }

    static void mark(SQLiteDatabase db, Item item, int state, String digest) {
        ContentValues values = new ContentValues();
        values.put("state", state);
        values.put("digest", digest);
        if (db.update(ITEMS, values, "batch_id = ? AND position = ?", item.key()) != 1) {
            throw new IllegalStateException("Missing import item");
        }
    }

    static void remove(SQLiteDatabase db, String batchId) {
        db.delete(BATCHES, "id = ?", new String[] { batchId });
    }

    static String encodeGuides(List<ImportReferenceGroup> groups) throws JSONException {
        JSONArray result = new JSONArray();
        for (ImportReferenceGroup group : groups) {
            JSONArray images = new JSONArray();
            group.images.forEach(uri -> images.put(uri.toString()));
            result.put(new JSONObject().put("prompt", group.prompt).put("images", images));
        }
        return result.toString();
    }

    static List<ImportReferenceGroup> decodeGuides(String encoded) throws JSONException {
        List<ImportReferenceGroup> groups = new ArrayList<>();
        JSONArray array = new JSONArray(encoded);
        for (int index = 0; index < array.length(); index++) {
            JSONObject item = array.getJSONObject(index);
            ImportReferenceGroup group = new ImportReferenceGroup();
            group.prompt = item.getString("prompt");
            JSONArray images = item.getJSONArray("images");
            for (int image = 0; image < images.length(); image++) {
                group.images.add(Uri.parse(images.getString(image)));
            }
            groups.add(group);
        }
        return groups;
    }
}
