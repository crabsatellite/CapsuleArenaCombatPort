package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import dev.capsulearena.client.camera.SourceSpecialCameraScriptVm;

/**
 * Exact current-form {@code CUnitAttackFSM+0xB6C} callback programs.
 *
 * <p>The binding key deliberately includes the playable form, weapon, parent
 * gate function and prototype, setter PC, and callback name. Callback names
 * are not globally unique across SCP files, so this class never exposes a
 * name-only resolver.</p>
 */
public final class SourceCinematicCallbackPrograms {
    private static final String RESOURCE =
            ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/cinematic_special_callbacks.json");
    private static final Set<String> SUPPORTED_APIS = Set.of(
            "GetRangedAttackStartPos_A",
            "GetRangedAttackStartPos_B",
            "RangedAttackEffectScript",
            "SetTargetDamageEffAxisY",
            "SetTargetDamageEffSize",
            "SetTargetDamageEffect",
            "SetTraceEffSize",
            "SetTraceEffect",
            "SpecialTargetPos",
            "vector3");
    private static final Validated VALIDATED = load();

    private SourceCinematicCallbackPrograms() {}

    public static Library library() {
        return VALIDATED.library();
    }

    public static List<Program> all() {
        return VALIDATED.library().callbacks();
    }

    public static List<FormBinding> bindings() {
        return VALIDATED.library().formBindings();
    }

    public static List<WriterProgram> writers() {
        return VALIDATED.library().writerPrograms();
    }

    public static List<ResolvedSite> resolvedSites() {
        return VALIDATED.resolvedSites();
    }

    public static List<UnresolvedSite> unresolvedSites() {
        return VALIDATED.unresolvedSites();
    }

    /**
     * Resolve one literal {@code SpecialScriptFuncStr} setter site.
     *
     * @throws IllegalArgumentException if any key component is wrong or if the
     *     exact source callback remains OPEN.
     */
    public static ResolvedSite resolve(BindingKey key) {
        Objects.requireNonNull(key, "binding key");
        Site site = VALIDATED.sites().get(key);
        if (site == null) {
            throw new IllegalArgumentException("missing exact cinematic callback binding " + key);
        }
        if (site.program() == null) {
            throw new IllegalArgumentException(
                    "cinematic callback binding remains OPEN "
                            + key + " resolution=" + site.setter().resolution());
        }
        return new ResolvedSite(key, site.binding(), site.setter(), site.program());
    }

    private static Validated load() {
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(RESOURCE)) {
            if (stream == null) {
                return new Validated(new Library(0, List.of(), 0, List.of(), 1, "", List.of(), 0, List.of()), Map.of(), List.of(), List.of());
            }
            Library library = new Gson().fromJson(
                    new InputStreamReader(stream, StandardCharsets.UTF_8), Library.class);
            return validate(library);
        } catch (RuntimeException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException("cinematic callback source unavailable", error);
        }
    }

    private static Validated validate(Library library) {
        if (library == null
                || library.schemaVersion() != 1
                || !dev.capsulearena.content.RuntimeTableIdentity.wellFormed(library.sourceExeSha256())) {
            throw new IllegalStateException("cinematic callback catalog identity drift");
        }
        if (library.callbackCount() <= 0
                || library.formBindingCount() <= 0
                || library.writerProgramCount() <= 0
                || library.callbackCount() != library.callbacks().size()
                || library.formBindingCount() != library.formBindings().size()
                || library.writerProgramCount() != library.writerPrograms().size()) {
            throw new IllegalStateException("cinematic callback declarative count drift");
        }

        Map<String, Program> programs = new LinkedHashMap<>();
        for (Program program : library.callbacks()) {
            requireText(program.scriptFile(), "callback script");
            requireText(program.function(), "callback function");
            requireHash(program.prototypeSha256(), "callback prototype");
            requireHash(program.scriptSha256(), "callback script");
            String identity = program.scriptFile() + "|" + program.function()
                    + "|" + program.prototypeSha256();
            if (!identity.equals(program.identity())
                    || program.parameterCount() != 1
                    || program.maxStackSize() < 1
                    || program.codeWords().isEmpty()
                    || program.constants() == null
                    || program.calls().isEmpty()
                    || program.parents().isEmpty()
                    || programs.put(identity, program) != null) {
                throw new IllegalStateException("invalid cinematic callback program " + identity);
            }
            for (Call call : program.calls()) {
                if (call.pc() < 0 || !SUPPORTED_APIS.contains(call.api())) {
                    throw new IllegalStateException(
                            "unsupported cinematic callback API " + call.api());
                }
                boolean vector = "vector3".equals(call.api());
                if (vector != "global".equals(call.dispatch())
                        || (!vector && (!"method".equals(call.dispatch())
                        || !"actor".equals(call.receiverSource())))) {
                    throw new IllegalStateException(
                            "cinematic callback dispatch drift " + program.identity()
                                    + " pc=" + call.pc());
                }
            }
        }
        if (programs.size() != library.callbackCount()) {
            throw new IllegalStateException("duplicate cinematic callback identity");
        }

        Map<String, WriterProgram> writers = new LinkedHashMap<>();
        for (WriterProgram writer : library.writerPrograms()) {
            requireText(writer.function(), "writer function");
            requireText(writer.scriptFile(), "writer script");
            requireHash(writer.prototypeSha256(), "writer prototype");
            requireHash(writer.scriptSha256(), "writer script");
            String identity = writer.function() + "|" + writer.prototypeSha256();
            if (!identity.equals(writer.programIdentity())
                    || writer.setterCalls() == null
                    || writer.setterCalls().isEmpty()
                    || writer.currentForms() == null
                    || writer.currentForms().isEmpty()
                    || writers.put(identity, writer) != null) {
                throw new IllegalStateException("invalid cinematic callback writer " + identity);
            }
        }
        if (writers.size() != library.writerProgramCount()) {
            throw new IllegalStateException("duplicate cinematic callback writer identity");
        }

        Map<BindingKey, Site> sites = new LinkedHashMap<>();
        List<ResolvedSite> resolvedSites = new ArrayList<>();
        List<UnresolvedSite> unresolvedSites = new ArrayList<>();
        Set<String> referencedPrograms = new LinkedHashSet<>();
        Set<OpenSetterKey> openSetters = new LinkedHashSet<>();
        Set<String> formIdentities = new HashSet<>();
        for (FormBinding binding : library.formBindings()) {
            requireText(binding.unit(), "binding form");
            requireText(binding.parentFunction(), "binding parent function");
            requireText(binding.parentProgramIdentity(), "binding parent identity");
            requireText(binding.scriptFile(), "binding script");
            requireHash(binding.parentPrototypeSha256(), "binding parent prototype");
            requireHash(binding.unitSourceSha256(), "binding unit source");
            String formIdentity = binding.unit() + "|" + binding.sourceWeaponId()
                    + "|" + binding.parentProgramIdentity();
            if (!formIdentities.add(formIdentity) || binding.setterCalls().isEmpty()) {
                throw new IllegalStateException("duplicate/empty cinematic form binding "
                        + formIdentity);
            }
            WriterProgram writer = writers.get(binding.parentProgramIdentity());
            if (writer == null
                    || !writer.function().equals(binding.parentFunction())
                    || !writer.prototypeSha256().equals(binding.parentPrototypeSha256())
                    || !writer.scriptFile().equals(binding.scriptFile())
                    || writer.currentForms().stream().noneMatch(form ->
                    form.unit().equals(binding.unit())
                            && form.sourceWeaponId() == binding.sourceWeaponId())) {
                throw new IllegalStateException("cinematic parent writer join drift "
                        + formIdentity);
            }
            for (SetterCall setter : binding.setterCalls()) {
                requireText(setter.function(), "setter callback name");
                requireText(setter.resolution(), "setter resolution");
                if (setter.pc() < 0 || writer.setterCalls().stream().noneMatch(call ->
                        call.pc() == setter.pc()
                                && call.function().equals(setter.function()))) {
                    throw new IllegalStateException("cinematic setter/writer join drift "
                            + formIdentity + " pc=" + setter.pc());
                }
                BindingKey key = new BindingKey(
                        binding.unit(), binding.sourceWeaponId(),
                        binding.parentFunction(), binding.parentPrototypeSha256(),
                        setter.pc(), setter.function());
                Program program = null;
                if (setter.callbackIdentity() == null) {
                    if (!"source-callback-missing-open".equals(setter.resolution())) {
                        throw new IllegalStateException(
                                "unattributed open cinematic callback " + key);
                    }
                    openSetters.add(new OpenSetterKey(
                            binding.unit(), binding.scriptFile(),
                            setter.function(), setter.pc()));
                } else {
                    if (!"exact-same-scp-prototype".equals(setter.resolution())) {
                        throw new IllegalStateException(
                                "non-exact cinematic callback resolution " + key);
                    }
                    program = programs.get(setter.callbackIdentity());
                    if (program == null
                            || !program.function().equals(setter.function())
                            || !program.scriptFile().equals(binding.scriptFile())
                            || program.parents().stream().noneMatch(parent ->
                            parent.callPc() == setter.pc()
                                    && parent.callbackFunction().equals(setter.function())
                                    && parent.parentFunction().equals(binding.parentFunction())
                                    && parent.parentPrototypeSha256()
                                    .equals(binding.parentPrototypeSha256())
                                    && parent.scriptFile().equals(binding.scriptFile()))) {
                        throw new IllegalStateException(
                                "cinematic callback/source parent join drift " + key);
                    }
                    referencedPrograms.add(program.identity());
                }
                Site site = new Site(binding, setter, program);
                if (sites.put(key, site) != null) {
                    throw new IllegalStateException(
                            "duplicate exact cinematic callback site " + key);
                }
                if (program == null) {
                    unresolvedSites.add(new UnresolvedSite(key, binding, setter));
                } else {
                    resolvedSites.add(new ResolvedSite(key, binding, setter, program));
                }
            }
        }
        if (formIdentities.size() != library.formBindingCount()
                || !referencedPrograms.equals(programs.keySet())) {
            throw new IllegalStateException(
                    "cinematic callback current-form coverage drift");
        }

        Set<OpenSetterKey> declaredOpen = new LinkedHashSet<>();
        for (UnresolvedSetter setter : library.unresolvedCurrentSetterCalls()) {
            declaredOpen.add(new OpenSetterKey(
                    setter.unit(), setter.scriptFile(), setter.function(), setter.pc()));
        }
        if (declaredOpen.size() != library.unresolvedCurrentSetterCalls().size()
                || !declaredOpen.equals(openSetters)) {
            throw new IllegalStateException(
                    "cinematic callback OPEN-setter declaration drift");
        }
        return new Validated(
                library,
                Map.copyOf(sites),
                List.copyOf(resolvedSites),
                List.copyOf(unresolvedSites));
    }

    private static void requireText(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(label + " missing");
        }
    }

    private static void requireHash(String value, String label) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalStateException(label + " SHA-256 missing");
        }
    }

    private static List<JsonElement> freezeJson(List<JsonElement> values) {
        if (values == null) {
            return null;
        }
        return values.stream().map(value -> value == null ? null : value.deepCopy()).toList();
    }

    private static <T> List<T> freeze(List<T> values) {
        return values == null ? List.of() : List.copyOf(values);
    }

    public record Library(
            int callbackCount,
            List<Program> callbacks,
            int formBindingCount,
            List<FormBinding> formBindings,
            int schemaVersion,
            String sourceExeSha256,
            List<UnresolvedSetter> unresolvedCurrentSetterCalls,
            int writerProgramCount,
            List<WriterProgram> writerPrograms) {
        public Library {
            callbacks = freeze(callbacks);
            formBindings = freeze(formBindings);
            unresolvedCurrentSetterCalls = freeze(unresolvedCurrentSetterCalls);
            writerPrograms = freeze(writerPrograms);
        }
    }

    public record Program(
            List<Call> calls,
            List<Long> codeWords,
            List<JsonElement> constants,
            String function,
            String identity,
            int maxStackSize,
            int parameterCount,
            List<Parent> parents,
            String prototypeSha256,
            String scriptFile,
            String scriptSha256) {
        public Program {
            calls = freeze(calls);
            codeWords = freeze(codeWords);
            constants = freezeJson(constants);
            parents = freeze(parents);
        }

        public SourceSpecialCameraScriptVm.BytecodeProgram bytecode() {
            return new SourceSpecialCameraScriptVm.BytecodeProgram(
                    constants, codeWords, parameterCount, maxStackSize);
        }
    }

    public record Call(
            String api,
            List<JsonElement> arguments,
            String dispatch,
            int pc,
            String receiverSource) {
        public Call {
            arguments = freezeJson(arguments);
        }
    }

    public record Parent(
            int callPc,
            String callbackFunction,
            String parentFunction,
            String parentPrototypeSha256,
            String scriptFile) {}

    public record FormBinding(
            String parentFunction,
            String parentProgramIdentity,
            String parentPrototypeSha256,
            String scriptFile,
            List<SetterCall> setterCalls,
            int sourceWeaponId,
            String unit,
            String unitSourceSha256) {
        public FormBinding {
            setterCalls = freeze(setterCalls);
        }
    }

    public record SetterCall(
            String callbackIdentity,
            String function,
            int pc,
            String resolution) {}

    public record WriterProgram(
            List<CurrentForm> currentForms,
            String function,
            String programIdentity,
            String prototypeSha256,
            String scriptFile,
            String scriptSha256,
            List<WriterSetterCall> setterCalls) {
        public WriterProgram {
            currentForms = freeze(currentForms);
            setterCalls = freeze(setterCalls);
        }
    }

    public record CurrentForm(int sourceWeaponId, String unit) {}
    public record WriterSetterCall(String function, int pc) {}
    public record UnresolvedSetter(String function, int pc, String scriptFile, String unit) {}

    public record BindingKey(
            String form,
            int sourceWeaponId,
            String parentFunction,
            String parentPrototypeSha256,
            int setterPc,
            String callbackFunction) {
        public BindingKey {
            Objects.requireNonNull(form, "form");
            Objects.requireNonNull(parentFunction, "parentFunction");
            Objects.requireNonNull(parentPrototypeSha256, "parentPrototypeSha256");
            Objects.requireNonNull(callbackFunction, "callbackFunction");
        }
    }

    public record ResolvedSite(
            BindingKey key,
            FormBinding binding,
            SetterCall setter,
            Program program) {}

    public record UnresolvedSite(
            BindingKey key,
            FormBinding binding,
            SetterCall setter) {}

    private record Site(FormBinding binding, SetterCall setter, Program program) {}
    private record OpenSetterKey(String unit, String scriptFile, String function, int pc) {}
    private record Validated(
            Library library,
            Map<BindingKey, Site> sites,
            List<ResolvedSite> resolvedSites,
            List<UnresolvedSite> unresolvedSites) {}
}
