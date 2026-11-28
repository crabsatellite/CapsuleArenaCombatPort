package dev.combatcontent.protocol;

import com.google.gson.*;
import java.util.*;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** Active aliases/default only; exact generations are independently hash addressed. */
public record CatalogIndex(Map<ContentId,String> current,ContentId defaultProgram) {
    public static final int MAX_PROGRAMS=16384,MAX_BYTES=16*1024*1024;
    public CatalogIndex{
        current=Map.copyOf(current);if(current.size()>MAX_PROGRAMS||defaultProgram!=null&&!current.containsKey(defaultProgram))throw bad("invalid catalogue bounds/default");
        current.forEach((id,digest)->{Objects.requireNonNull(id);if(digest==null||!ProtocolPatterns.SHA256.matcher(digest).matches())throw bad("catalogue SHA-256 required");});
    }
    public static CatalogIndex empty(){return new CatalogIndex(Map.of(),null);}
    public static CatalogIndex decode(byte[] bytes){
        var root=parse(bytes);fields(root,"format","version","current","defaultProgram");
        if(!string(root.get("format")).equals("combat-content-catalog")||integer(root.get("version"))!=1)throw bad("unsupported catalogue");
        var entries=new HashMap<ContentId,String>();object(root.get("current")).entrySet().forEach(e->entries.put(new ContentId(e.getKey()),string(e.getValue())));
        String preferred=string(root.get("defaultProgram"));return new CatalogIndex(entries,preferred.isEmpty()?null:new ContentId(preferred));
    }
    public byte[] encode(){
        var root=new JsonObject();root.addProperty("format","combat-content-catalog");root.addProperty("version",1);var entries=new JsonObject();
        current.entrySet().stream().sorted(Map.Entry.comparingByKey(Comparator.comparing(ContentId::value))).forEach(e->entries.addProperty(e.getKey().value(),e.getValue()));
        root.add("current",entries);root.addProperty("defaultProgram",defaultProgram==null?"":defaultProgram.value());return ProtocolJson.encode(root);
    }
}
