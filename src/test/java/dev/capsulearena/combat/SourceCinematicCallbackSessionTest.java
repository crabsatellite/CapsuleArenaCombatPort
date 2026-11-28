package dev.capsulearena.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import dev.capsulearena.combat.SourceCinematicCallbackPrograms.ResolvedSite;
import dev.capsulearena.combat.SourceCinematicCallbackSession.RayRequest;
import dev.capsulearena.combat.SourceCinematicCallbackSession.Vector;
import dev.capsulearena.combat.SourceRangedAimRuntime.Vec3;
import dev.capsulearena.testsupport.OriginalNames;
import org.junit.jupiter.api.Test;

class SourceCinematicCallbackSessionTest {
    @Test
    void originalUnit15114StringTrueUsesNativeLuaTruthinessNotJavaBooleanTyping() {
        var site = SourceCinematicCallbackPrograms.resolvedSites().stream()
                .filter(value -> value.program().function()
                        .equals(OriginalNames.cinematicCallbackFunction(15114, 43995)))
                .findFirst().orElseThrow();
        var scene = new DummyScene(true);
        var session=new SourceCinematicCallbackSession();
        var error=assertThrows(UnsupportedOperationException.class,()->session.invoke(site.key(),scene));
        assertTrue(error.getMessage().contains("native Lua userdata argument rejected"));
        assertEquals(List.of(true), scene.randomTargets);
        assertEquals(0,scene.rayCalls,"nil userdata must not create a fabricated zero-origin ray");
        assertEquals("fxrs\\2166.zfx",session.traceState().path(),"setters before the Lua error remain live");
    }

    @Test
    void nativeLuaTruthinessRejectsOnlyNilAndBooleanFalse() {
        assertFalse(SourceCinematicCallbackSession.luaTruth(null));
        assertFalse(SourceCinematicCallbackSession.luaTruth(false));
        assertTrue(SourceCinematicCallbackSession.luaTruth(true));
        assertTrue(SourceCinematicCallbackSession.luaTruth(0));
        assertTrue(SourceCinematicCallbackSession.luaTruth(0.0));
        assertTrue(SourceCinematicCallbackSession.luaTruth(""));
        assertTrue(SourceCinematicCallbackSession.luaTruth("false"));
    }

    @Test
    void everyResolvedCallbackExecutesOrIsPreflightRefusedAtItsExactKnownGap() {
        var oneSitePerProgram = new LinkedHashMap<String, ResolvedSite>();
        for (ResolvedSite site : SourceCinematicCallbackPrograms.resolvedSites()) {
            oneSitePerProgram.putIfAbsent(site.program().identity(), site);
        }
        assertEquals(116, oneSitePerProgram.size());

        int executed = 0;
        int unsupported = 0;
        int sourceArgumentRejected=0;
        for (ResolvedSite site : oneSitePerProgram.values()) {
            var scene = new DummyScene(true);
            var session = new SourceCinematicCallbackSession();
            List<String> unsupportedApis =
                    SourceCinematicCallbackSession.unsupportedApis(site.program());
            if (!unsupportedApis.isEmpty()) {
                var error = assertThrows(
                        SourceCinematicCallbackSession.UnsupportedSourceApiException.class,
                        () -> session.invoke(site.key(), scene),
                        site.program().identity());
                assertEquals(site.program().function(), error.function());
                assertEquals(unsupportedApis, error.apis());
                assertEquals(0, scene.totalCalls(),
                        "preflight must not query geometry or create partial FX");
                unsupported++;
                continue;
            }

            if(site.program().function().equals(OriginalNames.cinematicCallbackFunction(15114,43995))){
                var error=assertThrows(UnsupportedOperationException.class,()->session.invoke(site.key(),scene));
                assertTrue(error.getMessage().contains("native Lua userdata argument rejected"));
                assertEquals(1,scene.targetCalls);assertEquals(0,scene.rayCalls);
                sourceArgumentRejected++;continue;
            }

            var result = session.invoke(site.key(), scene);
            assertTrue(result.actualReturn(), site.program().identity());
            assertTrue(result.executedInstructions() > 0);
            long expectedRays = site.program().calls().stream()
                    .filter(call -> call.api().equals("RangedAttackEffectScript")).count();
            long expectedQueries = site.program().calls().stream()
                    .filter(call -> call.api().equals("GetRangedAttackStartPos_A")
                            || call.api().equals("SpecialTargetPos")).count();
            long expectedDelegatedPcEvents = site.program().calls().stream()
                    .filter(call -> !call.api().equals("vector3")).count();
            assertEquals(expectedRays, result.rays().size(), site.program().identity());
            assertEquals(expectedQueries, result.queries().size(), site.program().identity());
            assertEquals(expectedDelegatedPcEvents, result.pcEvents().size(),
                    site.program().identity());
            assertEquals(expectedRays, scene.rayCalls);
            assertEquals(site.program().calls().stream()
                            .filter(call -> call.api().equals("SpecialTargetPos"))
                            .map(call -> sourceLuaTruth(call.arguments().getFirst()))
                            .toList(),
                    scene.randomTargets,
                    "the source bool is randomTarget, not a primary-target alias");
            assertEquals(scene.randomTargets, result.rays().stream()
                    .map(ray -> ray.request().randomTarget()).toList());
            executed++;
        }
        assertEquals(112, executed);
        assertEquals(3, unsupported);
        assertEquals(1,sourceArgumentRejected);
    }

    @Test
    void unsupportedBAndTraceSizeCallbacksRefuseBeforeEitherSceneApiOrFx() {
        var unsupported = SourceCinematicCallbackPrograms.resolvedSites().stream()
                .filter(site -> !SourceCinematicCallbackSession
                        .unsupportedApis(site.program()).isEmpty())
                .collect(java.util.stream.Collectors.toMap(
                        site -> site.program().identity(),
                        site -> site,
                        (first, ignored) -> first,
                        LinkedHashMap::new));
        assertEquals(3, unsupported.size());
        assertEquals(2, unsupported.values().stream()
                .filter(site -> SourceCinematicCallbackSession
                        .unsupportedApis(site.program())
                        .equals(List.of("GetRangedAttackStartPos_B")))
                .count());
        assertEquals(1, unsupported.values().stream()
                .filter(site -> SourceCinematicCallbackSession
                        .unsupportedApis(site.program())
                        .equals(List.of("SetTraceEffSize")))
                .count());

        for (ResolvedSite site : unsupported.values()) {
            var scene = new DummyScene(true);
            var session = new SourceCinematicCallbackSession();
            var trace = new SourceCinematicTraceOverride("parent-trace");
            var target = new SourceCinematicTargetEffect.State(
                    true, "parent-impact", new Vec3(2, 3, 4), true, true);
            session.setState(trace, target);
            assertThrows(SourceCinematicCallbackSession.UnsupportedSourceApiException.class,
                    () -> session.invoke(site.key(), scene));
            assertEquals(0, scene.totalCalls());
            assertSame(trace, session.traceState());
            assertSame(target, session.targetState());
        }
    }

    @Test
    void parentStateInjectionAndNativeAdmissionControlExactAfterRayClears() {
        ResolvedSite noSetter = SourceCinematicCallbackPrograms.resolvedSites().stream()
                .filter(site -> SourceCinematicCallbackSession
                        .unsupportedApis(site.program()).isEmpty())
                .filter(site -> site.program().calls().stream()
                        .noneMatch(call -> call.api().startsWith("Set")))
                .filter(site -> site.program().calls().stream()
                        .filter(call -> call.api().equals("RangedAttackEffectScript"))
                        .count() == 1)
                .findFirst().orElseThrow();
        var trace = new SourceCinematicTraceOverride("parent-trace");
        var target = new SourceCinematicTargetEffect.State(
                true, "parent-impact", new Vec3(2, 3, 4), true, true);
        var session = new SourceCinematicCallbackSession();
        session.setState(trace, target);

        var rejected = session.invoke(noSetter.key(), new DummyScene(false));
        assertEquals(1, rejected.rays().size());
        RayRequest rejectedRequest = rejected.rays().getFirst().request();
        assertSame(trace, rejectedRequest.trace());
        assertSame(target, rejectedRequest.target());
        assertFalse(rejected.rays().getFirst().admitted());
        assertSame(trace, rejected.traceAfter());
        assertSame(target, rejected.targetAfter());

        session.setState(trace, target);
        var admitted = session.invoke(noSetter.key(), new DummyScene(true));
        RayRequest admittedRequest = admitted.rays().getFirst().request();
        assertSame(trace, admittedRequest.trace());
        assertSame(target, admittedRequest.target());
        assertTrue(admitted.rays().getFirst().admitted());
        assertEquals(trace.afterRay(), admitted.traceAfter());
        assertEquals(target.afterRay(), admitted.targetAfter());
    }

    @Test
    void settersMutateOnlyLiveStateAndCapturedArgumentsAreImmutableSnapshots() {
        ResolvedSite site = SourceCinematicCallbackPrograms.resolvedSites().stream()
                .filter(value -> SourceCinematicCallbackSession
                        .unsupportedApis(value.program()).isEmpty())
                .filter(value -> value.program().calls().stream()
                        .filter(call -> call.api().equals("RangedAttackEffectScript"))
                        .count() == 1)
                .filter(value -> value.program().calls().stream()
                        .anyMatch(call -> call.api().equals("SetTraceEffect")))
                .filter(value -> value.program().calls().stream()
                        .anyMatch(call -> call.api().equals("SetTargetDamageEffSize")))
                .findFirst().orElseThrow();
        var scene = new DummyScene(false);
        var session = new SourceCinematicCallbackSession();
        var result = session.invoke(site.key(), scene);
        assertEquals(1, result.rays().size());
        assertFalse(result.rays().getFirst().admitted());
        assertEquals(result.rays().getFirst().request().trace(), result.traceAfter());
        assertEquals(result.rays().getFirst().request().target(), result.targetAfter());
        assertFalse(result.traceAfter().path().isEmpty());
        assertFalse(result.targetAfter().path().isEmpty());

        var size = result.setters().stream()
                .filter(event -> event.api().equals("SetTargetDamageEffSize"))
                .findFirst().orElseThrow();
        assertInstanceOf(Vector.class, size.arguments().getFirst());
        assertThrows(UnsupportedOperationException.class,
                () -> size.arguments().add("mutation"));
        assertThrows(UnsupportedOperationException.class,
                () -> result.pcEvents().add(result.pcEvents().getFirst()));
        assertThrows(UnsupportedOperationException.class,
                () -> result.queries().getFirst().arguments().add("mutation"));
    }

    @Test
    void multiRaySetglobalProgramExecutesFromBytecodeInOnePersistentEpochVm() {
        ResolvedSite site = SourceCinematicCallbackPrograms.resolvedSites().stream()
                .filter(value -> value.program().function()
                        .transform(OriginalNames::sha256).equals("f5b422be999dcd2d80bb0ee8cb3bdb6885fb127a355754e8a5928df6de0085c4"))
                .findFirst().orElseThrow();
        assertTrue(SourceCinematicCallbackSession.unsupportedApis(site.program()).isEmpty());
        var session = new SourceCinematicCallbackSession();
        var first = session.invoke(site.key(), new DummyScene(true));
        var second = session.invoke(site.key(), new DummyScene(true));
        assertTrue(first.actualReturn());
        assertTrue(second.actualReturn());
        assertEquals(2, first.rays().size());
        assertEquals(2, second.rays().size());
        assertEquals(List.of("cannon03", "cannon04"), first.queries().stream()
                .filter(query -> query.api().equals("GetRangedAttackStartPos_A"))
                .map(query -> (String) query.arguments().getFirst()).toList());
    }

    private static boolean sourceLuaTruth(JsonElement value) {
        return value != null
                && !value.isJsonNull()
                && (!value.isJsonPrimitive()
                || !value.getAsJsonPrimitive().isBoolean()
                || value.getAsBoolean());
    }

    private static final class DummyScene
            implements SourceCinematicCallbackSession.Scene {
        private final boolean admitted;
        private int aCalls;
        private int bCalls;
        private int targetCalls;
        private int rayCalls;
        private final List<Boolean> randomTargets = new ArrayList<>();

        private DummyScene(boolean admitted) {
            this.admitted = admitted;
        }

        @Override
        public Vector getRangedAttackStartPosA(String node) {
            aCalls++;
            return new Vector(100 + aCalls, 200, 300);
        }

        @Override
        public Vector getRangedAttackStartPosB(String node) {
            bCalls++;
            return new Vector(-100 - bCalls, -200, -300);
        }

        @Override
        public Vector specialTargetPos(boolean randomTarget) {
            targetCalls++;
            randomTargets.add(randomTarget);
            return new Vector(400, 500 + targetCalls, randomTarget ? 601 : 600);
        }

        @Override
        public boolean rangedAttackEffectScript(RayRequest request) {
            rayCalls++;
            return admitted;
        }

        private int totalCalls() {
            return aCalls + bCalls + targetCalls + rayCalls;
        }
    }
}
