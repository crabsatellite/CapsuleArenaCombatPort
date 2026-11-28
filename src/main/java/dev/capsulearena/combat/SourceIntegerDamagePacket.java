package dev.capsulearena.combat;

/** Already-calculated source DWORD and packet guard byte, never MC-float -> floor. */
public interface SourceIntegerDamagePacket {
    int reportedRaw();
    boolean guard();
}
