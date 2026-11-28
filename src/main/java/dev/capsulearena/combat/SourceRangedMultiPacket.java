package dev.capsulearena.combat;
/** Original normal-unit target-before-RNG packet stages; Minecraft scene/activation are adapters. */
public final class SourceRangedMultiPacket {
    private SourceRangedMultiPacket() {}
    public static float targetFloat(float basis,int attack,int defense,float affinity,SourceUnitSkillModifier.Resolved r,
            int hit,int range,int pierceByte) {
        int delta=Math.min((short)attack,185)-Math.min((short)defense,185);
        // E2ED78 is a DOUBLE containing float(.01), not mathematical .01.
        float value=(float)((double)basis*(delta*(double).01f+1));value*=affinity;
        if(hit==3) {double beam=r.beamHitMultiplier();
            value=(float)(value*(pierceByte!=0&&beam!=1?beam+(pierceByte&255)/100d*(1-beam):beam));
        } else if(hit==2)value*=r.projectileHitMultiplier();
        if(r.globalDamageMultiplier()!=1)value*=r.globalDamageMultiplier();
        float delivery=range==1||range==5?r.meleeDeliveryMultiplier():range==2?r.rangedDeliveryMultiplier():range==3?r.sniperDeliveryMultiplier():1;
        if(delivery!=1)value*=delivery;return value;
    }
    public static int finish(float target,float scalar,float back,float critical) {
        // Receiver getter returns integer BEFORE the random scalar. The normal
        // caller multiplies remaining factors then truncates ONCE and clamps.
        int base=(int)target;double packet=(double)base*scalar*back*critical;
        return Math.max(10,Math.clamp((int)packet,0,10000));
    }
    public static int reported(int packet,boolean guard,int shieldType,int baseRate,int modifier,int pierceByte) {
        if(pierceByte==0||!guard||shieldType!=3)return packet;
        int residual=baseRate+(short)modifier-(pierceByte&255);
        if(residual<=0||residual>100)residual=100;
        return (int)(Integer.toUnsignedLong(packet)*residual/100);
    }
    public static long carry(long previous,int packet,float beamMultiplier,int reported,boolean percentRewrite) {
        long value=beamMultiplier!=1?Integer.toUnsignedLong(packet):previous;
        return percentRewrite?Integer.toUnsignedLong(reported):value;
    }
    public record Delivery(int predictedRaw,int reportedRaw,boolean guard,long carryBefore,long carryAfter,float basisRaw,float targetFloat,
                           int shieldType,int shieldRate,int shieldModifier,int weaponPierce,int effectiveBeamPierce)
            implements SourceIntegerDamagePacket {}
}
