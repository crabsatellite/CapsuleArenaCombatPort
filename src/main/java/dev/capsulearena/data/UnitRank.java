package dev.capsulearena.data;

/**
 * Unit rank from original, displayed as colored spheres under the HP bar.
 * Higher rank = better stats, boost capacity, and skill access.
 */
public enum UnitRank {
    C("c", 2),
    B("b", 3),
    A("a", 4),
    S("s", 5),
    SS("ss", 5);

    private final String id;
    private final int sphereCount;

    UnitRank(String id, int sphereCount) {
        this.id = id;
        this.sphereCount = sphereCount;
    }

    public String getId() {
        return id;
    }

    /** Number of rank spheres displayed in HUD. */
    public int getSphereCount() {
        return sphereCount;
    }

    public static UnitRank fromId(String id) {
        if (id == null) return C;
        String normalized = id.trim().toLowerCase(java.util.Locale.ROOT);
        for (UnitRank rank : values()) {
            if (rank.id.equals(normalized)) return rank;
        }
        return C;
    }
}
