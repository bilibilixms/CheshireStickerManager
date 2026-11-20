package com.bilibilixms.stickermanager;

import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.graphics.drawable.Drawable;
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
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file), (decoder, info, source) -> {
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
