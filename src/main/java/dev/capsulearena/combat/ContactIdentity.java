package dev.capsulearena.combat;

import java.util.UUID;

/** Minecraft presentation reconciliation only, never a recovered original packet.
 * The sound caller is independent of a delivery object's UUID. */
public sealed interface ContactIdentity permits ActorContactKey, OrdinaryContactKey {
    UUID callerUuid();
    UUID targetUuid();
    int weaponId();
    String encode();
}
