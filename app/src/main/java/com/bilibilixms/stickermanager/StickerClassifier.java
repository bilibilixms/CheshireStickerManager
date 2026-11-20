package com.bilibilixms.stickermanager;

import android.util.Log;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.label.ImageLabel;
import com.google.mlkit.vision.label.ImageLabeler;
import com.google.mlkit.vision.label.ImageLabeling;
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;

import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

final class StickerClassifier implements AutoCloseable {
    private final ImageLabeler labeler = ImageLabeling.getClient(
            new ImageLabelerOptions.Builder().setConfidenceThreshold(0.50f).build());
    private final TextRecognizer textRecognizer = TextRecognition.getClient(
            new ChineseTextRecognizerOptions.Builder().build());

    static final class Result {
        final Category category;
        final String text;
        final boolean incomplete;

        Result(Category category, String text, boolean incomplete) {
            this.category = category;
            this.text = text;
            this.incomplete = incomplete;
        }
    }

    Result classify(StickerImages.Scan scan) throws InterruptedException {
        InputImage input = InputImage.fromBitmap(scan.bitmap, 0);
        Category content = Category.OTHER;
        boolean incomplete = false;
        if (!scan.animated) {
            try {
                float bestConfidence = 0;
                for (ImageLabel label : Tasks.await(labeler.process(input), 15, TimeUnit.SECONDS)) {
                    Category match = fromLabel(label.getText());
                    if (match != Category.OTHER && label.getConfidence() > bestConfidence) {
                        content = match;
                        bestConfidence = label.getConfidence();
                    }
                }
            } catch (ExecutionException | TimeoutException | RuntimeException error) {
                Log.w("StickerClassifier", "Image labeling failed", error);
                incomplete = true;
            }
        }

        String text = "";
        try {
            text = cleanText(Tasks.await(textRecognizer.process(input), 15, TimeUnit.SECONDS).getText());
        } catch (ExecutionException | TimeoutException | RuntimeException error) {
            Log.w("StickerClassifier", "Text recognition failed", error);
            incomplete = true;
        }
        return new Result(chooseCategory(scan.animated, content, text), text, incomplete);
    }

    static Category chooseCategory(boolean animated, Category content, String text) {
        if (animated) {
            return Category.ANIMATED;
        }
        if (content != Category.OTHER) {
            return content;
        }
        boolean hasCaption = text.codePoints()
                .anyMatch(code -> Character.UnicodeScript.of(code) == Character.UnicodeScript.HAN)
                || text.codePoints().filter(Character::isLetterOrDigit).limit(2).count() == 2;
        return hasCaption ? Category.CAPTION : Category.OTHER;
    }

    static Category fromLabel(String label) {
        switch (label.trim().toLowerCase(Locale.ROOT)) {
            case "animal": case "pet": case "mammal": case "cat": case "kitten": case "dog":
            case "puppy": case "bird": case "rabbit": case "hamster": case "panda": case "bear":
            case "monkey": case "duck": case "frog": case "fish": case "ragdoll": case "dalmatian":
            case "pug": case "golden retriever": case "shetland sheepdog": case "himalayan":
                return Category.ANIMAL;
            case "person": case "human": case "selfie": case "smile": case "baby": case "child":
            case "crowd": case "dude": case "face": case "portrait": case "beard": case "clown":
                return Category.PEOPLE;
            case "art": case "cartoon": case "drawing": case "comics": case "illustration":
            case "animation": case "sketch": case "clip art": case "fiction": case "doodle":
                return Category.ILLUSTRATION;
            default:
                return Category.OTHER;
        }
    }

    private static String cleanText(String text) {
        String cleaned = text.replaceAll("[\\s\\p{Z}]+", " ").trim();
        int length = cleaned.codePointCount(0, cleaned.length());
        return length <= 1024 ? cleaned : cleaned.substring(0, cleaned.offsetByCodePoints(0, 1024));
    }

    @Override
    public void close() {
        labeler.close();
        textRecognizer.close();
    }
}
