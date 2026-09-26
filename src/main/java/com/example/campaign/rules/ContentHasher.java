package com.example.campaign.rules;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

import com.example.campaign.campaign.Channel;

public final class ContentHasher {

    private ContentHasher() {
    }

    public static String hash(UUID tenantId, Channel channel, String to, String message) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            String canonical = tenantId + "\n" + channel + "\n" + to + "\n" + message;
            return HexFormat.of().formatHex(sha.digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available in the JDK", e);
        }
    }
}
