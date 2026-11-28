package dev.capsulearena.combat;

import java.util.UUID;

/** MC trace-attempt identity, not a native packet field and not a unit hit.
 * A miss/static impact must never fabricate a victim UUID or confirmation. */
public record ActorShotKey(UUID actorUuid,long ordinal,int weaponId) {
    public ActorShotKey {if(actorUuid==null||ordinal<=0||weaponId<=0)throw new IllegalArgumentException("invalid MC actor shot identity");}
    public String encode(){return actorUuid+":"+ordinal+":"+weaponId;}
    public static ActorShotKey decode(String text){
        if(text==null||text.isEmpty())return null;
        String[] parts=text.split(":",-1);if(parts.length!=3)throw new IllegalArgumentException("invalid MC actor shot encoding");
        var key=new ActorShotKey(UUID.fromString(parts[0]),Long.parseLong(parts[1]),Integer.parseInt(parts[2]));
        if(!key.encode().equals(text))throw new IllegalArgumentException("noncanonical MC actor shot encoding");return key;
    }
}
