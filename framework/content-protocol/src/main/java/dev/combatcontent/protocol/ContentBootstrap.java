package dev.combatcontent.protocol;

import com.google.gson.*;
import java.util.*;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** Explicit host inputs. Folder names are not arbitrary filesystem paths/URLs. */
public record ContentBootstrap(List<String> bundled,List<String> folders,ContentId defaultProgram,String defaultPolicy) {
    public ContentBootstrap{
        bundled=List.copyOf(bundled);folders=List.copyOf(folders);
        if(bundled.size()+folders.size()>32||!Set.of("if_missing","replace").contains(defaultPolicy)||new HashSet<>(bundled).size()!=bundled.size()||new HashSet<>(folders).size()!=folders.size())throw bad("invalid bootstrap policy/budget");
        for(String prefix:bundled){
            if(!prefix.startsWith("assets/")||!prefix.endsWith("/")||prefix.length()>256)throw bad("explicit asset prefix required");
            for(String part:prefix.split("/"))if(part.equals(".")||part.equals("..")||!ProtocolPatterns.PATH_PART.matcher(part).matches())throw bad("invalid asset prefix");
        }
        for(String name:folders)if(!ProtocolPatterns.BOOTSTRAP_NAME.matcher(name).matches())throw bad("portable selected folder name required");
    }
    public static ContentBootstrap decode(byte[] bytes){
        var root=parse(bytes);fields(root,"format","version","bundled","folders","defaultProgram","defaultPolicy");
        if(!string(root.get("format")).equals("combat-content-bootstrap")||integer(root.get("version"))!=1)throw bad("unsupported content bootstrap");
        var bundled=new ArrayList<String>();for(var value:array(root.get("bundled")))bundled.add(string(value));var folders=new ArrayList<String>();for(var value:array(root.get("folders")))folders.add(string(value));
        String preferred=string(root.get("defaultProgram"));return new ContentBootstrap(bundled,folders,preferred.isEmpty()?null:new ContentId(preferred),string(root.get("defaultPolicy")));
    }
    public byte[] encode(){
        var root=new JsonObject();root.addProperty("format","combat-content-bootstrap");root.addProperty("version",1);var resources=new JsonArray();bundled.forEach(resources::add);root.add("bundled",resources);var selected=new JsonArray();folders.forEach(selected::add);root.add("folders",selected);root.addProperty("defaultProgram",defaultProgram==null?"":defaultProgram.value());root.addProperty("defaultPolicy",defaultPolicy);return ProtocolJson.encode(root);
    }
}
