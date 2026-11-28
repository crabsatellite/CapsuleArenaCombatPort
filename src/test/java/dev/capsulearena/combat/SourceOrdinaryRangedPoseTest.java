package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.capsulearena.client.animation.SourceRangedAnimationAction;
import dev.capsulearena.movement.MovementState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceOrdinaryRangedPoseTest {
    private static final Path UNITS = Path.of(
            ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units"));

    @Test void ordinaryStopDelayFactoriesKeepTheirLiteralCurrentMessageCpuPose() throws Exception {
        for (String unit : List.of("17026", "17065", "15040")) {
            var definition = JsonParser.parseString(Files.readString(UNITS.resolve(unit + ".json"))).getAsJsonObject();
            var weapon = definition.getAsJsonObject("combat").getAsJsonObject("weaponSlots").getAsJsonObject("2");
            String model = definition.get("model").getAsString();
            String animation = weapon.getAsJsonObject("animations").get("range_fire").getAsString();
            String action = weapon.getAsJsonObject("sourceActionTimeline").getAsJsonObject("range_fire")
                    .get("bindingObsAction").getAsString();
            int frames = weapon.getAsJsonObject("sourceAnimationFrames").get("range_fire").getAsInt();
            float rate = weapon.getAsJsonObject("sourceAnimationPlaybackRate").get("range_fire").getAsFloat();
            var control = SourceActionControlRegistry.get(model, action, animation);
            assertNotNull(control); assertTrue(control.hasStopDelays());
            assertTrue(SourceActionTiming.resolveSampled(control, frames, rate) == null,
                    "no-delay callers must retain their explicit refusal");
            var plan = SourceActionTiming.resolveSampled(control, frames, rate, true);
            var nodes = Arrays.stream(definition.getAsJsonObject("vfxRuntime")
                    .getAsJsonArray("sourceWeaponAttachmentNodes").get(2).getAsString().split(";"))
                    .map(String::trim).filter(v -> !v.isBlank()).toList();
            var messages = plan.messages().stream().filter(m -> m.value() == 1).toList();
            assertEquals(1, messages.size());
            var message = messages.getFirst(); assertEquals(unit.equals("15040")?20:22, message.frame());
            var sample = SourceOrdinaryRangedPose.sample(unit, model, animation,
                    weapon.get("sourceWeaponId").getAsInt(), 2, control, frames, rate, message,
                    false, nodes, 17, -1, .1f, 0, 0);
            var timings=new java.util.ArrayList<String>();
            var observed=SourceOrdinaryRangedPose.sample(unit,model,animation,
                    weapon.get("sourceWeaponId").getAsInt(),2,control,frames,rate,message,
                    false,nodes,17,-1,.1f,0,0,(stage,begin,end)->{
                        assertTrue(begin>0&&end>=begin);timings.add(stage);
                    });
            assertEquals(sample,observed,"profiling cannot change a current-message pose or source clock");
            assertEquals(List.of("clock-authentication","assets","node-context","binding",
                    "world-pose-replay","member-transforms"),timings);
            assertEquals(plan.delayedFrameAtSourceUpdates(message.sourceUpdate()), sample.sourceFrame());
            assertEquals(nodes.size(), sample.members().size());
            assertEquals(1, sample.members().size());
            assertEquals(nodes.getFirst(), sample.member(0).node());
            assertEquals(unit.equals("17065"), sample.member(0).nodeAbsent(),
                    "4494 genuinely lacks this literal source name; never invent an alias");
            if (!sample.member(0).nodeAbsent()) assertNotNull(sample.member(0).pose());
            var cursor = new SourceOwnerAxisMotionCursor(control, frames, rate);
            for (int update = 1; update <= message.sourceUpdate(); update++) cursor.advanceSourceUpdateReceipt();
            assertEquals(cursor.frame(), sample.sourceFrame());
            org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () ->
                    SourceOrdinaryRangedPose.sample(unit, model, animation,
                            weapon.get("sourceWeaponId").getAsInt(), 2, control, frames, rate,
                            new SourceActionTiming.Message(message.sourceUpdate() + 1, message.frame(), message.ordinal(), 1),
                            false, nodes, 17, -1, .1f, 0, 0));
        }
    }

    @AfterEach
    void clearBoundedAssets() {
        SourceOrdinaryRangedPose.clearCachedAssets();
        SourceActionTiming.clearCachedPlans();
    }

    @Test
    void packagedOrdinaryFactoryNodesHaveReadyCpuReleasePoses() throws Exception {
        int forms = 0;
        int weapons = 0;
        int releases = 0;
        int members = 0;
        int absent = 0;
        int memberAttempts = 0;
        int movingWeapons = 0;
        int movingReleaseSupported = 0;
        int movingReleaseRequiresLiveLowerSlot = 0;
        int movingPresentationOnly = 0;
        try (var paths = Files.list(UNITS)) {
            for (var path : paths.filter(value ->
                    value.toString().endsWith(".json")).toList()) {
                String unit = path.getFileName().toString()
                        .replace(".json", "");
                JsonObject definition = JsonParser.parseString(
                        Files.readString(path)).getAsJsonObject();
                String model = definition.get("model").getAsString();
                JsonObject runtimeAnimations = definition
                        .getAsJsonObject("runtimeResources")
                        .getAsJsonObject("animations");
                var nodeArray = definition.getAsJsonObject("vfxRuntime")
                        .getAsJsonArray("sourceWeaponAttachmentNodes");
                JsonObject slots = definition.getAsJsonObject("combat")
                        .getAsJsonObject("weaponSlots");
                boolean countedForm = false;
                for (int slot = 0; slot < 4; slot++) {
                    JsonObject weapon = slots.getAsJsonObject(
                            Integer.toString(slot));
                    if (weapon == null
                            || !List.of("range", "sniper").contains(
                                    weapon.get("type").getAsString()))
                        continue;
                    JsonObject source = weapon.getAsJsonObject(
                            "sourceRuntimeFields");
                    if (!source.get("rangedScriptFunction")
                            .getAsString().isBlank())
                        continue;
                    var nodes = Arrays.stream(nodeArray.get(slot)
                                    .getAsString().split(";", -1))
                            .map(String::trim).filter(value ->
                                    !value.isBlank()).toList();
                    if (nodes.isEmpty()) continue;
                    JsonObject timeline = weapon.getAsJsonObject(
                            "sourceActionTimeline")
                            .getAsJsonObject("range_fire");
                    if (timeline == null
                            || !timeline.get("timelineId").getAsString()
                                    .startsWith(model + ":"))
                        continue;
                    String animation = weapon.getAsJsonObject("animations")
                            .get("range_fire").getAsString();
                    var control = SourceActionControlRegistry.get(
                            model, timeline.get("bindingObsAction")
                                    .getAsString(), animation);
                    int frames = weapon.getAsJsonObject(
                            "sourceAnimationFrames")
                            .get("range_fire").getAsInt();
                    float rate = weapon.getAsJsonObject(
                            "sourceAnimationPlaybackRate")
                            .get("range_fire").getAsFloat();
                    if (control == null || frames <= 0
                            || !Float.isFinite(rate) || rate <= 0)
                        continue;
                    var plan = SourceActionTiming.resolveSampled(
                            control, frames, rate);
                    if (plan == null) continue;
                    var points = plan.messages().stream().filter(message ->
                            message.value() == 1 || message.value() == 7
                                    || message.value() == 8).toList();
                    if (points.isEmpty()) continue;
                    if (!countedForm) {
                        forms++;
                        countedForm = true;
                    }
                    weapons++;
                    boolean moving = source.get("movingShot").getAsInt() != 0;
                    if (moving) movingWeapons++;
                    var names = new java.util.ArrayList<String>();
                    for (var value : weapon.getAsJsonArray(
                            "sourceAttackActionNames"))
                        names.add(value.getAsString());
                    int sourceWeaponId =
                            weapon.get("sourceWeaponId").getAsInt();
                    for (var point : points) {
                        var wait = SourceOrdinaryRangedPose.sample(
                                unit, model, control.animation(), sourceWeaponId,
                                slot, control, frames, rate, point, false,
                                nodes, 17, -1, .1f, 0, 0);
                        assertEquals(point.sourceUpdate(), wait.sourceUpdate());
                        assertEquals(nodes.size(), wait.members().size());
                        releases++;
                        for (var member : wait.members()) {
                            memberAttempts++;
                            assertEquals(nodes.get(member.index()),
                                    member.node());
                            if (member.nodeAbsent()) absent++;
                            else {
                                members++;
                                assertNotNull(member.pose());
                                assertTrue(point.sourceUpdate()
                                        > member.precedingWorldLag());
                            }
                        }
                    }
                    if (moving) {
                        String runAction = SourceRangedAnimationAction.resolve(
                                names, MovementState.RUN, 1);
                        if (runAction != null) {
                            String runAnimation = resolvedAnimation(
                                    runtimeAnimations, runAction, "");
                            var runControl = SourceActionControlRegistry.get(
                                    model, runAction, runAnimation);
                            assertNotNull(runControl,
                                    unit + ":" + slot + ":" + runAction);
                            int runFrames =
                                    SourceActionControlRegistry
                                            .inclusiveAnimationFrames(
                                                    runAnimation);
                            var runPlan = SourceActionTiming.resolveSampled(
                                    runControl, runFrames, rate);
                            assertNotNull(runPlan);
                            var runPoints = runPlan.messages().stream()
                                    .filter(message -> message.value() == 1
                                            || message.value() == 7
                                            || message.value() == 8)
                                    .toList();
                            if (runPoints.isEmpty()) {
                                var candidates = SourceActionControlRegistry
                                        .presentationReleaseFrames(
                                                model, runAction,
                                                runAnimation);
                                assertTrue(!candidates.isEmpty(),
                                        unit + ":" + slot + ":"
                                                + runAction);
                                assertTrue(runControl.controls().isEmpty(),
                                        "presentation-only moving action "
                                                + "must not borrow standing "
                                                + "controls: " + unit + ":"
                                                + slot + ":" + runAction);
                                movingPresentationOnly++;
                                continue;
                            }
                            for (var point : runPoints) {
                            try {
                                var run = SourceOrdinaryRangedPose.sample(
                                        unit, model, runAnimation,
                                        sourceWeaponId, slot, runControl,
                                        runFrames,
                                        rate, point, true, nodes, 17, -1,
                                        .1f, 0, 0);
                                assertEquals(nodes.size(),
                                        run.members().size());
                                movingReleaseSupported++;
                            } catch (IllegalStateException unsupported) {
                                assertTrue(unsupported.getMessage().contains(
                                        "retained movement slot"), unit + ":"
                                        + slot + " " + unsupported);
                                movingReleaseRequiresLiveLowerSlot++;
                            }
                        }
                        }
                    }
                }
            }
        }
        assertTrue(forms > 0);
        assertTrue(weapons > 0);
        assertTrue(releases >= weapons);
        assertTrue(members > 0);
        assertTrue(movingWeapons > 0);
        assertTrue(movingReleaseSupported > 0);
        assertTrue(movingReleaseRequiresLiveLowerSlot > 0);
        assertTrue(movingPresentationOnly > 0);
        assertEquals(memberAttempts, members + absent);
        System.out.println("ORDINARY_CPU_RELEASE_POSE forms=" + forms
                + " weapons=" + weapons + " releases=" + releases
                + " resolvedMembers=" + members
                + " literalNodeAbsent=" + absent
                + " movingWeapons=" + movingWeapons
                + " movingReleaseSupported=" + movingReleaseSupported
                + " movingReleaseRequiresLiveLowerSlot="
                + movingReleaseRequiresLiveLowerSlot
                + " movingPresentationOnly="
                + movingPresentationOnly);
    }

    @Test
    void v2SelectedMovingActionOwnsItsDifferentAniAndMessageClock()
            throws Exception {
        JsonObject definition = JsonParser.parseString(Files.readString(
                UNITS.resolve("10056.json"))).getAsJsonObject();
        JsonObject weapon = definition.getAsJsonObject("combat")
                .getAsJsonObject("weaponSlots").getAsJsonObject("2");
        String model = definition.get("model").getAsString();
        String action = SourceRangedAnimationAction.resolve(
                weapon.getAsJsonArray("sourceAttackActionNames").asList()
                        .stream().map(value -> value.getAsString()).toList(),
                MovementState.RUN, 1);
        assertEquals("atk03_run_forward", action);
        String animation = resolvedAnimation(
                definition.getAsJsonObject("runtimeResources")
                        .getAsJsonObject("animations"),
                action, "");
        var moving = SourceActionControlRegistry.get(
                model, action, animation);
        var standing = SourceActionControlRegistry.get(
                model, "atk03_stay",
                weapon.getAsJsonObject("animations")
                        .get("range_fire").getAsString());
        assertNotNull(moving);
        assertNotNull(standing);
        assertEquals(41, SourceActionControlRegistry
                .inclusiveAnimationFrames(animation));
        assertEquals(31, weapon.getAsJsonObject("sourceAnimationFrames")
                .get("range_fire").getAsInt());
        assertTrue(!moving.controls().equals(standing.controls()));
        float rate = weapon.getAsJsonObject(
                "sourceAnimationPlaybackRate")
                .get("range_fire").getAsFloat();
        var plan = SourceActionTiming.resolveSampled(
                moving, 41, rate);
        assertEquals(List.of(1),
                plan.messages().stream()
                        .filter(message -> message.value() == 1)
                        .map(SourceActionTiming.Message::value).toList());
        assertEquals(20, plan.messages().stream()
                .filter(message -> message.value() == 1)
                .findFirst().orElseThrow().frame());
    }

    @Test
    void model1974MovingActionIsObservedEmptyAndNeverBorrowsStandingMessages()
            throws Exception {
        JsonObject definition = JsonParser.parseString(Files.readString(
                UNITS.resolve("13028.json"))).getAsJsonObject();
        JsonObject weapon = definition.getAsJsonObject("combat")
                .getAsJsonObject("weaponSlots").getAsJsonObject("2");
        String model = definition.get("model").getAsString();
        assertEquals("1974", model);
        String action = SourceRangedAnimationAction.resolve(
                weapon.getAsJsonArray("sourceAttackActionNames").asList()
                        .stream().map(value -> value.getAsString()).toList(),
                MovementState.RUN, 1);
        assertEquals("atk03_run_forward", action);
        String animation = resolvedAnimation(
                definition.getAsJsonObject("runtimeResources")
                        .getAsJsonObject("animations"),
                action, "");
        assertEquals("9793", animation);

        var moving = SourceActionControlRegistry.get(
                model, action, animation);
        var standing = SourceActionControlRegistry.get(
                model, "atk03_stay",
                weapon.getAsJsonObject("animations")
                        .get("range_fire").getAsString());
        assertNotNull(moving);
        assertNotNull(standing);
        assertTrue(moving.controls().isEmpty());
        assertEquals(List.of(5, 8, 11, 14),
                SourceActionControlRegistry.presentationReleaseFrames(
                        model, action, animation));
        assertTrue(SourceActionControlRegistry.presentationReleaseFrames(
                model, action, "9797").isEmpty(),
                "presentation candidates are fenced by exact ANI identity");

        var movingPlan = SourceActionTiming.resolveSampled(
                moving, SourceActionControlRegistry
                        .inclusiveAnimationFrames(animation), 1.0f);
        var standingPlan = SourceActionTiming.resolveSampled(
                standing, weapon.getAsJsonObject("sourceAnimationFrames")
                        .get("range_fire").getAsInt(), 1.0f);
        assertTrue(movingPlan.messages().isEmpty(),
                "FX/SOUND candidates are not native factory messages");
        assertEquals(List.of(5, 8, 11),
                standingPlan.messages().stream()
                        .filter(message -> message.value() == 1)
                        .map(SourceActionTiming.Message::frame).toList());
        assertEquals(10, movingPlan.sourceUpdateAtFrame(5));
        assertEquals(4, movingPlan.tickAtFrame(5));
    }

    private static String resolvedAnimation(JsonObject runtimeAnimations,
                                            String action,
                                            String fallback) {
        if (action == null || action.isBlank()
                || !runtimeAnimations.has(action)) return fallback;
        String path = runtimeAnimations.get(action).getAsString();
        String prefix = (ContentIdentity.namespace()+":"+ContentIdentity.root()+"/animations/");
        assertTrue(path.startsWith(prefix) && path.endsWith(".ani"), path);
        return path.substring(prefix.length(), path.length() - 4);
    }
}
