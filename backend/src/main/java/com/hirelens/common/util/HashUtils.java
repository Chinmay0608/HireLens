package com.hirelens.common.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class HashUtils {

    private HashUtils() {
    }

    public static String sha256Hex(byte[] input) {
        if (input == null) {
            throw new IllegalArgumentException("Input bytes must not be null");
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(input));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable in JVM", ex);
        }
    }

    public static String sha256Hex(String text) {
        if (text == null) {
            throw new IllegalArgumentException("Input text must not be null");
        }
        return sha256Hex(text.getBytes(StandardCharsets.UTF_8));
    }
}
