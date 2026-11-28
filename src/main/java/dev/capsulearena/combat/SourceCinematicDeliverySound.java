package dev.capsulearena.combat;
import java.util.UUID;
/**6524E0 MSG2 producer: local owner+9EC/nonempty120, no victim gate,
 * requested handle0, gain2/pan.5/bus0. Not FSM BB8 contact reuse. */
public final class SourceCinematicDeliverySound {
    private SourceCinematicDeliverySound(){}
    public static boolean admission(boolean localOwner,String path){return localOwner&&path!=null&&!path.isEmpty();}
    public record Contact(int ownerId,UUID ownerUuid,int weaponId,long sequence,String sourcePath,
            UUID callerUuid,int objectId,long epoch,int releaseUpdate,int expiryUpdate) implements SourceHitSoundContact {
        @Override public int targetId(){return -1;}
        @Override public boolean livingMobExtension(){return false;}
    }
}
