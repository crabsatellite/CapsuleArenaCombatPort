package dev.capsulearena.data;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.capsulearena.combat.WeaponRank;
import dev.capsulearena.combat.WeaponSlot;
import dev.capsulearena.combat.WeaponType;
import dev.capsulearena.combat.SourceSwordLightTimeline;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnitSourceScriptAnimationCoverageTest {
    private static final Path UNITS = Path.of("").toAbsolutePath().resolve(
            ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units"));

    @Test
    void everyExplicitScriptFirstActionOverridesItsDifferentGdtBase() throws IOException {
        List<Path> paths;
        try (var stream = Files.list(UNITS)) {
            paths = stream.filter(path -> path.getFileName().toString().endsWith(".json"))
                    .sorted().toList();
        }
        int explicitFirstSequenceCount = 0;
        for (Path path : paths) {
            JsonObject root = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
            JsonObject combat = root.getAsJsonObject("combat");
            if (combat == null) continue;
            JsonObject slots = combat.getAsJsonObject("weaponSlots");
            if (slots == null || !slots.has("3")) continue;
            JsonObject slot = slots.getAsJsonObject("3");
            JsonObject animations = slot.getAsJsonObject("animations");
            if (animations == null) continue;

            for (String base : List.of("sp_melee", "sp_ranged", "sp_map", "sp_rush")) {
                String explicitFirst = base + "_script1";
                if (!animations.has(explicitFirst)) continue;
                explicitFirstSequenceCount++;

                Map<String, String> animationMap = new LinkedHashMap<>();
                animations.entrySet().forEach(entry ->
                        animationMap.put(entry.getKey(), entry.getValue().getAsString()));
                WeaponSlot runtimeSlot = new WeaponSlot(
                        WeaponType.MELEE, WeaponRank.C,
                        1.0f, 1.0f, 1, 1, 1, animationMap);
                List<String> sequence = runtimeSlot.getSourceScriptAnimationTokens(base);
                assertFalse(sequence.isEmpty(), path + " must publish a script sequence");
                assertEquals(explicitFirst, sequence.getFirst(),
                        path + " must not play the different GDT base before script1");
                for (int index = 0; index < sequence.size(); index++) {
                    assertEquals(base + "_script" + (index + 1), sequence.get(index),
                            path + " script steps must retain literal consecutive order");
                }
                assertTrue(!animations.has(base + "_script" + (sequence.size() + 1)),
                        path + " runtime sequence must include every generated script step");
            }
        }
        assertEquals(868, explicitFirstSequenceCount,
                "current playable corpus explicit script-first count drifted");
    }

    @Test
    void everyPackagedSwordLightTimelineParsesAndRetainsLiteralControls()
            throws IOException {
        List<Path> paths;
        try (var stream = Files.list(UNITS)) {
            paths = stream.filter(path -> path.getFileName().toString().endsWith(".json"))
                    .sorted().toList();
        }
        int timelineSlotCount = 0;
        int eventCount = 0;
        for (Path path : paths) {
            JsonObject root = JsonParser.parseString(
                    Files.readString(path)).getAsJsonObject();
            JsonObject combat = root.getAsJsonObject("combat");
            if (combat == null) continue;
            JsonObject slots = combat.getAsJsonObject("weaponSlots");
            if (slots == null) continue;
            for (var slotEntry : slots.entrySet()) {
                JsonObject weapon = slotEntry.getValue().getAsJsonObject();
                if (!weapon.has("sourceScriptSwordLightTimeline")) continue;
                JsonObject source = weapon.getAsJsonObject(
                        "sourceScriptSwordLightTimeline");
                ArrayList<SourceSwordLightTimeline.Event> events =
                        new ArrayList<>();
                for (var eventElement : source.getAsJsonArray("events")) {
                    JsonObject event = eventElement.getAsJsonObject();
                    events.add(new SourceSwordLightTimeline.Event(
                            "play".equals(event.get("operation").getAsString()),
                            SourceSwordLightTimeline.Timing.fromSource(
                                    event.get("timing").getAsString()),
                            event.get("actionIndex").getAsInt(),
                            event.get("delayTicks20").getAsInt(),
                            event.get("delayMs").getAsInt(),
                            event.get("actionCallPc").getAsInt(),
                            event.get("controlCallPc").getAsInt(),
                            event.get("sourceAction").getAsString()));
                }
                SourceSwordLightTimeline timeline = new SourceSwordLightTimeline(
                        events,
                        source.get("postSequenceHoldTicks20").getAsInt(),
                        source.get("postSequenceHoldMs").getAsInt(),
                        source.get("claimStatus").getAsString());
                timelineSlotCount++;
                eventCount += timeline.events().size();
                assertTrue(timeline.isDeclared(), path.toString());
                assertEquals(5, timeline.postSequenceHoldTicks20(),
                        path.toString());
                assertEquals(250, timeline.postSequenceHoldMs(),
                        path.toString());
            }
        }
        assertEquals(71, timelineSlotCount);
        assertEquals(168, eventCount,
                "packaged unit/weapon reuse multiplicity must be retained");
    }

    @Test
    void everyCompleteScriptSequenceRetainsItsNativeFiveTickTail()
            throws IOException {
        int completeSequenceCount = 0;
        int actionCount = 0;
        int nativeNullSequenceCount = 0;
        int nativeNullActionCount = 0;
        try (var stream = Files.list(UNITS)) {
            for (Path path : stream.filter(candidate -> candidate.getFileName()
                    .toString().endsWith(".json")).sorted().toList()) {
                JsonObject root = JsonParser.parseString(
                        Files.readString(path)).getAsJsonObject();
                JsonObject combat = root.getAsJsonObject("combat");
                if (combat == null) continue;
                JsonObject slots = combat.getAsJsonObject("weaponSlots");
                if (slots == null) continue;
                for (var slotEntry : slots.entrySet()) {
                    JsonObject slot = slotEntry.getValue().getAsJsonObject();
                    String status = slot.has("sourceScriptAnimationSequenceStatus")
                            ? slot.get("sourceScriptAnimationSequenceStatus").getAsString()
                            : "";
                    if ("source-literal-script-native-null-handle-sequence-consumed"
                            .equals(status)) {
                        JsonObject runtime = slot.getAsJsonObject(
                                "sourceScriptNativeNullRuntime");
                        assertEquals(
                                "current-client-null-handle-load-proven-cinematic-caller-open",
                                runtime.get("claimStatus").getAsString());
                        assertTrue(runtime.get("scriptContinuesAfterChangeAnim")
                                .getAsBoolean());
                        assertFalse(runtime.get("waitsForMissingAnimationDuration")
                                .getAsBoolean());
                        nativeNullSequenceCount++;
                        nativeNullActionCount += slot.getAsJsonArray(
                                "sourceScriptNullAnimationSequence").size();
                        continue;
                    }
                    if (!"source-literal-script-complete-runtime-sequence-consumed"
                            .equals(status)) continue;
                    assertTrue(slot.has("sourceScriptExecutionTimeline"),
                            path + " lost its script execution tail");
                    JsonObject timeline = slot.getAsJsonObject(
                            "sourceScriptExecutionTimeline");
                    assertEquals(250, timeline.get("postSequenceHoldMs").getAsInt());
                    assertEquals(5,
                            timeline.get("postSequenceHoldTicks20").getAsInt());
                    assertEquals(
                            slot.getAsJsonArray("sourceScriptAnimationSequence").size(),
                            timeline.getAsJsonArray("actionSequence").size());
                    completeSequenceCount++;
                    actionCount += timeline.getAsJsonArray("actionSequence").size();
                }
            }
        }
        assertEquals(869, completeSequenceCount);
        assertEquals(5409, actionCount);
        assertEquals(2, nativeNullSequenceCount);
        assertEquals(4, nativeNullActionCount);
    }
}
