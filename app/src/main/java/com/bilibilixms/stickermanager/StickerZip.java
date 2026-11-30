package com.bilibilixms.stickermanager;

import java.io.BufferedOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.text.Normalizer;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.IntConsumer;
import java.util.regex.Pattern;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class StickerZip {
    private static final Pattern UNSAFE = Pattern.compile("[\\\\/:*?\"<>|\\p{Cntrl}]");
    private static final Pattern EDGE_DOTS = Pattern.compile("^[. ]+|[. ]+$");
    private static final Pattern DEVICE_NAME = Pattern.compile(
            "^(?:CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³])(?:\\.|$)", Pattern.CASE_INSENSITIVE);
    // Leave room for the suffix on filesystems with a 255-byte filename limit.
    private static final int MAX_STEM_CODE_POINTS = 55;

    private StickerZip() {}

    static void write(OutputStream output, List<Sticker> stickers, IntConsumer progress) throws IOException {
        Set<String> names = new HashSet<>();
        Map<String, Integer> nextSuffix = new HashMap<>();
        byte[] buffer = new byte[64 * 1024];
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(output))) {
            // The image formats in the library are already compressed.
            zip.setLevel(Deflater.NO_COMPRESSION);
            int completed = 0;
            for (Sticker sticker : stickers) {
                String storedName = sticker.file.getName();
                int dot = storedName.lastIndexOf('.');
                String extension = dot < 0 ? "" : storedName.substring(dot);
                String stem = safeStem(sticker.name, extension);
                String preferred = stem + extension;
                String key = nameKey(preferred);
                String entryName = preferred;
                int suffix = nextSuffix.getOrDefault(key, 2);
                while (!names.add(nameKey(entryName))) {
                    entryName = stem + "-" + suffix++ + extension;
                }
                nextSuffix.put(key, suffix);
                try (FileInputStream input = new FileInputStream(sticker.file)) {
                    zip.putNextEntry(new ZipEntry(entryName));
                    int read;
                    while ((read = input.read(buffer)) != -1) {
                        zip.write(buffer, 0, read);
                    }
                    zip.closeEntry();
                }
                progress.accept(++completed);
            }
        }
    }

    private static String safeStem(String name, String extension) {
        String stem = UNSAFE.matcher(Normalizer.normalize(name, Normalizer.Form.NFC)).replaceAll("_");
        if (!extension.isEmpty() && nameKey(stem).endsWith(nameKey(extension))) {
            stem = stem.substring(0, stem.length() - extension.length());
        }
        if (stem.codePointCount(0, stem.length()) > MAX_STEM_CODE_POINTS) {
            stem = stem.substring(0, stem.offsetByCodePoints(0, MAX_STEM_CODE_POINTS));
        }
        stem = EDGE_DOTS.matcher(stem).replaceAll("");
        if (stem.isEmpty()) {
            return "表情包";
        }
        return DEVICE_NAME.matcher(stem).find() ? "_" + stem : stem;
    }

    private static String nameKey(String name) {
        return name.toLowerCase(Locale.ROOT);
    }
}
