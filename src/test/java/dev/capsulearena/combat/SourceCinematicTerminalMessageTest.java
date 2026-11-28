package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SourceCinematicTerminalMessageTest {
    private static final Path UNITS = Path.of(
            ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units"));

    private record Fixture(SourceCinematicTimeline timeline, WeaponSlot slot) {
    }

    @AfterEach
    void clearTimingPlans() {
        SourceActionTiming.clearCachedPlans();
    }

    @Test void explicitMinecraftAdapterReadsActualEmptyObsEntriesAndSelectedStopDelay()throws Exception{
        var melee=fixture("10001");
        var absent=SourceActionControlRegistry.cinematicLiteral("0209","not_a_real_action","36940");
        assertNull(absent,"missing actual OBS entry is never an empty profile");
        var empty=SourceActionControlRegistry.cinematicLiteral("0209","atk0_stay03","36940");
        assertNotNull(empty);assertTrue(empty.controls().isEmpty());
        assertNull(SourceActionControlRegistry.cinematicLiteral("0209","atk0_stay03","3404"),"same-name wrong ANI rejected");
        var m=SourceCinematicTerminalMessage.minecraftSingleActionAdapter(melee.timeline(),melee.slot(),"0209");
        assertTrue(m.supported(),String.valueOf(m.unsupported()));assertFalse(m.events().isEmpty());
        var ranged=fixture("10002");
        var r=SourceCinematicTerminalMessage.minecraftSingleActionAdapter(ranged.timeline(),ranged.slot(),"0155");
        assertTrue(r.supported(),String.valueOf(r.unsupported()));assertEquals(1,r.events().size());
        var terminal=r.events().getFirst();assertEquals(85,terminal.frame());assertEquals(124,terminal.ordinal());
        assertEquals("3404",terminal.animation());
        assertTrue(terminal.sourceUpdate()<ranged.timeline().terminalUpdate(),"no end/tail surrogate");
        assertFalse(SourceCinematicTerminalMessage.resolve(ranged.timeline(),ranged.slot()).supported(),
                "MC selected-action adapter does not erase native whole-model STOPDELAY boundary");
    }

    @Test
    void realRangedCinematicMapsLiteralMessageFiveToTheExecutedGlobalClock()
            throws Exception {
        Fixture fixture = fixture("10004");

        SourceCinematicTerminalMessage.Resolution result =
                SourceCinematicTerminalMessage.resolve(
                        fixture.timeline(), fixture.slot());

        assertTrue(result.supported());
        assertNull(result.unsupported());
        assertEquals(List.of(new SourceCinematicTerminalMessage.Event(
                450, 1, 1, 202, "sp_ranged_script2",
                "atk0_stay03", "3270", 144, 72, 311)),
                result.events());
        assertEquals(List.of(30, 306), fixture.timeline().actions().stream()
                .map(SourceCinematicTimeline.ActionStart::sourceUpdate)
                .toList());
    }

    @Test
    void playRateUsesTheExistingWholeAdvanceClock() {
        SourceScriptAnimationGate gate = gate(
                action(0, 10, "attack", "script1"));
        SourceActionTiming.Profile profile = profile("attack", "ani1",
                control(0, 0, 17, 2.0f),
                control(2, 1, 12, 5.0f));
        WeaponSlot slot = slot(
                Map.of("script1", "ani1"),
                Map.of("script1", 4),
                Map.of("script1", 1.0f),
                Map.of("script1", profile));
        SourceCinematicTimeline timeline = timeline(gate,
                List.of(start(0, 10, 7)), 15, 30);

        SourceCinematicTerminalMessage.Resolution result =
                SourceCinematicTerminalMessage.resolve(timeline, slot);

        assertTrue(result.supported());
        assertEquals(List.of(new SourceCinematicTerminalMessage.Event(
                10, 0, 0, 10, "script1", "attack", "ani1",
                3, 2, 1)), result.events());
    }

    @Test
    void skippedDeclarationsSameUpdateOverwriteAndNextBoundaryAreClipped()
            throws Exception {
        SourceScriptAnimationGate gate = gate(
                action(0, 10, "repeat", "script1"),
                action(1, 20, "unreachable", "script2"),
                action(2, 30, "repeat", "script3"),
                action(3, 40, "finish", "script4"));
        WeaponSlot slot = slot(
                Map.of("script1", "ani1", "script3", "ani3",
                        "script4", "ani4"),
                Map.of("script1", 4, "script3", 4, "script4", 4),
                Map.of("script1", 1.0f, "script3", 1.0f,
                        "script4", 1.0f),
                Map.of(
                        "script1", profile("repeat", "ani1",
                                control(0, 0, 12, 5.0f)),
                        "script3", profile("repeat", "ani3",
                                control(0, 0, 12, 5.0f),
                                control(1, 1, 12, 5.0f)),
                        "script4", profile("finish", "ani4",
                                control(0, 0, 12, 5.0f))));
        SourceCinematicTimeline timeline = timeline(gate, List.of(
                start(0, 10, 5),
                start(2, 30, 5),
                start(3, 40, 7)), 15, 30);

        SourceCinematicTerminalMessage.Resolution result =
                SourceCinematicTerminalMessage.resolve(timeline, slot);

        assertTrue(result.supported());
        assertEquals(List.of(
                new SourceCinematicTerminalMessage.Event(
                        6, 1, 2, 30, "script3", "repeat", "ani3",
                        1, 0, 0),
                new SourceCinematicTerminalMessage.Event(
                        8, 2, 3, 40, "script4", "finish", "ani4",
                        1, 0, 0)), result.events());
        assertEquals(List.of(2, 3), result.events().stream()
                .map(SourceCinematicTerminalMessage.Event::actionIndex)
                .toList());
    }

    @Test
    void sessionEndAndTailDoNotInventMessageFive() {
        SourceScriptAnimationGate gate = gate(
                action(0, 10, "attack", "script1"));
        WeaponSlot slot = slot(
                Map.of("script1", "ani1"),
                Map.of("script1", 4),
                Map.of("script1", 1.0f),
                Map.of("script1", profile("attack", "ani1",
                        control(1, 0, 12, 1.0f))));
        SourceCinematicTimeline timeline = timeline(gate,
                List.of(start(0, 10, 20)), 28, 43);

        SourceCinematicTerminalMessage.Resolution result =
                SourceCinematicTerminalMessage.resolve(timeline, slot);

        assertTrue(result.supported());
        assertTrue(result.events().isEmpty());
        assertEquals(15, timeline.terminalUpdate()
                - timeline.finalAnimationEndUpdate());
    }

    @Test
    void multipleLiteralMessageFivesAreNotCollapsedToTheFirstCrossing() {
        SourceScriptAnimationGate gate = gate(
                action(0, 10, "attack", "script1"));
        WeaponSlot slot = slot(
                Map.of("script1", "ani1"),
                Map.of("script1", 4),
                Map.of("script1", 1.0f),
                Map.of("script1", profile("attack", "ani1",
                        control(0, 2, 12, 5.0f),
                        control(1, 7, 12, 5.0f))));
        SourceCinematicTimeline timeline = timeline(gate,
                List.of(start(0, 10, 4)), 12, 27);

        SourceCinematicTerminalMessage.Resolution result =
                SourceCinematicTerminalMessage.resolve(timeline, slot);

        assertTrue(result.supported());
        assertEquals(List.of(5, 6), result.events().stream()
                .map(SourceCinematicTerminalMessage.Event::sourceUpdate)
                .toList());
        assertEquals(List.of(2, 7), result.events().stream()
                .map(SourceCinematicTerminalMessage.Event::ordinal)
                .toList());
    }

    @Test
    void missingExplicitCarriersAndIdentityMismatchRemainUnsupported() {
        SourceScriptAnimationGate gate = gate(
                action(0, 10, "attack", "script1"));
        SourceCinematicTimeline timeline = timeline(gate,
                List.of(start(0, 10, 0)), 8, 23);
        SourceActionTiming.Profile exact = profile("attack", "ani1",
                control(0, 0, 12, 5.0f));

        assertReason(SourceCinematicTerminalMessage.Reason.MISSING_FRAME_COUNT,
                timeline, slot(Map.of("script1", "ani1"), Map.of(),
                        Map.of("script1", 1.0f),
                        Map.of("script1", exact)));
        assertReason(
                SourceCinematicTerminalMessage.Reason.MISSING_PLAYBACK_RATE,
                timeline, slot(Map.of("script1", "ani1"),
                        Map.of("script1", 4), Map.of(),
                        Map.of("script1", exact)));
        assertReason(
                SourceCinematicTerminalMessage.Reason.MISSING_CONTROL_PROFILE,
                timeline, slot(Map.of("script1", "ani1"),
                        Map.of("script1", 4),
                        Map.of("script1", 1.0f), Map.of()));
        assertReason(
                SourceCinematicTerminalMessage.Reason.PROFILE_IDENTITY_MISMATCH,
                timeline, slot(Map.of("script1", "ani1"),
                        Map.of("script1", 4),
                        Map.of("script1", 1.0f),
                        Map.of("script1", profile(
                                "different", "ani1"))));
    }

    @Test
    void stopDelayIsExplicitlyUnsupportedForCinematicActionOwnership() {
        SourceScriptAnimationGate gate = gate(
                action(0, 10, "attack", "script1"));
        SourceCinematicTimeline timeline = timeline(gate,
                List.of(start(0, 10, 0)), 8, 23);
        WeaponSlot slot = slot(Map.of("script1", "ani1"),
                Map.of("script1", 8), Map.of("script1", 1.0f),
                Map.of("script1", profile("attack", "ani1",
                        control(1, 0, 18, 5.0f),
                        control(3, 1, 12, 5.0f))));

        assertReason(SourceCinematicTerminalMessage.Reason
                .UNSUPPORTED_STOP_DELAY_CLOCK, timeline, slot);
    }

    @Test
    void currentPackagedMissingAndStopDelayClocksAreReportedNotGuessed()
            throws Exception {
        Fixture missing = fixture("10001");
        SourceCinematicTerminalMessage.Resolution missingResult =
                SourceCinematicTerminalMessage.resolve(
                        missing.timeline(), missing.slot());
        assertFalse(missingResult.supported());
        assertEquals(SourceCinematicTerminalMessage.Reason
                        .MISSING_CONTROL_PROFILE,
                missingResult.unsupported().reason());
        assertEquals(2, missingResult.unsupported().actionIndex());
        assertEquals("sp_melee_script3",
                missingResult.unsupported().token());

        Fixture stopped = fixture("10002");
        SourceCinematicTerminalMessage.Resolution stoppedResult =
                SourceCinematicTerminalMessage.resolve(
                        stopped.timeline(), stopped.slot());
        assertFalse(stoppedResult.supported());
        assertEquals(SourceCinematicTerminalMessage.Reason
                        .UNSUPPORTED_STOP_DELAY_CLOCK,
                stoppedResult.unsupported().reason());
        assertEquals(2, stoppedResult.unsupported().actionIndex());
        assertEquals("sp_ranged_script3",
                stoppedResult.unsupported().token());
    }

    private static void assertReason(
            SourceCinematicTerminalMessage.Reason reason,
            SourceCinematicTimeline timeline, WeaponSlot slot) {
        SourceCinematicTerminalMessage.Resolution result =
                SourceCinematicTerminalMessage.resolve(timeline, slot);
        assertFalse(result.supported());
        assertTrue(result.events().isEmpty());
        assertNotNull(result.unsupported());
        assertEquals(reason, result.unsupported().reason());
    }

    private static Fixture fixture(String unit) throws Exception {
        JsonObject weapon = JsonParser.parseString(Files.readString(
                        UNITS.resolve(unit + ".json"))).getAsJsonObject()
                .getAsJsonObject("combat").getAsJsonObject("weaponSlots")
                .getAsJsonObject("3");
        SourceScriptAnimationGate gate =
                SourceScriptAnimationGate.fromWeapon(weapon);
        Map<String, String> animations = strings(
                weapon.getAsJsonObject("animations"));
        Map<String, Integer> frames = integers(
                weapon.getAsJsonObject("sourceAnimationFrames"));
        Map<String, Float> rates = floats(
                weapon.getAsJsonObject("sourceAnimationPlaybackRate"));
        Map<String, SourceActionTiming.Profile> controls =
                new LinkedHashMap<>();
        JsonObject timelines =
                weapon.getAsJsonObject("sourceActionTimeline");
        for (SourceScriptAnimationGate.Action action : gate.actions()) {
            JsonObject carrier = timelines.getAsJsonObject(action.token());
            if (carrier == null) {
                continue;
            }
            String model = carrier.get("timelineId").getAsString()
                    .split(":", 2)[0];
            SourceActionTiming.Profile profile =
                    SourceActionControlRegistry.get(model,
                            carrier.get("bindingObsAction").getAsString(),
                            animations.get(action.token()));
            if (profile != null) {
                controls.put(action.token(), profile);
            }
        }
        WeaponSlot slot = slot(animations, frames, rates, controls);
        List<Integer> durations = gate.actions().stream()
                .map(action ->
                        ArenaTimebase.inclusiveAnimationFramesToMinecraftTicks(
                                frames.get(action.token()),
                                rates.get(action.token())))
                .toList();
        return new Fixture(SourceCinematicTimeline.resolve(
                gate, durations, 0), slot);
    }

    private static Map<String, String> strings(JsonObject object) {
        Map<String, String> result = new LinkedHashMap<>();
        object.entrySet().forEach(entry -> result.put(entry.getKey(),
                entry.getValue().getAsString()));
        return result;
    }

    private static Map<String, Integer> integers(JsonObject object) {
        Map<String, Integer> result = new LinkedHashMap<>();
        object.entrySet().forEach(entry -> result.put(entry.getKey(),
                entry.getValue().getAsInt()));
        return result;
    }

    private static Map<String, Float> floats(JsonObject object) {
        Map<String, Float> result = new LinkedHashMap<>();
        object.entrySet().forEach(entry -> result.put(entry.getKey(),
                entry.getValue().getAsFloat()));
        return result;
    }

    private static WeaponSlot slot(
            Map<String, String> animations,
            Map<String, Integer> frames,
            Map<String, Float> rates,
            Map<String, SourceActionTiming.Profile> controls) {
        return new WeaponSlot(WeaponType.RANGE, WeaponRank.C,
                1.0f, 1.0f, 0, 0, 1, animations)
                .withSourceAnimationFrames(frames)
                .withSourceAnimationPlaybackRates(rates)
                .withSourceActionControls(controls);
    }

    private static SourceCinematicTimeline timeline(
            SourceScriptAnimationGate gate,
            List<SourceCinematicTimeline.ActionStart> actions,
            int finalAnimationEndUpdate, int terminalUpdate) {
        List<Integer> ticks = new ArrayList<>();
        for (int ignored = 0; ignored < gate.actions().size(); ignored++) {
            ticks.add(1);
        }
        return new SourceCinematicTimeline(gate, List.copyOf(ticks), 0,
                List.copyOf(actions), Set.of(), terminalUpdate,
                finalAnimationEndUpdate, List.of(), List.of(), List.of());
    }

    private static SourceScriptAnimationGate gate(
            SourceScriptAnimationGate.Action... actions) {
        return new SourceScriptAnimationGate(
                "fixture", "fixture", List.of(actions));
    }

    private static SourceScriptAnimationGate.Action action(
            int index, int callPc, String action, String token) {
        return new SourceScriptAnimationGate.Action(
                index, callPc, action, token);
    }

    private static SourceCinematicTimeline.ActionStart start(
            int index, int callPc, int update) {
        return new SourceCinematicTimeline.ActionStart(index, callPc, update);
    }

    private static SourceActionTiming.Profile profile(
            String action, String animation,
            SourceActionTiming.Control... controls) {
        return new SourceActionTiming.Profile(
                "fixture", action, animation, List.of(controls));
    }

    private static SourceActionTiming.Control control(
            int frame, int ordinal, int type, float value) {
        return new SourceActionTiming.Control(
                frame, ordinal, type, value);
    }
}
