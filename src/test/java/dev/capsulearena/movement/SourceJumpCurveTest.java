package dev.capsulearena.movement;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceJumpCurveTest {
    @Test void heldCurveCapIsNotAnAutomaticRelease() throws Exception {
        assertEquals(SourceJumpCurve.heldJumpHeightBlocks(27, false, 1),
                SourceJumpCurve.heldJumpHeightBlocks(60, false, 1), 0);
        assertEquals(0, SourceJumpCurve.minecraftTickDelta(80, false, 1), 0);
        assertEquals(.6, SourceJumpCurve.minecraftTickDelta(80, true, 1), 1e-7);
        assertTrue(SourceJumpCurve.minecraftReleasedTick(0, 1).minecraftDelta() < 0);
        String entity = Files.readString(Path.of("src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        assertTrue(entity.contains("else if (clientSourceJumpActive && jumpHeld"));
        assertTrue(entity.contains("&& (!sourcePressGateAdmitted || !clientSourceJumpReleased)"),
                "the held cap must also respect the separately recovered physical-release latch");
        assertTrue(!entity.contains("clientSourceJumpFrames < SourceJumpCurve.SOURCE_FRAME_COUNT"),
                "6D6490 held curve must not switch to release merely at update80");
    }
    @Test
    void completeReleasedBranchTreeMatchesUnchangedNativeBodies() throws Exception {
        for (String mode : new String[]{"027f", "037f"}) {
            int count = 0, mismatches = 0;
            String firstMismatch = "";
            try (var reader = new BufferedReader(new InputStreamReader(new GZIPInputStream(
                    Files.newInputStream(Path.of((ContentIdentity.researchPrefix()+"map/native-movement/jump-gravity-") + mode + ".csv.gz")))))) {
                for (String line; (line = reader.readLine()) != null;) {
                    if (!line.startsWith("gravity,")) continue;
                    String[] r = line.split(",");
                    int flags = Integer.parseInt(r[6]);
                    var context = new SourceJumpCurve.ReleasedContext(
                            Integer.parseInt(r[2]), Integer.parseInt(r[3]), Integer.parseInt(r[5]),
                            (flags & 8) != 0, false, (flags & 4) != 0, (flags & 2) != 0,
                            (flags & 1) != 0, bits(r[7]), bits(r[8]), Integer.parseInt(r[4]));
                    float actual = SourceJumpCurve.sourceReleasedVerticalStep(bits(r[9]), context);
                    if (Float.floatToRawIntBits(actual) != Float.floatToRawIntBits(bits(r[10]))) {
                        mismatches++;
                        if (firstMismatch.isEmpty()) firstMismatch = line + " actual=" + actual
                                + " bits=" + Integer.toHexString(Float.floatToRawIntBits(actual));
                    }
                    count++;
                }
            }
            assertEquals(43200, count);
            assertEquals(0, mismatches, mode + " " + firstMismatch);
        }
    }

    private static float bits(String hex) {
        return Float.intBitsToFloat((int) Long.parseLong(hex, 16));
    }

    @Test void stopIntegratesRetainedVerticalMomentumInsteadOfFreezing() {
        var ordinary = new SourceJumpCurve.ReleasedContext(14004, 0, 9,
                false, false, false, false, false, 1, 1, 0);
        var first = SourceJumpCurve.minecraftStoppedTick(5, ordinary);
        assertTrue(first.minecraftDelta() > 0);
        assertTrue(first.finalSourceStep() < 5);
        float step = 5;
        for (int tick = 0; tick < 20; tick++)
            step = SourceJumpCurve.minecraftStoppedTick(step, ordinary).finalSourceStep();
        assertTrue(step < 0, "selection gravity must eventually reverse ascent");
        var flight = new SourceJumpCurve.ReleasedContext(14004, 0, 9,
                false, false, false, false, false, 1, 1, 0x400);
        float expected = -2;
        double delta = 0;
        for (int i = 0; i < 3; i++) {
            expected = SourceJumpCurve.sourceReleasedVerticalStep(expected, flight);
            delta += expected * .2f / 40.0;
        }
        assertEquals(delta, SourceJumpCurve.minecraftStoppedTick(-2, flight).minecraftDelta(), 1e-9);
    }

    @Test
    void currentClientCurveAndTimebaseAreLiteral() {
        assertEquals(0.780125f,
                SourceJumpCurve.sourceVerticalStep(1, false, 1.0f), 0.000001f);
        assertEquals(0.880125f,
                SourceJumpCurve.sourceVerticalStep(1, true, 1.0f), 0.000001f);
        assertEquals(0.0f,
                SourceJumpCurve.sourceVerticalStep(80, false, 1.0f), 0.000001f);
        assertEquals(0.0f,
                SourceJumpCurve.sourceVerticalStep(81, false, 1.0f), 0.000001f);
        assertEquals(8.0f,
                SourceJumpCurve.sourceVerticalStep(81, true, 1.0f), 0.000001f);
        assertEquals(3, SourceJumpCurve.SOURCE_STEPS_PER_MINECRAFT_TICK);
        assertEquals(0.5645225f,
                SourceJumpCurve.sourceReleasedVerticalStep(0.780125f, 1.0f),
                0.000001f);
    }

    @Test
    void adaptedFullCurveProducesARealMechJump() {
        assertEquals(40.0f, SourceJumpCurve.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK);
        assertEquals(10.665, SourceJumpCurve.fullGroundJumpHeightBlocks(), 0.0001);
        assertEquals(11.3049,
                SourceJumpCurve.fullGroundJumpHeightBlocks(1.06f), 0.0001);
        assertTrue(SourceJumpCurve.minecraftTickDelta(0, false, 1.0f) > 0.04);
        assertTrue(SourceJumpCurve.heldJumpHeightBlocks(45, true, 1.0f)
                > SourceJumpCurve.fullFlightJumpHeightBlocks(1.0f));
        SourceJumpCurve.ReleasedTick released =
                SourceJumpCurve.minecraftReleasedTick(0.780125f, 1.0f);
        assertTrue(released.minecraftDelta() > 0.0);
        assertTrue(released.finalSourceStep() < 0.2f);
    }

    @Test
    void alternateFormDiveUsesLiteralDecrementAndTerminalClamp() {
        assertEquals(-0.2354775f,
                SourceJumpCurve.sourceDiveVerticalStep(0.780125f, 1.0f),
                0.000001f);
        assertEquals(SourceJumpCurve.SOURCE_DIVE_TERMINAL_STEP,
                SourceJumpCurve.sourceDiveVerticalStep(-10.0f, 1.0f),
                0.000001f);
        SourceJumpCurve.ReleasedTick dive =
                SourceJumpCurve.minecraftDiveTick(0.780125f, 1.0f);
        SourceJumpCurve.ReleasedTick release =
                SourceJumpCurve.minecraftReleasedTick(0.780125f, 1.0f);
        assertTrue(dive.minecraftDelta() < release.minecraftDelta());
        assertTrue(dive.finalSourceStep() < release.finalSourceStep());
    }

    @Test
    void currentTerrainFlagsSelectDistinctFlightDiveAndReentryCurves() {
        float previous = 0.780125f;
        float ordinary = SourceJumpCurve.sourceReleasedVerticalStep(previous, 1.0f, 0);
        float flight = SourceJumpCurve.sourceReleasedVerticalStep(previous, 1.0f,
                SourceTerrainFlags.FLIGHT);
        float reentry = SourceJumpCurve.sourceReleasedVerticalStep(previous, 1.0f,
                SourceTerrainFlags.REENTRY);
        assertEquals(previous * 0.98f - 0.2f, ordinary, 0.000001f);
        assertEquals(previous * 0.98f - 0.002f, flight, 0.000001f);
        assertEquals(previous * 0.98f - 0.1f, reentry, 0.000001f);
        assertTrue(SourceTerrainFlags.has(SourceTerrainFlags.LOW_GRAVITY,
                SourceTerrainFlags.DIVE_ENVIRONMENT));
        assertTrue(SourceTerrainFlags.has(SourceTerrainFlags.FLIGHT,
                SourceTerrainFlags.DIVE_ENVIRONMENT));
    }
}
