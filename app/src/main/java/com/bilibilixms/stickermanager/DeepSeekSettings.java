package com.bilibilixms.stickermanager;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class DeepSeekSettings {
    private static final String STORE = "AndroidKeyStore";
    private static final String ALIAS = "deepseek-credential-v1";
    private static final String CIPHER = "AES/GCM/NoPadding";
    private static final int IV_BYTES = 12;
    private static final String ENABLED = "enabled";
    private final AtomicFile credential;
    private final SharedPreferences preferences;

    DeepSeekSettings(Context context) {
        credential = new AtomicFile(new File(context.getNoBackupFilesDir(), "deepseek.credential"));
        preferences = context.getSharedPreferences("deepseek", Context.MODE_PRIVATE);
    }

    synchronized boolean hasKey() {
        return credential.getBaseFile().isFile();
    }

    synchronized boolean isEnabled() {
        return hasKey() && preferences.getBoolean(ENABLED, false);
    }

    synchronized void setEnabled(boolean enabled) {
        preferences.edit().putBoolean(ENABLED, enabled && hasKey()).apply();
    }

    synchronized void saveKey(CharSequence input) throws GeneralSecurityException, IOException {
        int start = 0;
        int end = input.length();
        while (start < end && Character.isWhitespace(input.charAt(start))) {
            start++;
        }
        while (end > start && Character.isWhitespace(input.charAt(end - 1))) {
            end--;
        }
        int length = end - start;
        if (length < 8 || length > 256) {
            throw new IllegalArgumentException("Invalid key length");
        }

        byte[] plaintext = new byte[length];
        try {
            for (int index = 0; index < length; index++) {
                char value = input.charAt(start + index);
                if (value < 0x21 || value > 0x7e) {
                    throw new IllegalArgumentException("Invalid key character");
                }
                plaintext[index] = (byte) value;
            }
            KeyStore keyStore = keyStore();
            SecretKey key = (SecretKey) keyStore.getKey(ALIAS, null);
            if (key == null) {
                KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE);
                generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                        .setKeySize(256)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .build());
                key = generator.generateKey();
            }
            Cipher cipher = Cipher.getInstance(CIPHER);
            cipher.init(Cipher.ENCRYPT_MODE, key);
            byte[] encrypted = cipher.doFinal(plaintext);
            FileOutputStream output = credential.startWrite();
            try {
                output.write(cipher.getIV());
                output.write(encrypted);
                credential.finishWrite(output);
            } catch (IOException | RuntimeException error) {
                credential.failWrite(output);
                throw error;
            }
        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
    }

    synchronized String readEnabledKey() throws GeneralSecurityException, IOException {
        if (!isEnabled()) {
            return null;
        }
        byte[] stored = credential.readFully();
        SecretKey key = (SecretKey) keyStore().getKey(ALIAS, null);
        if (key == null || stored.length <= IV_BYTES) {
            throw new GeneralSecurityException("Missing credential material");
        }
        Cipher cipher = Cipher.getInstance(CIPHER);
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, stored, 0, IV_BYTES));
        byte[] plaintext = cipher.doFinal(stored, IV_BYTES, stored.length - IV_BYTES);
        try {
            return new String(plaintext, StandardCharsets.US_ASCII);
        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
    }

    synchronized void removeKey() throws GeneralSecurityException, IOException {
        keyStore().deleteEntry(ALIAS);
        credential.delete();
        setEnabled(false);
    }

    private static KeyStore keyStore() throws GeneralSecurityException, IOException {
        KeyStore keyStore = KeyStore.getInstance(STORE);
        keyStore.load(null);
        return keyStore;
    }
}
