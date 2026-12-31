package com.enterprise.itsm.core.identity.application;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

public final class AdvisoryLockKeys {

    public static final long EFFECTIVE_ADMIN = keyFor("itsm:effective-admin");

    private AdvisoryLockKeys() {
    }

    public static long loginAttempt(String emailNormalized, String clientIp) {
        return keyFor("itsm:login:" + emailNormalized + "\0" + clientIp);
    }

    private static long keyFor(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.wrap(hash, 0, Long.BYTES).getLong();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 not available", ex);
        }
    }
}
