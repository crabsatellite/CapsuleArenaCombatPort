package dev.capsulearena.content;

/**
 * The source identity a runtime table declares, for example the SHA-256 of the
 * program or data file its facts were read from. The host requires only a
 * well-formed value: which source a pack was built from is the pack's own
 * matter, and a distribution checks its exported tables against its sources
 * itself. The host never compares it with a particular source.
 */
public final class RuntimeTableIdentity {
    private RuntimeTableIdentity() { }

    /** A lowercase hexadecimal SHA-256 (64 characters). */
    public static boolean wellFormed(String sha256) {
        if (sha256 == null || sha256.length() != 64) return false;
        for (int index = 0; index < sha256.length(); index++) {
            char c = sha256.charAt(index);
            if (!(c >= '0' && c <= '9') && !(c >= 'a' && c <= 'f')) return false;
        }
        return true;
    }
}
