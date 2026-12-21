package com.yiqilai.volunteer.common;

import com.yiqilai.volunteer.config.AppProperties;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

@Service
public class CryptoService {
    private static final byte VERSION = 1;
    private static final int IV_LEN = 12;
    private static final int TAG_BITS = 128;
    private final SecretKeySpec aesKey;
    private final SecretKeySpec blindKey;
    private final SecureRandom random = new SecureRandom();

    public CryptoService(AppProperties props) {
        byte[] aes = decodeKey(props.getSecurity().getPiiAesKey(), "app.security.pii-aes-key");
        byte[] blind = decodeKey(props.getSecurity().getPiiBlindIndexKey(), "app.security.pii-blind-index-key");
        this.aesKey = new SecretKeySpec(aes, "AES");
        this.blindKey = new SecretKeySpec(blind, "HmacSHA256");
    }

    private static byte[] decodeKey(String raw, String name) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException(name + " is required (Base64, 32 bytes)");
        }
        byte[] key;
        try {
            key = Base64.getDecoder().decode(raw.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(name + " must be Base64 encoded");
        }
        if (key.length != 32) {
            throw new IllegalStateException(name + " must decode to exactly 32 bytes");
        }
        return key;
    }

    public byte[] encrypt(String plaintext, String purpose) {
        if (plaintext == null) return null;
        try {
            byte[] iv = new byte[IV_LEN];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, aesKey, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(purpose.getBytes(StandardCharsets.UTF_8));
            byte[] ct = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[1 + IV_LEN + ct.length];
            out[0] = VERSION;
            System.arraycopy(iv, 0, out, 1, IV_LEN);
            System.arraycopy(ct, 0, out, 1 + IV_LEN, ct.length);
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("PII encryption failed", e);
        }
    }

    public String decrypt(byte[] blob, String purpose) {
        if (blob == null) return null;
        try {
            if (blob.length < 1 + IV_LEN + 16 || blob[0] != VERSION) {
                throw new IllegalStateException("Unsupported ciphertext version");
            }
            byte[] iv = new byte[IV_LEN];
            System.arraycopy(blob, 1, iv, 0, IV_LEN);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, aesKey, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(purpose.getBytes(StandardCharsets.UTF_8));
            byte[] pt = cipher.doFinal(blob, 1 + IV_LEN, blob.length - 1 - IV_LEN);
            return new String(pt, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("PII decryption failed", e);
        }
    }

    public String blindIndex(String normalizedValue) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(blindKey);
            return HexFormat.of().formatHex(mac.doFinal(normalizedValue.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("Blind index failed", e);
        }
    }

    public static String sha256Hex(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public static String normalizeMobile(String mobile) {
        if (mobile == null) return null;
        return mobile.replaceAll("[\\s-]", "");
    }

    /** 138****5678 */
    public static String maskMobile(String last4) {
        return last4 == null ? null : "*******" + last4;
    }

    /** 林* or 小林 unchanged for two-char names second char masked */
    public static String maskName(String name) {
        if (name == null || name.isBlank()) return "志愿者";
        if (name.length() == 1) return name;
        return name.charAt(0) + "*".repeat(Math.min(2, name.length() - 1));
    }
}
