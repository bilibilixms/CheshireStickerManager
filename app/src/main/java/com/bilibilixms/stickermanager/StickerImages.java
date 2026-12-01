package com.bilibilixms.stickermanager;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.util.Size;

import java.io.File;
import java.io.IOException;

final class StickerImages {
    static final class Scan {
        Bitmap bitmap;
        String mimeType;
        boolean animated;
    }

    private StickerImages() {}

    static Scan forRecognition(File file) throws IOException {
        Scan scan = new Scan();
        scan.bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file), (decoder, info, source) -> {
            scan.mimeType = info.getMimeType();
            scan.animated = info.isAnimated();
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            fit(decoder, info, 1440);
        });
        return scan;
    }

    static Bitmap thumbnail(File file, int maxEdge) throws IOException {
        return thumbnail(ImageDecoder.createSource(file), maxEdge);
    }

    static Bitmap thumbnail(ContentResolver resolver, Uri uri, int maxEdge) throws IOException {
        return thumbnail(ImageDecoder.createSource(resolver, uri), maxEdge);
    }

    private static Bitmap thumbnail(ImageDecoder.Source input, int maxEdge) throws IOException {
        return ImageDecoder.decodeBitmap(input, (decoder, info, source) -> {
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            fit(decoder, info, maxEdge);
        });
    }

    static Drawable preview(File file, int maxEdge) throws IOException {
        return ImageDecoder.decodeDrawable(
                ImageDecoder.createSource(file), (decoder, info, source) -> fit(decoder, info, maxEdge));
    }

    private static void fit(ImageDecoder decoder, ImageDecoder.ImageInfo info, int maxEdge) {
        Size size = info.getSize();
        int longestEdge = Math.max(size.getWidth(), size.getHeight());
        if (longestEdge > maxEdge) {
            double scale = (double) maxEdge / longestEdge;
            decoder.setTargetSize(
                    Math.max(1, (int) Math.round(size.getWidth() * scale)),
                    Math.max(1, (int) Math.round(size.getHeight() * scale)));
        }
    }
}
