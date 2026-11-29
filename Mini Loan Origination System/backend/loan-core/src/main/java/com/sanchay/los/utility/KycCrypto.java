package com.sanchay.los.utility;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * AES-256-GCM encryption of Aadhaar numbers at rest, plus a keyed HMAC-SHA256 fingerprint used
 * for the uniqueness constraint (so duplicates can be detected without decrypting).
 * Ciphertext layout: 12-byte random IV followed by ciphertext and 16-byte tag.
 * The key comes from the KYC_ENC_KEY environment variable (base64 of 32 bytes).
 */
public final class KycCrypto {
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec encKey;
    private final SecretKeySpec macKey;
    private final SecureRandom random = new SecureRandom();

    public KycCrypto(byte[] masterKey) {
        if (masterKey == null || masterKey.length != 32) {
            throw new IllegalArgumentException("KYC_ENC_KEY must be base64 of exactly 32 bytes");
        }
        this.encKey = new SecretKeySpec(derive(masterKey, "sanchay-los/aadhaar-enc"), "AES");
        this.macKey = new SecretKeySpec(derive(masterKey, "sanchay-los/aadhaar-mac"), "HmacSHA256");
    }

    /** Parses a base64 key. Throws with a clear message if it is malformed. */
    public static KycCrypto fromBase64(String base64Key) {
        try {
            return new KycCrypto(Base64.getDecoder().decode(base64Key.trim()));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("KYC_ENC_KEY is not valid base64 of 32 bytes", e);
        }
    }

    /** Deterministic development-only key so dev/demo runs work without configuration. */
    public static KycCrypto developmentKey() {
        try {
            byte[] key = MessageDigest.getInstance("SHA-256")
                    .digest("sanchay-los-development-only-key".getBytes(StandardCharsets.UTF_8));
            return new KycCrypto(key);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public byte[] encrypt(String plain) {
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, encKey, new GCMParameterSpec(TAG_BITS, iv));
            byte[] ct = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.allocate(iv.length + ct.length).put(iv).put(ct).array();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("KYC encryption failed", e);
        }
    }

    public String decrypt(byte[] payload) {
        try {
            ByteBuffer buf = ByteBuffer.wrap(payload);
            byte[] iv = new byte[IV_BYTES];
            buf.get(iv);
            byte[] ct = new byte[buf.remaining()];
            buf.get(ct);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, encKey, new GCMParameterSpec(TAG_BITS, iv));
            return new String(cipher.doFinal(ct), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("KYC decryption failed (wrong key or tampered data)", e);
        }
    }

    /** Hex HMAC-SHA256 fingerprint of an identifier. */
    public String fingerprint(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(macKey);
            return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] derive(byte[] master, String label) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(master, "HmacSHA256"));
            return mac.doFinal(label.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
