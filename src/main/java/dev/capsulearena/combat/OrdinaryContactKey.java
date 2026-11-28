package dev.capsulearena.combat;

import java.util.UUID;

/** One physical contact of an immutable ordinary release. Different members,
 * recipients and contact ordinals remain distinct even in one tick. */
public record OrdinaryContactKey(OrdinaryShotKey shot, long ordinal, UUID targetUuid) implements ContactIdentity {
    public OrdinaryContactKey {
        if(shot==null||ordinal<=0||targetUuid==null)throw new IllegalArgumentException("invalid ordinary MC contact identity");
    }
    @Override public UUID callerUuid(){return shot.ownerUuid();}
    @Override public int weaponId(){return shot.weaponId();}
    @Override public String encode(){return "ordinary-contact-v1|"+shot.encode()+"|"+ordinal+"|"+targetUuid;}
    public static OrdinaryContactKey decode(String text){
        if(text==null||text.isEmpty())return null;
        String[] p=text.split("\\|",-1);
        if(p.length!=4||!p[0].equals("ordinary-contact-v1"))throw new IllegalArgumentException("invalid ordinary contact encoding");
        var key=new OrdinaryContactKey(OrdinaryShotKey.decode(p[1]),Long.parseLong(p[2]),UUID.fromString(p[3]));
        if(!key.encode().equals(text))throw new IllegalArgumentException("noncanonical ordinary contact encoding");
        return key;
    }
}
