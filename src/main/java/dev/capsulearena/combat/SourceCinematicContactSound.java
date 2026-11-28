package dev.capsulearena.combat;

import java.util.*;

/** 698080 +120 -> C4B500 native local/target gate; independent of +BC0 FX.
 * A marker's local ordinal is not an S2C sequence or remote monotonic clock. */
public final class SourceCinematicContactSound {
    private SourceCinematicContactSound(){}
    public static boolean nativeAdmission(boolean localOwner,String path,int targetKind){
        return localOwner&&path!=null&&!path.isEmpty()&&(targetKind==7||targetKind==32);
    }
    public static boolean admission(boolean localOwner,String path,int targetKind,boolean livingMobExtension){
        return nativeAdmission(localOwner,path,targetKind)
                ||localOwner&&path!=null&&!path.isEmpty()&&livingMobExtension&&targetKind==0;
    }
    public record Marker(long epoch,int action,int frame,int ordinal,int sourceUpdate,int member){
        public Marker(long epoch,int action,int frame,int ordinal,int sourceUpdate){this(epoch,action,frame,ordinal,sourceUpdate,0);}
        public Marker{if(epoch<=0||action<0||frame<0||ordinal<0||sourceUpdate<0||member<0)throw new IllegalArgumentException("invalid cinematic sound marker");}
    }
    private record Key(int action,int frame,int ordinal,int member,int target){}
    private static final class Owner {long epoch,sequence;final Set<Key> seen=new HashSet<>();}
    /** Extra receiver dedup, without resetting the native caller's BB8 handle. */
    public static final class Cursor {
        private final Map<UUID,Owner> owners=new HashMap<>();
        public long admit(UUID id,Marker marker){
            return admit(id,marker,-1);
        }
        /** Each generic6C85D0(0) marker selects one victim; custom Lua ray
         * calls can independently select another. Preserve target identity
         * without turning this cursor into a fan-out producer. */
        public long admit(UUID id,Marker marker,int target){
            var owner=owners.computeIfAbsent(Objects.requireNonNull(id),k->new Owner());
            if(marker.epoch()<owner.epoch)return 0;
            if(marker.epoch()>owner.epoch){owner.epoch=marker.epoch();owner.seen.clear();}
            if(!owner.seen.add(new Key(marker.action(),marker.frame(),marker.ordinal(),marker.member(),target)))return 0;
            return ++owner.sequence;
        }
        public void forget(UUID id){owners.remove(id);}
        public void clear(){owners.clear();}
    }
    public record LocalContact(int ownerId,UUID ownerUuid,int targetId,int weaponId,long sequence,
        String sourcePath,boolean livingMobExtension,UUID callerUuid,int nativeTargetKind,Marker marker)
            implements SourceHitSoundContact {
        public LocalContact{
            if(ownerId<0||targetId<0||weaponId<=0||sequence<=0||ownerUuid==null||callerUuid==null
                    ||!ownerUuid.equals(callerUuid)||sourcePath==null||sourcePath.isEmpty()||marker==null)
                throw new IllegalArgumentException("invalid local cinematic contact identity");
        }
    }
}
