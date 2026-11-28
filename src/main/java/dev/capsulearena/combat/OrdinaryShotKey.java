package dev.capsulearena.combat;

import java.util.UUID;

/** Immutable host identity allocated by the actual factory/contact window.
 * actionSequence/memberIndex are provenance, not a substitute for releaseUuid.
 * CONTACT_ONLY explicitly discloses a legacy callback with no factory history. */
public record OrdinaryShotKey(UUID ownerUuid, UUID releaseUuid, long actionSequence,
                              int weaponId, int memberIndex, Origin origin) {
    public enum Origin { DELIVERY, MELEE, MULTI, CONTACT_ONLY }
    public OrdinaryShotKey {
        if(ownerUuid==null||releaseUuid==null||actionSequence<0||weaponId<=0||memberIndex< -1||origin==null)
            throw new IllegalArgumentException("invalid ordinary MC release identity");
    }
    public String encode(){return "ordinary-shot-v1:"+ownerUuid+":"+releaseUuid+":"+actionSequence+":"+weaponId+":"+memberIndex+":"+origin.name();}
    public static OrdinaryShotKey decode(String text){
        if(text==null||text.isEmpty())return null;
        String[] p=text.split(":",-1);
        if(p.length!=7||!p[0].equals("ordinary-shot-v1"))throw new IllegalArgumentException("invalid ordinary release encoding");
        var key=new OrdinaryShotKey(UUID.fromString(p[1]),UUID.fromString(p[2]),Long.parseLong(p[3]),
                Integer.parseInt(p[4]),Integer.parseInt(p[5]),Origin.valueOf(p[6]));
        if(!key.encode().equals(text))throw new IllegalArgumentException("noncanonical ordinary release encoding");
        return key;
    }
}
