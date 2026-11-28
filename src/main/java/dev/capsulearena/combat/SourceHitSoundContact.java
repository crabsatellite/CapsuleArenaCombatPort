package dev.capsulearena.combat;

import java.util.UUID;

/** Sound producer identity, not a network protocol. Server-confirmed contacts
 * and local cinematic OBS contacts keep their different clock/provenance data. */
public interface SourceHitSoundContact {
    int ownerId();
    UUID ownerUuid();
    int targetId();
    int weaponId();
    long sequence();
    String sourcePath();
    boolean livingMobExtension();
    UUID callerUuid();
}
