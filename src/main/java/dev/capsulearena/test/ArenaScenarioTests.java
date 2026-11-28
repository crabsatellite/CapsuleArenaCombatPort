package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import net.minecraft.client.Minecraft;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.client.render.TextureResolver;
import dev.capsulearena.data.UnitRegistry;
import dev.capsulearena.vfx.ArenaEffect;
import dev.capsulearena.vfx.ArenaEffectDef;
import dev.capsulearena.vfx.ArenaEmitterDef;
import dev.capsulearena.vfx.ZfxParser;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Runtime scenario checks for original client smoke runs.
 *
 * <p>The benchmark map and generated status files remain the source of truth.
 * This suite makes runClient exercise the same VFX and benchmark wiring that
 * static JUnit checks cover.</p>
 */
public final class ArenaScenarioTests {
    public static final String PROJECT_ROOT_PROP = "capsulearena.tests.projectRoot";
    public static final String SCENARIOS_PROP = "capsulearena.tests.scenarios";
    public static final String AUTO_LOAD_FLAT_PROP = "capsulearena.tests.autoLoadFlat";

    private static final Path ROOT = Path.of(
            System.getProperty(PROJECT_ROOT_PROP, Path.of("").toAbsolutePath().toString())
    ).toAbsolutePath().normalize();
    private static final float STANDARD_MODEL_SCALE = 0.15f;
    private static final List<String> CRITICAL_EFFECT_IDS = List.of(
            "0143", "0024", "0371", "0385", "0776", "0768");
    private static final List<Scenario> SCENARIOS = List.of(
            new Scenario(ArenaReactionJournalClientTest.SCENARIO, failures -> { failures.add("reaction MODEL journal requires actual asynchronous client/network execution");return 1; }),
            new Scenario(ArenaReactionJournalClientTest.RESPAWN, failures -> { failures.add("reaction route transition requires actual vanilla Respawn/client execution");return 1; }),
            new Scenario("runtime_vfx_zfx_feature_vector", ArenaScenarioTests::checkRuntimeVfxZfxFeatureVector),
            new Scenario("runtime_vfx_texture_coverage", ArenaScenarioTests::checkRuntimeVfxTextureCoverage),
            new Scenario("runtime_vfx_particle_scale_budget", ArenaScenarioTests::checkRuntimeVfxParticleScaleBudget),
            new Scenario("runtime_vfx_render_state_guard", ArenaScenarioTests::checkRuntimeVfxRenderStateGuard),
            new Scenario("runtime_benchmark_graph_closure", ArenaScenarioTests::checkRuntimeBenchmarkGraphClosure),
            new Scenario("runtime_input_cardinal", ArenaScenarioTests::checkRuntimeInputCardinal),
            new Scenario(ArenaBareMetalPilotInputTest.SCENARIO, failures -> {
                failures.add("pilot handoff requires asynchronous actual input/network execution"); return 1;
            }),
            new Scenario(ArenaChainPullClientTest.RIDER_SCENARIO, failures -> {
                failures.add("chain-arm drag requires asynchronous actual input/network execution"); return 1;
            }),
            new Scenario(ArenaChainPullClientTest.SCENARIO, failures -> {
                failures.add("chain-arm drag requires asynchronous actual input/network execution"); return 1;
            }),
            new Scenario(ArenaWaterSurfaceClientTest.SURFACE, failures -> {
                failures.add("the water surface requires asynchronous actual input/network execution"); return 1;
            }),
            new Scenario(ArenaWaterSurfaceClientTest.SPLASH, failures -> {
                failures.add("the water splashes require asynchronous actual input/network execution"); return 1;
            }),
            new Scenario(ArenaStopCellClientTest.SCENARIO, failures -> {
                failures.add("the stopped-terrain effect requires asynchronous actual input/network execution"); return 1;
            }),
            new Scenario(ArenaSpreadBeamClientTest.SCENARIO, failures -> {
                failures.add("the spread beams require asynchronous actual input/network execution"); return 1;
            }),
            new Scenario(ArenaWaterRunClientTest.SCENARIO, failures -> {
                failures.add("the water run requires asynchronous actual input/network execution"); return 1;
            }),
            new Scenario(ArenaUnitStanceClientTest.SCENARIO, failures -> {
                failures.add("unit stance requires actual client rendering"); return 1;
            }),
            new Scenario(ArenaMapWeaponOriginClientTest.SCENARIO, failures -> {
                failures.add("map weapon origin requires asynchronous actual input/render execution"); return 1;
            }),
            new Scenario(ArenaDownedAttackClientTest.SCENARIO, failures -> {
                failures.add("downed attack admission requires asynchronous actual input/network execution"); return 1;
            }),
            new Scenario(ArenaCreativeMechPlacementClientTest.SCENARIO, failures -> {
                failures.add("creative search and normal C2S placement require actual-client execution");return 1;
            }),
            new Scenario(ArenaBareMetalMouseTest.KEYBOARD_SCENARIO, failures -> {
                failures.add("keyboard camera requires asynchronous actual-key callback/renderer execution"); return 1;
            }),
            new Scenario(ArenaBareMetalMovementTest.STEERING_SCENARIO, failures -> {
                failures.add("steering requires exclusive asynchronous MovementTest execution");
                return 1;
            }),
            new Scenario(ArenaBareMetalMovementTest.SUBSTEPS_SCENARIO, failures -> {
                failures.add("directional_substeps requires exclusive asynchronous MovementTest execution");
                return 1;
            }),
            new Scenario(ArenaBareMetalMovementTest.ITEM_SPLIT_SCENARIO, failures -> {
                failures.add("item_split requires exclusive asynchronous MovementTest execution");
                return 1;
            }),
            new Scenario(ArenaBareMetalMovementTest.ITEM_SHORTCUT_SCENARIO, failures -> {
                failures.add("item_shortcut requires exclusive asynchronous MovementTest execution");
                return 1;
            }),
            new Scenario("runtime_input_transform", ArenaScenarioTests::checkRuntimeInputTransform),
            new Scenario(ArenaBareMetalTransformCorpusTest.SCENARIO, failures -> {
                failures.add("transform corpus requires asynchronous actual-client execution");
                return 1;
            }),
            new Scenario(ArenaTransformWindowCorpusTest.SCENARIO, failures -> {
                failures.add("full transform window requires actual world-render and real R async fixture"); return 1;
            }),
            new Scenario(ArenaGlobalLightClientTest.SCENARIO,failures->{failures.add("persistent Global light visibility requires real slot keys and effect-only actual client pixels");return 1;}),
            new Scenario("runtime_input_action_carriers", ArenaScenarioTests::checkRuntimeInputActionCarriers),
            new Scenario("runtime_input_specials", ArenaScenarioTests::checkRuntimeInputSpecials),
            new Scenario(ArenaBareMetalSpecialTest.FLIGHT_SCENARIO, ArenaScenarioTests::checkRuntimeInputSpecials),
            new Scenario(ArenaBareMetalWeaponNodesTest.SCENARIO, failures -> {
                failures.add("weapon nodes require asynchronous actual-client execution"); return 1;
            }),
            new Scenario(ArenaWeaponSelectionClientTest.SCENARIO, failures -> {
                failures.add("weapon selection requires asynchronous real-key renderer execution"); return 1;
            }),
            new Scenario(ArenaUnit11063VisibilityClientTest.SCENARIO, failures -> {
                failures.add("unit 11063 throw visibility requires natural input and complete world render"); return 1;
            }),
            new Scenario(ArenaCreateFangClientTest.SCENARIO, failures -> {
                failures.add("CreateFang requires actual input/network/world-render factories"); return 1;
            }),
            new Scenario(ArenaRangedMultiClientTest.SCENARIO, failures -> {
                failures.add("Multi requires asynchronous actual input/Lua/recipient-render/audio execution");return 1;
            }),
            new Scenario(ArenaHitWordMapClientTest.SCENARIO, failures -> {
                failures.add("map hit words require asynchronous real-key map contacts/rendering"); return 1;
            }),
            new Scenario(ArenaHitWordMapClientTest.RUSH_SCENARIO, failures -> {
                failures.add("Rush hit words require asynchronous real-key contact/rendering"); return 1;
            }),
            new Scenario(ArenaHitWordMapClientTest.RANGED_SCENARIO, failures -> {
                failures.add("ranged callback words require natural contact and actual cinematic rendering"); return 1;
            }),
            new Scenario(ArenaBareMetalFakeFunnelAudioTest.SCENARIO,
                    ArenaScenarioTests::checkRuntimeInputSpecials),
            new Scenario(ArenaObsSoundResourceClientTest.SCENARIO, failures -> {
                failures.add("sound resource lifecycle requires the asynchronous actual audio executor"); return 1;
            }),
            new Scenario(ArenaContactAudioClientTest.MATRIX_SCENARIO,failures->{failures.add("ordinary sound families require real input/network/contact/channel/framebuffer");return 1;}),
            new Scenario(ArenaMediaSoundLifecycleClientTest.SCENARIO,failures->{failures.add("media audio lifecycle requires real input, host channel terminals and actual renderer");return 1;}),
            new Scenario(ArenaType1AutoFormClientTest.SCENARIO,failures->{failures.add("Type1 automatic form needs natural input/contact/SP/special completion and actual world renderer");return 1;}),
            new Scenario(ArenaReactionTransformClientTest.HURT,failures->{failures.add("reaction interruption requires actual client renderer");return 1;}),
            new Scenario(ArenaReactionTransformClientTest.HURT_SPECIAL,failures->{failures.add("raw3 reaction requires actual client renderer and source ANI");return 1;}),
            new Scenario(ArenaReactionTransformClientTest.FALLING,failures->{failures.add("reaction interruption requires actual client renderer");return 1;}),
            new Scenario(ArenaReactionTransformClientTest.HELD,failures->{failures.add("reaction interruption requires actual client renderer");return 1;}),
            new Scenario(ArenaReactionTransformClientTest.GETUP,failures->{failures.add("reaction interruption requires actual client renderer");return 1;}),
            new Scenario(ArenaReactionTransformClientTest.WATCHDOG_FALLING,failures->{failures.add("server watchdog requires actual client S2C/opacity recovery");return 1;}),
            new Scenario(ArenaReactionTransformClientTest.WATCHDOG_HELD,failures->{failures.add("server watchdog requires actual client S2C/opacity recovery");return 1;}),
            new Scenario(ArenaCinematicFinalClientTest.MELEE,failures->{failures.add("cinematic final requires actual client input/network/renderer");return 1;}),
            new Scenario(ArenaCinematicFinalClientTest.RANGED,failures->{failures.add("cinematic final requires actual client input/network/renderer");return 1;}),
            new Scenario(ArenaContactAudioClientTest.FIRST_ELIGIBLE_SCENARIO,failures->{failures.add("first eligible input requires natural fixture/input/contact/channel timing without a decode-readiness wait");return 1;}),
            new Scenario(ArenaContactAudioClientTest.REJECTED_SCENARIO,failures->{failures.add("pending missile rejection requires natural input, actual channels, word reception and real word draw");return 1;}),
            new Scenario(ArenaContactAudioClientTest.SCENARIO, failures -> {
                failures.add("contact audio requires natural real input contacts and actual audio channels"); return 1;
            }),
            new Scenario(ArenaSameAniMeleeClientTest.SCENARIO, failures -> {
                failures.add("control1 same-ANI melee requires real keys, network, renderer/OBS clocks and framebuffer capture"); return 1;
            }),
            new Scenario(ArenaModelNormalClientTest.SCENARIO, failures -> {failures.add("model normal correction requires actual native vertex buffers, production shader and same-frame pixels");return 1;}),
            new Scenario(ArenaModelNormalClientTest.HURT_SCENARIO, failures -> {failures.add("hurt material overlay requires natural incoming damage, actual packed UV1 and same-frame production-shader pixels");return 1;}),
            new Scenario(ArenaSameAniMeleeClientTest.U10020, ArenaScenarioTests::requireSameAniClient),
            new Scenario(ArenaSameAniMeleeClientTest.U10051, ArenaScenarioTests::requireSameAniClient),
            new Scenario(ArenaSameAniMeleeClientTest.U10118, ArenaScenarioTests::requireSameAniClient),
            new Scenario(ArenaSameAniMeleeClientTest.U10233, ArenaScenarioTests::requireSameAniClient),
            new Scenario(ArenaSameAniMeleeClientTest.U10241, ArenaScenarioTests::requireSameAniClient),
            new Scenario(ArenaSameAniMeleeClientTest.U11007, ArenaScenarioTests::requireSameAniClient),
            new Scenario(ArenaSameAniMeleeClientTest.U11044, ArenaScenarioTests::requireSameAniClient),
            new Scenario(ArenaSameAniMeleeClientTest.U15022, ArenaScenarioTests::requireSameAniClient),
            new Scenario(ArenaSoundAdmissionClientTest.SCENARIO, failures -> {
                failures.add("audio admission requires actual SoundEngine rejection/IO/recovery and executor fences"); return 1;
            }),
            new Scenario(ArenaUnitDeathAudioClientTest.SCENARIO, failures -> {
                failures.add("unit death audio requires natural kill/input/source resource/actual channel/removal evidence"); return 1;
            }),
            new Scenario(ArenaCombatItemAudioClientTest.SCENARIO, failures -> {
                failures.add("item audio requires real Ctrl/release/application and actual shared-pool channels"); return 1;
            }),
            new Scenario(ArenaSameAssetFormSoundClientTest.SCENARIO, failures -> {
                failures.add("same-asset model ownership requires real R/body/audio observation"); return 1;
            }),
            new Scenario(ArenaParkedAnimationClientTest.SCENARIO, failures -> {
                failures.add("parked animation requires actual R/late return/client clocks and world frames");return 1;
            }),
            new Scenario(ArenaCinematicSelectionClientTest.SCENARIO,failures->{failures.add("conditional weapon selections require actual key4/VM journal/source renderer");return 1;}),
            new Scenario(ArenaCinematicSelectionClientTest.PLAINTEXT_UNIT_11126,failures->{failures.add("original plaintext unit 11126 requires actual key4/VM journal/source renderer");return 1;}),
            new Scenario(ArenaCinematicSelectionClientTest.PLAINTEXT_UNIT_25010,failures->{failures.add("original plaintext unit 25010 requires actual key4/VM journal/source renderer");return 1;}),
            new Scenario(ArenaCinematicSelectionClientTest.SCENE_SCALE,failures->{failures.add("original units 10013/10061/10062 scene scale requires natural key4/VM/effect draw lifecycle");return 1;}),
            new Scenario(ArenaCinematicSelectionClientTest.SCENE_DIRECTION,failures->{failures.add("original direction requires rotated natural fixture/VM/effect draw lifecycle");return 1;}),
            new Scenario(ArenaCinematicSelectionClientTest.TARGET_CONTACT,failures->{failures.add("literal cinematic hit-point effects require natural skills/actual OBS messages/GPU");return 1;}),
            new Scenario(ArenaCinematicSelectionClientTest.CONTACT_AUDIO,failures->{failures.add("positive and silent native cinematic contacts require actual 2D channels");return 1;}),
            new Scenario(ArenaCinematicSelectionClientTest.MISSING_NODES,failures->{failures.add("native missing-name bounds fallback requires natural ranged skills/full actual renderer/audio");return 1;}),
            new Scenario(ArenaCinematicSelectionClientTest.REJECTED_SELECTION,failures->{failures.add("native rejected cinematic selections require natural skills/server stamps/actual current-data contacts");return 1;}),
            new Scenario(ArenaCinematicSelectionClientTest.FRAMING,failures->{failures.add("cinematic framing requires original camera state, actual view/model geometry and full actual frame window");return 1;}),
            new Scenario(ArenaCinematicSelectionClientTest.FRAMING_PITCH,failures->{failures.add("incoming cinematic pitch requires real MouseHandler/source controller and actual view");return 1;}),
            new Scenario(ArenaCinematicSelectionClientTest.TRACE_OVERRIDE,failures->{failures.add("unit 24426 trace setter requires real animation points/selected data/actual trace geometry");return 1;}),
            new Scenario(ArenaCinematicSelectionClientTest.CALLBACK,failures->{failures.add("B6C callback body requires actual key4/network/OBS/VM/query/FX draw execution");return 1;}),
            new Scenario(ArenaEffectResourceIdentityClientTest.SCENARIO, failures -> {
                failures.add("source resource identity requires actual-client controlled dispatch/R/GPU/world frames"); return 1;
            }),
            new Scenario(ArenaLiveModelOwnerClientTest.RETRACK, failures -> {failures.add("live model re-pairing requires actual vanilla network and renderer lifetime");return 1;}),
            new Scenario(ArenaLiveModelOwnerClientTest.REBUILD, failures -> {failures.add("renderer recreation requires actual persistent model state and world frames");return 1;}),
            new Scenario(ArenaModelFrameClockClientTest.SCENARIO, failures -> {failures.add("model host-frame clock requires actual world renderer and aged-entity pressure");return 1;}),
            new Scenario(ArenaOpacityIndexClientTest.SCENARIO, failures -> {failures.add("opacity age index requires actual world renderer under controlled age/partial pressure");return 1;}),
            new Scenario(ArenaNaturalKoTransformClientTest.NATURAL, failures -> {failures.add("natural missile/KO/SP form interruption requires actual input, collision and world renderer");return 1;}),
            new Scenario(ArenaNaturalKoTransformClientTest.STALL, failures -> {failures.add("owned-server pending-KO stall requires actual asynchronous client/world execution");return 1;}),
            new Scenario(ArenaModelFadeClientTest.SCENARIO, failures -> {
                failures.add("source model fade requires natural special/controlled paired opacity/actual world frames"); return 1;
            }),
            new Scenario(ArenaModelPlayRateClientTest.SCENARIO, failures -> {
                failures.add("source PLAYRATE requires natural real-key actions/consumed-next rates/actual world frames"); return 1;
            }),
            new Scenario(ArenaActionTimingClientTest.SCENARIO, failures -> {
                failures.add("native action timing requires natural real-key cannon/scoped release/server clock/actual renderer and channel"); return 1;
            }),
            new Scenario(ArenaPrimaryBurstClientTest.SCENARIO, failures -> {
                failures.add("primary burst requires real click/held/source message ammo/actual births/renderer/channels"); return 1;
            }),
            new Scenario(ArenaAttackMembersClientTest.SCENARIO, failures -> {
                failures.add("attack members require actual exact renderer nodes/normal input and network/births/primary-only contacts/channels"); return 1;
            }),
            new Scenario(ArenaRangedLuaClientTest.MISSILES,failures->{failures.add("Lua missile factories require actual keys/renderer/network/contact/frames/audio");return 1;}),
            new Scenario(ArenaRangedLuaClientTest.PRIMARY,failures->{failures.add("Lua primary factories require actual keys/renderer/network/contact/frames/audio");return 1;}),
            new Scenario(ArenaRangedLuaClientTest.CAMERA_LIMITS,failures->{failures.add("Lua camera input limits require actual keys/renderer/network/factories/frames");return 1;}),
            new Scenario(ArenaItemActionTimingClientTest.SCENARIO, failures -> {
                failures.add("item timing requires real Ctrl/non-null literal clock/count/actual frames/channels and separate null compatibility observation");return 1;
            }),
            new Scenario(ArenaScalarItemClientTest.SCENARIO, failures -> {
                failures.add("scalar carrier requires actual Ctrl/W/R, natural expiry and real replicated/rendered phases");return 1;
            }),
            new Scenario(ArenaBareMetalSpecialTargetCameraTest.SCENARIO,
                    ArenaScenarioTests::checkRuntimeInputSpecialTargetCamera),
            new Scenario(ArenaBareMetalCurrentCinematicsTest.SCENARIO, failures -> {
                failures.add("current cinematics require asynchronous actual-client execution"); return 1;
            }),
            new Scenario("runtime_render_particle_lifecycle", ArenaScenarioTests::checkRuntimeParticleLifecycle),
            new Scenario("runtime_render_effect_clock", ArenaScenarioTests::checkRuntimeEffectClock),
            new Scenario("runtime_render_effect_parent", ArenaScenarioTests::checkRuntimeEffectParent),
            new Scenario("runtime_render_effect_opacity", ArenaScenarioTests::checkRuntimeEffectOpacity),
            new Scenario(ArenaFormServiceClientTest.WORLD, ArenaScenarioTests::checkRuntimeEffectOpacity),
            new Scenario(ArenaFormServiceClientTest.CREATIVE, ArenaScenarioTests::checkRuntimeEffectOpacity),
            new Scenario(ArenaItemReactionOpacityClientTest.HURT, ArenaScenarioTests::checkRuntimeEffectOpacity),
            new Scenario(ArenaItemReactionOpacityClientTest.KNOCKDOWN, ArenaScenarioTests::checkRuntimeEffectOpacity),
            new Scenario(ArenaStealthActivationClientTest.SCENARIO, ArenaScenarioTests::checkRuntimeEffectOpacity),
            new Scenario("runtime_render_particle_warmup", ArenaScenarioTests::checkRuntimeParticleWarmup),
            new Scenario("runtime_render_effect_detach", ArenaScenarioTests::checkRuntimeEffectDetach),
            new Scenario("runtime_render_textured_sword_light",
                    ArenaScenarioTests::checkRuntimeTexturedSwordLight),
            new Scenario("runtime_render_sword_light_construction",
                    ArenaScenarioTests::checkRuntimeSwordLightConstruction),
            new Scenario("runtime_render_boost_vfx_framebuffer",
                    ArenaScenarioTests::checkRuntimeBoostVfxFramebuffer),
            new Scenario("runtime_render_battle_hud", ArenaScenarioTests::checkRuntimeBattleHud),
            new Scenario(ArenaBareMetalHudRenderTest.SKILLS_SCENARIO, ArenaScenarioTests::checkRuntimeBattleHud),
            new Scenario(ArenaBareMetalHudRenderTest.SKILL_PROGRESS_SCENARIO, ArenaScenarioTests::checkRuntimeBattleHud),
            new Scenario(ArenaUnitSkillClientTest.SCENARIO,failures->{failures.add("unit skill activation requires actual asynchronous client input/render execution");return 1;}),
            new Scenario(ArenaUnitSkillMovementClientTest.SCENARIO,failures->{failures.add("unit skill movement requires actual asynchronous input/world execution");return 1;}),
            new Scenario(ArenaFunnelLifecycleClientTest.NORMAL,failures->{failures.add("funnel lifetime needs actual async client input/render");return 1;}),
            new Scenario(ArenaFloorAnchorClientTest.SCENARIO,failures->{failures.add("floor anchor needs actual client Space/reload/render lifecycle");return 1;}),
            new Scenario(ArenaRangedInitClientTest.SCENARIO,failures->{failures.add("ranged Init steering needs actual client input/network/render lifecycle");return 1;}),
            new Scenario(ArenaRangedInitClientTest.CONTENT_WEAPON_SCENARIO,failures->{failures.add("external weapon inputs need the real live slot, physical input, network, HUD and renderer");return 1;}),
            new Scenario(ArenaRangedInitClientTest.CONTENT_ACTOR_SCENARIO,failures->{failures.add("actor-form inputs require real birth/metadata, mounted input, movement and rendering");return 1;}),
            new Scenario(ArenaSwordLightVisibilityClientTest.SCENARIO,failures->{failures.add("sword-light visibility requires actual attack input and renderer");return 1;}),
            new Scenario(ArenaSwordLightAdmissionClientTest.SCENARIO,failures->{failures.add("sword-light frame admission needs actual renderer/readiness/loaded-byte/recovery conditions");return 1;}),
            new Scenario(ArenaSwordLightAdmissionClientTest.PARENT_PUSH_SCENARIO,failures->{failures.add("Global parent Push admission requires real client frames and retained-object recovery");return 1;}),
            new Scenario(ArenaAssetReloadClientTest.SCENARIO,failures->{failures.add("loaded asset reload needs the actual client/resource/render lifecycle");return 1;}),
            new Scenario(ArenaRangedInitClientTest.EMPTY_CONTROL_SCENARIO,failures->{failures.add("empty-control moving ranged release needs actual client input/network/render lifecycle");return 1;}),
            new Scenario(ArenaRangedInitClientTest.AIRBORNE_JUMP_SCENARIO,failures->{failures.add("airborne ranged Jump selection needs actual slot/Space/primary input, network and renderer lifecycle");return 1;}),
            new Scenario(ArenaRangedLayerBoundaryClientTest.STATIONARY,failures->{failures.add("stationary range boundary needs actual client input/network/render lifecycle");return 1;}),
            new Scenario(ArenaRangedLayerBoundaryClientTest.AIR_BOOST,failures->{failures.add("air boost range boundary needs actual client input/network/render lifecycle");return 1;}),
            new Scenario(ArenaJumpHoldClientTest.SCENARIO,failures->{failures.add("held Space cap needs actual client physics/input/network/render lifecycle");return 1;}),
            new Scenario(ArenaAttackJumpHoldClientTest.SCENARIO,failures->{failures.add("an airborne still shot's Jump hold needs actual client physics/input/network lifecycle");return 1;}),
            new Scenario(ArenaAttackJumpGroundReturnClientTest.SCENARIO,failures->{failures.add("an airborne guard's Ground return needs actual client physics/input/network lifecycle");return 1;}),
            new Scenario(ArenaReactionJumpClientTest.SCENARIO,failures->{failures.add("a mid-jump reaction needs actual client physics/input/network lifecycle");return 1;}),
            new Scenario(ArenaGroundFallClientTest.SCENARIO,failures->{failures.add("a fall off a ledge needs actual client physics/input/network lifecycle");return 1;}),
            new Scenario(ArenaAttackJumpAirLockClientTest.SCENARIO,failures->{failures.add("the air return's key lock needs actual client physics/input/network lifecycle");return 1;}),
            new Scenario(ArenaGroundPressGateClientTest.SCENARIO,failures->{failures.add("Ground's key gate needs actual client physics/input/network lifecycle");return 1;}),
            new Scenario(ArenaSpecialHurtHoverClientTest.SCENARIO,failures->{failures.add("the special victim's hover needs actual client physics/input/network lifecycle");return 1;}),
            new Scenario(ArenaFlightTerrainClientTest.SCENARIO,failures->{failures.add("flight terrain's air state needs actual client physics/input/network lifecycle");return 1;}),
            new Scenario(ArenaScopeFallJumpClockClientTest.SCENARIO,failures->{failures.add("the scope's jump clock latch needs actual client physics/input/network lifecycle");return 1;}),
            new Scenario(ArenaChargePresentationClientTest.SCENARIO,failures->{failures.add("charge presentation needs actual client input/network/render/audio");return 1;}),
            new Scenario("runtime_input_released_jump_base",failures->{failures.add("released jump needs actual client physics/input/network/render");return 1;}),
            new Scenario("runtime_input_released_jump_alternate",failures->{failures.add("alternate released jump needs actual client");return 1;}),
            new Scenario("runtime_input_released_jump_exception",failures->{failures.add("exception released jump needs actual client");return 1;}),
            new Scenario("runtime_input_released_jump_dive",failures->{failures.add("released dive needs actual client");return 1;}),
            new Scenario("runtime_input_released_jump_ship_unknown",failures->{failures.add("unknown ship admission needs actual client");return 1;}),
            new Scenario(ArenaJumpRepressClientTest.SCENARIO,failures->{failures.add("denied third Space requires actual input/physics/vehicle/render");return 1;}),
            new Scenario(ArenaJumpRepressClientTest.GAUGE_SCENARIO,failures->{failures.add("jump gauge requires actual input/control packets/server producer/renderer");return 1;}),
            new Scenario(ArenaSideThrustClientTest.SCENARIO,failures->{failures.add("native side step requires physicalQ/E, C2S/S2C, actual Move/P2 and framebuffer");return 1;}),
            new Scenario(ArenaBoostGaugeClientTest.SCENARIO,failures->{failures.add("native boost gauge requires actual doubleW/mouse, C2S/S2C, server P1 and framebuffer");return 1;}),
            new Scenario(ArenaBoostGaugeClientTest.STRAIGHT_SCENARIO,failures->{failures.add("straight boost camera requires matched actual input/Camera/renderer/native orbit evidence");return 1;}),
            new Scenario(ArenaBoostGaugeClientTest.AIR_SCENARIO,failures->{failures.add("air boost requires actual doubleW/Space/release source interleave and framebuffer");return 1;}),
            new Scenario(ArenaLocomotionClockClientTest.SCENARIO,failures->{failures.add("locomotion loop clock needs actual client input/network/render lifecycle");return 1;}),
            new Scenario(ArenaActorObsClockClientTest.DEFAULT,failures->{failures.add("actor default clock needs actual client factory/network/render");return 1;}),
            new Scenario(ArenaActorObsClockClientTest.MISSILE,failures->{failures.add("missile OBS rate needs actual client factory/network/render");return 1;}),
            new Scenario(ArenaSkillMaterialClientTest.SCENARIO,failures->{failures.add("skill material lifecycle needs actual client/network/render execution");return 1;}),
            new Scenario(ArenaSkillAttachmentClientTest.SCENARIO,failures->{failures.add("skill attachment lifecycle needs actual client/network/render execution");return 1;}),
            new Scenario(ArenaSkillFlashClientTest.SCENARIO,failures->{failures.add("skill activation flash needs actual notify/network/render execution");return 1;}),
            new Scenario(ArenaWorldSamplerClientTest.SCENARIO,failures->{failures.add("world particle sampling needs actual GPU/framebuffer execution");return 1;}),
            new Scenario(ArenaFunnelLifecycleClientTest.MULTI,failures->{failures.add("multi-pulse funnel lifetime needs actual async client input/render");return 1;}),
            new Scenario(ArenaFunnelLifecycleClientTest.UNIT_11018,failures->{failures.add("unit 11018 callback needs actual async client input/render");return 1;}),
            new Scenario(ArenaFunnelLifecycleClientTest.UNIT_11087,failures->{failures.add("unit 11087 callback needs actual async client input/render");return 1;}),
            new Scenario(ArenaFunnelLifecycleClientTest.STATIC,failures->{failures.add("static Funnel requires actual input/render");return 1;}),
            new Scenario(ArenaFunnelLifecycleClientTest.STATIC_EMPTY,failures->{failures.add("static empty-texture Funnel requires actual input/render");return 1;}),
            new Scenario(ArenaFunnelReadyClientTest.SCENARIO,failures->{failures.add("Ready reacquire needs actual async client input/render");return 1;}),
            new Scenario(ArenaFangLifecycleClientTest.FIVE,failures->{failures.add("Fang lifecycle needs actual async client input/render");return 1;}),
            new Scenario(ArenaFangLifecycleClientTest.THREE,failures->{failures.add("Fang lifecycle needs actual async client input/render");return 1;}),
            new Scenario(ArenaSplitLifecycleClientTest.SCENARIO,failures->{failures.add("split lifecycle needs actual async client input/render");return 1;}),
            new Scenario(ArenaSplitLifecycleClientTest.ALTERNATE,failures->{failures.add("alternate split lifecycle needs actual async client input/render");return 1;}),
            new Scenario(ArenaUnitModelCorpusClientTest.SCENARIO,failures->{failures.add("unit model corpus needs actual async renderer execution");return 1;}),
            new Scenario(ArenaBuiltinUnitClientTest.SCENARIO,failures->{failures.add("built-in unit render needs actual async renderer execution");return 1;}),
            new Scenario(ArenaFocusedWeaponClientTest.SCENARIO,failures->{failures.add("focused weapon edges need actual async client input");return 1;}),
            new Scenario(ArenaNamedMissileClientTest.BOOM,failures->{failures.add("named missile requires actual client input");return 1;}),
            new Scenario(ArenaNamedMissileClientTest.CHAIN,failures->{failures.add("named missile requires actual client input");return 1;}),
            new Scenario(ArenaNamedMissileClientTest.LINEAR,failures->{failures.add("named missile requires actual client input");return 1;}),
            new Scenario(ArenaNamedMissileClientTest.MISS,failures->{failures.add("named missile requires actual client input");return 1;}),
            new Scenario(ArenaSourceUiClientTest.SCENARIO, failures -> {
                failures.add("source dialogs require actual asynchronous Screen/framebuffer execution"); return 1;
            }),
            new Scenario(ArenaHangarClientTest.SCENARIO, failures -> {
                failures.add("creative hangar requires actual asynchronous key/screen/packet/framebuffer execution"); return 1;
            }),
            new Scenario(ArenaRoomClientTest.SCENARIO, failures -> {
                failures.add("public room requires asynchronous registered input/network/framebuffer execution");return 1;
            }),
            new Scenario("runtime_render_mesh_particle", ArenaScenarioTests::checkRuntimeMeshParticle),
            new Scenario(ArenaBareMetalMeshParticleTest.HEADER_SCENARIO,ArenaScenarioTests::checkRuntimeMeshParticle),
            new Scenario("runtime_render_recovered_mesh_particle", ArenaScenarioTests::checkRuntimeMeshParticle),
            new Scenario("runtime_input_melee_tracking", ArenaScenarioTests::checkRuntimeMeleeTracking),
            new Scenario(ArenaMeleeTimingClientTrace.SCENARIO, ArenaScenarioTests::checkRuntimeMeleeTracking),
            new Scenario(ArenaMeleeTimingClientTrace.REPEAT, ArenaScenarioTests::checkRuntimeMeleeTracking),
            new Scenario("runtime_input_hit_reaction", ArenaScenarioTests::checkRuntimeHitReaction),
            new Scenario(ArenaBareMetalHitReactionTest.RECOVERY_SCENARIO, ArenaScenarioTests::checkRuntimeHitReaction),
            new Scenario(ArenaBareMetalHitReactionTest.DISCRETE_SCENARIO, ArenaScenarioTests::checkRuntimeHitReaction),
            new Scenario(ArenaBareMetalHitReactionTest.REACTION_SCENARIO, ArenaScenarioTests::checkRuntimeHitReaction),
            new Scenario(ArenaBareMetalHitReactionTest.TAIL_STRAFE_SCENARIO, ArenaScenarioTests::checkRuntimeHitReaction),
            new Scenario("runtime_input_homing_missile", ArenaScenarioTests::checkRuntimeHomingMissile),
            new Scenario("runtime_input_physical_projectile", ArenaScenarioTests::checkRuntimePhysicalProjectile),
            new Scenario("runtime_input_custom_attack", ArenaScenarioTests::checkRuntimeCustomAttack),
            new Scenario("runtime_input_advanced_projectiles", ArenaScenarioTests::checkRuntimeAdvancedProjectiles),
            new Scenario("runtime_input_combat_controls", ArenaScenarioTests::checkRuntimeCombatControls),
            new Scenario(ArenaBareMetalWeaponStatusFeatureTest.SCENARIO,
                    ArenaScenarioTests::checkRuntimeWeaponStatusFeatures),
            new Scenario(ArenaBareMetalWeaponActionMotionTest.SCENARIO,
                    ArenaScenarioTests::checkRuntimeWeaponActionMotion),
            new Scenario(ArenaBareMetalWeaponActionMotionTest.UNIT_17026,ArenaScenarioTests::checkRuntimeWeaponActionMotion),
            new Scenario(ArenaBareMetalWeaponActionMotionTest.UNIT_17065,ArenaScenarioTests::checkRuntimeWeaponActionMotion),
            new Scenario(ArenaBareMetalWeaponActionMotionTest.UNIT_17079,ArenaScenarioTests::checkRuntimeWeaponActionMotion),
            new Scenario(ArenaBareMetalWeaponActionMotionTest.UNIT_23003,ArenaScenarioTests::checkRuntimeWeaponActionMotion),
            new Scenario(ArenaBareMetalWeaponActionMotionTest.CANNON,ArenaScenarioTests::checkRuntimeWeaponActionMotion),
            new Scenario(ArenaBareMetalWeaponActionMotionTest.UNIT_15040_DELAY,ArenaScenarioTests::checkRuntimeWeaponActionMotion),
            new Scenario(ArenaTextureReadinessClientTest.SCENARIO,ArenaScenarioTests::checkRuntimeTextureReadiness),
            new Scenario("runtime_input_guard_depletion", ArenaScenarioTests::checkRuntimeGuardDepletion),
            new Scenario("runtime_input_lock_on", ArenaScenarioTests::checkRuntimeLockOn),
            new Scenario("runtime_input_funnel", ArenaScenarioTests::checkRuntimeFunnel),
            new Scenario(ArenaActiveActorClientChecks.STOLEN_SCENARIO, ArenaScenarioTests::checkRuntimeFunnel),
            new Scenario(ArenaActiveActorClientChecks.RETARGET_SCENARIO, ArenaScenarioTests::checkRuntimeFunnel),
            new Scenario(ArenaActiveActorClientChecks.OBJECT_SCENARIO, ArenaScenarioTests::checkRuntimeFunnel),
            new Scenario(ArenaActiveActorClientChecks.POST_HIT_SCENARIO, ArenaScenarioTests::checkRuntimeFunnel),
            new Scenario(ArenaActiveActorClientChecks.NORMAL_FAKE_SCENARIO, ArenaScenarioTests::checkRuntimeFunnel),
            new Scenario(ArenaWeaponContactClientTest.SCENARIO, failures -> {
                failures.add("contact status requires actual asynchronous input and victim driving"); return 1;
            }),
            new Scenario(ArenaWeaponContactClientTest.CONFUSION_SCENARIO, failures -> {
                failures.add("confusion requires actual asynchronous input and victim driving"); return 1;
            }),
            new Scenario(ArenaWeaponContactClientTest.FAULT_SCENARIO, failures -> {
                failures.add("reload fault requires actual asynchronous input and victim firing"); return 1;
            }),
            new Scenario(ArenaWorldCombatClientTest.SWEEP, failures -> {
                failures.add("sweep requires actual asynchronous mouse/input/contact"); return 1;
            }),
            new Scenario(ArenaWorldCombatClientTest.MCA, failures -> {
                failures.add("MCA requires actual asynchronous input/movement/re-entry"); return 1;
            }),
            new Scenario(ArenaDestructionClientTest.SCENARIO, failures -> {
                failures.add("destruction requires actual asynchronous renderer/GUI lifecycle"); return 1;
            }),
            new Scenario(ArenaDestructionClientTest.MELEE, failures -> {
                failures.add("melee contact requires actual asynchronous C2S/input/paired renderer"); return 1;
            }),
            new Scenario("runtime_input_remote_melee", ArenaScenarioTests::checkRuntimeRemoteMelee),
            new Scenario("runtime_input_server_rush", ArenaScenarioTests::checkRuntimeServerRush),
            new Scenario(ArenaRushPulseClientTest.UNIT_15018,ArenaScenarioTests::checkRuntimeServerRush),
            new Scenario(ArenaRushPulseClientTest.UNIT_22055,ArenaScenarioTests::checkRuntimeServerRush),
            new Scenario(ArenaRushPulseClientTest.UNIT_17029,ArenaScenarioTests::checkRuntimeServerRush),
            new Scenario(ArenaRushPulseClientTest.UNIT_25011,ArenaScenarioTests::checkRuntimeServerRush),
            new Scenario("runtime_combat_unit10001_vertical_slice", ArenaScenarioTests::checkRuntimeCombatUnit10001VerticalSlice),
            new Scenario("runtime_render_unit10001_beam_no_flicker", ArenaScenarioTests::checkRuntimeRenderUnit10001BeamNoFlicker),
            new Scenario(ArenaTerrainDecalClientTest.SCENARIO, failures -> {
                failures.add(ArenaTerrainDecalClientTest.SCENARIO
                        + " requires exclusive asynchronous actual-client framebuffer execution");
                return 1;
            }));

    private ArenaScenarioTests() {
    }

    public static List<String> availableScenarioIds() {
        return java.util.stream.Stream.concat(SCENARIOS.stream().map(Scenario::id),
                ArenaDeliveryClientTest.CASES.stream().map(ArenaDeliveryClientTest.Case::scenario)).toList();
    }

    private static int checkRuntimeEffectClock(List<String> failures) {
        failures.add("runtime_render_effect_clock requires exclusive asynchronous real-client execution");
        return 1;
    }

    private static int checkRuntimeEffectParent(List<String> failures) {
        failures.add("runtime_render_effect_parent requires exclusive asynchronous real-client execution");
        return 1;
    }

    private static int checkRuntimeEffectOpacity(List<String> failures) {
        failures.add("runtime_render_effect_opacity requires exclusive asynchronous real-client execution");return 1;
    }
    private static int checkRuntimeParticleWarmup(List<String> failures){failures.add("runtime_render_particle_warmup requires exclusive asynchronous real-client execution");return 1;}
    private static int checkRuntimeEffectDetach(List<String> failures){failures.add("runtime_render_effect_detach requires exclusive asynchronous real-client execution");return 1;}

    private static int checkRuntimeWeaponStatusFeatures(List<String> failures) {
        failures.add(ArenaBareMetalWeaponStatusFeatureTest.SCENARIO
                + " requires exclusive asynchronous real-client execution");
        return 1;
    }

    private static int checkRuntimeWeaponActionMotion(List<String> failures) {
        failures.add(ArenaBareMetalWeaponActionMotionTest.SCENARIO
                + " requires exclusive asynchronous real-client execution");
        return 1;
    }
    private static int checkRuntimeTextureReadiness(List<String> failures) {
        failures.add(ArenaTextureReadinessClientTest.SCENARIO+" requires exclusive actual client texture/GPU execution");return 1;
    }

    public static int runAll() {
        List<String> selectionFailures = new ArrayList<>();
        List<Scenario> selected = selectScenarios(selectionFailures);
        String autoLoadFlat = System.getProperty(AUTO_LOAD_FLAT_PROP, "false");

        CapsuleArena.LOGGER.info("[ArenaScenarioTests] === Starting scenario checks: selected={} autoLoadFlat={} ===",
                selected.stream().map(Scenario::id).collect(Collectors.joining(",")),
                autoLoadFlat);

        int totalFailures = selectionFailures.size();
        for (String failure : selectionFailures) {
            CapsuleArena.LOGGER.error("[ArenaScenarioTests] scenario selection: {}", failure);
        }

        for (Scenario scenario : selected) {
            List<String> failures = new ArrayList<>();
            int count;
            try {
                count = scenario.check().run(failures);
            } catch (Throwable t) {
                count = 0;
                failures.add("SCENARIO CRASHED: " + t.getClass().getSimpleName() + ": " + t.getMessage());
            }

            totalFailures += failures.size();
            if (failures.isEmpty()) {
                CapsuleArena.LOGGER.info("[ArenaScenarioTests] {}: OK ({} checks)", scenario.id(), count);
            } else {
                CapsuleArena.LOGGER.error("[ArenaScenarioTests] {}: {} failure(s) out of {} checks",
                        scenario.id(), failures.size(), count);
                for (String failure : failures) {
                    CapsuleArena.LOGGER.error("[ArenaScenarioTests]   - {}", failure);
                }
            }
        }

        if (totalFailures == 0) {
            CapsuleArena.LOGGER.info("[ArenaScenarioTests] === All scenario checks PASSED ===");
        } else {
            CapsuleArena.LOGGER.error("[ArenaScenarioTests] === Scenario checks detected {} failure(s) ===",
                    totalFailures);
        }
        return totalFailures;
    }

    private static List<Scenario> selectScenarios(List<String> failures) {
        String spec = System.getProperty(SCENARIOS_PROP, "all").trim();
        if (spec.isEmpty() || "all".equalsIgnoreCase(spec) || "*".equals(spec)) {
            return SCENARIOS;
        }

        List<Scenario> selected = new ArrayList<>();
        for (String rawToken : spec.split(",")) {
            String token = rawToken.trim();
            if (token.isEmpty()) {
                continue;
            }
            List<Scenario> matched = SCENARIOS.stream()
                    .filter(scenario -> globMatches(token, scenario.id()))
                    .toList();
            if (matched.isEmpty()) {
                failures.add("scenario filter '" + token + "' matched no registered scenarios; known="
                        + String.join(",", availableScenarioIds()));
                continue;
            }
            for (Scenario scenario : matched) {
                if (!selected.contains(scenario)) {
                    selected.add(scenario);
                }
            }
        }

        if (selected.isEmpty() && failures.isEmpty()) {
            failures.add("no scenarios selected by '" + spec + "'");
        }
        return selected;
    }

    private static boolean globMatches(String glob, String value) {
        StringBuilder regex = new StringBuilder("^");
        for (int i = 0; i < glob.length(); i++) {
            char c = glob.charAt(i);
            if (c == '*') {
                regex.append(".*");
            } else if (c == '?') {
                regex.append('.');
            } else {
                regex.append(Pattern.quote(String.valueOf(c)));
            }
        }
        regex.append('$');
        return Pattern.compile(regex.toString()).matcher(value).matches();
    }

    private static int checkRuntimeVfxZfxFeatureVector(List<String> failures) throws Exception {
        ArenaEffectDef effect = parseEffect("0143");
        int count = 0;

        count++;
        if (effect.emitterCount() == 0) {
            failures.add("0143.zfx parsed with no emitters");
        }

        boolean sawSprite = false;
        boolean sawTranslucent = false;
        boolean sawTexture = false;
        for (ArenaEmitterDef emitter : effect.emitters) {
            count++;
            if (emitter.emitterType == ArenaEmitterDef.EmitterType.SPRITE) {
                sawSprite = true;
            }
            if (emitter.drawStyle == ArenaEmitterDef.DrawStyle.TRANSLUCENT) {
                sawTranslucent = true;
            }
            if (emitter.maxParticles <= 0) {
                failures.add("0143.zfx emitter has non-positive maxParticles");
            }
            if (emitter.lifetimeMax <= 0f) {
                failures.add("0143.zfx emitter has non-positive lifetimeMax");
            }
            if (emitter.fadeInEndTime < 0f || emitter.fadeOutStartTime < 0f) {
                failures.add("0143.zfx emitter has negative fade timing");
            }
            if (textureExistsForEmitter(emitter)) {
                sawTexture = true;
            }
        }

        count += 3;
        if (!sawSprite) {
            failures.add("0143.zfx must include at least one sprite emitter");
        }
        if (!sawTranslucent) {
            failures.add("0143.zfx must include a TRANSLUCENT sprite draw style");
        }
        if (!sawTexture) {
            failures.add("0143.zfx must resolve at least one committed texture");
        }
        return count;
    }

    private static int checkRuntimeVfxTextureCoverage(List<String> failures) throws Exception {
        int count = 0;
        Set<String> checkedTextures = new LinkedHashSet<>();
        for (String effectId : CRITICAL_EFFECT_IDS) {
            ArenaEffectDef effect = parseEffect(effectId);
            count++;
            if (effect.emitterCount() == 0) {
                failures.add(effectId + ".zfx parsed with no emitters");
            }
            for (ArenaEmitterDef emitter : effect.emitters) {
                String textureId = TextureResolver.extractTextureId(emitter.textureName);
                if (textureId == null) {
                    continue;
                }
                checkedTextures.add(textureId);
                count++;
                Path texture = ROOT.resolve(("content/original/assets/"+ContentIdentity.namespace()+"/textures/"+ContentIdentity.root()+"/")
                        + textureId + ".png");
                if (!Files.isRegularFile(texture)) {
                    failures.add(effectId + ".zfx texture " + emitter.textureName
                            + " resolves to missing " + textureId + ".png");
                }
            }
        }

        count++;
        if (checkedTextures.isEmpty()) {
            failures.add("critical VFX set resolved no texture ids");
        }
        return count;
    }

    private static int checkRuntimeVfxParticleScaleBudget(List<String> failures) throws Exception {
        int count = 0;
        float particleScale = ArenaEffect.particleScaleForModelScale(STANDARD_MODEL_SCALE);

        count++;
        if (Math.abs(particleScale - STANDARD_MODEL_SCALE) > 0.0001f) {
            failures.add("bone-attached ZFX must inherit the parent model scale; actual="
                    + particleScale);
        }
        count++;
        if (Math.abs(ArenaEffect.defaultParticleScale()
                - dev.capsulearena.combat.ArenaCombatSpatialAdapter.SOURCE_RANGE_RAW_TO_BLOCKS)
                > 0.0001f) {
            failures.add("standalone ZFX must use the shared source-world 1/40 adapter");
        }

        ArenaEffectDef boostTrail = parseEffect("0143");
        float boostExtent = maxSpriteSourceExtent(boostTrail) * particleScale;
        count++;
        if (Math.abs(boostExtent - 15.0f) > 0.0001f) {
            failures.add("0143.zfx attached raw extent must be 100*0.15 before OBS scale; actual="
                    + boostExtent);
        }

        for (String effectId : CRITICAL_EFFECT_IDS) {
            ArenaEffectDef effect = parseEffect(effectId);
            float extent = maxSpriteSourceExtent(effect) * particleScale;
            count++;
            if (!Float.isFinite(extent) || extent < 0.0f) {
                failures.add(effectId + ".zfx attached source extent is invalid: " + extent);
            }
        }

        String effectSource = read("src/main/java/dev/capsulearena/vfx/ArenaEffect.java");
        count += requireContains(effectSource, "STANDALONE_SOURCE_WORLD_UNIT_SCALE", failures,
                "standalone ZFX world scale must be explicit");
        count += requireContains(effectSource, "return modelScale;", failures,
                "bone-attached ZFX must use the source parent model scale directly");
        count += requireContains(effectSource, "particleScaleForModelScale(modelScale)", failures,
                "bone-attached effects must convert model scale to particle scale");
        return count;
    }

    private static int checkRuntimeVfxRenderStateGuard(List<String> failures) throws Exception {
        String renderer = read("src/main/java/dev/capsulearena/vfx/ArenaEffectRenderer.java");
        String shader = read(("content/original/assets/"+ContentIdentity.namespace()+"/shaders/core/"+ContentIdentity.root()+"_particle_alpha_test.fsh"));
        String shaderJson = read(("content/original/assets/"+ContentIdentity.namespace()+"/shaders/core/"+ContentIdentity.root()+"_particle_alpha_test.json"));

        int count = 0;
        count += requireContains(renderer, "TextureResolver.resolve(def.textureName)", failures,
                "particle renderer must resolve source texture names through TextureResolver");
        count += requireContains(renderer, "ArenaTextureManager.ensureRegisteredIfAvailable(texLoc)", failures,
                "particle renderer must skip textures that cannot be rendered as source particles");
        count += requireContains(renderer, "RenderSystem.setShaderTexture(0, texLoc)", failures,
                "particle renderer must bind the resolved particle texture");
        count += requireContains(renderer, "case TRANSLUCENT", failures,
                "particle renderer must route DrawStyle 3 explicitly");
        count += requireContains(renderer, "RenderSystem.blendEquation(GlConst.GL_FUNC_ADD);", failures,
                "particle renderer must force additive blend equation");
        count += requireContains(renderer, "org.lwjgl.opengl.GL11.GL_ONE", failures,
                "particle renderer must preserve CSpriteEmitter ONE blend factors");
        count += requireContains(shader, "fragColor = color;", failures,
                "particle shader must output original sprite color without fog");
        count += requireNotContains(shader, "linear_fog", failures,
                "particle shader must not use MC linear fog");
        count += requireNotContains(shaderJson, "Sampler2", failures,
                "particle shader json must not declare the unused lightmap sampler");
        count += requireNotContains(renderer, "textures/misc/white.png", failures,
                "particle renderer must not route through a white debug texture");
        count += requireNotContains(renderer, ("textures/"+ContentIdentity.root()+"/missing.png"), failures,
                "particle renderer must not draw the packaged missing texture");
        count += requireNotContains(renderer, "DEBUG_RENDER_TEST", failures,
                "particle renderer must not keep debug render toggles");
        return count;
    }

    private static int checkRuntimeBenchmarkGraphClosure(List<String> failures) throws Exception {
        String benchmarkMap = read((ContentIdentity.researchPrefix()+"benchmark-map/"+ContentIdentity.researchPrefix()+"benchmark-map.json"));
        String systemMap = read("framework/system-map.json");
        String buildGradle = read("build.gradle");
        String smokeScript = read("scripts/run_client_smoke.ps1");
        String clientSetup = read("src/main/java/dev/capsulearena/client/ClientSetup.java");

        int count = 0;
        count += requireContains(benchmarkMap, "runtime_vfx_zfx_feature_vector", failures,
                "benchmark map must link the runtime VFX scenario suite");
        count += requireContains(systemMap, (ContentIdentity.researchPrefix()+"runtime-tests"), failures,
                "system map must track the runClient scenario entrypoint");
        count += requireContains(buildGradle, "capsulearena.tests.scenarios", failures,
                "Gradle runClient must forward the scenario filter");
        count += requireContains(buildGradle, "capsulearena.tests.autoExit", failures,
                "Gradle runClient must forward autoExit");
        count += requireContains(smokeScript, "-ParenaScenarios=$Scenarios", failures,
                "run_client_smoke must pass the selected scenario filter to Gradle");
        count += requireContains(smokeScript, "scenarioPassed", failures,
                "run_client_smoke must require the scenario pass marker");
        count += requireContains(clientSetup, "ArenaRuntimeTests.runClientTick", failures,
                "client tick must invoke the runtime test gate when enabled");
        return count;
    }

    private static int checkRuntimeInputCardinal(List<String> failures) {
        Minecraft minecraft = requireBareMetalWorld(failures);
        if (minecraft == null) {
            return 1;
        }
        int count = 6;
        int up = minecraft.options.keyUp.getKey().getValue();
        int down = minecraft.options.keyDown.getKey().getValue();
        int left = minecraft.options.keyLeft.getKey().getValue();
        int right = minecraft.options.keyRight.getKey().getValue();
        if (up != 87) failures.add("bare-metal forward key must resolve to W(87); actual=" + up);
        if (down != 83) failures.add("bare-metal back key must resolve to S(83); actual=" + down);
        if (left != 65) failures.add("bare-metal left key must resolve to A(65); actual=" + left);
        if (right != 68) failures.add("bare-metal right key must resolve to D(68); actual=" + right);
        int transform = ClientSetup.TRANSFORM_KEY.getKey().getValue();
        if (transform != 82) failures.add("bare-metal transform key must resolve to R(82); actual=" + transform);
        failures.add("runtime_input_cardinal requires exclusive asynchronous execution through ArenaBareMetalMovementTest");
        return count + 1;
    }

    private static int checkRuntimeInputTransform(List<String> failures) {
        Minecraft minecraft = requireBareMetalWorld(failures);
        if (minecraft == null) {
            return 1;
        }
        int count = 5;
        if (ClientSetup.TRANSFORM_KEY.getKey().getValue() != 82) {
            failures.add("transform KeyMapping must use the original R key");
        }
        var unit10082Ms = UnitRegistry.getUnit("10082");
        var unit10083Ma = UnitRegistry.getUnit("10083");
        if (unit10082Ms == null || unit10083Ma == null || unit10082Ms.getTransformation() == null
                || !"10083".equals(unit10082Ms.getTransformation().getTargetUnitId())) {
            failures.add("bare-metal client must load the unit 10082 MS -> 10083 MA source edge");
        }
        if (unit10083Ma == null || unit10083Ma.getCombatWeapons().size() != 2
                || unit10083Ma.getCombatWeapon(0) == null
                || unit10083Ma.getCombatWeapon(0).getSourceWeaponId() != 42646
                || unit10083Ma.getCombatWeapon(3) == null
                || unit10083Ma.getCombatWeapon(3).getSourceWeaponId() != 43480) {
            failures.add("bare-metal client must load unit 10083's independent normal and key-4 special weapons");
        }
        failures.add("runtime_input_transform requires exclusive asynchronous execution through ArenaBareMetalTransformTest");
        return count;
    }

    private static int checkRuntimeInputActionCarriers(List<String> failures) {
        Minecraft minecraft = requireBareMetalWorld(failures);
        if (minecraft == null) return 1;
        var unit15030 = UnitRegistry.getUnit("15030");
        var unit20016 = UnitRegistry.getUnit("20016");
        if (unit15030 == null || unit15030.getCombatWeapon(0) == null
                || !"10240".equals(unit15030.getCombatWeapon(0)
                .getAnimations().get("stay4"))) {
            failures.add("unit 15030 source-action bridge ANI 10240 is unavailable");
        }
        if (unit20016 == null || unit20016.getCombatWeapon(0) == null
                || !"16714".equals(unit20016.getCombatWeapon(0)
                .getAnimations().get("stay1"))) {
            failures.add("unit 20016 source-action bridge ANI 16714 is unavailable");
        }
        failures.add("runtime_input_action_carriers requires exclusive asynchronous execution through ArenaBareMetalActionCarrierTest");
        return 3;
    }

    private static int checkRuntimeCombatUnit10001VerticalSlice(List<String> failures) {
        Minecraft minecraft = requireBareMetalWorld(failures);
        if (minecraft == null) {
            return 1;
        }
        int count = 3;
        if (UnitRegistry.getUnit("10001") == null) {
            failures.add("bare-metal client must load the source-linked unit 10001 definition");
        }
        return count;
    }

    private static int checkRuntimeInputSpecials(List<String> failures) {
        Minecraft minecraft = requireBareMetalWorld(failures);
        if (minecraft == null) return 1;
        failures.add("runtime_input_specials requires exclusive asynchronous execution through ArenaBareMetalSpecialTest");
        return 1;
    }

    private static int checkRuntimeInputSpecialTargetCamera(List<String> failures) {
        Minecraft minecraft=requireBareMetalWorld(failures);if(minecraft==null)return 1;
        failures.add(ArenaBareMetalSpecialTargetCameraTest.SCENARIO
                +" requires asynchronous execution through ArenaBareMetalSpecialTargetCameraTest");
        return 1;
    }

    private static int checkRuntimeParticleLifecycle(List<String> failures) {
        Minecraft minecraft = requireBareMetalWorld(failures);
        if (minecraft == null) return 1;
        failures.add("runtime_render_particle_lifecycle requires exclusive asynchronous execution through ArenaBareMetalVfxLifecycleTest");
        return 1;
    }

    private static int checkRuntimeTexturedSwordLight(List<String> failures) {
        Minecraft minecraft = requireBareMetalWorld(failures);
        if (minecraft == null) return 1;
        failures.add(ArenaBareMetalTexturedSwordLightTest.SCENARIO
                + " requires exclusive asynchronous execution through "
                + "ArenaBareMetalTexturedSwordLightTest");
        return 1;
    }

    private static int checkRuntimeSwordLightConstruction(List<String> failures) {
        failures.add(ArenaBareMetalSwordLightConstructionTest.SCENARIO
                + " requires exclusive asynchronous execution through ArenaBareMetalSwordLightConstructionTest");
        return 1;
    }

    private static int checkRuntimeBoostVfxFramebuffer(List<String> failures) {
        Minecraft minecraft = requireBareMetalWorld(failures);
        if (minecraft == null) return 1;
        failures.add(ArenaBareMetalBoostVfxFramebufferTest.SCENARIO
                + " requires exclusive asynchronous execution through "
                + "ArenaBareMetalBoostVfxFramebufferTest");
        return 1;
    }

    private static int checkRuntimeBattleHud(List<String> failures) {
        Minecraft minecraft = requireBareMetalWorld(failures);
        if (minecraft == null) return 1;
        failures.add("runtime_render_battle_hud requires exclusive asynchronous execution through ArenaBareMetalHudRenderTest");
        return 1;
    }

    private static int checkRuntimeGuardDepletion(List<String> failures) {
        Minecraft minecraft = requireBareMetalWorld(failures);
        if (minecraft == null) return 1;
        failures.add("runtime_input_guard_depletion requires exclusive asynchronous execution through ArenaBareMetalGuardDepletionTest");
        return 1;
    }

    private static int checkRuntimeMeshParticle(List<String> failures) {
        Minecraft minecraft = requireBareMetalWorld(failures);
        if (minecraft == null) return 1;
        failures.add("runtime_render_mesh_particle requires exclusive asynchronous execution through ArenaBareMetalMeshParticleTest");
        return 1;
    }

    private static int checkRuntimeMeleeTracking(List<String> failures) {
        Minecraft minecraft = requireBareMetalWorld(failures);
        if (minecraft == null) return 1;
        failures.add("runtime_input_melee_tracking requires exclusive asynchronous execution through ArenaBareMetalMeleeTrackingTest");
        return 1;
    }

    private static int checkRuntimeHitReaction(List<String> failures) {
        Minecraft minecraft = requireBareMetalWorld(failures);
        if (minecraft == null) return 1;
        failures.add("runtime_input_hit_reaction requires exclusive asynchronous execution through ArenaBareMetalHitReactionTest");
        return 1;
    }

    private static int checkRuntimeHomingMissile(List<String> failures) {
        Minecraft minecraft = requireBareMetalWorld(failures);
        if (minecraft == null) return 1;
        failures.add("runtime_input_homing_missile requires exclusive asynchronous execution through ArenaBareMetalHomingMissileTest");
        return 1;
    }

    private static int checkRuntimePhysicalProjectile(List<String> failures) {
        Minecraft minecraft = requireBareMetalWorld(failures);
        if (minecraft == null) return 1;
        failures.add("runtime_input_physical_projectile requires exclusive asynchronous execution through ArenaBareMetalPhysicalProjectileTest");
        return 1;
    }

    private static int checkRuntimeCustomAttack(List<String> failures) {
        Minecraft minecraft = requireBareMetalWorld(failures);
        if (minecraft == null) return 1;
        failures.add("runtime_input_custom_attack requires exclusive asynchronous execution through ArenaBareMetalPhysicalProjectileTest");
        return 1;
    }

    private static int checkRuntimeAdvancedProjectiles(List<String> failures) {
        Minecraft minecraft = requireBareMetalWorld(failures);
        if (minecraft == null) return 1;
        failures.add("runtime_input_advanced_projectiles requires exclusive asynchronous execution through ArenaBareMetalAdvancedProjectileTest");
        return 1;
    }

    private static int checkRuntimeCombatControls(List<String> failures) {
        Minecraft minecraft = requireBareMetalWorld(failures);
        if (minecraft == null) return 1;
        failures.add("runtime_input_combat_controls requires exclusive asynchronous execution through ArenaBareMetalCombatControlTest");
        return 1;
    }

    private static int checkRuntimeLockOn(List<String> failures) {
        Minecraft minecraft = requireBareMetalWorld(failures);
        if (minecraft == null) return 1;
        failures.add("runtime_input_lock_on requires exclusive asynchronous execution through ArenaBareMetalLockOnTest");
        return 1;
    }

    private static int checkRuntimeFunnel(List<String> failures) {
        Minecraft minecraft = requireBareMetalWorld(failures);
        if (minecraft == null) return 1;
        failures.add("runtime_input_funnel requires exclusive asynchronous execution through ArenaBareMetalFunnelTest");
        return 1;
    }

    private static int checkRuntimeRemoteMelee(List<String> failures) {
        Minecraft minecraft = requireBareMetalWorld(failures);
        if (minecraft == null) return 1;
        failures.add("runtime_input_remote_melee requires exclusive asynchronous execution through ArenaBareMetalRemoteMeleeTest");
        return 1;
    }

    private static int checkRuntimeServerRush(List<String> failures) {
        Minecraft minecraft = requireBareMetalWorld(failures);
        if (minecraft == null) return 1;
        failures.add("runtime_input_server_rush requires exclusive asynchronous execution through ArenaBareMetalServerRushTest");
        return 1;
    }

    private static int checkRuntimeRenderUnit10001BeamNoFlicker(List<String> failures) {
        Minecraft minecraft = requireBareMetalWorld(failures);
        if (minecraft == null) {
            return 1;
        }
        failures.add("runtime_render_unit10001_beam_no_flicker requires exclusive asynchronous execution through ArenaBareMetalBeamContinuityTest");
        return 1;
    }

    private static Minecraft requireBareMetalWorld(List<String> failures) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null || minecraft.getSingleplayerServer() == null) {
            failures.add("scenario requires a real integrated runClient world; invoke run_client_smoke.ps1 with -AutoLoad");
            return null;
        }
        return minecraft;
    }

    private static ArenaEffectDef parseEffect(String effectId) throws Exception {
        Path path = ROOT.resolve(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/fxrs/") + effectId + ".zfx");
        try (InputStream input = Files.newInputStream(path)) {
            return ZfxParser.parse(input, (ContentIdentity.root()+"/fxrs/") + effectId + ".zfx");
        }
    }

    private static float maxSpriteSourceExtent(ArenaEffectDef effect) {
        float maxExtent = 0f;
        for (ArenaEmitterDef emitter : effect.emitters) {
            if (emitter.emitterType != ArenaEmitterDef.EmitterType.SPRITE) {
                continue;
            }
            maxExtent = Math.max(maxExtent, emitter.startSizeXMax);
            maxExtent = Math.max(maxExtent, emitter.startSizeYMax);
            maxExtent = Math.max(maxExtent, emitter.startSizeZMax);
        }
        return maxExtent;
    }

    private static boolean textureExistsForEmitter(ArenaEmitterDef emitter) {
        String textureId = TextureResolver.extractTextureId(emitter.textureName);
        return textureId != null && Files.isRegularFile(ROOT.resolve(
                ("content/original/assets/"+ContentIdentity.namespace()+"/textures/"+ContentIdentity.root()+"/") + textureId + ".png"));
    }

    private static String read(String path) throws Exception {
        return Files.readString(ROOT.resolve(path), StandardCharsets.UTF_8);
    }

    private static int requireContains(String source, String token, List<String> failures, String message) {
        if (!source.contains(token)) {
            failures.add(message + ": missing `" + token + "`");
        }
        return 1;
    }

    private static int requireNotContains(String source, String token, List<String> failures, String message) {
        if (source.contains(token)) {
            failures.add(message + ": unexpected `" + token + "`");
        }
        return 1;
    }

    @FunctionalInterface
    private interface ScenarioCheck {
        int run(List<String> failures) throws Exception;
    }

    private static int requireSameAniClient(List<String> failures) {
        failures.add("control1 same-ANI corpus requires actual keys/network/renderer/OBS/world frames");
        return 1;
    }

    private record Scenario(String id, ScenarioCheck check) {
    }
}
