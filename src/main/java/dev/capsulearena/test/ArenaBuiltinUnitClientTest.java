package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.camera.ArenaSpecialCameraController;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.SpecialAttackFamily;
import dev.capsulearena.data.UnitDefinition;
import dev.capsulearena.data.UnitRegistry;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.neoforged.neoforge.client.event.sound.PlaySoundEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/** Built-in units (ids from 90000) on the production renderer: each one, switched onto the mounted fixture,
 * draws its own model and an animation, then fires weapon slot 1 and swings weapon slot 0 with the real attack
 * key; each action must play its own pack sound (a resolved {@link PlaySoundEvent} of the sound its first
 * release event names). The first change, from the fixture unit, is made in the same server task as a ranged
 * shot of the fixture unit, so its action is published when the unit changes: the first unit must then be drawn
 * without that playback (and without the renderer's action-domain check failing). Then each one, on the special
 * fixture of its family (a target ahead), selects its
 * special with the physical key 4 and fires it with the attack key: the cinematic camera session must start from
 * the unit's own program, run its script with camera calls and no runtime failure, and end. Third-person
 * framebuffer images of it standing, moving, shooting, swinging and in its cinematic are kept as artifacts.
 * Each unit's persona HUD must draw its fixed elements, counters and special stage while piloted; the special runs
 * on the fixture variant that leaves the target at 1 HP, so it is destroyed, and by the end the texts of the unit's
 * mount, special-used, special-hit, held-target and kill rules must have been drawn (kill: after the server's
 * notice). A unit with an ammo reset then has its ammo weapons emptied on the server: the reset must refill them
 * and its reset rules must be drawn. Last, each one is shown in the viewer's seat of the match room's results view:
 * its room catalog portrait and its persona's results badges must be drawn. Without built-in packs there is nothing
 * to draw. */
public final class ArenaBuiltinUnitClientTest {
    public static final String SCENARIO = "runtime_render_builtin_units";
    private static final int INITIAL_DRAW_LIMIT_TICKS = 200;
    private static final List<JsonObject> ARTIFACTS = new ArrayList<>();
    private static final List<UnitDefinition> UNITS = new ArrayList<>();
    private static final List<JsonObject> ROWS = new ArrayList<>();
    private static int stage, ticks, failures, generation, index, entityId;
    private static boolean done, special, results;
    /** Unit-change window: 0 not started, 1 changed during the fixture's ranged action, 2 first draw checked. */
    private static int windowState;
    /** The fixture unit's published ranged playback ANI at that change (written on the server thread). */
    private static volatile String windowPreviousAnimation;
    private static long sessionsBefore, cleanupBefore, invocationsBefore, failuresBefore;
    private static Path directory;
    private static CameraType camera;
    private static final List<String> SOUNDS = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final java.util.function.Consumer<PlaySoundEvent> LISTEN = event -> {
        if (event.getSound() != null) SOUNDS.add(event.getSound().getLocation().toString());
    };
    private static boolean listening;
    /** Persona sprites drawn while each unit was piloted (screen, world and cinematic passes). */
    private static final java.util.Map<String, java.util.Set<String>> PERSONA = new java.util.HashMap<>();
    private static long killNoticesBefore;

    private ArenaBuiltinUnitClientTest() {}
    public static List<JsonObject> artifacts() { return List.copyOf(ARTIFACTS); }

    public static void resetForBatch() {
        stage = ticks = failures = generation = index = entityId = 0; done = special = results = false; camera = null;
        windowState = 0; windowPreviousAnimation = null;
        ARTIFACTS.clear(); ROWS.clear(); UNITS.clear(); PERSONA.clear();
        UnitRegistry.getAllUnits().stream().filter(d -> d.getUnitId().matches("9\\d{4}"))
                .sorted(Comparator.comparing(UnitDefinition::getUnitId)).forEach(UNITS::add);
        directory = root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/builtin-units-") + UUID.randomUUID());
        SOUNDS.clear();
    }

    public static Integer tick() {
        if (done) return failures;
        Minecraft mc = Minecraft.getInstance();
        try {
            if (++ticks > 2400) throw new IllegalStateException("built-in unit render timeout index=" + index + " stage=" + stage);
            if (UNITS.isEmpty()) { CapsuleArena.LOGGER.info("[builtin units client] none configured"); return finish(); }
            if (!listening) { NeoForge.EVENT_BUS.addListener(LISTEN); listening = true; }
            if (stage == 0) {
                var request = new BareMetalCombatFixturePayload(UnitRegistry.effectiveDefaultUnitId(), "visual_melee_no_target");
                generation = request.generation(); PacketDistributor.sendToServer(request); stage = 1; ticks = 0; return null;
            }
            UnitEntity owner = current();
            if (owner == null || owner.getTestFixtureGeneration() != generation || !owner.hasAppliedUnitDefinition()) return null;
            if (stage == 1) {
                entityId = owner.getId(); camera = mc.options.getCameraType();
                mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT); stage = 2; ticks = 0;
            }
            if (index >= UNITS.size()) {
                if (results) return finish();
                if (special) { results = true; index = 0; stage = 30; ticks = 0; return null; }
                special = true; index = 0; stage = 10; ticks = 0; return null;
            }
            UnitDefinition definition = UNITS.get(index);
            if (definition.getUnitId().equals(owner.getUnitId())) {
                var seen = PERSONA.computeIfAbsent(definition.getUnitId(), k -> new java.util.HashSet<>());
                seen.addAll(dev.capsulearena.client.hud.ArenaPersonaHudRenderer.lastScreenSprites());
                seen.addAll(dev.capsulearena.client.hud.ArenaPersonaHudRenderer.lastWorldSprites());
                seen.addAll(dev.capsulearena.client.hud.ArenaPersonaHudRenderer.lastCinematicSprites());
            }
            if (results) return resultsStage(mc, definition);
            if (special) return specialStage(mc, owner, definition);
            if (!definition.getUnitId().equals(owner.getUnitId())) {
                boolean window = windowState == 0;
                if (window) windowState = 1;
                mc.getSingleplayerServer().execute(() -> {
                    var serverOwner = mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID()).getVehicle();
                    if (!(serverOwner instanceof UnitEntity unit)) return;
                    if (window && !definition.getUnitId().equals(unit.getUnitId())) {
                        // Unit-change window (M16): change the unit while the fixture unit's ranged action is
                        // published, in one server task, so the new UNIT_ID leaves with whatever action snapshot
                        // is current when the server next sends entity data. Press recipe of the GameTest
                        // one_tick_primary_attack_press_survives_held_snapshot_release; this task runs after the
                        // entity's tick, so the out-of-band controller tick takes the next tick number.
                        int selected = unit.getWeaponSlot();
                        unit.setWeaponSlot(1);
                        unit.setOriginalCombatControlInputs(false, false, true, 1);
                        unit.queueOriginalPrimaryAttackPress(1);
                        unit.setOriginalCombatControlInputs(false, false, false, 1);
                        unit.tickOriginalPrimaryAttackInputForGameTest(unit.tickCount + 1);
                        var published = unit.getPublishedAttackSnapshotForGameTest();
                        windowPreviousAnimation = !published.get(0).equals("IDLE") && !published.get(2).isBlank()
                                ? published.get(2) : "";
                        CapsuleArena.LOGGER.info("[builtin units client] unit-change window: fixture published {}", published);
                        unit.setWeaponSlot(selected);
                    }
                    unit.setUnitId(definition.getUnitId());
                });
                return null;
            }
            var drawnModel = UnitMeshRenderer.lastRenderedModel(entityId);
            var drawnAnimation = UnitMeshRenderer.lastRenderedAnimation(entityId);
            if (stage == 2) {
                if (drawnModel == null || !drawnModel.equals(definition.getModelLocation()) || drawnAnimation == null) {
                    if (ticks > INITIAL_DRAW_LIMIT_TICKS) {
                        throw new IllegalStateException("built-in unit not drawn: " + definition.getUnitId() + " model=" + drawnModel);
                    }
                    return null;
                }
                if (windowState == 1) {
                    String previous = windowPreviousAnimation;
                    if (previous == null || previous.isBlank())
                        throw new IllegalStateException("unit-change window: the fixture unit published no action playback");
                    if (drawnAnimation.getPath().endsWith("/" + previous + ".ani"))
                        throw new IllegalStateException("unit-change window: " + definition.getUnitId()
                                + " drew the previous unit's playback " + drawnAnimation);
                    var row = new JsonObject(); row.addProperty("label", "unit-change-window");
                    row.addProperty("unit", definition.getUnitId()); row.addProperty("previousPlayback", previous);
                    row.addProperty("firstDrawnAnimation", drawnAnimation.toString()); ROWS.add(row);
                    CapsuleArena.LOGGER.info("[builtin units client] unit-change window passed: {} first drew {} (previous playback {})",
                            definition.getUnitId(), drawnAnimation, previous);
                    windowState = 2;
                }
                if (ticks < 40) return null;
                String missingHud = missingFixedPersonaDraw(definition);
                if (missingHud != null) {
                    if (ticks > INITIAL_DRAW_LIMIT_TICKS) {
                        throw new IllegalStateException("built-in unit " + definition.getUnitId() + " " + missingHud);
                    }
                    return null;
                }
                var theme = definition.getHudTheme();
                if (theme != null && mc.getResourceManager().getResource(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                        ContentIdentity.namespace(), ("textures/"+ContentIdentity.root()+"/hud/") + theme.atlas() + ".png")).isEmpty())
                    throw new IllegalStateException("built-in unit HUD theme atlas not provided: " + theme.atlas());
                var itemTex = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                        CapsuleArena.MODID, "textures/item/mech_" + definition.getUnitId() + ".png");
                var itemModel = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                        CapsuleArena.MODID, "models/item/mech_" + definition.getUnitId() + ".json");
                if (mc.getResourceManager().getResource(itemTex).isEmpty() || mc.getResourceManager().getResource(itemModel).isEmpty())
                    throw new IllegalStateException("built-in unit item icon missing: " + itemTex + " / " + itemModel);
                var iconRow = new JsonObject(); iconRow.addProperty("label", definition.getUnitId() + "-item-icon");
                iconRow.addProperty("ok", true); ROWS.add(iconRow);
                capture(definition.getUnitId() + "-stand", drawnModel.toString(), drawnAnimation.toString());
                mc.options.keyUp.setDown(true); stage = 3; ticks = 0; return null;
            }
            if (stage == 3) {
                if (ticks < 30) return null;
                capture(definition.getUnitId() + "-move", String.valueOf(drawnModel), String.valueOf(drawnAnimation));
                if (definition.getMovementAudio() != null && definition.getMovementAudio().thruster() != null) {
                    SOUNDS.clear();
                    mc.options.keyJump.setDown(true);
                    stage = 35; ticks = 0; return null;
                }
                mc.options.keyUp.setDown(false); stage = 4; ticks = 0; return null;
            }
            if (stage == 35) {
                String expectedBoost = (ContentIdentity.namespace() + ":")
                        + dev.capsulearena.animation.obs.ObsEventProcessor.soundEventIdFromPath(
                                definition.getMovementAudio().thruster().path());
                if (!SOUNDS.contains(expectedBoost)) {
                    if (ticks > 80) throw new IllegalStateException("built-in unit " + definition.getUnitId()
                            + " boost did not play " + expectedBoost + "; heard " + SOUNDS);
                    return null;
                }
                if (ticks < 10) return null;
                capture(definition.getUnitId() + "-boost", String.valueOf(drawnModel), String.valueOf(drawnAnimation));
                var row = new JsonObject(); row.addProperty("label", definition.getUnitId() + "-boost-sound");
                row.addProperty("sound", expectedBoost); ROWS.add(row);
                mc.options.keyJump.setDown(false);
                mc.options.keyUp.setDown(false);
                stage = 4; ticks = 0; return null;
            }
            // Weapon slot 1 (rifle), then weapon slot 0 (saber): select with the physical hotbar key, fire with
            // the physical attack key, keep a frame mid-action, and wait for the action's own sound.
            if (stage == 4 || stage == 7) {
                if (ticks < 20) return null;
                int slot = stage == 4 ? 1 : 0;
                net.minecraft.client.KeyMapping.click(mc.options.keyHotbarSlots[slot].getKey());
                SOUNDS.clear(); stage++; ticks = 0; return null;
            }
            if (stage == 5 || stage == 8) {
                if (ticks < 10) return null;
                ArenaRuntimeTests.pressPrimaryAttack(4); stage++; ticks = 0; return null;
            }
            if (stage == 6 || stage == 9) {
                int slot = stage == 6 ? 1 : 0;
                if (ticks == 7) capture(definition.getUnitId() + (slot == 1 ? "-rifle" : "-saber"), String.valueOf(drawnModel), String.valueOf(drawnAnimation));
                String expected = (ContentIdentity.namespace()+":") + dev.capsulearena.animation.obs.ObsEventProcessor.soundEventIdFromPath(firstSound(definition, slot));
                if (!SOUNDS.contains(expected)) {
                    if (ticks > 100) throw new IllegalStateException("built-in unit " + definition.getUnitId() + " slot " + slot
                            + " did not play " + expected + "; heard " + SOUNDS);
                    return null;
                }
                if (ticks < 30) return null;
                var row = new JsonObject(); row.addProperty("label", definition.getUnitId() + "-slot" + slot + "-sound");
                row.addProperty("sound", expected); ROWS.add(row);
                if (stage == 6) { stage = 7; ticks = 0; return null; }
                if (definition.getAmmoReset() != null) { stage = 20; ticks = 0; return null; }
                index++; stage = 2; ticks = 0;
            }
            // The unit's ammo reset: its ammo weapons emptied on the server, the server tick refills them once the unit
            // is idle, and the persona rules that follow the reset are drawn.
            if (stage == 20) {
                if (ticks < 10) return null;
                mc.getSingleplayerServer().execute(() -> {
                    var serverOwner = mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID()).getVehicle();
                    if (serverOwner instanceof UnitEntity unit) for (int slot = 0; slot < 3; slot++) {
                        var weapon = unit.getAttackFSM().getWeaponSlot(slot);
                        while (weapon.getAmmoMax() > 0 && weapon.getAmmoCurrent() > 0) weapon.consumeAmmo();
                    }
                });
                stage = 21; ticks = 0; return null;
            }
            if (stage == 21) {
                var seen = PERSONA.getOrDefault(definition.getUnitId(), java.util.Set.of());
                boolean drawn = definition.getHudPersona() == null || definition.getHudPersona().rules().stream()
                        .filter(rule -> rule.on().equals("ammo_reset"))
                        .allMatch(rule -> rule.lines().getFirst().stream().anyMatch(seen::contains));
                if (owner.getSourceAmmoResetsUsed() < 1 || !drawn) {
                    if (ticks > 200) throw new IllegalStateException("built-in unit " + definition.getUnitId()
                            + " ammo reset not seen: used=" + owner.getSourceAmmoResetsUsed() + " rule drawn=" + drawn);
                    return null;
                }
                capture(definition.getUnitId() + "-ammo-reset", String.valueOf(drawnModel), String.valueOf(drawnAnimation));
                var row = new JsonObject(); row.addProperty("label", definition.getUnitId() + "-ammo-reset");
                row.addProperty("resetsUsed", owner.getSourceAmmoResetsUsed());
                row.addProperty("ammo", java.util.stream.IntStream.range(0, 3)
                        .mapToObj(slot -> String.valueOf(owner.getSyncedWeaponHudAmmoCurrent(slot))).toList().toString());
                row.addProperty("ticksToReset", ticks); ROWS.add(row);
                CapsuleArena.LOGGER.info("[builtin units client] {} ammo reset seen after {} ticks", definition.getUnitId(), ticks);
                index++; stage = 2; ticks = 0; return null;
            }
            return null;
        } catch (Throwable error) {
            failures++; CapsuleArena.LOGGER.error("[builtin units client] failed index={}", index, error);
            mc.options.keyUp.setDown(false);
            mc.options.keyJump.setDown(false);
            return finish();
        }
    }

    /** The unit's special on its family's fixture (target ahead, full SP): key 4 selects slot 3, the attack key
     * fires it; the camera session of the unit's slot-3 weapon must start, run script calls, and end without a
     * runtime failure. Frames 15, 40 and 65 ticks into the cinematic are kept. */
    private static Integer specialStage(Minecraft mc, UnitEntity owner, UnitDefinition definition) throws Exception {
        String id = definition.getUnitId();
        if (stage == 10) {
            boolean melee = definition.getCombatWeapon(3).getSpecialAttackFamily() == SpecialAttackFamily.SPECIAL_MELEE;
            // The target is left at 1 HP: the special destroys it and the server sends this pilot its kill notice.
            var request = new BareMetalCombatFixturePayload(id, melee ? "special_melee_finish" : "special_ranged_finish");
            killNoticesBefore = dev.capsulearena.client.hud.ArenaPersonaHudRenderer.killNotices();
            generation = request.generation(); PacketDistributor.sendToServer(request);
            sessionsBefore = ArenaSpecialCameraController.sessionStarts();
            cleanupBefore = ArenaSpecialCameraController.cleanupCount();
            invocationsBefore = ArenaSpecialCameraController.sourceScriptInvocations();
            failuresBefore = ArenaSpecialCameraController.runtimeFailureCount();
            stage = 11; ticks = 0; return null;
        }
        if (!id.equals(owner.getUnitId())) {
            if (ticks > 200) throw new IllegalStateException("built-in unit special fixture not mounted: " + id);
            return null;
        }
        if (stage == 11) {
            if (ticks < 20) return null;
            SOUNDS.clear();
            net.minecraft.client.KeyMapping.click(mc.options.keyHotbarSlots[3].getKey()); stage = 12; ticks = 0; return null;
        }
        if (stage == 12) {
            if (ticks < 10) return null;
            ArenaRuntimeTests.pressPrimaryAttack(4); stage = 13; ticks = 0; return null;
        }
        if (stage == 13) {
            if (!ArenaSpecialCameraController.active()
                    || ArenaSpecialCameraController.sessionStarts() <= sessionsBefore
                    || ArenaSpecialCameraController.lastCameraCallCount() <= 0) {
                if (ticks > 300) throw new IllegalStateException("built-in unit " + id + " special cinematic camera did not start; family="
                        + owner.getActiveSpecialAttackFamily() + " phase=" + owner.getSpecialAttackPhase());
                return null;
            }
            int weapon = definition.getCombatWeapon(3).getSourceWeaponId();
            if (ArenaSpecialCameraController.sourceWeaponId() != weapon)
                throw new IllegalStateException("built-in unit " + id + " cinematic runs weapon "
                        + ArenaSpecialCameraController.sourceWeaponId() + ", not its slot-3 weapon " + weapon);
            stage = 14; ticks = 0; return null;
        }
        if (ticks == 15 || ticks == 40 || ticks == 65) capture(id + "-special-" + ticks, String.valueOf(UnitMeshRenderer.lastRenderedModel(owner.getId())),
                String.valueOf(UnitMeshRenderer.lastRenderedAnimation(owner.getId())));
        if (ArenaSpecialCameraController.active()
                || ArenaSpecialCameraController.cleanupCount() <= cleanupBefore) {
            if (ticks > 600) throw new IllegalStateException("built-in unit " + id + " special cinematic did not end");
            return null;
        }
        long invocations = ArenaSpecialCameraController.sourceScriptInvocations() - invocationsBefore;
        long runtimeFailures = ArenaSpecialCameraController.runtimeFailureCount() - failuresBefore;
        if (invocations <= 0 || runtimeFailures != 0 || ticks < 30)
            throw new IllegalStateException("built-in unit " + id + " cinematic invocations=" + invocations + " runtimeFailures=" + runtimeFailures + " ticks=" + ticks);
        // The script actions' DELAY 1 messages: a melee contact effect on the captured target, or a ranged scene
        // missile that drew its constructor model and reached its terminal impact.
        boolean melee = definition.getCombatWeapon(3).getSpecialAttackFamily() == SpecialAttackFamily.SPECIAL_MELEE;
        var hits = dev.capsulearena.client.render.SourceCinematicTargetEffects.observations(owner.getId()).stream()
                .filter(r -> r.message == 1).toList();
        String fallbackMissileModel = dev.capsulearena.content.SourceEngineResources.get().model("standardFallbackMissile");
        long contacts = melee ? hits.stream().filter(r -> r.disposition.equals("literal-point-contact") && r.effectId >= 0).count()
                : hits.stream().filter(r -> r.branch.equals("delivery-terminal") && r.deliveryScene != null
                        && r.deliveryScene.modelPath().equals(fallbackMissileModel) && r.deliveryScene.modelDraws() > 0).count();
        if (contacts <= 0)
            throw new IllegalStateException("built-in unit " + id + " cinematic DELAY 1 contacts=" + contacts + " of " + hits.size()
                    + " " + hits.stream().map(r -> r.disposition + "/" + r.branch).distinct().toList());
        if (definition.getHudPersona() != null && !personaEventsSeen(definition)) {
            if (ticks > 120) throw new IllegalStateException("built-in unit " + id + " persona texts not drawn: missing "
                    + missingPersonaEvents(definition) + "; kill notices " + (dev.capsulearena.client.hud.ArenaPersonaHudRenderer.killNotices() - killNoticesBefore));
            return null;
        }
        String activateSound = (ContentIdentity.namespace() + ":")
                + dev.capsulearena.animation.obs.ObsEventProcessor.soundEventIdFromPath(firstSpecialActivateSound(definition));
        if (!SOUNDS.contains(activateSound))
            throw new IllegalStateException("built-in unit " + id + " special did not play " + activateSound + "; heard " + SOUNDS);
        var spRow = new JsonObject(); spRow.addProperty("label", id + "-special-activate-sound");
        spRow.addProperty("sound", activateSound); ROWS.add(spRow);
        if (definition.getHudPersona() != null) capture(id + "-persona", String.valueOf(UnitMeshRenderer.lastRenderedModel(owner.getId())),
                String.valueOf(UnitMeshRenderer.lastRenderedAnimation(owner.getId())));
        var row = new JsonObject(); row.addProperty("label", id + "-special-cinematic");
        row.addProperty("personaSprites", PERSONA.getOrDefault(id, java.util.Set.of()).size());
        row.addProperty("killNotices", dev.capsulearena.client.hud.ArenaPersonaHudRenderer.killNotices() - killNoticesBefore);
        row.addProperty("scriptInvocations", invocations); row.addProperty("cinematicTicks", ticks);
        row.addProperty("delay1Contacts", contacts); ROWS.add(row);
        CapsuleArena.LOGGER.info("[builtin units client] {} cinematic invocations={} ticks={} delay1Contacts={}", id, invocations, ticks, contacts);
        index++; stage = 10; ticks = 0; return null;
    }

    /** The match room's results view ({@link dev.capsulearena.client.hud.ArenaRoomScreen} in its results phase) with
     * the unit in the viewer's seat: the unit's room catalog portrait is drawn, and exactly its persona's results
     * badges (none for a unit without). */
    private static Integer resultsStage(Minecraft mc, UnitDefinition definition) throws Exception {
        String id = definition.getUnitId();
        int unit = Integer.parseInt(id);
        if (stage == 30) {
            if (ticks == 1) {
                mc.getSingleplayerServer().execute(() -> {
                    var serverOwner = mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID()).getVehicle();
                    if (serverOwner instanceof UnitEntity serverUnit && !id.equals(serverUnit.getUnitId())) {
                        serverUnit.setUnitId(id);
                    }
                });
            }
            if (ticks < (index == 0 ? 45 : 12)) return null;
            var viewer = mc.player.getUUID();
            var seat = new dev.capsulearena.network.RoomSnapshotPayload.Seat(viewer, unit, 1, true, 0);
            mc.setScreen(new dev.capsulearena.client.hud.ArenaRoomScreen(new dev.capsulearena.network.RoomSnapshotPayload(
                    UUID.randomUUID(), 0, UUID.randomUUID(), 1, viewer, 1, 180, 3, 1, 0, 0, List.of(seat), List.of())));
            stage = 31; ticks = 0; return null;
        }
        if (!(mc.screen instanceof dev.capsulearena.client.hud.ArenaRoomScreen screen) || screen.renderedFrames() < 3) {
            if (ticks > 100) throw new IllegalStateException("built-in unit " + id + " room results view not drawn");
            return null;
        }
        var draws = screen.lastDraws();
        boolean portrait = draws.stream().anyMatch(d -> d.widget().equals("UnitRanderBackIcon"));
        var persona = definition.getHudPersona();
        List<String> expected = persona == null ? List.of() : persona.results().stream().map(b -> "persona:" + b.sprite()).toList();
        List<String> badges = draws.stream().map(dev.capsulearena.hud.SourceUiPanel.Draw::widget).filter(w -> w.startsWith("persona:")).toList();
        if (!portrait || !badges.equals(expected))
            throw new IllegalStateException("built-in unit " + id + " results view: portrait=" + portrait + " badges=" + badges + " expected " + expected);
        capture(id + "-results", "", "");
        var row = new JsonObject(); row.addProperty("label", id + "-results-view"); row.addProperty("badges", badges.size()); ROWS.add(row);
        CapsuleArena.LOGGER.info("[builtin units client] {} results view badges={}", id, badges);
        mc.setScreen(null);
        index++; stage = 30; ticks = 0; return null;
    }

    /** Returns the first HUD draw the client still needs to observe after the unit changes. */
    private static String missingFixedPersonaDraw(UnitDefinition definition) {
        var persona = definition.getHudPersona();
        if (persona == null) return null;
        var seen = PERSONA.getOrDefault(definition.getUnitId(), java.util.Set.of());
        for (var element : persona.elements())
            if (element.sprites().stream().noneMatch(seen::contains))
                return "persona element not drawn: " + element.sprites();
        for (var counter : persona.counters())
            if (!counter.prefix().isEmpty() && !seen.contains(counter.prefix()))
                return "persona counter not drawn: " + counter.prefix();
        if (persona.stages() != null && persona.stages().sprites().stream().noneMatch(seen::contains))
            return "persona stage not drawn";
        return null;
    }

    private static final java.util.Set<String> SPECIAL_RUN_EVENTS =
            java.util.Set.of("mount", "special_used", "special_hit", "special_target", "kill");

    /** The rules a special run on the finish fixture triggers whose first line (any variant) was not drawn yet. */
    private static List<String> missingPersonaEvents(UnitDefinition definition) {
        var seen = PERSONA.getOrDefault(definition.getUnitId(), java.util.Set.of());
        List<String> missing = new ArrayList<>();
        for (var rule : definition.getHudPersona().rules())
            if (SPECIAL_RUN_EVENTS.contains(rule.on()) && rule.lines().getFirst().stream().noneMatch(seen::contains))
                missing.add(rule.on());
        return missing;
    }

    private static boolean personaEventsSeen(UnitDefinition definition) {
        return missingPersonaEvents(definition).isEmpty();
    }

    /** The sound the weapon's first ordinary token plays, from the unit's own definition. */
    private static String firstSound(UnitDefinition definition, int slot) {
        var weapon = definition.getCombatWeapons().get(slot);
        String token = slot == 1 ? "range_fire" : "stay1";
        String action = weapon.getSourceObsAction(token);
        // The model's OBS lists the action's resources; its sound is the one the action plays.
        var obs = dev.capsulearena.client.model.ArenaModelManager.getActionCarrier(definition.getModelId());
        if (obs == null || action == null) throw new IllegalStateException("no OBS action for " + definition.getUnitId() + " " + token);
        var data = obs.getAnimation(action);
        for (int i = 0; i < data.getResourceTable().size(); i++) {
            var resource = obs.getSourceResource(data, i);
            if (resource != null && resource.isSound()) return resource.path();
        }
        throw new IllegalStateException("action " + action + " plays no sound");
    }

    /** The special-activation sound on {@code atk0_cine01} (90010/90020/90030/90040). */
    private static String firstSpecialActivateSound(UnitDefinition definition) {
        var obs = dev.capsulearena.client.model.ArenaModelManager.getActionCarrier(definition.getModelId());
        var data = obs != null ? obs.getAnimation("atk0_cine01") : null;
        if (data != null) {
            for (int i = 0; i < data.getResourceTable().size(); i++) {
                var resource = obs.getSourceResource(data, i);
                if (resource != null && resource.isSound() && resource.path().toLowerCase().endsWith("0.zsd"))
                    return resource.path();
            }
        }
        throw new IllegalStateException("atk0_cine01 of " + definition.getUnitId() + " plays no special_activate sound");
    }

    private static Integer finish() {
        done = true;
        if (listening) { NeoForge.EVENT_BUS.unregister(LISTEN); listening = false; }
        var mc = Minecraft.getInstance();
        if (camera != null) mc.options.setCameraType(camera);
        mc.options.keyUp.setDown(false);
        mc.options.keyJump.setDown(false);
        try {
            Files.createDirectories(directory);
            var receipt = new JsonObject(); receipt.addProperty("schemaVersion", 1); receipt.addProperty("scenario", SCENARIO);
            receipt.addProperty("capturedAtUtc", Instant.now().toString()); receipt.addProperty("passed", failures == 0);
            receipt.addProperty("unitCount", UNITS.size());
            var rows = new com.google.gson.JsonArray(); ROWS.forEach(rows::add); receipt.add("frames", rows);
            receipt.addProperty("scope", "built-in units drawn by the production renderer from their own packs; framebuffer images for review, not pixel parity");
            Path path = directory.resolve("receipt.json");
            Files.writeString(path, new GsonBuilder().setPrettyPrinting().create().toJson(receipt) + "\n");
            artifact(path, "builtin-unit-render-receipt");
            CapsuleArena.LOGGER.info("[builtin units client] units={} frames={} failures={}", UNITS.size(), ROWS.size(), failures);
        } catch (Exception error) { failures++; CapsuleArena.LOGGER.error("built-in unit render receipt failed", error); }
        return failures;
    }

    private static void capture(String label, String model, String animation) throws Exception {
        Files.createDirectories(directory);
        try (var image = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            var path = directory.resolve(label + ".png"); image.writeToFile(path); artifact(path, "builtin-unit-framebuffer");
            var row = new JsonObject(); row.addProperty("label", label); row.addProperty("model", model); row.addProperty("animation", animation);
            row.addProperty("image", root().relativize(path).toString().replace('\\', '/')); ROWS.add(row);
        }
    }
    private static void artifact(Path path, String kind) throws Exception {
        var row = new JsonObject(); row.addProperty("kind", kind);
        row.addProperty("path", root().relativize(path).toString().replace('\\', '/'));
        row.addProperty("sha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));
        ARTIFACTS.add(row);
    }
    private static UnitEntity current() { return Minecraft.getInstance().player.getVehicle() instanceof UnitEntity g ? g : null; }
    private static Path root() { return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP, ".")).toAbsolutePath().normalize(); }
}
