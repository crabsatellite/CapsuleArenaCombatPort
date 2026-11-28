package dev.capsulearena.testdata;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

/** Self-contained, hash-pinned real data fixtures, never production resources. */
public final class HistoricalAssetFixtures {
    private static final String ROOT="source/historical-asset-bank/";
    // Text checkouts may use LF or CRLF. Pin the exact LF representation;
    // native MOD/ANI fixture payloads below are always verified byte-for-byte.
    private static final String MANIFEST_SHA="d9b8ed711e3aedace428d0b82ce2e488e284fcbba0b7e0da56d75ddd4aae6c59";
    private static final JsonObject FILES=manifest();
    private HistoricalAssetFixtures() { }

    public static byte[] read(String sourcePath)throws Exception {
        String path=sourcePath.replace('\\','/').toLowerCase(java.util.Locale.ROOT);
        if(!path.matches("(?:mdrs|anrs)/[0-9]+\\.(?:mod|ani)")||!FILES.has(path))
            throw new IllegalArgumentException("Unlisted historical fixture: "+sourcePath);
        byte[] raw=resource(ROOT+path);
        var expected=FILES.getAsJsonObject(path);
        if(raw.length!=expected.get("bytes").getAsInt()||!sha(raw).equals(expected.get("sha256").getAsString()))
            throw new IllegalStateException("Historical fixture hash/size differs: "+path);
        return raw;
    }
    private static JsonObject manifest() {
        try {
            byte[] raw=resource(ROOT+"manifest.json");
            String text=new String(raw,StandardCharsets.UTF_8).replace("\r\n","\n");
            if(!sha(text.getBytes(StandardCharsets.UTF_8)).equals(MANIFEST_SHA))
                throw new IllegalStateException("Historical fixture manifest drift");
            return JsonParser.parseString(text).getAsJsonObject().getAsJsonObject("files");
        }catch(Exception error){throw new ExceptionInInitializerError(error);}
    }
    private static byte[] resource(String path)throws Exception {
        try(var input=HistoricalAssetFixtures.class.getClassLoader().getResourceAsStream(path)) {
            if(input==null)throw new IllegalStateException("Missing historical test fixture: "+path);
            byte[] raw=input.readNBytes(8*1024*1024+1);
            if(raw.length>8*1024*1024)throw new IllegalStateException("Fixture exceeds8MiB bound");
            return raw;
        }
    }
    private static String sha(byte[] raw)throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw));
    }
}
