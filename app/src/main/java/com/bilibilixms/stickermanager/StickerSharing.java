package com.bilibilixms.stickermanager;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Intent;
import android.net.Uri;
import android.os.BadParcelableException;
import android.widget.Toast;

import androidx.core.content.FileProvider;
import androidx.core.content.IntentCompat;

import java.util.ArrayList;
import java.util.List;

final class StickerSharing {
    enum Target {
        WECHAT("com.tencent.mm", "微信"),
        QQ("com.tencent.mobileqq", "QQ");

        final String packageName;
        final String title;

        Target(String packageName, String title) {
            this.packageName = packageName;
            this.title = title;
        }
    }

    private StickerSharing() {}

    static boolean isImageShare(Intent intent) {
        if (intent == null) {
            return false;
        }
        String type = intent.getType();
        String action = intent.getAction();
        return type != null && type.startsWith("image/")
                && (Intent.ACTION_SEND.equals(action) || Intent.ACTION_SEND_MULTIPLE.equals(action));
    }

    static List<Uri> sharedImages(Intent intent) {
        List<Uri> images = new ArrayList<>();
        try {
            if (Intent.ACTION_SEND.equals(intent.getAction())) {
                addContentUri(images, IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri.class));
            } else {
                List<?> streams = IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri.class);
                if (streams != null) {
                    for (Object stream : streams) {
                        addContentUri(images, stream);
                    }
                }
            }
        } catch (BadParcelableException | ClassCastException ignored) {
            // Some senders provide usable images only through ClipData.
        }
        ClipData clip = intent.getClipData();
        if (images.isEmpty() && clip != null) {
            for (int index = 0; index < clip.getItemCount(); index++) {
                addContentUri(images, clip.getItemAt(index).getUri());
            }
        }
        return images;
    }

    private static void addContentUri(List<Uri> images, Object value) {
        if (value instanceof Uri) {
            Uri uri = (Uri) value;
            if (ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) {
                images.add(uri);
            }
        }
    }

    static boolean send(Activity activity, Sticker sticker, Target target) {
        if (!sticker.file.isFile()) {
            Toast.makeText(activity, "图片已不存在，请重新导入。", Toast.LENGTH_SHORT).show();
            return false;
        }

        Uri uri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".stickers",
                sticker.file, sticker.name);
        Intent send = new Intent(Intent.ACTION_SEND)
                .setType(sticker.mimeType)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newRawUri(sticker.name, uri));

        if (target != null) {
            Intent direct = new Intent(send).setPackage(target.packageName);
            if (launchTarget(activity, direct) || launchTarget(activity, direct.setType("image/*"))) {
                return true;
            }
            Toast.makeText(activity, target.title + " 无法直接接收这张图片，请在分享面板选择应用。",
                    Toast.LENGTH_LONG).show();
        }

        try {
            activity.startActivity(Intent.createChooser(send, "分享表情包"));
            return true;
        } catch (ActivityNotFoundException | SecurityException error) {
            Toast.makeText(activity, "当前设备没有可用的图片分享应用。", Toast.LENGTH_LONG).show();
            return false;
        }
    }

    private static boolean launchTarget(Activity activity, Intent intent) {
        if (intent.resolveActivity(activity.getPackageManager()) == null) {
            return false;
        }
        try {
            activity.startActivity(intent);
            return true;
        } catch (ActivityNotFoundException | SecurityException error) {
            return false;
        }
    }
}
