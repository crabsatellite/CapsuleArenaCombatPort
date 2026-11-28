package dev.combatcontent.bridge;

import dev.combatcontent.protocol.*;
import java.util.*;

/** Pure, fully resolved common actor inputs; no host identity, owner or asset inference. */
public final class ActorDocuments {
    private ActorDocuments() {}
    public record Definition(ActorDocument actor,Map<String,WeaponDocument> weapons) {
        public Definition {
            Objects.requireNonNull(actor);weapons=Map.copyOf(weapons);
            if(!weapons.keySet().equals(actor.weapons().keySet()))throw new IllegalArgumentException("actor named loadout differs");
            for(var e:actor.weapons().entrySet())if(!e.getValue().equals(weapons.get(e.getKey()).id()))throw new IllegalArgumentException("actor weapon identity differs");
        }
    }
    public static Definition definition(FolderPack pack,ContentId actor) {
        var doc=pack.actors().get(actor);if(doc==null)throw new IllegalArgumentException("declared actor absent");
        var weapons=new TreeMap<String,WeaponDocument>();doc.weapons().forEach((name,id)->weapons.put(name,Objects.requireNonNull(pack.weapons().get(id),"actor weapon absent")));
        return new Definition(doc,weapons);
    }
}
