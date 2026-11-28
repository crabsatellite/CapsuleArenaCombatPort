package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertTrue;

final class ArenaScenarioSuiteContractTest {
    private static final Path RUNTIME_TESTS = Path.of(
            "src/main/java/dev/capsulearena/test/ArenaRuntimeTests.java");
    private static final Path SCENARIO_TESTS = Path.of(
            "src/main/java/dev/capsulearena/test/ArenaScenarioTests.java");
    private static final Pattern SCENARIO_ID = Pattern.compile("new\\s+Scenario\\s*\\(\\s*\"([^\"]+)\"");

    @Test
    void runClientSmokeInvokesArenaScenarioSuite() throws IOException {
        String clientSetup = stripComments(Files.readString(Path.of(
                "src/main/java/dev/capsulearena/client/ClientSetup.java")));
        String runtime = stripComments(Files.readString(RUNTIME_TESTS));

        assertTrue(clientSetup.contains("ArenaRuntimeTests.runClientTick()"),
                "client tick must invoke the runtime scenario gate.");
        assertTrue(runtime.contains("ArenaScenarioTests.runAll()"),
                "runtime tests must invoke the scenario suite.");
        assertTrue(runtime.contains("ArenaScenarioTests.SCENARIOS_PROP"),
                "runtime tests must become active when a scenario filter is supplied.");
        assertTrue(runtime.contains("Minecraft.getInstance().stop()"),
                "runClient smoke must stop Minecraft cleanly after scenario completion.");
    }

    @Test
    void bareMetalAttackFixturesUseRealDownAndUpRatherThanOnlyClickQueue() throws IOException {
        String runtime = stripComments(Files.readString(RUNTIME_TESTS));
        assertTrue(runtime.contains("keyAttack.setDown(primaryAttackHeldTicks > 0)"));
        assertTrue(runtime.contains("keyAttack.setDown(true)"));
        assertTrue(runtime.contains("keyAttack.setDown(false)"));
        try (var files = Files.list(RUNTIME_TESTS.getParent())) {
            for (Path file : files.filter(p -> p.getFileName().toString()
                    .startsWith("ArenaBareMetal")).toList()) {
                String source = stripComments(Files.readString(file));
                assertTrue(!Pattern.compile("KeyMapping\\.click\\([^;]*keyAttack")
                                .matcher(source).find(),
                        file + " must send real held-state input, not an ignored click queue");
            }
        }
    }

    @Test
    void scenarioSuiteConsumesForwardedGradleProperties() throws IOException {
        String scenarios = stripComments(Files.readString(SCENARIO_TESTS));
        String buildGradle = Files.readString(Path.of("build.gradle"));
        String smokeScript = Files.readString(Path.of("scripts/run_client_smoke.ps1"));

        assertTrue(scenarios.contains("capsulearena.tests.scenarios"),
                "scenario suite must consume the Gradle-forwarded scenario filter property.");
        assertTrue(scenarios.contains("capsulearena.tests.autoLoadFlat"),
                "scenario suite must consume the Gradle-forwarded auto-load property.");
        assertTrue(scenarios.contains("System.getProperty(SCENARIOS_PROP, \"all\")"),
                "scenario filtering must default to all registered scenarios.");
        assertTrue(buildGradle.contains("systemProperty 'capsulearena.tests.scenarios'"),
                "runClient must forward the scenario filter from Gradle.");
        assertTrue(buildGradle.contains("systemProperty 'capsulearena.tests.projectRoot'"),
                "runClient must forward the project root for source and asset scans.");
        assertTrue(buildGradle.contains("systemProperty 'capsulearena.tests.autoExit'"),
                "runClient must forward autoExit from Gradle.");
        assertTrue(smokeScript.contains("-ParenaScenarios=$Scenarios"),
                "smoke script must pass its selected scenario filter to Gradle.");
        assertTrue(smokeScript.contains("scenarioPassed"),
                "smoke script must require the runtime scenario pass marker.");
    }

    @Test
    void actualClientRegressionUsesOneWorldSessionWithFailClosedResets()
            throws IOException {
        String batch = Files.readString(Path.of(
                "src/main/java/dev/capsulearena/test/ArenaBareMetalBatchSession.java"));
        String network = Files.readString(Path.of(
                "src/main/java/dev/capsulearena/network/ArenaNetwork.java"));
        String regression = Files.readString(Path.of(
                "scripts/run_client_regression.ps1"));
        String smoke = Files.readString(Path.of("scripts/run_client_smoke.ps1"));

        assertTrue(batch.contains("processStartCount\", 1"));
        assertTrue(batch.contains("worldLoadCount\", 1"));
        assertTrue(batch.contains("KeyMapping.releaseAll()"));
        assertTrue(batch.contains("resetTestRuntimeInstances()"));
        assertTrue(network.contains("arena_bare_metal_fixture"));
        assertTrue(batch.contains("ArenaTestFixtures.discardOwned(level)"));
        assertTrue(batch.contains("cleanupFailureCount"));
        assertTrue(batch.contains("sessionAborted = true"));
        assertTrue(batch.contains("if (sessionAborted) return finish()"));
        assertTrue(batch.contains("unexecutedScenarios"));
        assertTrue(batch.contains("ArenaRuntimeTests.releasePrimaryAttack()"));
        assertTrue(batch.contains("resetWaitTicks < 80"));
        assertTrue(batch.contains("async result scenario={}"));
        assertTrue(regression.contains("$batchSpec = $scenarios -join ','"));
        assertTrue(regression.contains("processStartCount=if($null -eq $CollectSinceUtc){1}"));
        assertTrue(smoke.contains("invoke_single_session.ps1"));
        assertTrue(smoke.contains("minecraft_mod_testing.py"));
        assertTrue(smoke.contains("--project $ProjectRoot.Path ensure"));
    }

    @Test
    void scenarioSuiteRegistersVfxAndBenchmarkClosureScenarios() throws IOException {
        Set<String> ids = registeredScenarioIds(stripComments(Files.readString(SCENARIO_TESTS)));

        assertTrue(ids.contains("runtime_vfx_zfx_feature_vector"),
                "runtime scenarios must cover parsed ZFX feature vectors.");
        assertTrue(ids.contains("runtime_vfx_texture_coverage"),
                "runtime scenarios must cover committed texture coverage for critical effects.");
        assertTrue(ids.contains("runtime_vfx_particle_scale_budget"),
                "runtime scenarios must cover ZFX particle scale budgets.");
        assertTrue(ids.contains("runtime_vfx_render_state_guard"),
                "runtime scenarios must cover particle render-state guards.");
        assertTrue(ids.contains("runtime_benchmark_graph_closure"),
                "runtime scenarios must cover benchmark graph closure.");
        assertTrue(ids.contains("runtime_input_cardinal"),
                "runtime scenarios must enter a real client world for cardinal key mapping.");
        assertTrue(ids.contains("runtime_input_specials"),
                "runtime scenarios must drive physical key 4 through live special attacks.");
        assertTrue(ids.contains("runtime_input_melee_tracking"),
                "runtime scenarios must drive physical key 1 through melee lock/tracking.");
        assertTrue(ids.contains("runtime_input_homing_missile"),
                "runtime scenarios must drive physical key 3 through a source homing initializer.");
        assertTrue(ids.contains("runtime_input_physical_projectile"),
                "runtime scenarios must drive physical key 3 through a source CMissile linear delivery.");
        assertTrue(ids.contains("runtime_render_particle_lifecycle"),
                "runtime scenarios must sample real-client particle lifecycle continuity.");
        assertTrue(ids.contains("runtime_render_textured_sword_light"),
                "runtime scenarios must framebuffer-test textured blend-7 multi-node CSwordLight.");
        assertTrue(ids.contains("runtime_render_boost_vfx_framebuffer"),
                "runtime scenarios must framebuffer-test physical double-W source boost ZFX.");
        assertTrue(ids.contains("runtime_render_battle_hud"),
                "runtime scenarios must bracket the production HUD with actual framebuffer captures.");
        assertTrue(ids.contains("runtime_render_mesh_particle"),
                "runtime scenarios must submit source mesh emitters through model-backed rendering.");
        assertTrue(ids.contains("runtime_render_recovered_mesh_particle"),
                "runtime scenarios must render the source-proven recovered 2118 mesh emitter.");
        assertTrue(ids.contains("runtime_combat_unit10001_vertical_slice"),
                "runtime scenarios must reserve the unit 10001 live combat vertical slice.");
        assertTrue(ids.contains("runtime_render_unit10001_beam_no_flicker"),
                "runtime scenarios must fail closed until beam frame continuity is sampled.");
        assertTrue(ids.contains("runtime_input_guard_depletion"),
                "runtime scenarios must prove physical Guard remains independent of Shield depletion.");
        String runtime=Files.readString(Path.of("src/main/java/dev/capsulearena/test/ArenaRuntimeTests.java"));
        String matrix=Files.readString(Path.of("src/main/java/dev/capsulearena/test/ArenaBareMetalSniperMatrixTest.java"));
        assertTrue(runtime.contains("ArenaBareMetalSniperMatrixTest.SCENARIO"));
        assertTrue(matrix.contains("public static void rendered") && matrix.contains("projectileRenderedFrames")
                && matrix.contains("soundChannelStarted"),"bound sniper cohort must use renderer, projectile and audio-channel evidence");
        String network=Files.readString(Path.of("src/main/java/dev/capsulearena/network/ArenaNetwork.java"));
        assertTrue(network.contains("for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++)")
                && network.contains("Blocks.AIR.defaultBlockState()"),"persistent bare-metal fixture pads must recover after killed clients");
        String combatPayload=Files.readString(Path.of(
                "src/main/java/dev/capsulearena/network/BareMetalCombatFixturePayload.java"));
        assertTrue(combatPayload.contains("int generation")
                && combatPayload.contains("NEXT_GENERATION.incrementAndGet()")
                && network.contains("attacker.setTestFixtureGeneration(payload.generation())"),
                "repeated combat fixtures must join the response entity to the current request generation");
    }

    @Test
    void vfxScenarioScansCommittedAssetsAndRendererState() throws IOException {
        String source = stripComments(Files.readString(SCENARIO_TESTS));

        assertTrue(source.contains("CRITICAL_EFFECT_IDS"),
                "runtime VFX scenarios must use a declared critical effect inventory.");
        assertTrue(source.contains("ZfxParser.parse"),
                "runtime VFX scenarios must parse committed ZFX binaries.");
        assertTrue(source.contains("TextureResolver.extractTextureId"),
                "runtime VFX scenarios must resolve texture ids with the production resolver.");
        assertTrue(source.contains("particleScaleForModelScale(STANDARD_MODEL_SCALE)"),
                "runtime VFX scenarios must enforce particle scale conversion from source ZFX units.");
        assertTrue(source.contains("(\"content/original/assets/\"+ContentIdentity.namespace()+\"/textures/\"+ContentIdentity.root()+\"/\")"),
                "runtime VFX scenarios must scan committed texture resources.");
        assertTrue(source.contains("runtime_benchmark_graph_closure"),
                "runtime scenarios must verify benchmark graph closure.");
    }

    private static Set<String> registeredScenarioIds(String source) {
        Set<String> ids = new LinkedHashSet<>();
        Matcher matcher = SCENARIO_ID.matcher(source);
        while (matcher.find()) {
            ids.add(matcher.group(1));
        }
        return ids;
    }

    private static String stripComments(String source) {
        String withoutBlocks = source.replaceAll("(?s)/\\*.*?\\*/", "");
        return withoutBlocks.replaceAll("(?m)//.*$", "");
    }
}
