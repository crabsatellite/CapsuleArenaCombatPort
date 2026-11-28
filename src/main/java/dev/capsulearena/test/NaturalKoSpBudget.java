package dev.capsulearena.test;

import dev.capsulearena.combat.SourceAttackRandom;
import dev.capsulearena.combat.SourceNormalDamagePacket;
import dev.capsulearena.combat.SourceSpSystem;
import dev.capsulearena.combat.SourceUnitSkillModifier;

/** Test-fixture interval calculation, never a gameplay damage/SP producer.
 * Calls the unchanged packet kernels for ALL CRT outcomes; consumes no RNG.
 * Caller must prove ordinary no-shield/no-equipment/no-CS/no-mode3-SP conditions
 * and supply the real direction-derived packet mode (CLASS2 still selects2). */
public final class NaturalKoSpBudget {
    public record Packet(float basisRaw,int attack,int defense,float affinity,
                         SourceUnitSkillModifier.Resolved resistance,int hitType,int rangeType,int pierceRate,int packetMode){}
    public record Bounds(int minimumPacket,int maximumPacket){}
    public record Budget(Bounds incoming,Bounds outgoing,int receivedMinimum,int receivedMaximum,
                         int reportedMinimum,int reportedMaximum,int initialSp,
                         int minimumAfterTwoHits,int maximumAfterTwoHits,int minimumAfterDelayedContact){}
    private NaturalKoSpBudget(){}
    public static Bounds bounds(Packet p){
        int integer=(int)SourceNormalDamagePacket.targetFloat(p.basisRaw(),p.attack(),p.defense(),p.affinity(),
                p.resistance(),p.hitType(),p.rangeType(),p.pierceRate(),SourceNormalDamagePacket.Precision.D3D24);
        int minimum=Integer.MAX_VALUE,maximum=Integer.MIN_VALUE;
        for(int raw=0;raw<=SourceAttackRandom.RAND_MAX;raw++){
            int packet=SourceNormalDamagePacket.finish(integer,SourceAttackRandom.scalarFromRaw(raw),1,p.packetMode(),1,false,
                    SourceNormalDamagePacket.Precision.D3D24);
            minimum=Math.min(minimum,packet);maximum=Math.max(maximum,packet);
        }
        return new Bounds(minimum,maximum);
    }
    public static Budget resolve(Packet incoming,Packet outgoing,int threshold){
        if(threshold<=0||threshold>SourceSpSystem.MAX_SP)throw new IllegalArgumentException("valid SP threshold required");
        var in=bounds(incoming);var out=bounds(outgoing);
        int receivedMin=new SourceSpSystem().gainFromReceivedDamage(in.minimumPacket(),true,false);
        int receivedMax=new SourceSpSystem().gainFromReceivedDamage(in.maximumPacket(),true,false);
        int reportedMin=new SourceSpSystem().gainFromReportedDamage(out.minimumPacket());
        int reportedMax=new SourceSpSystem().gainFromReportedDamage(out.maximumPacket());
        int initial=threshold-2*receivedMax-1;
        int beforeMin=initial+2*receivedMin,beforeMax=initial+2*receivedMax;
        int afterMin=beforeMin+reportedMin;
        if(initial<0||beforeMax>=threshold||afterMin<threshold)
            throw new IllegalArgumentException("no robust two-hit/delayed-contact SP interval for these actual inputs");
        return new Budget(in,out,receivedMin,receivedMax,reportedMin,reportedMax,initial,beforeMin,beforeMax,afterMin);
    }
}
