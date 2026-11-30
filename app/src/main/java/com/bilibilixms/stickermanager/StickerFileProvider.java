package com.bilibilixms.stickermanager;

import android.net.Uri;

import androidx.core.content.FileProvider;

public final class StickerFileProvider extends FileProvider {
    static final String AS_FILE = "asFile";
    static final String FILE_MIME_TYPE = "application/octet-stream";

    @Override
    public String getType(Uri uri) {
        String type = super.getType(uri);
        return uri.getBooleanQueryParameter(AS_FILE, false) ? FILE_MIME_TYPE : type;
    }
}
