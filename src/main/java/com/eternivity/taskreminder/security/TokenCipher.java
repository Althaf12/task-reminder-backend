package com.eternivity.taskreminder.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Encrypts what must not sit readable in the database (Google refresh tokens) and signs short-lived values
 * (the OAuth state). The key is app.token-key: 32 random bytes, base64. Two keys are derived from it, one to
 * encrypt (AES-256-GCM) and one to sign (HMAC-SHA256). Without a key, the features that need it are off.
 */
@Component
public class TokenCipher {

    private static final int IV_BYTES = 12;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final byte[] encryptionKey;
    private final byte[] signingKey;

    public TokenCipher(@Value("${app.token-key:}") String key) {
        byte[] raw = key == null || key.isBlank() ? null : Base64.getDecoder().decode(key.trim());
        if (raw != null && raw.length != 32) throw new IllegalStateException("app.token-key must be 32 bytes, base64");
        encryptionKey = raw == null ? null : hmac(raw, "encrypt");
        signingKey = raw == null ? null : hmac(raw, "sign");
    }

    public boolean available() {
        return encryptionKey != null;
    }

    public String encrypt(String plain) {
        try {
            byte[] iv = new byte[IV_BYTES];
            RANDOM.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key(encryptionKey), "AES"), new GCMParameterSpec(128, iv));
            byte[] sealed = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(ByteBuffer.allocate(iv.length + sealed.length).put(iv).put(sealed).array());
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Could not encrypt", ex);
        }
    }

    public String decrypt(String sealed) {
        try {
            byte[] all = Base64.getDecoder().decode(sealed);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key(encryptionKey), "AES"), new GCMParameterSpec(128, all, 0, IV_BYTES));
            return new String(c.doFinal(all, IV_BYTES, all.length - IV_BYTES), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new IllegalStateException("Could not decrypt", ex);
        }
    }

    /** URL-safe base64 HMAC of the value. */
    public String sign(String value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(hmac(key(signingKey), value));
    }

    private static byte[] key(byte[] k) {
        if (k == null) throw new IllegalStateException("app.token-key is not set");
        return k;
    }

    private static byte[] hmac(byte[] key, String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
