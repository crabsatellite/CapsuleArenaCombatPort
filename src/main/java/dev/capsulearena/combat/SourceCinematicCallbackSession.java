package dev.capsulearena.combat;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import dev.capsulearena.client.camera.SourceSpecialCameraScriptSession.TargetEffectInvocation;
import dev.capsulearena.client.camera.SourceSpecialCameraScriptVm;
import dev.capsulearena.client.camera.SourceSpecialCameraScriptVm.VectorValue;
import dev.capsulearena.combat.SourceCinematicCallbackPrograms.BindingKey;
import dev.capsulearena.combat.SourceCinematicCallbackPrograms.ResolvedSite;

/**
 * One cinematic-attack epoch for exact {@code SpecialScriptFuncStr} callbacks.
 *
 * <p>The VM is intentionally session-owned: Lua {@code SETGLOBAL} helper
 * values survive later callback invocations in the same epoch. Parent-script
 * setters and callback setters share the same injected trace/target state via
 * {@link #setState(SourceCinematicTraceOverride, SourceCinematicTargetEffect.State)}.</p>
 */
public final class SourceCinematicCallbackSession {
    private static final Object ACTOR = new Object();
    private static final Set<String> NATIVE_API_BINDING_OPEN = Set.of(
            "GetRangedAttackStartPos_B", "SetTraceEffSize");
    private final SourceSpecialCameraScriptVm vm = new SourceSpecialCameraScriptVm();
    private SourceCinematicTraceOverride trace = SourceCinematicTraceOverride.initial();
    private SourceCinematicTargetEffect.State target =
            SourceCinematicTargetEffect.State.initial();
    private long invocationSequence;
    private boolean executing;

    /**
     * Real scene geometry and the native 6BC4B0/6BC5B0 -> 6958E0 admission
     * boundary. All vectors are in source units.
     */
    public interface Scene {
        Vector getRangedAttackStartPosA(String node);
        Vector getRangedAttackStartPosB(String node);
        Vector specialTargetPos(boolean randomTarget);
        boolean rangedAttackEffectScript(RayRequest request);
    }

    public SourceCinematicTraceOverride traceState() {
        return trace;
    }

    public SourceCinematicTargetEffect.State targetState() {
        return target;
    }

    /**
     * Inject the live parent-program state immediately before invoking a B6C
     * callback. This does not reset the epoch VM or its Lua globals.
     */
    public void setState(
            SourceCinematicTraceOverride trace,
            SourceCinematicTargetEffect.State target) {
        if (executing) {
            throw new IllegalStateException("cannot replace cinematic callback state mid-execution");
        }
        this.trace = Objects.requireNonNull(trace, "trace");
        this.target = Objects.requireNonNull(target, "target");
    }

    /**
     * APIs present in recovered Lua bytecode whose matching current native
     * registration/body has not been established. This is a static support
     * classification, not evidence that an instruction PC was reached.
     */
    public static List<String> unsupportedApis(
            SourceCinematicCallbackPrograms.Program program) {
        Objects.requireNonNull(program, "program");
        var result = new LinkedHashSet<String>();
        for (var call : program.calls()) {
            if (NATIVE_API_BINDING_OPEN.contains(call.api())) {
                result.add(call.api());
            }
        }
        return List.copyOf(result);
    }

    /**
     * Resolve and refuse a callback with an OPEN native API before any Lua
     * instruction, Scene query, Lua global write, or FX request is executed.
     */
    public static ResolvedSite preflight(BindingKey key) {
        ResolvedSite site = SourceCinematicCallbackPrograms.resolve(key);
        List<String> unsupported = unsupportedApis(site.program());
        if (!unsupported.isEmpty()) {
            throw new UnsupportedSourceApiException(
                    site.program().identity(), site.program().function(), unsupported);
        }
        return site;
    }

    public Execution invoke(BindingKey key, Scene scene) {
        if (executing) {
            throw new IllegalStateException("cinematic callback session is not reentrant");
        }
        Objects.requireNonNull(scene, "scene");
        ResolvedSite site = preflight(key);
        var events = new ArrayList<PcEvent>();
        var setters = new ArrayList<SetterEvent>();
        var queries = new ArrayList<SceneQuery>();
        var rays = new ArrayList<RayInvocation>();
        long sequence = ++invocationSequence;
        executing = true;
        try {
            var runtime = new CallbackRuntime(
                    site, scene, sequence, events, setters, queries, rays);
            var result = vm.executeImmediate(
                    site.program().bytecode(),
                    runtime,
                    Math.max(1024, site.program().codeWords().size() * 4));
            if (!result.returned() || !(result.returnValue() instanceof Boolean actualReturn)) {
                throw new IllegalStateException(
                        "cinematic callback did not execute a boolean RETURN "
                                + site.program().identity());
            }
            return new Execution(
                    site,
                    actualReturn,
                    result.executedInstructions(),
                    result.lastPc(),
                    List.copyOf(events),
                    List.copyOf(setters),
                    List.copyOf(queries),
                    List.copyOf(rays),
                    trace,
                    target);
        } finally {
            executing = false;
        }
    }

    private final class CallbackRuntime implements SourceSpecialCameraScriptVm.Runtime {
        private final ResolvedSite site;
        private final Scene scene;
        private final long sequence;
        private final List<PcEvent> events;
        private final List<SetterEvent> setters;
        private final List<SceneQuery> queries;
        private final List<RayInvocation> rays;

        private CallbackRuntime(
                ResolvedSite site,
                Scene scene,
                long sequence,
                List<PcEvent> events,
                List<SetterEvent> setters,
                List<SceneQuery> queries,
                List<RayInvocation> rays) {
            this.site = site;
            this.scene = scene;
            this.sequence = sequence;
            this.events = events;
            this.setters = setters;
            this.queries = queries;
            this.rays = rays;
        }

        @Override
        public Object actor() {
            return ACTOR;
        }

        @Override
        public Object callGlobal(String name, List<Object> arguments) {
            // vector3 is implemented inside SourceSpecialCameraScriptVm. Any
            // other global in this bounded callback corpus is unsupported.
            throw new IllegalStateException(
                    "unexpected cinematic callback global "
                            + name + " program=" + site.program().identity());
        }

        @Override
        public Object callMethod(Object receiver, String name, List<Object> arguments) {
            return callMethodAt(-1, receiver, name, arguments);
        }

        @Override
        public Object callMethodAt(
                int pc, Object receiver, String name, List<Object> arguments) {
            if (receiver != ACTOR) {
                throw new IllegalStateException(
                        "cinematic callback receiver drift "
                                + site.program().identity() + " pc=" + pc);
            }
            List<Object> captured = freezeArguments(arguments);
            events.add(new PcEvent(pc, name, captured));
            return switch (name) {
                case "SetTraceEffect" -> {
                    applyTraceSetter(pc, name, arguments, captured);
                    yield null;
                }
                case "SetTraceEffSize" -> throw new IllegalStateException(
                        "cinematic callback preflight missed OPEN API "
                                + name + " program=" + site.program().identity());
                case "SetTargetDamageEffect",
                     "SetTargetDamageEffSize",
                     "SetTargetDamageEffAxisY" -> {
                    applyTargetSetter(pc, name, arguments, captured);
                    yield null;
                }
                case "GetRangedAttackStartPos_A" -> {
                    requireArity(name, arguments, 1);
                    String node = requireString(name, arguments.getFirst());
                    Vector value = requireVector(name, scene.getRangedAttackStartPosA(node));
                    queries.add(new SceneQuery(
                            pc, name, List.of(node), value));
                    yield value.mutable();
                }
                case "GetRangedAttackStartPos_B" -> {
                    requireArity(name, arguments, 1);
                    String node = requireString(name, arguments.getFirst());
                    Vector value = requireVector(name, scene.getRangedAttackStartPosB(node));
                    queries.add(new SceneQuery(
                            pc, name, List.of(node), value));
                    yield value.mutable();
                }
                case "SpecialTargetPos" -> {
                    requireArity(name, arguments, 1);
                    boolean randomTarget = luaTruth(arguments.getFirst());
                    Vector value = requireVector(
                            name, scene.specialTargetPos(randomTarget));
                    queries.add(new SceneQuery(
                            pc, name, List.of(randomTarget), value));
                    yield value.mutable();
                }
                case "RangedAttackEffectScript" -> {
                    requireArity(name, arguments, 3);
                    Vector start = freezeVector(name, arguments.get(0));
                    Vector end = freezeVector(name, arguments.get(1));
                    boolean randomTarget = luaTruth(arguments.get(2));
                    // Preserve exactly what 6958E0 will read before handing
                    // control to the real scene/native adapter.
                    RayRequest request = new RayRequest(
                            pc, start, end, randomTarget, trace, target);
                    boolean admitted = scene.rangedAttackEffectScript(request);
                    rays.add(new RayInvocation(request, admitted));
                    // 6BC5B0 rejection returns before 6958E0 and therefore
                    // preserves CF4/D1C. A completed 6958E0 clears those two
                    // paths; the state classes retain all other native fields.
                    if (admitted) {
                        trace = trace.afterRay();
                        target = target.afterRay();
                    }
                    yield null;
                }
                default -> throw new IllegalStateException(
                        "unexpected cinematic callback method "
                                + name + " program=" + site.program().identity());
            };
        }

        private void applyTraceSetter(
                int pc, String name, List<Object> arguments, List<Object> captured) {
            SourceCinematicTraceOverride beforeTrace = trace;
            SourceCinematicTargetEffect.State beforeTarget = target;
            trace = trace.apply(invocation(pc, name, arguments));
            setters.add(new SetterEvent(
                    pc, name, captured, beforeTrace, trace, beforeTarget, target));
        }

        private void applyTargetSetter(
                int pc, String name, List<Object> arguments, List<Object> captured) {
            SourceCinematicTraceOverride beforeTrace = trace;
            SourceCinematicTargetEffect.State beforeTarget = target;
            target = target.apply(invocation(pc, name, arguments));
            setters.add(new SetterEvent(
                    pc, name, captured, beforeTrace, trace, beforeTarget, target));
        }

        private TargetEffectInvocation invocation(
                int pc, String name, List<Object> arguments) {
            return new TargetEffectInvocation(
                    sequence, pc, name, copyVmArguments(arguments));
        }
    }

    private static List<Object> copyVmArguments(List<Object> arguments) {
        var result = new ArrayList<Object>(arguments.size());
        for (Object value : arguments) {
            if (value instanceof VectorValue vector) {
                result.add(new VectorValue(vector.x(), vector.y(), vector.z()));
            } else {
                result.add(value);
            }
        }
        return List.copyOf(result);
    }

    private static List<Object> freezeArguments(List<Object> arguments) {
        var result = new ArrayList<Object>(arguments.size());
        for (Object value : arguments) {
            if (value instanceof VectorValue vector) {
                result.add(new Vector(vector.x(), vector.y(), vector.z()));
            } else if (value == null
                    || value instanceof String
                    || value instanceof Boolean
                    || value instanceof Number) {
                result.add(value);
            } else {
                throw new IllegalStateException(
                        "unsupported cinematic callback argument " + value.getClass().getName());
            }
        }
        return java.util.Collections.unmodifiableList(result);
    }

    private static Vector freezeVector(String api, Object value) {
        if (!(value instanceof VectorValue vector)) {
            // A871A0 checks Lua arguments2/3 with A649E0 and raises
            // A65360 before dereferencing userdata. The unchanged2297.scp
            // body of unit 15114 really passes nil as its start vector.
            throw new UnsupportedOperationException("source native Lua userdata argument rejected: " + api + " vector=" + value);
        }
        return new Vector(vector.x(), vector.y(), vector.z());
    }

    private static Vector requireVector(String api, Vector value) {
        if (value == null) {
            throw new IllegalStateException(api + " scene vector missing");
        }
        return value;
    }

    private static String requireString(String api, Object value) {
        if (!(value instanceof String text)) {
            throw new IllegalStateException(api + " string argument missing");
        }
        return text;
    }

    static boolean luaTruth(Object value) {
        // A88FF0/A871A0 -> A982C0 -> A64AD0 uses lua_toboolean:
        // only nil and boolean false are false. Unit 15114's unchanged
        // callback really passes the STRING "true"; do not parse strings,
        // reject them as a Java type, or treat numeric zero as false.
        return value != null && !Boolean.FALSE.equals(value);
    }

    private static void requireArity(String api, List<Object> arguments, int count) {
        if (arguments.size() != count) {
            throw new IllegalStateException(
                    api + " signature drift argc=" + arguments.size());
        }
    }

    public record Vector(float x, float y, float z) {
        public Vector {
            if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z)) {
                throw new IllegalArgumentException("finite source vector required");
            }
        }

        private VectorValue mutable() {
            return new VectorValue(x, y, z);
        }
    }

    public record PcEvent(int pc, String api, List<Object> arguments) {
        public PcEvent {
            arguments = java.util.Collections.unmodifiableList(new ArrayList<>(arguments));
        }
    }

    public record SetterEvent(
            int pc,
            String api,
            List<Object> arguments,
            SourceCinematicTraceOverride traceBefore,
            SourceCinematicTraceOverride traceAfter,
            SourceCinematicTargetEffect.State targetBefore,
            SourceCinematicTargetEffect.State targetAfter) {
        public SetterEvent {
            arguments = List.copyOf(arguments);
        }
    }

    public record SceneQuery(
            int pc, String api, List<Object> arguments, Vector value) {
        public SceneQuery {
            arguments = List.copyOf(arguments);
        }
    }

    public record RayRequest(
            int pc,
            Vector start,
            Vector end,
            boolean randomTarget,
            SourceCinematicTraceOverride trace,
            SourceCinematicTargetEffect.State target) {}

    public record RayInvocation(RayRequest request, boolean admitted) {}

    public record Execution(
            ResolvedSite site,
            boolean actualReturn,
            int executedInstructions,
            int lastPc,
            List<PcEvent> pcEvents,
            List<SetterEvent> setters,
            List<SceneQuery> queries,
            List<RayInvocation> rays,
            SourceCinematicTraceOverride traceAfter,
            SourceCinematicTargetEffect.State targetAfter) {
        public Execution {
            pcEvents = List.copyOf(pcEvents);
            setters = List.copyOf(setters);
            queries = List.copyOf(queries);
            rays = List.copyOf(rays);
        }
    }

    public static final class UnsupportedSourceApiException
            extends UnsupportedOperationException {
        private final String programIdentity;
        private final String function;
        private final List<String> apis;

        public UnsupportedSourceApiException(
                String programIdentity, String function, List<String> apis) {
            super("source cinematic callback native API binding OPEN"
                    + " function=" + function
                    + " apis=" + List.copyOf(apis)
                    + " program=" + programIdentity);
            this.programIdentity = programIdentity;
            this.function = function;
            this.apis = List.copyOf(apis);
        }

        public String programIdentity() {
            return programIdentity;
        }

        public String function() {
            return function;
        }

        public List<String> apis() {
            return apis;
        }
    }
}
