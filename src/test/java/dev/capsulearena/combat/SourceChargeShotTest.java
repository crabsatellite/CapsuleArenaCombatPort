package dev.capsulearena.combat;

import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceChargeShotTest {
    private static final SourceChargeWeapons.Effect START =
            new SourceChargeWeapons.Effect("beamrifle03", "Fxrs\\2496.zfx", 120, "sdrs\\0042.zsd");
    private static final SourceChargeWeapons.Effect REACHED =
            new SourceChargeWeapons.Effect("beamrifle03", "Fxrs\\2512.zfx", 400, "sdrs\\0173.zsd");

    // 0268 chain of weapon 28586: 60 updates, then 120, then the last stage.
    private static final SourceChargeWeapons.Charge CHARGE = new SourceChargeWeapons.Charge(28586, 3666121, List.of(
            new SourceChargeWeapons.Stage(3666121, 60, 0, START, SourceChargeWeapons.Effect.NONE, 59033),
            new SourceChargeWeapons.Stage(3666122, 120, 3668391, START, REACHED, 59033),
            new SourceChargeWeapons.Stage(3666123, 0, 3668392, SourceChargeWeapons.Effect.NONE, REACHED, 59033)));

    /** One Idle update: sampler, then ChargingWeaponProc. */
    private static SourceChargeShot.Event update(SourceChargeShot shot, boolean held) {
        var input = shot.sample(held);
        return shot.charge(input.chargeHeld(), CHARGE, true);
    }

    /** Records the presentation calls of 0x6BA330 in their order. */
    private static final class Calls implements SourceChargeShot.Presentation {
        final List<String> calls = new ArrayList<>();
        @Override public void start(SourceChargeWeapons.Stage stage) { calls.add("start " + stage.record()); }
        @Override public void reached(SourceChargeWeapons.Stage stage) { calls.add("reached " + stage.record()); }
        @Override public void stop() { calls.add("stop"); }
    }

    @Test void stagesFollowTheHoldCountAndTheReleaseKeepsTheReachedStage() {
        var shot = new SourceChargeShot();
        for (int update = 1; update < SourceChargeShot.CHARGE_HELD_UPDATES; update++)
            assertEquals(SourceChargeShot.Event.NONE, update(shot, true), "no charge before the 11th held update");
        assertEquals(SourceChargeShot.Event.STARTED, update(shot, true));
        int update = SourceChargeShot.CHARGE_HELD_UPDATES;
        while (shot.stage() == 0) { update(shot, true); update++; }
        assertEquals(70, update, "the start update counts as the first of stage 0's 60");
        while (shot.stage() == 1) { update(shot, true); update++; }
        assertEquals(190, update, "stage 1 holds 120 updates");
        for (int more = 0; more < 50; more++) update(shot, true);
        assertEquals(2, shot.stage(), "the last stage stays");
        var release = shot.sample(false);
        assertTrue(release.releaseCommand() && !release.chargeHeld());
        assertEquals(SourceChargeShot.Event.STOPPED, shot.charge(false, CHARGE, true));
        assertEquals(2, shot.stage(), "the release keeps the reached stage for Ranged's init");
        assertEquals(2, shot.rangeInit(true));
        assertTrue(shot.shotInFlight());
        shot.resetUnlessInFlight();
        assertEquals(2, shot.stage(), "Idle's init keeps a stage whose shot is in flight");
        shot.rangeExit();
        assertEquals(0, shot.stage());
        assertFalse(shot.shotInFlight());
    }

    @Test void aTapFiresStageZeroAndANewHoldClearsAnUnfiredStage() {
        var shot = new SourceChargeShot();
        for (int update = 0; update < 100; update++) update(shot, true);
        assertEquals(1, shot.stage());
        assertTrue(shot.sample(false).releaseCommand());
        shot.charge(false, CHARGE, true);
        assertEquals(1, shot.stage(), "a refused release leaves the stage");
        update(shot, true);
        assertEquals(0, shot.stage(), "the next hold's first updates clear it (0x670080)");
        for (int update = 0; update < 4; update++) update(shot, true);
        assertTrue(shot.sample(false).releaseCommand());
        assertEquals(0, shot.rangeInit(true), "a tap fires the base stage");
    }

    @Test void aDeclaredHoldStartCountsFromTheFirstUpdateAndKeepsTheReleaseStage() {
        var charge = new SourceChargeWeapons.Charge(100, 101, 1, List.of(
                new SourceChargeWeapons.Stage(101, 70, 0, START, SourceChargeWeapons.Effect.NONE, 0),
                new SourceChargeWeapons.Stage(102, 0, 103, SourceChargeWeapons.Effect.NONE, REACHED, 0)));
        for (int updates : List.of(69, 70)) {
            var shot = new SourceChargeShot();
            for (int update = 0; update < updates; update++) {
                var input = shot.sample(true, charge);
                assertTrue(input.chargeHeld());
                assertFalse(input.releaseCommand());
                shot.charge(input.chargeHeld(), charge, true);
            }
            var release = shot.sample(false, charge);
            assertTrue(release.releaseCommand());
            assertEquals(SourceChargeShot.Event.STOPPED, shot.charge(release.chargeHeld(), charge, true));
            assertEquals(updates == 70 ? 1 : 0, shot.rangeInit(true));
            assertFalse(shot.sample(false, charge).releaseCommand());
        }
    }

    @Test void theChargeTableKeepsTheLegacyStartAndRejectsNonintegerStarts() {
        var defaults = JsonParser.parseString("{}").getAsJsonObject();
        var explicit = JsonParser.parseString("{\"holdStartUpdates\":1}").getAsJsonObject();
        var fractional = JsonParser.parseString("{\"holdStartUpdates\":1.5}").getAsJsonObject();
        var quoted = JsonParser.parseString("{\"holdStartUpdates\":\"1\"}").getAsJsonObject();
        assertEquals(11, SourceChargeWeapons.Charge.readHoldStartUpdates(defaults, 2));
        assertEquals(11, SourceChargeWeapons.Charge.readHoldStartUpdates(defaults, 3));
        assertEquals(1, SourceChargeWeapons.Charge.readHoldStartUpdates(explicit, 3));
        assertThrows(IllegalArgumentException.class, () -> SourceChargeWeapons.Charge.readHoldStartUpdates(explicit, 2));
        assertThrows(ArithmeticException.class, () -> SourceChargeWeapons.Charge.readHoldStartUpdates(fractional, 3));
        assertThrows(IllegalArgumentException.class, () -> SourceChargeWeapons.Charge.readHoldStartUpdates(quoted, 3));
        assertThrows(IllegalArgumentException.class,
                () -> new SourceChargeWeapons.Charge(100, 101, 0, List.of()));
    }

    @Test void noAmmoTransformBlockAndAnInvalidRecordKeepTheChargeIdle() {
        var shot = new SourceChargeShot();
        for (int update = 0; update < 30; update++) {
            var input = shot.sample(true);
            assertEquals(SourceChargeShot.Event.NONE, shot.charge(input.chargeHeld(), CHARGE, false));
        }
        assertFalse(shot.charging(), "an empty slot does not start");
        shot = new SourceChargeShot();
        shot.transformInit();
        for (int update = 0; update < 30; update++) assertFalse(shot.sample(true).chargeHeld(), "Transform's block holds");
        shot.resetUnlessInFlight();
        assertFalse(shot.blocked());
        var invalid = new SourceChargeWeapons.Charge(50000, 3666135, List.of());
        var other = new SourceChargeShot();
        for (int update = 0; update < 30; update++)
            assertEquals(SourceChargeShot.Event.NONE, other.charge(other.sample(true).chargeHeld(), invalid, true));
        assertFalse(other.charging(), "a weapon without stages fires on release but never charges");
    }

    @Test void presentationCallsFollowTheNativeOrder() {
        var shot = new SourceChargeShot();
        var calls = new Calls();
        for (int update = 0; update < 300; update++)
            shot.charge(shot.sample(true).chargeHeld(), CHARGE, true, calls);
        shot.charge(shot.sample(false).chargeHeld(), CHARGE, true, calls);
        assertEquals(List.of(
                "start 3666121",
                "reached 3666122", "stop", "start 3666122",
                "reached 3666123",
                "stop"), calls.calls,
                "a reached middle stage replaces the start effect; the last stage keeps the previous one");
    }

    @Test void theAttachedEffectFollowsTheStagesThatNameOne() {
        var shot = new SourceChargeShot();
        var presentation = new SourceChargePresentation();
        var attached = new ArrayList<Integer>();
        for (int update = 0; update < 300; update++) {
            shot.charge(shot.sample(true).chargeHeld(), CHARGE, true, presentation);
            int record = presentation.attached() == null ? 0 : presentation.attached().record();
            if (attached.isEmpty() || attached.getLast() != record) attached.add(record);
        }
        assertEquals(List.of(0, 3666121, 3666122), attached);
        var cues = presentation.drainCues().stream().map(cue -> cue.kind() + " " + cue.stage().record()).toList();
        assertEquals(List.of("START 3666121", "REACHED 3666122", "START 3666122", "REACHED 3666123"), cues);
        shot.charge(shot.sample(false).chargeHeld(), CHARGE, true, presentation);
        assertNull(presentation.attached(), "the release removes the start effect and its status");
        assertTrue(presentation.drainCues().isEmpty());
    }

    @Test void aStartIsRefusedWhileAnEffectIsAttachedOrWhenTheStageNamesNone() {
        var presentation = new SourceChargePresentation();
        presentation.start(CHARGE.stages().get(2));
        assertNull(presentation.attached(), "a stage without a start effect attaches nothing");
        presentation.start(CHARGE.stages().get(0));
        presentation.start(CHARGE.stages().get(1));
        assertEquals(3666121, presentation.attached().record(), "0x6B6340 keeps an attached effect");
        presentation.reached(CHARGE.stages().get(0));
        assertEquals(List.of(SourceChargePresentation.Kind.START),
                presentation.drainCues().stream().map(SourceChargePresentation.Cue::kind).toList(),
                "a stage without a reached effect plays nothing");
    }

    @Test void nodeListsKeepEveryNameAndScalesUseTheNativeConstant() {
        assertEquals(List.of("beamrifle", ""), new SourceChargeWeapons.Effect("beamrifle;", "x", 0, "").nodeNames());
        assertEquals(List.of(""), SourceChargeWeapons.Effect.NONE.nodeNames());
        assertEquals(List.of("beam01", "beam02"), new SourceChargeWeapons.Effect("beam01;beam02", "x", 0, "").nodeNames());
        assertEquals(Float.intBitsToFloat(0x3C449BA6), START.scale(), "120 x 0.0001f");
    }
}
