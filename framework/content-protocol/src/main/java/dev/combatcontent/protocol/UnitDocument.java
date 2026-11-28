package dev.combatcontent.protocol;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** One playable unit for a named host profile. The protocol checks identity, the profile name and
 * bounds; the definition object is the host's unit profile and is validated by that host. The
 * optional numeric id is for hosts that still address units by number; it is unique per load. */
public record UnitDocument(ContentId id,String profile,Integer numericId,JsonObject definition) {
    public static final int MAX_DEFINITION_BYTES=4*1024*1024;
    public UnitDocument {
        Objects.requireNonNull(id);
        if(profile==null||!ProtocolPatterns.PROFILE.matcher(profile).matches())throw bad("unit host profile required");
        if(numericId!=null&&(numericId<1||numericId>999_999_999))throw bad("unit numeric id domain");
        Objects.requireNonNull(definition);definition=definition.deepCopy();
        if(definition.toString().getBytes(StandardCharsets.UTF_8).length>MAX_DEFINITION_BYTES)throw bad("unit definition byte budget");
    }
    /** A copy: the document stays immutable. */
    @Override public JsonObject definition(){return definition.deepCopy();}
    public static UnitDocument decode(byte[] bytes) {
        var r=parse(bytes);fields(r,"format","version","id","profile","numericId","definition");
        if(!string(r.get("format")).equals("combat-unit")||integer(r.get("version"))!=1)throw bad("unsupported unit format/version");
        JsonElement numeric=r.get("numericId");
        return new UnitDocument(new ContentId(string(r.get("id"))),string(r.get("profile")),
                numeric.isJsonNull()?null:integer(numeric),object(r.get("definition")));
    }
    public byte[] encode() {
        var r=new JsonObject();r.addProperty("format","combat-unit");r.addProperty("version",1);r.addProperty("id",id.value());
        r.addProperty("profile",profile);if(numericId==null)r.add("numericId",JsonNull.INSTANCE);else r.addProperty("numericId",numericId);
        r.add("definition",definition.deepCopy());return ProtocolJson.encode(r);
    }
}
