package dev.capsulearena.data;

import com.google.gson.*;
import dev.combatcontent.bridge.ActorDocuments;
import dev.combatcontent.protocol.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** PRIVATE host binding/snapshot, not part of the independent interchange or a model converter.
 * Maps explicit existing form behaviors to common authored inputs. No inferred source IDs. */
public record ContentActorBindings(Map<String,Form> forms) {
    public static final int MAX_TEXT=30000;
    private static final Gson GSON=new GsonBuilder().disableHtmlEscaping().create();
    public static final ContentActorBindings EMPTY=new ContentActorBindings(Map.of());
    public record Form(String hostForm,ActorDocuments.Definition definition,Map<Integer,String> slots) {
        public Form {
            if(hostForm==null||!hostForm.matches("[a-z0-9_.-]{1,64}"))throw new IllegalArgumentException("explicit private form identity required");
            Objects.requireNonNull(definition);slots=Collections.unmodifiableMap(new TreeMap<>(slots));
            var actor=definition.actor();
            if(actor.motion().secondsPerStep()!=.05||actor.attack()>65535||actor.defense()>65535||slots.size()>4)
                throw new IllegalArgumentException("actor outside private host stat/time/slot domain");
            for(var e:slots.entrySet())if(e.getKey()<0||e.getKey()>3||!definition.weapons().containsKey(e.getValue()))
                throw new IllegalArgumentException("explicit existing slot and declared named weapon required");
            if(!new HashSet<>(slots.values()).equals(definition.weapons().keySet()))throw new IllegalArgumentException("unbound named actor weapon");
        }
    }
    public ContentActorBindings {
        forms=Collections.unmodifiableMap(new TreeMap<>(forms));if(forms.size()>16)throw new IllegalArgumentException("private form binding budget");
        forms.forEach((id,form)->{if(!id.equals(form.hostForm()))throw new IllegalArgumentException("private form identity mismatch");});
    }
    public static ContentActorBindings selected(FolderPack pack,ContentId actor,String hostForm,Map<Integer,String> slots) {
        var binding=new Form(hostForm,ActorDocuments.definition(pack,actor),slots);return new ContentActorBindings(Map.of(hostForm,binding));
    }
    public String encode() {
        if(forms.isEmpty())return "";
        var root=new JsonObject();root.addProperty("version",1);var rows=new JsonArray();
        for(var form:forms.values()) {
            var row=new JsonObject();row.addProperty("hostForm",form.hostForm());
            row.add("actor",JsonParser.parseString(new String(form.definition().actor().encode(),StandardCharsets.UTF_8)));
            var byId=new TreeMap<String,WeaponDocument>();form.definition().weapons().values().forEach(w->{var previous=byId.putIfAbsent(w.id().value(),w);if(previous!=null&&!previous.equals(w))throw new IllegalArgumentException("conflicting inline weapon identity");});
            var weapons=new JsonArray();byId.values().forEach(w->weapons.add(JsonParser.parseString(new String(w.encode(),StandardCharsets.UTF_8))));row.add("weapons",weapons);
            var slots=new JsonObject();form.slots().forEach((slot,name)->slots.addProperty(Integer.toString(slot),name));row.add("slots",slots);rows.add(row);
        }
        root.add("forms",rows);String text=GSON.toJson(root);if(text.length()>MAX_TEXT)throw new IllegalArgumentException("private actor snapshot byte budget");return text;
    }
    public static ContentActorBindings decode(String text) {
        if(text.isEmpty())return EMPTY;if(text.length()>MAX_TEXT)throw new IllegalArgumentException("private actor snapshot byte budget");
        var root=JsonParser.parseString(text).getAsJsonObject();if(root.get("version").getAsInt()!=1)throw new IllegalArgumentException("unsupported private actor snapshot");
        var forms=new TreeMap<String,Form>();
        for(var entry:root.getAsJsonArray("forms")) {
            var row=entry.getAsJsonObject();String host=row.get("hostForm").getAsString();
            var actor=ActorDocument.decode(GSON.toJson(row.get("actor")).getBytes(StandardCharsets.UTF_8));var byId=new HashMap<ContentId,WeaponDocument>();
            for(var w:row.getAsJsonArray("weapons")){var weapon=WeaponDocument.decode(GSON.toJson(w).getBytes(StandardCharsets.UTF_8));if(byId.put(weapon.id(),weapon)!=null)throw new IllegalArgumentException("duplicate inline weapon");}
            var named=new TreeMap<String,WeaponDocument>();actor.weapons().forEach((name,id)->named.put(name,Objects.requireNonNull(byId.get(id),"inline actor weapon absent")));
            if(byId.size()!=new HashSet<>(actor.weapons().values()).size())throw new IllegalArgumentException("unreferenced inline actor weapon");
            var slots=new TreeMap<Integer,String>();row.getAsJsonObject("slots").entrySet().forEach(e->{if(!e.getKey().matches("[0-3]"))throw new IllegalArgumentException("invalid private host slot");slots.put(Integer.parseInt(e.getKey()),e.getValue().getAsString());});
            if(forms.put(host,new Form(host,new ActorDocuments.Definition(actor,named),slots))!=null)throw new IllegalArgumentException("duplicate private form binding");
        }
        var result=new ContentActorBindings(forms);
        // Exact canonical comparison also refuses duplicate/unknown fields,
        // numeric strings, alternate shapes and lossy JsonParser normalization.
        if(!text.equals(result.encode()))throw new IllegalArgumentException("noncanonical or unsupported private actor snapshot");return result;
    }
}
