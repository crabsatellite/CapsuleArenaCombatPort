package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.MovementState;
import dev.capsulearena.movement.SourceGaugeRuntime;
import dev.capsulearena.movement.SourceJumpGaugeBudget;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** Exercises simultaneous physical double-W and held Space against the authoritative gauge ledger. */
public final class ArenaCombinedBoostGaugeClientTest {
    public static final String SCENARIO = "runtime_input_combined_boost_gauge";
    private static int phase, ticks, generation;
    private static boolean forward, jump;
    private static CompletableFuture<Sample> serverSample;

    private record Sample(int ticks, double debit, double expected, double moveDebit) {}

    private ArenaCombinedBoostGaugeClientTest() {}

    public static void resetForBatch() {
        cleanup();
        phase = ticks = generation = 0;
        serverSample = null;
    }

    public static void cleanup() {
        if (forward) holdForward(false);
        if (jump) holdJump(false);
    }

    public static Integer tick() {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null || mc.level == null || mc.screen != null
                || mc.getOverlay() != null) return null;
        if (++ticks > 180) return finish("timed out in phase " + phase);
        UnitEntity unit = mc.player.getVehicle() instanceof UnitEntity carrier
                && carrier.getTestFixtureGeneration() == generation ? carrier : null;
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload(
                        System.getProperty("capsulearena.tests.combinedGaugeUnit", "10001"), "visual_boost_no_target");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.onGround() || !unit.hasAppliedUnitDefinition() || ticks < 18) return null;
                holdForward(true);
                advance();
            }
            case 2 -> {
                if (ticks < 2) return null;
                holdForward(false);
                advance();
            }
            case 3 -> {
                if (ticks < 2) return null;
                holdForward(true);
                advance();
            }
            case 4 -> {
                if (unit == null || unit.getMovementFSM().getCurrentState() != MovementState.BOOST_DASH
                        || unit.getServerSyncedMovementFsmState() != MovementState.BOOST_DASH) return null;
                holdJump(true);
                advance();
            }
            case 5 -> {
                if (unit == null || unit.onGround() || ticks < 13) return null;
                ArenaEvidenceCapture.still("combined-boost-held-space");
                var id = unit.getUUID();
                serverSample = new CompletableFuture<>();
                server.execute(() -> {
                    if (server.overworld().getEntity(id) instanceof UnitEntity owner)
                        serverSample.complete(readGauge(owner));
                    else serverSample.completeExceptionally(new IllegalStateException("gauge owner disappeared"));
                });
                advance();
            }
            case 6 -> {
                if (!serverSample.isDone()) return null;
                Sample sample = serverSample.join();
                CapsuleArena.LOGGER.info("[Arena combined boost gauge] ticks={} totalDebit={} expectedDebit={} moveDebit={}",
                        sample.ticks(), sample.debit(), sample.expected(), sample.moveDebit());
                if (sample.ticks() < 5) return finish("missing independent airborne P1 intervals");
                if (Math.abs(sample.debit() - sample.expected()) > .01)
                    return finish("held Space during boost did not charge both source budgets");
                return finish(null);
            }
            default -> throw new IllegalStateException("unknown combined gauge fixture phase");
        }
        return null;
    }

    private static Sample readGauge(UnitEntity owner) {
        var events = owner.getSourceMoveGaugeEvents();
        int samples = 0;
        double actual = 0, predicted = 0, movement = 0;
        for (var tick : owner.getSourceJumpGaugeTicks()) {
            if (tick.movementState() != MovementState.BOOST_DASH.getStateId() || tick.onGround()
                    || !tick.physicalHeld()) continue;
            var calls = events.stream().filter(item -> item.minecraftTick() == tick.entityTick()
                    && item.result().disposition() == SourceGaugeRuntime.Disposition.APPLIED).toList();
            if (calls.size() != 3) continue;
            samples++;
            actual += tick.beforeTick() - tick.after();
            for (var item : calls) {
                movement += item.result().amount();
                predicted += item.result().amount() + SourceJumpGaugeBudget.sourceDebit(
                        item.context().masteredWeaponType(), item.context().c10(), 0);
            }
        }
        return new Sample(samples, actual, predicted, movement);
    }

    private static void advance() {
        phase++;
        ticks = 0;
    }

    private static void holdForward(boolean held) {
        forward = held;
        ArenaKeyboardFixture.key(Minecraft.getInstance().options.keyUp.getKey().getValue(),
                held ? GLFW.GLFW_PRESS : GLFW.GLFW_RELEASE);
    }

    private static void holdJump(boolean held) {
        jump = held;
        ArenaKeyboardFixture.key(Minecraft.getInstance().options.keyJump.getKey().getValue(),
                held ? GLFW.GLFW_PRESS : GLFW.GLFW_RELEASE);
    }

    private static Integer finish(String failure) {
        cleanup();
        if (failure == null) return 0;
        CapsuleArena.LOGGER.error("[Arena combined boost gauge] {}", failure);
        return 1;
    }
}
