package dev.capsulearena.combat;

/** Exact target-side stun modifier at current-client original client 0x0068D3B0. */
public final class SourceStunResolver {
    private SourceStunResolver() {}

    /**
     * Resolve the uint16 stun carried into the outgoing damage record.
     * Multiplication stages use truncation toward zero, matching x87 fisttp.
     * GuardStart/Guard/GuardEnd is an early 0.5 return and therefore bypasses
     * both the unit-grid class and the dynamic skill multiplier.
     */
    public static int resolve(int rawStun, int targetClassRaw,
                              boolean sourceGuardStateActive,
                              float dynamicMultiplier) {
        int signed = (short) (rawStun & 0xFFFF);
        if (sourceGuardStateActive) {
            return asUnsignedShort((int) (signed * 0.5));
        }

        int adjusted = switch (targetClassRaw) {
            case 0 -> (int) (signed * 1.25);
            case 2 -> (int) (signed * 0.5);
            case 3 -> 0;
            default -> signed;
        };
        if (dynamicMultiplier < 1.0f) {
            adjusted = (int) (adjusted * dynamicMultiplier);
        }
        return asUnsignedShort(adjusted);
    }

    private static int asUnsignedShort(int value) {
        return value & 0xFFFF;
    }
}
