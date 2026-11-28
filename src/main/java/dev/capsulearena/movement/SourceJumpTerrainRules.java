package dev.capsulearena.movement;

/**
 * How the Jump FSM reads terrain flags (unit +0xD48) and the scene-object contact (unit
 * +0xD8C, {@link SourceObjectContact}). {@code terrainContact} is Jump +0xBC, set by the
 * vertical integration 0x6D5240 while the unit stands on terrain.
 */
public final class SourceJumpTerrainRules {
    private SourceJumpTerrainRules() {}

    /**
     * The end of Ground's update 0x6D53F0, whatever the key: it queues the air state on
     * low-gravity terrain (0x100) with neither object nor terrain contact, on flight terrain
     * (0x400) without object contact, and in deep water with neither contact.
     */
    public static boolean groundEntersAirState(int terrainFlags, boolean terrainContact, boolean objectContact,
                                               boolean deepWater) {
        if (objectContact) return false;
        return (terrainFlags & SourceTerrainFlags.FLIGHT) != 0
                || (terrainFlags & SourceTerrainFlags.LOW_GRAVITY) != 0 && !terrainContact
                || deepWater && !terrainContact;
    }

    /**
     * The end of the air state's update 0x6D6490: on flight terrain with object contact and
     * the key up it queues Ground. (Units with spec +0x131 == 2 would too; none has it.)
     */
    public static boolean airStateReturnsToGround(int terrainFlags, boolean objectContact, boolean keyHeld) {
        return (terrainFlags & SourceTerrainFlags.FLIGHT) != 0 && objectContact && !keyHeld;
    }

    /** Contact with a released key (0x6D44B0) queues the landing, except on flight terrain. */
    public static boolean releasedContactLands(int terrainFlags) {
        return (terrainFlags & SourceTerrainFlags.FLIGHT) == 0;
    }

    /** 6D6490's second jump sets +0xB7, and on terrain 0x1500 clears it again: no limit there. */
    public static boolean secondJumpStaysUsed(int terrainFlags) {
        return (terrainFlags & 0x1500) == 0;
    }
}
