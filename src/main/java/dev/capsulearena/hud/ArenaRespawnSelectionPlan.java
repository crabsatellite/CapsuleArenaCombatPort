package dev.capsulearena.hud;

/**
 * Fail-closed bridge for the source CMiniMap respawn-point selector.
 * Current Minecraft repair revives the same entity in place and exposes no
 * map/team spawn-point list, so the source selection packet cannot be emitted.
 */
public record ArenaRespawnSelectionPlan(
        boolean available,
        int pointCount,
        int selectedIndex,
        int teamRaw,
        int sourcePacketId,
        int respawnSequence,
        String status
) {
    public static final int SOURCE_REQUEST_PACKET_ID = 0x06A1;

    public static ArenaRespawnSelectionPlan currentMinecraftMode(
            boolean respawning, int respawnSequence) {
        return new ArenaRespawnSelectionPlan(
                false, 0, -1, -1, SOURCE_REQUEST_PACKET_ID,
                Math.max(0, respawnSequence),
                respawning
                        ? "same-entity-repair-no-map-team-spawn-list"
                        : "not-in-source-respawn-selection-state");
    }
}
