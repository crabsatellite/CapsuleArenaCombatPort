package dev.capsulearena.client;

import net.minecraft.client.Minecraft;
import dev.capsulearena.combat.ContactIdentity;
import dev.capsulearena.combat.ActorContactPresentationLedger;

/** Shared scene-owned MC contact window. No prediction or timing adjustment. */
public final class ActorContactPresentation {
    private static final ActorContactPresentationLedger LEDGER=new ActorContactPresentationLedger(4096);
    private static Object scene;
    private static final java.util.LinkedHashMap<dev.capsulearena.combat.ActorShotKey,Boolean> SHOTS=new java.util.LinkedHashMap<>();
    public static boolean admitShot(dev.capsulearena.combat.ActorShotKey key){
        updateScene();if(SHOTS.containsKey(key))return false;
        if(SHOTS.size()==4096)SHOTS.remove(SHOTS.keySet().iterator().next());SHOTS.put(key,true);return true;
    }
    private static void updateScene(){var current=Minecraft.getInstance().level;
        if(scene!=current){LEDGER.clear();SHOTS.clear();scene=current;}}
    private ActorContactPresentation(){}
    public static boolean admit(ContactIdentity key,ActorContactPresentationLedger.Channel channel){
        updateScene();
        return LEDGER.admit(key,channel);
    }
    public static void clearScene(){LEDGER.clear();SHOTS.clear();scene=null;}
    public static int retainedKeys(){return LEDGER.size()+SHOTS.size();}
}
