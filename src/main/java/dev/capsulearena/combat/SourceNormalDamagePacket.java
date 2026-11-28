package dev.capsulearena.combat;

/** 674BC3 target stages -> integer getter -> complete693F00. Device creator
 * 100504C0 uses44/24 without FPU_PRESERVE; its default thread is PC24. Other
 * native threads/later control-word writers remain an explicit oracle gap. */
public final class SourceNormalDamagePacket {
    private SourceNormalDamagePacket() {}
    public enum Precision { D3D24, REFERENCE53 }

    public static float targetFloat(float basis,int attack,int defense,float affinity,
                                    SourceUnitSkillModifier.Resolved r,int hit,int range,int pierce,Precision precision) {
        if(precision==Precision.REFERENCE53)
            return SourceRangedMultiPacket.targetFloat(basis,attack,defense,affinity,r,hit,range,pierce);
        int delta=Math.min((short)attack,185)-Math.min((short)defense,185);
        float factor=(float)(delta*(double).01f);factor=factor+1f;
        float value=basis*factor;value=value*affinity;
        if(hit==3){float beam=r.beamHitMultiplier();
            if((pierce&255)!=0&&beam!=1f){float fraction=(float)((pierce&255)/100d);
                float remaining=1f-beam;float contribution=fraction*remaining;beam=beam+contribution;}
            value=value*beam;
        }else if(hit==2)value=value*r.projectileHitMultiplier();
        if(r.globalDamageMultiplier()!=1)value=value*r.globalDamageMultiplier();
        float delivery=range==1||range==5?r.meleeDeliveryMultiplier():range==2?r.rangedDeliveryMultiplier():range==3?r.sniperDeliveryMultiplier():1;
        if(delivery!=1)value=value*delivery;return value;
    }

    /** Each native fmul rounds at PC24. Only the completed product truncates;
     * an intermediate integer before back/manual multipliers loses a unit. */
    public static int finish(int targetInteger,float scalar,float scale,int mode,float critical,boolean npcCaster,Precision precision) {
        float manual=mode==1?1.5f:mode==2?2f:mode==3?2.5f:1f;
        double completed;
        // 0x6944D6..0x6944F2: integer * scalar * scale * manual * custom critical (1 or 1.3f).
        if(precision==Precision.D3D24){float value=(float)targetInteger*scalar;value=value*scale;value=value*manual;value=value*critical;completed=value;}
        else completed=(double)targetInteger*scalar*scale*manual*critical;
        int integer=(int)completed;return Math.max(10,Math.clamp(integer,0,npcCaster?100000:10000));
    }

    public record Delivery(int predictedRaw,int reportedRaw,boolean guard,float basisRaw,float targetFloat,int targetInteger,
                           int randomRaw,float scalar,int mode,int weaponPierce,int effectiveBeamPierce)
            implements SourceIntegerDamagePacket {}
}
