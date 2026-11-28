package dev.capsulearena.combat;

import java.util.UUID;

/** Immutable Minecraft reconciliation identity, NOT recovered original wire data.
 * Numeric entity IDs, creator-global sound sequence, time and form are not keys. */
public record ActorContactKey(UUID actorUuid,long ordinal,UUID targetUuid,int weaponId) implements ContactIdentity {
    public ActorContactKey {
        if(actorUuid==null||targetUuid==null||ordinal<=0||weaponId<=0)
            throw new IllegalArgumentException("invalid MC actor contact identity");
    }
    public String encode(){return actorUuid+":"+ordinal+":"+targetUuid+":"+weaponId;}
    @Override public UUID callerUuid(){return actorUuid;}
    public static ActorContactKey decode(String value){
        if(value==null||value.isEmpty())return null;
        String[] parts=value.split(":",-1);
        if(parts.length!=4)throw new IllegalArgumentException("invalid MC actor contact encoding");
        var result=new ActorContactKey(UUID.fromString(parts[0]),Long.parseLong(parts[1]),UUID.fromString(parts[2]),Integer.parseInt(parts[3]));
        if(!result.encode().equals(value))throw new IllegalArgumentException("noncanonical MC actor contact encoding");
        return result;
    }
}
