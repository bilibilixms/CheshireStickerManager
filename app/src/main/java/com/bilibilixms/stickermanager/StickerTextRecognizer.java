package com.bilibilixms.stickermanager;

import android.graphics.Bitmap;
import android.util.Log;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

final class StickerTextRecognizer implements AutoCloseable {
    private TextRecognizer recognizer;

    String recognize(File file) throws InterruptedException {
        Bitmap image = null;
        Task<Text> task = null;
        try {
            if (recognizer == null) {
                recognizer = TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build());
            }
            image = StickerImages.thumbnail(file, 1440);
            task = recognizer.process(InputImage.fromBitmap(image, 0));
            return Sticker.normalizeImageText(Tasks.await(task, 15, TimeUnit.SECONDS).getText());
        } catch (IOException | ExecutionException | TimeoutException | RuntimeException error) {
            Log.w("StickerTextRecognizer", "Could not recognize image text", error);
            return "";
        } finally {
            if (image != null) {
                if (task == null) {
                    image.recycle();
                } else {
                    Bitmap processed = image;
                    task.addOnCompleteListener(Runnable::run, ignored -> processed.recycle());
                }
            }
        }
    }

    @Override
    public void close() {
        if (recognizer != null) {
            recognizer.close();
        }
    }
}
