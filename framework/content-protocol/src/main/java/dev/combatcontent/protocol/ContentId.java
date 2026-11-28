package dev.combatcontent.protocol;

/** A logical content key, not a disk path, game registry ID or download URL. */
public record ContentId(String value) {
    public ContentId {
        if (value == null || value.length() > 256 || !ProtocolPatterns.CONTENT_ID.matcher(value).matches())
            throw new IllegalArgumentException("expected namespace:content/path");
        for (String part : value.substring(value.indexOf(':') + 1).split("/"))
            if (part.equals(".") || part.equals("..")) throw new IllegalArgumentException("relative content segment");
    }
    @Override public String toString() { return value; }
}
