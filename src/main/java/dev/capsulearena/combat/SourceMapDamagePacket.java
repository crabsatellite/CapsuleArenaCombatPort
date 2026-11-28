package dev.capsulearena.combat;

/** Current-client 6749A0 -> 693F00 map damage; two independent rand calls and truncations. */
public record SourceMapDamagePacket(int rawBase, float fraction, float targetScalar,
        int targetInteger, float packetScalar, int packetInteger) {
    public static SourceMapDamagePacket resolve(int base, int targetRandom, int packetRandom,
            float fatalMultiplier, boolean targetFatalProtected, boolean maximized, boolean sourceNpc) {
        if(base<0 || !Float.isFinite(fatalMultiplier) || fatalMultiplier<0)
            throw new IllegalArgumentException("invalid native special damage input");
        float fraction=(float)((double)(float)base/21.0);
        float targetScalar=SourceAttackRandom.scalarFromRaw(targetRandom);
        float receiver=(float)((double)fraction*targetScalar);
        receiver=(float)((double)receiver*fatalMultiplier);
        if(targetFatalProtected)receiver=(float)((double)receiver*(double)Float.intBitsToFloat(0x3f4ccccd));
        int targetInteger=(int)receiver; // 674B14 cvttss2si, BEFORE the next rand.
        float packetScalar=maximized ? Float.intBitsToFloat(0x3f933333)
                : SourceAttackRandom.scalarFromRaw(packetRandom);
        int packet=SourceAttackRandom.truncatePacketDamage(targetInteger,packetScalar);
        packet=Math.max(10,Math.min(sourceNpc?100000:10000,packet));
        return new SourceMapDamagePacket(base,fraction,targetScalar,targetInteger,packetScalar,packet);
    }
}
