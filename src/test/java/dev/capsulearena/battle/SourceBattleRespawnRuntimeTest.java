package dev.capsulearena.battle;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class SourceBattleRespawnRuntimeTest {
    private static final UUID OWNER = UUID.fromString("81cab874-7af3-44b4-bc18-ec99866c1ad2");

    private static SourceBattleRespawnRuntime.RoomCarrier room(int raw, int a, int b, int reduction) {
        return new SourceBattleRespawnRuntime.RoomCarrier(OWNER, raw, a, b, reduction);
    }

    @Test void currentServerJumpTableAndUnsignedUnitBytesAreLiteral() {
        int[] expected = {7, 10, 10, 7, 7, 10, 6, 10, 10, 8, 10, 7};
        for (int raw = 3; raw <= 14; raw++) {
            assertEquals(expected[raw - 3], SourceBattleRespawnRuntime.baseSeconds(room(raw, 2, 4, 0)));
        }
        assertEquals(261, SourceBattleRespawnRuntime.baseSeconds(room(1, 0, 255, 0)));
        assertThrows(IllegalStateException.class,
                () -> SourceBattleRespawnRuntime.baseSeconds(room(1, -1, -1, 0)));
        assertThrows(IllegalStateException.class,
                () -> SourceBattleRespawnRuntime.baseSeconds(room(12, -1, 3, 0)));
    }

    @Test void reductionsHaveIndependentCarriersAndNoInventedNativeClamp() {
        assertEquals(5, SourceBattleRespawnRuntime.resolve(room(3, -1, -1, 255), 100, 2).effectiveSeconds());
        for (int raw : new int[]{6, 7}) {
            var result = SourceBattleRespawnRuntime.resolve(room(raw, -1, -1, 1), 100, 2);
            assertEquals(0, result.equipmentReductionSeconds());
            assertEquals(1, result.mode67ReductionSeconds());
            assertEquals(6, result.effectiveSeconds());
        }
        assertEquals(6, SourceBattleRespawnRuntime.resolve(room(9, -1, -1, 255), 100, 2).effectiveSeconds());
        assertEquals(7, SourceBattleRespawnRuntime.resolve(room(3, -1, -1, 0), 100, -1).effectiveSeconds());
        var underflow = SourceBattleRespawnRuntime.resolve(room(6, -1, -1, 255), 100, 0);
        assertEquals(-248, underflow.effectiveSeconds());
        assertEquals(0xffff_ff6cL, underflow.unsignedNativeDeadlineSeconds());
        assertThrows(IllegalStateException.class, () -> underflow.minecraftDeadlineTick(2000));
        assertEquals(3, SourceBattleRespawnRuntime.resolve(room(3, -1, -1, 0), 0xffff_fffcL, 0)
                .unsignedNativeDeadlineSeconds());
    }

    @Test void wholeSecondDeadlineDoesNotRestartAtFractionalDeathTick() {
        var result = SourceBattleRespawnRuntime.resolve(room(9, -1, -1, 0), 5, 0);
        assertEquals(220, result.minecraftDeadlineTick(119));
        assertEquals(240, result.minecraftDeadlineTick(120));
        assertThrows(IllegalArgumentException.class, () -> room(256, -1, -1, 0));
        assertThrows(IllegalArgumentException.class, () -> room(1, -2, 1, 0));
    }
}
