package dev.capsulearena.combat;

/** CFang487CB0 / CFunnel63FFE0 use the actor scene, not the creator mech. */
public final class SourceActorDamagePacket {
    private SourceActorDamagePacket() {}
    public static int direction(SourceShieldHitResolver.Vector3 targetFacing,
                                SourceShieldHitResolver.Vector3 actorFacing,
                                SourceShieldHitResolver.Vector3 targetPosition,
                                SourceShieldHitResolver.Vector3 actorPosition) {
        return SourceShieldHitResolver.classify(targetFacing,actorFacing,targetPosition,actorPosition);
    }
    public static int mode(int directionClass) { return directionClass==2?2:0; }
    public record Delivery(int predictedRaw,int reportedRaw,boolean guard,
                           int directionClass,int mode,int originalCreatorId,int creditedOwnerId,
                           int actorId,int bank,int slot,int weapon,float basisRaw,float targetFloat,
                           int targetInteger,int randomRaw,float scalar,int effectivePierce,float affinity,ActorContactKey contactKey)
            implements SourceIntegerDamagePacket {
        public Delivery(int predictedRaw,int reportedRaw,boolean guard,int directionClass,int mode,int originalCreatorId,int creditedOwnerId,
                int actorId,int bank,int slot,int weapon,float basisRaw,float targetFloat,int targetInteger,int randomRaw,float scalar,int effectivePierce,float affinity) {
            this(predictedRaw,reportedRaw,guard,directionClass,mode,originalCreatorId,creditedOwnerId,actorId,bank,slot,weapon,basisRaw,targetFloat,targetInteger,randomRaw,scalar,effectivePierce,affinity,null);
        }
        public Delivery {if(contactKey!=null&&(actorId<0||contactKey.weaponId()!=weapon))throw new IllegalArgumentException("actor packet identity differs");}
    }
}
