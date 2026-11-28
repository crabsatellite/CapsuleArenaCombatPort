package dev.combatcontent.protocol;

import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** Data for one named host profile that the neutral documents do not describe (for example how a
 * host addresses media, or a source-layout record a converter needs to reproduce its input). The
 * protocol checks identity, the profile name and bounds; the host validates the object. */
public record HostDataDocument(ContentId id,String profile,JsonObject data) {
    public static final int MAX_DATA_BYTES=8*1024*1024;
    public HostDataDocument {
        Objects.requireNonNull(id);
        if(profile==null||!ProtocolPatterns.PROFILE.matcher(profile).matches())throw bad("host data profile required");
        Objects.requireNonNull(data);data=data.deepCopy();
        int budget=NavigationMeshDocument.PROFILE.equals(profile)?NavigationMeshDocument.MAX_DOCUMENT_BYTES:MAX_DATA_BYTES;
        if(data.toString().getBytes(StandardCharsets.UTF_8).length>budget)throw bad("host data byte budget");
    }
    /** A copy: the document stays immutable. */
    @Override public JsonObject data(){return data.deepCopy();}
    public static HostDataDocument decode(byte[] bytes) {
        var r=parse(bytes);fields(r,"format","version","id","profile","data");
        if(!string(r.get("format")).equals("combat-host-data")||integer(r.get("version"))!=1)throw bad("unsupported host data format/version");
        return new HostDataDocument(new ContentId(string(r.get("id"))),string(r.get("profile")),object(r.get("data")));
    }
    public byte[] encode() {
        var r=new JsonObject();r.addProperty("format","combat-host-data");r.addProperty("version",1);r.addProperty("id",id.value());
        r.addProperty("profile",profile);r.add("data",data.deepCopy());return ProtocolJson.encode(r);
    }
}
