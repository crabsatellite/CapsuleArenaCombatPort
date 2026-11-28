package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.combat.*;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.vfx.SourceWeaponVisibility;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

/** Natural physical-key-4 scripts in one loaded world; no direct script-event injection. */
public final class ArenaBareMetalWeaponNodesTest {
    public static final String SCENARIO = "runtime_input_weapon_nodes";
    private static final String[] FORMS = {"11004", "11009", "11001", "10013", "11021", "11070", "15109", "11020"};
    private static final int[][] WINDOWS = {{1, 4, 6, 7}, {1, 2, 4}, {1, 2, 3, 4}, {1, 2, 3, 4},
                                           {1, 2, 3, 4, 5}, {1, 2, 3}, {1, 2, 3, 4}, {1, 2, 3, 4, 5}};
    private static int unit, stage, ticks, failures, oldOwner = -1, ownerId = -1, capturedCount;
    private static long serial, fence;
    private static boolean finished, entered;
    private static boolean unit11004ChildShown;
    private static JsonObject lastDraw;
    private static JsonArray frames = new JsonArray();
    private static JsonArray unit11004ChildShowFrames=new JsonArray();
    private static JsonArray tailObservations = new JsonArray();
    private static JsonArray sameUpdateDrawTrace = new JsonArray();
    private static int tailMask;
    private static int resetEffectId = -1;
    private static long resetBaseline, selectionBaseline;
    private static final Map<Long, Integer> resetGpuSubmissions = new LinkedHashMap<>();
    private ArenaBareMetalWeaponNodesTest() {}

    public static boolean observes(UnitEntity entity) {
        var mc = Minecraft.getInstance();
        return Boolean.getBoolean("capsulearena.tests.enabled") && !finished && stage >= 2
                && SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, ""))
                && mc.player != null && entity == mc.player.getVehicle() && entity.getId() == ownerId;
    }
    public static void observe(UnitEntity entity, List<String> submitted,
                               BakedArenaModel model, SourceWeaponVisibility.Mask mask) {
        var snapshot = SourceWeaponNodeScripts.decode(entity.getSourceWeaponNodeScript());
        JsonObject row = new JsonObject();
        row.addProperty("form", entity.getUnitId()); row.addProperty("tick", entity.tickCount);
        row.addProperty("action", entity.getCombatAnimationToken());
        row.addProperty("state", entity.getSyncedAttackFsmState().name());
        row.addProperty("tailRemaining", entity.getSourceScriptPostSequenceTicksRemaining());
        row.addProperty("renderSerial", ++serial);
        row.addProperty("eventCount", snapshot == null ? 0 : snapshot.stamps().size());
        row.addProperty("selectedSlot", entity.getWeaponSlot());
        row.addProperty("actionOwnerSlot", entity.getCombatActiveSlot());
        row.addProperty("carriedSlot", Minecraft.getInstance().player.getInventory().selected);
        row.addProperty("selectionSequence", entity.getSourceWeaponSelectionSequence());
        row.add("journal", new Gson().toJsonTree(snapshot));
        JsonArray effects = new JsonArray();
        var manager = dev.capsulearena.vfx.ArenaEffectManager.getInstance();
        for (int id : manager.getEffectsForEntity(entity.getId())) {
            var effect = manager.getEffect(id);
            if (effect == null || !effect.isSourceControllerPersistent()) continue;
            JsonObject observation = new JsonObject();
            observation.addProperty("id", id);
            observation.addProperty("node", effect.getBoneName());
            observation.addProperty("path", effect.def.sourcePath);
            observation.addProperty("explicitResets", effect.getSourceExplicitResetCount());
            observation.addProperty("particles", effect.activeParticleCount());
            effects.add(observation);
        }
        row.add("globalEffects", effects);
        row.add("submittedMeshNodes", new Gson().toJsonTree(submitted));
        JsonObject flags = new JsonObject(), draws = new JsonObject();
        for (String root : List.of("SF-03", "SF-1", "BS-2", "CHAIN MINE", "BS", "SHOT GUN", "CM_25")) {
            int rootIndex = model.sourceIndex(model.getSourceNodeByExactName(root));
            if (rootIndex < 0) continue;
            flags.addProperty(root, mask.nodeVisible(rootIndex));
            List<String> children = new ArrayList<>();
            var bones = model.getAllBones();
            for (String name : submitted) {
                int index = model.sourceIndex(model.getSourceNodeByExactName(name)), remaining = bones.size();
                while (index >= 0 && remaining-- > 0) {
                    if (index == rootIndex) { children.add(name); break; }
                    index = bones.get(index).parentIdx;
                }
            }
            draws.add(root, new Gson().toJsonTree(children));
        }
        row.add("nodeFlags", flags); row.add("groupMeshDraws", draws);
        if(unit==0&&"sp_melee_script4".equals(entity.getCombatAnimationToken())
                &&flags.has("SF-03")&&!flags.get("SF-03").getAsBoolean()
                &&submitted.contains("SF-04"))unit11004ChildShown=true;
        if (entity.getUnitId().equals("11020") && row.get("state").getAsString().startsWith("SPECIAL_")) {
            JsonObject trace = new JsonObject();
            for (String key : List.of("tick", "renderSerial", "action", "eventCount", "tailRemaining"))
                trace.add(key, row.get(key).deepCopy());
            sameUpdateDrawTrace.add(trace);
        }
        lastDraw = row;
    }

    /** Called only after BufferUploader.drawWithShader on the production effect path. */
    public static void observeEffectSubmission(dev.capsulearena.vfx.ArenaEffect effect, int count) {
        if (finished || unit != 3 || effect.effectId != resetEffectId || count <= 0
                || !SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, ""))) return;
        long delta = effect.getSourceExplicitResetCount() - resetBaseline;
        if (delta > 0) resetGpuSubmissions.merge(delta, count, Integer::sum);
    }
    public static Integer tick() {
        if (finished) return failures;
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return null;
        var owner = mc.player.getVehicle() instanceof UnitEntity g ? g : null;
        if (++ticks > 450) return fail("timeout stage=" + stage + " form=" + FORMS[unit] + " draw=" + lastDraw);
        if (stage == 0) {
            oldOwner = owner == null ? -1 : owner.getId();
            PacketDistributor.sendToServer(new BareMetalCombatFixturePayload(FORMS[unit], "special_melee"));
            next(1);
        } else if (stage == 1) {
            if (owner != null && owner.getId() != oldOwner && owner.getUnitId().equals(FORMS[unit])
                    && owner.hasAppliedUnitDefinition() && owner.getSourceSp() == 30000
                    && owner.getSyncedAttackFsmState() == AttackState.IDLE
                    && mc.player.getInventory().selected == owner.getWeaponSlot()) {
                ownerId = owner.getId();
                if (mc.options.keyHotbarSlots[3].getKey().getValue() != org.lwjgl.glfw.GLFW.GLFW_KEY_4)
                    return fail("hotbar four is not physical key4");
                KeyMapping.click(mc.options.keyHotbarSlots[3].getKey()); next(2);
            }
        } else if (owner == null || owner.getId() != ownerId) {
            return fail("fixture owner changed");
        } else if (stage == 2) {
            if (ticks >= 3 && owner.getWeaponSlot() == 3 && mc.player.getInventory().selected == 3
                    && owner.getSyncedAttackFsmState() == AttackState.IDLE && serial > fence
                    && lastDraw != null && lastDraw.getAsJsonArray("submittedMeshNodes").size() > 0
                    && lastDraw.get("state").getAsString().equals("IDLE")
                    && lastDraw.get("selectedSlot").getAsInt() == 3
                    && lastDraw.get("carriedSlot").getAsInt() == 3
                    && lastDraw.get("eventCount").getAsInt() == 0) {
                if (unit == 3) {
                    var effect = beamEffect(lastDraw);
                    if (effect == null) return fail("literal beam sword Global effect missing");
                    resetEffectId = effect.get("id").getAsInt();
                    resetBaseline = effect.get("explicitResets").getAsLong();
                    selectionBaseline = lastDraw.get("selectionSequence").getAsLong();
                }
                capture("before-key4");
                ArenaRuntimeTests.pressPrimaryAttack(); next(3);
            }
        } else if (stage == 3 && lastDraw != null && serial > fence) {
            if(unit==0&&unit11004ChildShowFrames.isEmpty()&&"sp_melee_script4".equals(lastDraw.get("action").getAsString())
                    &&lastDraw.getAsJsonArray("submittedMeshNodes").asList().stream().anyMatch(v->v.getAsString().equals("SF-04"))
                    &&!lastDraw.getAsJsonObject("nodeFlags").get("SF-03").getAsBoolean())
                capture("unit11004-authored-child-show",unit11004ChildShowFrames);
            // Network data may already be SPECIAL while lastDraw is the
            // preceding idle frame. Arm completion from the same observed
            // renderer timeline, not from a newer entity snapshot.
            entered |= lastDraw.get("state").getAsString().startsWith("SPECIAL_");
            int count = lastDraw.get("eventCount").getAsInt();
            int full = WINDOWS[unit][WINDOWS[unit].length - 1];
            if (count > 0) {
                if (lastDraw.get("actionOwnerSlot").getAsInt() != 3)
                    return fail("script selected weapon replaced cinematic action owner");
                var journal = lastDraw.getAsJsonObject("journal");
                var stamps = journal.getAsJsonArray("stamps");
                int selected = stamps.get(stamps.size()-1).getAsJsonObject().get("selectedSlot").getAsInt();
                if (lastDraw.get("selectedSlot").getAsInt() != selected)
                    return fail("selected weapon/journal replication diverged");
                if (unit == 3) {
                    var effect = beamEffect(lastDraw);
                    long changed = 0;
                    for (var stamp : stamps) if (stamp.getAsJsonObject().get("selectionChanged").getAsBoolean()) changed++;
                    if (effect == null || effect.get("id").getAsInt() != resetEffectId
                            || effect.get("explicitResets").getAsLong() - resetBaseline != changed
                            || lastDraw.get("selectionSequence").getAsLong() - selectionBaseline != changed)
                        return fail("beam reset must preserve identity and exactly follow accepted selections");
                }
            }
            if (count > capturedCount) {
                int nextCount = Arrays.stream(WINDOWS[unit]).filter(n -> n > capturedCount).findFirst().orElse(-1);
                if (count != nextCount) return fail("missed ordered script render window: " + count + " expected " + nextCount);
                if ((unit == 0 && count == 4 || unit == 1 && count == 2) && !checkFlags(true))
                    return fail("script change did not reach actual renderer: " + lastDraw);
                if (unit < 2 && count == full && !checkFlags(false))
                    return fail("script return did not restore selected display group: " + lastDraw);
                if(unit==0&&count==full&&(!unit11004ChildShown||unit11004ChildShowFrames.isEmpty()))
                    return fail("unit 11004 authored child SHOW@40 must draw before final accepted selection hides +E7A");
                if (unit == 0 && count == 6) {
                    var flags = lastDraw.getAsJsonObject("nodeFlags");
                    if (flags.get("SF-03").getAsBoolean() || !flags.get("SF-1").getAsBoolean()
                            || flags.get("BS-2").getAsBoolean())
                        return fail("unit 11004 Restore must use current third slot, not special owner: " + lastDraw);
                }
                capture("script-" + count); capturedCount = count;
            }
            if (unit == 1 && count == 2) {
                int remaining = lastDraw.get("tailRemaining").getAsInt();
                if (remaining > 0 && remaining <= 5) {
                    // Literal atk0_stay03 SHOW Bipcore reveals BS before the SCP
                    // Restore deadline; its later HIDE CM_25 is independent.
                    var flags = lastDraw.getAsJsonObject("nodeFlags");
                    if (!flags.get("CHAIN MINE").getAsBoolean() || !flags.get("BS").getAsBoolean()
                            || flags.get("CM_25").getAsBoolean())
                        return fail("unit 11009 source OBS/tail flags drift: " + lastDraw);
                    if ((tailMask & (1 << remaining)) == 0) tailObservations.add(lastDraw.deepCopy());
                    tailMask |= 1 << remaining;
                }
            }
            if (entered && lastDraw.get("state").getAsString().equals("IDLE")) {
                if (capturedCount != full || (unit == 1 && ((tailMask & 0x30) == 0 || (tailMask & 0x6) == 0)))
                    return fail("natural completion missing writes/tail observations");
                if (unit == 3 && !resetGpuSubmissions.containsKey(2L))
                    return fail("reset beam effect did not return to the production GPU path while melee selected");
                if (++unit == FORMS.length) return finish();
                entered = false; capturedCount = 0; lastDraw = null; next(0);
            }
        }
        return null;
    }
    private static JsonObject beamEffect(JsonObject row) {
        for (var value : row.getAsJsonArray("globalEffects")) {
            var effect = value.getAsJsonObject();
            if (effect.has("node") && !effect.get("node").isJsonNull()
                    && effect.get("node").getAsString().equals("beam sword")
                    && effect.get("path").getAsString().replace('\\', '/').endsWith("/0228.zfx"))
                return effect;
        }
        return null;
    }
    private static boolean checkFlags(boolean changed) {
        var flags = lastDraw.getAsJsonObject("nodeFlags");
        var draws = lastDraw.getAsJsonObject("groupMeshDraws");
        String[] temporary = unit == 0 ? new String[]{"SF-03", "SF-1"} : new String[]{"CHAIN MINE"};
        for (String name : temporary) {
            if (!flags.has(name) || flags.get(name).getAsBoolean() != changed) return false;
            // SHOW SF-04@40 follows Restore SF-03 and is observed separately.
            // The final accepted ChangeWeapon at count7 then executes the
            // source +E7A recursive HIDE again. Ammo refresh does not do this.
            if (!changed && unit == 0 && name.equals("SF-03")) {
                if (!draws.getAsJsonArray(name).isEmpty())
                    return false;
                continue;
            }
            if (draws.getAsJsonArray(name).isEmpty() == changed) return false;
        }
        String normal = unit == 0 ? "BS-2" : "BS";
        return flags.has(normal) && flags.get(normal).getAsBoolean() != changed
                && (changed || !draws.getAsJsonArray(normal).isEmpty());
    }
    private static void capture(String phase) {
        capture(phase,frames);
    }
    private static void capture(String phase,JsonArray destination) {
        try {
            JsonObject row = lastDraw.deepCopy(); row.addProperty("phase", phase);
            var mc = Minecraft.getInstance();
            try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                Path path = mc.gameDirectory.toPath().resolve((ContentIdentity.researchPrefix()+"tests/weapon-nodes-") + FORMS[unit]
                        + "-" + phase + "-" + UUID.randomUUID() + ".png").toAbsolutePath().normalize();
                Files.createDirectories(path.getParent()); image.writeToFile(path);
                row.addProperty("framebuffer", path.toString());
                row.addProperty("sha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                        .digest(Files.readAllBytes(path))));
            }
            destination.add(row);
        } catch (Exception e) { failures++; CapsuleArena.LOGGER.error("weapon-node capture failed", e); }
    }
    private static Integer fail(String reason) {
        failures++; CapsuleArena.LOGGER.error("[Arena weapon nodes] FAIL {}", reason); return finish();
    }
    private static Integer finish() {
        finished = true;
        try {
            JsonObject root = new JsonObject();
            root.addProperty("capturedAtUtc", Instant.now().toString());
            root.addProperty("scenario", SCENARIO); root.addProperty("failures", failures);
            root.addProperty("physicalKey4", true); root.addProperty("directEventInjection", false);
            root.addProperty("unit11009TailMask", tailMask); root.add("frames", frames);
            root.addProperty("unit11004AuthoredChildShownBeforeFinalSelection",unit11004ChildShown);
            root.add("unit11004AuthoredChildShowFrames",unit11004ChildShowFrames);
            root.add("tailObservations", tailObservations);
            root.add("sameUpdateDrawTrace", sameUpdateDrawTrace);
            root.add("resetGpuSubmissions", new Gson().toJsonTree(resetGpuSubmissions));
            root.add("lastObservedDraw", lastDraw);
            root.addProperty("scope", "natural key4/server script/replicated writes/actual renderer; not original pixel parity");
            Path archive = Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP, "."))
                    .resolve(("run/"+ContentIdentity.researchPrefix()+"tests/weapon-node-script-") + UUID.randomUUID() + ".json");
            root.addProperty("rawEvidencePath", archive.toAbsolutePath().normalize().toString());
            String text = new GsonBuilder().setPrettyPrinting().create().toJson(root) + "\n";
            Files.createDirectories(archive.getParent()); Files.writeString(archive, text);
            Files.writeString(Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP, "."))
                    .resolve((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"weapon-node-client.json")), text);
        } catch (Exception e) { failures++; CapsuleArena.LOGGER.error("weapon-node receipt failed", e); }
        if (failures == 0) CapsuleArena.LOGGER.info(
                "[Arena weapon nodes] PASS eight natural key4 scripts forty renderer windows tailMask={} beamResetGpu={} scope=not-original-pixels",
                tailMask, resetGpuSubmissions);
        return failures;
    }
    private static void next(int value) { stage = value; ticks = 0; fence = serial; }
    public static void resetForBatch() {
        unit = stage = ticks = failures = capturedCount = tailMask = 0;
        oldOwner = ownerId = -1; serial = fence = 0; finished = entered = false;
        unit11004ChildShown=false;
        lastDraw = null; frames = new JsonArray();
        unit11004ChildShowFrames=new JsonArray();
        tailObservations = new JsonArray();
        sameUpdateDrawTrace = new JsonArray();
        resetEffectId = -1; resetBaseline = selectionBaseline = 0; resetGpuSubmissions.clear();
    }
}
