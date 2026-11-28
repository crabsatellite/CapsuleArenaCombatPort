package dev.capsulearena.battle;

import java.util.UUID;

/**
 * Current paired BattleServer 004ACBF0 deadline arithmetic, NOT respawn admission.
 * Unit bytes are literal active BattlePilot bank+0A/+0B, not guessed MC rank.
 * The Minecraft bridge deliberately waits for its owning match to admit a spawn.
 */
public final class SourceBattleRespawnRuntime {
    public static final int MC_TICKS_PER_SECOND = 20;

    private SourceBattleRespawnRuntime() {}

    public record RoomCarrier(UUID authorityId, int roomModeByteRaw,
                              int activeUnitByteARaw, int activeUnitByteBRaw,
                              int mode67ReductionByteRaw) {
        public RoomCarrier {
            if (authorityId == null) throw new IllegalArgumentException("missing match authority");
            requireByte(roomModeByteRaw);
            requireOptionalByte(activeUnitByteARaw);
            requireOptionalByte(activeUnitByteBRaw);
            requireByte(mode67ReductionByteRaw);
        }

        public boolean equipmentReductionAllowed() {
            return roomModeByteRaw != 6 && roomModeByteRaw != 7 && roomModeByteRaw != 9;
        }
    }

    public record Deadline(int baseSeconds, int equipmentReductionSeconds,
                           int mode67ReductionSeconds, int effectiveSeconds,
                           long unsignedNativeDeadlineSeconds) {
        /**
         * Simulation-time adapter: the source rounds NOW down to whole seconds,
         * rather than giving every death a fresh N*20 tick countdown. Native
         * unsigned subtraction is retained above; an unsupported negative duration
         * is rejected here, never silently clamped into instant MC resurrection.
         */
        public long minecraftDeadlineTick(long gameTick) {
            if (gameTick < 0 || effectiveSeconds < 0) {
                throw new IllegalStateException("unsupported deadline for Minecraft adapter");
            }
            return Math.multiplyExact(Math.addExact(Math.floorDiv(gameTick, MC_TICKS_PER_SECOND),
                    effectiveSeconds), MC_TICKS_PER_SECOND);
        }
    }

    public static int baseSeconds(RoomCarrier room) {
        return switch (room.roomModeByteRaw()) {
            case 3, 6, 7, 14 -> 7;
            case 9 -> 6;
            case 12 -> 6 + requiredUnitByte(room.activeUnitByteARaw(), "+0A");
            default -> 6 + requiredUnitByte(room.activeUnitByteBRaw(), "+0B");
        };
    }

    public static Deadline resolve(RoomCarrier room, long wholeSecondsNow,
                                   int signedEquipmentReductionRaw) {
        if (signedEquipmentReductionRaw < Short.MIN_VALUE
                || signedEquipmentReductionRaw > Short.MAX_VALUE) {
            throw new IllegalArgumentException("equipment accumulator must be signed int16");
        }
        int base = baseSeconds(room);
        int equipment = room.equipmentReductionAllowed() && signedEquipmentReductionRaw > 0
                ? signedEquipmentReductionRaw : 0;
        int mode67 = room.roomModeByteRaw() == 6 || room.roomModeByteRaw() == 7
                ? room.mode67ReductionByteRaw() : 0;
        int effective = base - equipment - mode67;
        return new Deadline(base, equipment, mode67, effective,
                (wholeSecondsNow + effective) & 0xffff_ffffL);
    }

    private static int requiredUnitByte(int value, String field) {
        if (value < 0) throw new IllegalStateException("unresolved active server unit byte " + field);
        return value;
    }

    private static void requireByte(int value) {
        if (value < 0 || value > 255) throw new IllegalArgumentException("not a source uint8");
    }

    private static void requireOptionalByte(int value) {
        if (value != -1) requireByte(value);
    }
}
