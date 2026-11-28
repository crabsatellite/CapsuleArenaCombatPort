package dev.capsulearena.data;

/**
 * Nominal source unit classification (0011.gdt +0x136).
 * Not the current client's CS-produced CUnit+0x2F7C damage-affinity state.
 * Combat consumers must use SourceUnitAffinity with the live ordered CS loadout.
 */
public enum UnitType {
    ROCK("rock"),           // Infighter  (close-range melee)
    PAPER("paper"),         // Outfighter (long-range sniping)
    SCISSORS("scissors"),   // Mid-fighter (balanced mid-range)
    UNKNOWN("unknown");    // Source record is not yet classified; never guess a triangle role

    private final String id;

    UnitType(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    public static UnitType fromId(String id) {
        if (id == null) {
            return UNKNOWN;
        }
        String normalized = id.trim().toLowerCase(java.util.Locale.ROOT);
        if (normalized.equals("melee") || normalized.equals("infighter") || normalized.equals("in-fighter")) {
            return ROCK;
        }
        if (normalized.equals("ranged") || normalized.equals("range") || normalized.equals("outfighter")
                || normalized.equals("out-fighter") || normalized.equals("sniper")) {
            return PAPER;
        }
        if (normalized.equals("mid") || normalized.equals("balanced") || normalized.equals("midfighter")
                || normalized.equals("mid-fighter")) {
            return SCISSORS;
        }
        for (UnitType type : values()) {
            if (type.id.equals(normalized)) return type;
        }
        return UNKNOWN;
    }
}
