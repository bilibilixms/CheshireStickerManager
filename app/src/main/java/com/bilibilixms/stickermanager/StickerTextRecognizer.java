package com.bilibilixms.stickermanager;

import android.graphics.Bitmap;
import android.util.Log;

import androidx.annotation.Nullable;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

final class StickerTextRecognizer implements AutoCloseable {
    private final TextRecognizer recognizer = TextRecognition.getClient(
            new ChineseTextRecognizerOptions.Builder().build());

    @Nullable
    String recognize(Bitmap bitmap) throws InterruptedException {
        try {
            InputImage input = InputImage.fromBitmap(bitmap, 0);
            String text = Tasks.await(recognizer.process(input), 15, TimeUnit.SECONDS).getText();
            String cleaned = text.replaceAll("[\\s\\p{Z}]+", " ").trim();
            int length = cleaned.codePointCount(0, cleaned.length());
            return length <= 1024 ? cleaned : cleaned.substring(0, cleaned.offsetByCodePoints(0, 1024));
        } catch (ExecutionException | TimeoutException | RuntimeException error) {
            Log.w("StickerTextRecognizer", "Text recognition failed", error);
            return null;
        }
    }

    @Override
    public void close() {
        recognizer.close();
    }
}
