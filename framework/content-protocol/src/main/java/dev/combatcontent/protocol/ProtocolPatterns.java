package dev.combatcontent.protocol;

import java.util.regex.Pattern;

/** The protocol's lexical rules, compiled once (a rule checked with {@code String.matches} compiles its pattern on
 * every call, which dominated decoding documents with many identifiers and words). Same rules, same results. */
final class ProtocolPatterns {
    private ProtocolPatterns() { }
    static final Pattern CONTENT_ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_.-]+(?:/[a-z0-9_.-]+)*");
    static final Pattern LOCAL_NAME = Pattern.compile("[a-z0-9_.-]{1,128}");
    static final Pattern HEX_WORD = Pattern.compile("[0-9a-f]{8}");
    static final Pattern SHA256 = Pattern.compile("[a-f0-9]{64}");
    static final Pattern PROFILE = Pattern.compile("[a-z0-9_.-]{1,64}:[a-z0-9_./-]{1,128}");
    static final Pattern PACK_PATH = Pattern.compile("[a-z0-9_.-]+(?:/[a-z0-9_.-]+)*");
    static final Pattern PATH_PART = Pattern.compile("[a-z0-9_.-]+");
    static final Pattern DEVICE_NAME = Pattern.compile("(?:com|lpt)[1-9]");
    static final Pattern BOOTSTRAP_NAME = Pattern.compile("[a-z0-9_-]{1,64}");
    static final Pattern TABLE_NAME = Pattern.compile("[A-Za-z0-9_.-]+(?:/[A-Za-z0-9_.-]+)*\\.json");
}
