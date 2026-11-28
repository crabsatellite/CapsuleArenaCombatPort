package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SourceSameAniMeleeCorpusTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();
    private static final List<String> UNITS = List.of(
            "10020", "10051", "10118", "10233", "10241",
            "11007", "11037", "11044", "15022");

    @Test void nativeBatchCallbackIsAfterAllFieldWritesAndObserverDoesNotDriveGameplay() throws Exception {
        try (var jar = new java.util.zip.ZipFile(ROOT.resolve(
                "build/moddev/artifacts/neoforge-21.1.219-sources.jar").toFile())) {
            String nativeSource = new String(jar.getInputStream(jar.getEntry(
                    "net/minecraft/network/syncher/SynchedEntityData.java")).readAllBytes(),
                    java.nio.charset.StandardCharsets.UTF_8);
            String assign = nativeSource.substring(nativeSource.indexOf("public void assignValues("),
                    nativeSource.indexOf("private <T> void assignValue("));
            assertTrue(assign.indexOf("this.assignValue(dataitem, datavalue);")
                    < assign.indexOf("this.entity.onSyncedDataUpdated(dataitem.getAccessor());"));
            assertTrue(assign.indexOf("this.entity.onSyncedDataUpdated(dataitem.getAccessor());")
                    < assign.indexOf("this.entity.onSyncedDataUpdated(entries);"));
        }
        String entity = Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        String hook = entity.substring(entity.indexOf("public void onSyncedDataUpdated(List<"),
                entity.indexOf("public void onSyncedDataUpdated(EntityDataAccessor"));
        assertTrue(hook.indexOf("super.onSyncedDataUpdated(values);") < hook.indexOf("observeReplicatedAdmission(this, values)"));
        assertTrue(hook.contains("Boolean.getBoolean(\"capsulearena.tests.enabled\") && level().isClientSide"));
        String fixture = Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/test/ArenaSameAniMeleeClientTest.java"));
        String observer = fixture.substring(fixture.indexOf("public static void observeReplicatedAdmission("),
                fixture.indexOf("private static void validateAdmission(JsonObject"));
        for (String write : List.of("pressPrimaryAttack(", ".setPos(", "tryAttack(", "writeExternalRate(", "advanceSourceUpdateReceipt("))
            assertFalse(observer.contains(write),"admission observer mutates gameplay: "+write);
        assertTrue(observer.contains("ADMISSION_JOURNAL.size() >= 5"));
        assertTrue(observer.contains("row.deepCopy()"));
    }

    @Test void clientRegistryDeclaresEverySharedFileBindingWithoutLoadingMinecraftInThePureLane() throws Exception {
        String fixture = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/test/ArenaSameAniMeleeClientTest.java"));
        var declared = new java.util.TreeSet<String>();
        var matcher = java.util.regex.Pattern.compile("new Case\\(\"([0-9]+)\"").matcher(fixture);
        while (matcher.find()) declared.add(matcher.group(1));
        assertEquals(new java.util.TreeSet<>(UNITS), declared);
        for (String unit : UNITS) {
            if (!unit.equals("11037")) assertTrue(fixture.contains("SCENARIO + \"_" + unit + "\""), unit);
        }
        assertTrue(fixture.contains("return CASES.containsKey(value);"));
        String harness = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/test/ArenaBareMetalBatchSession.java"));
        assertTrue(harness.contains("if(ArenaSameAniMeleeClientTest.handles(scenario))ArenaSameAniMeleeClientTest.resetForBatch();"));
        assertTrue(harness.contains("if (ArenaSameAniMeleeClientTest.handles(scenario)) return ArenaSameAniMeleeClientTest.tick();"));
        assertTrue(harness.contains("if(ArenaSameAniMeleeClientTest.handles(result.scenario()))ArenaSameAniMeleeClientTest.artifacts().forEach(artifacts::add);"));
    }

    @Test void packagedSharedFileEdgesUseDistinctActionsWithoutAssumingRuntimeRateEquality() throws Exception {
        int edges = 0;
        for (String unit : UNITS) {
            JsonObject root = JsonParser.parseString(Files.readString(ROOT.resolve(
                    ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/") + unit + ".json")))
                    .getAsJsonObject();
            JsonObject slots = root.getAsJsonObject("combat")
                    .getAsJsonObject("weaponSlots");
            for (var entry : slots.entrySet()) {
                JsonObject slot = entry.getValue().getAsJsonObject();
                if (!"melee".equals(slot.get("sourceDeliveryKind").getAsString())) continue;
                JsonObject animations = slot.getAsJsonObject("animations");
                JsonObject rates = slot.getAsJsonObject("sourceAnimationPlaybackRate");
                int comboMax = slot.get("comboMax").getAsInt();
                for (int combo = 1; combo < comboMax; combo++) {
                    String from = "stay" + combo;
                    String to = "stay" + (combo + 1);
                    if (!animations.has(from) || !animations.has(to)
                            || !animations.get(from).getAsString()
                            .equals(animations.get(to).getAsString())) continue;
                    edges++;
                    assertNotEquals(slot.getAsJsonObject("sourceActionTimeline").getAsJsonObject(from).get("bindingObsAction").getAsString(),
                            slot.getAsJsonObject("sourceActionTimeline").getAsJsonObject(to).get("bindingObsAction").getAsString(),
                            "same ANI file is not the same BF0EA0 action index");
                    assertTrue(rates.get(from).getAsFloat() > 0.0f
                                    && rates.get(to).getAsFloat() > 0.0f,
                            unit + "/" + entry.getKey() + " has an invalid packaged rate");
                }
            }
        }
        assertEquals(20, edges);
    }

    @Test void sourceDerivedFramebufferBudgetsCoverEveryLiteralFiveActionWindow() throws Exception {
        Map<String, Integer> expected = Map.of(
                "10020", 111, "10051", 207, "10118", 111,
                "10233", 138, "10241", 138, "11007", 135,
                "11037", 159, "11044", 135, "15022", 207);
        Map<String, Integer> expectedPending = Map.of(
                "10020", 27, "10051", 51, "10118", 27,
                "10233", 45, "10241", 45, "11007", 51,
                "11037", 51, "11044", 51, "15022", 51);
        for (String unit : UNITS) {
            JsonObject root = JsonParser.parseString(Files.readString(ROOT.resolve(
                    ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/") + unit + ".json")))
                    .getAsJsonObject();
            String model = root.get("model").getAsString();
            JsonObject selected = null;
            for (var entry : root.getAsJsonObject("combat")
                    .getAsJsonObject("weaponSlots").entrySet()) {
                JsonObject candidate = entry.getValue().getAsJsonObject();
                if (!"melee".equals(candidate.get("sourceDeliveryKind").getAsString())
                        || candidate.get("comboMax").getAsInt() != 5) continue;
                JsonObject animations = candidate.getAsJsonObject("animations");
                boolean shared = false;
                for (int combo = 1; combo < 5; combo++)
                    shared |= animations.get("stay" + combo).getAsString()
                            .equals(animations.get("stay" + (combo + 1)).getAsString());
                if (shared) {
                    assertNull(selected, unit + " has more than one shared-file five-action fixture");
                    selected = candidate;
                }
            }
            assertNotNull(selected, unit);
            int budget = 0, pendingBudget = 0;
            for (int combo = 1; combo <= 5; combo++) {
                String token = "stay" + combo;
                String animation = selected.getAsJsonObject("animations")
                        .get(token).getAsString();
                String action = selected.getAsJsonObject("sourceActionTimeline")
                        .getAsJsonObject(token).get("bindingObsAction").getAsString();
                var profile = SourceActionControlRegistry.get(model, action, animation);
                assertNotNull(profile, unit + "/" + token);
                int frames = selected.getAsJsonObject("sourceAnimationFrames")
                        .get(token).getAsInt();
                float rate = selected.getAsJsonObject("sourceAnimationPlaybackRate")
                        .get(token).getAsFloat();
                var plan = SourceActionTiming.resolve(profile, frames, rate, true);
                assertNotNull(plan, unit + "/" + token);
                int actionBudget = 3 * (plan.durationTicks20() + 2);
                budget += actionBudget;
                pendingBudget = Math.max(pendingBudget, actionBudget);
            }
            assertEquals(expected.get(unit), budget, unit);
            assertEquals(expectedPending.get(unit), pendingBudget, unit);
        }
        assertTrue(expected.get("10051") > 180);
        assertTrue(expected.get("15022") > 180);
        String fixture = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/test/ArenaSameAniMeleeClientTest.java"));
        assertTrue(fixture.contains(
                "plan.durationTicks20()+OBSERVATION_FENCE_TICKS_PER_ACTION"));
        assertFalse(fixture.contains("FRAMES.size() >= 180"));
    }

    /** Pure adapter coverage, not nine actual client scenes or source runtime
     * rate equality. Force missing early predictions and reordered duplicate
     * producer confirmations across every packaged shared-file binding. */
    @Test void everyPackagedSameAniRawProgramRecoversItsDiscreteStreamExactlyOnce() throws Exception {
        int bindings = 0, declarations = 0, sharedFileEdges = 0;
        int rawPrograms = 0, totalMotions = 0, earlyRecovered = 0;
        for (String unit : UNITS) {
            JsonObject root = JsonParser.parseString(Files.readString(ROOT.resolve(
                    ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/") + unit + ".json"))).getAsJsonObject();
            String model = root.get("model").getAsString();
            var ledger = new SourceOwnerAxisMotionLedger();
            int generation = 0;
            for (var entry : root.getAsJsonObject("combat").getAsJsonObject("weaponSlots").entrySet()) {
                JsonObject slot = entry.getValue().getAsJsonObject();
                if (!"melee".equals(slot.get("sourceDeliveryKind").getAsString())) continue;
                JsonObject animations = slot.getAsJsonObject("animations");
                int comboMax = slot.get("comboMax").getAsInt();
                int sameAniEdges = 0;
                for (int combo = 1; combo < comboMax; combo++)
                    if (animations.get("stay" + combo).getAsString()
                            .equals(animations.get("stay" + (combo + 1)).getAsString())) sameAniEdges++;
                if (sameAniEdges == 0) continue; // unrelated weapons are not this matrix
                bindings++; declarations += comboMax; sharedFileEdges += sameAniEdges;
                String previousAction = "";
                for (int combo = 1; combo <= slot.get("comboMax").getAsInt(); combo++) {
                    String token = "stay" + combo;
                    String animation = slot.getAsJsonObject("animations").get(token).getAsString();
                    String action = slot.getAsJsonObject("sourceActionTimeline").getAsJsonObject(token)
                            .get("bindingObsAction").getAsString();
                    if (action.equals(previousAction)) continue;
                    previousAction = action;
                    generation++; rawPrograms++;
                    var profile = SourceActionControlRegistry.get(model, action, animation);
                    assertNotNull(profile, unit + "/" + token);
                    int frames = slot.getAsJsonObject("sourceAnimationFrames").get(token).getAsInt();
                    float rate = slot.getAsJsonObject("sourceAnimationPlaybackRate").get(token).getAsFloat();
                    var plan = SourceActionTiming.resolve(profile, frames, rate, true);
                    assertNotNull(plan, unit + "/" + token + " including literal STOPDELAY controls");
                    var motions = plan.motions();
                    assertEquals(motions.size(), motions.stream().map(SourceActionTiming.Motion::ordinal).distinct().count(),
                            "serialized control ordinal must be unique within the non-looping raw program");
                    var events = new java.util.ArrayList<SourceOwnerAxisMotionLedger.Event>();
                    var accepted = new java.util.ArrayList<SourceOwnerAxisMotionLedger.Event>();
                    var context = new SourceOwnerAxisMotionLedger.Context(unit, Integer.parseInt(entry.getKey()), token);
                    for (var motion : motions) {
                        var event = new SourceOwnerAxisMotionLedger.Event(generation, context, motion,
                                new SourceOwnerAxisMotionLedger.Displacement(0, 0, 0), true, -1, null);
                        events.add(event);
                        if (motion.sourceUpdate() > 3) accepted.add(ledger.predict(event));
                        else earlyRecovered++;
                    }
                    for (var event : events.reversed()) { ledger.offer(event); ledger.offer(event); }
                    accepted.addAll(ledger.drain(generation, unit));
                    assertEquals(new java.util.HashSet<>(events), new java.util.HashSet<>(accepted), unit + "/" + token);
                    assertEquals(events.size(), accepted.size(), "no duplicate position writes");
                    for (var event : events) { assertNull(ledger.predict(event)); ledger.offer(event); }
                    assertTrue(ledger.drain(generation, unit).isEmpty());
                    totalMotions += motions.size();
                }
            }
        }
        assertEquals(9, bindings);
        assertEquals(45, declarations);
        assertEquals(20, sharedFileEdges);
        assertEquals(declarations, rawPrograms,"all45 distinct action names own independent raw programs despite20 shared-file edges");
        assertTrue(totalMotions > 0 && earlyRecovered > 0);
        System.out.printf("SAME_ANI_MOTION_LEDGER units=%d rawPrograms=%d events=%d forcedEarlyRecoveries=%d actualClientScenes=0%n",
                UNITS.size(), rawPrograms, totalMotions, earlyRecovered);
    }
}
