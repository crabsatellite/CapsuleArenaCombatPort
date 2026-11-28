package dev.capsulearena.data;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/** Identity of bytes actually loaded by a resource loader. Interpretation and projection evidence stay separate. Not a filename
 * assertion, a native model-constructor observation, or raw playback authority. */
public record SourceAssetIdentity(String resource, String sha256, long generation) {
    public SourceAssetIdentity {
        Objects.requireNonNull(resource); Objects.requireNonNull(sha256);
        if (!resource.matches("[a-z0-9_.-]+:[a-z0-9/._-]+")
                || !sha256.matches("[a-f0-9]{64}") || generation < 0)
            throw new IllegalArgumentException("literal loaded resource, digest and cache generation required");
    }

    public static SourceAssetIdentity parsedBytes(String resource, byte[] bytes, long generation) {
        return loadedBytes(resource,bytes,generation);
    }
    public static SourceAssetIdentity loadedBytes(String resource, byte[] bytes, long generation) {
        Objects.requireNonNull(bytes);
        try {
            return new SourceAssetIdentity(resource,
                    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)), generation);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    public String packagedResourcePath() {
        return "assets/" + resource.replace(':', '/');
    }
}
