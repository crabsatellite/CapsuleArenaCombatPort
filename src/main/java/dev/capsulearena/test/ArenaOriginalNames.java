package dev.capsulearena.test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Pinned comparisons for names that come from the original content. GameTests and client tests
 * compare a live value with the SHA-256 of the name they expect, so the framework does not spell
 * the name; the content supplies the value at run time.
 */
public final class ArenaOriginalNames {
    private ArenaOriginalNames() {}

    /** Lowercase hex SHA-256 of the UTF-8 bytes of {@code value}; a null value throws, as a method call on it would. */
    public static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 unavailable", error);
        }
    }

    /** {@code name.equals(value)} for the name whose SHA-256 is {@code sha256}: false for null. */
    public static boolean matches(String value, String sha256) {
        return value != null && sha256(value).equals(sha256);
    }

    /** The last segment of {@code path} without {@code extension} when the path has a '/' and ends
     * with the extension, otherwise null. */
    public static String fileStem(String path, String extension) {
        int slash = path.lastIndexOf('/');
        int end = path.length() - extension.length();
        if (slash < 0 || !path.endsWith(extension) || end < slash + 1) return null;
        return path.substring(slash + 1, end);
    }

    /** SHA-256 of {@link #fileStem}, or null: for a name and an extension without '/',
     * {@code hash.equals(fileStemSha256(path, extension))} is {@code path.endsWith("/" + name + extension)}. */
    public static String fileStemSha256(String path, String extension) {
        String stem = fileStem(path, extension);
        return stem == null ? null : sha256(stem);
    }
}
