package dev.capsulearena.client.camera;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.Gson;
import com.google.gson.JsonElement;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** Literal attributed SCP camera call sequences; runtime stays fail-closed. */
public final class SourceSpecialCameraRegistry {
    private static final String RESOURCE =
            ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/special_camera_profiles.json");
    private static final String CURRENT_RESOURCE =
            ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/current_camera_programs.json");
    /** Programs content packs supply for their own units: a table built from the packs'
     * rows, absent when no pack adds one. */
    private static final String CONTENT_RESOURCE =
            ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/content_camera_programs.json");
    private static volatile Root cached;
    private static Map<String,RoleProfile> byProgramIdentity;
    private static CurrentLibrary currentLibrary;
    private static ContentLibrary contentLibrary;

    private SourceSpecialCameraRegistry() {}

    public static WeaponProfile profile(int sourceWeaponId) {
        return root().weapons().get(Integer.toString(sourceWeaponId));
    }

    public static CurrentLibrary currentLibrary() {
        root();
        return currentLibrary;
    }

    public static ContentLibrary contentLibrary() {
        root();
        return contentLibrary;
    }

    /** Weapon numbers are reused across client versions. Prefer the current unit's
     * literal function AND prototype hash; never borrow by a similar model/name. */
    public static RoleProfile runtimeProgram(int sourceWeaponId,
            dev.capsulearena.combat.SourceScriptAnimationGate gate) {
        if (gate != null && gate.declared()) {
            root();
            return byProgramIdentity.get(gate.function()+"|"+gate.prototypeSha256());
        }
        var weapon = profile(sourceWeaponId);
        return weapon == null ? null : weapon.roles().get("ranged");
    }

    public static Root root() {
        Root current = cached;
        if (current != null) return current;
        synchronized (SourceSpecialCameraRegistry.class) {
            if (cached != null) return cached;
            var identities = new java.util.HashMap<String, RoleProfile>();
            Root loaded;
            try (var stream = dev.capsulearena.content.PrivateContentStreams.open(RESOURCE)) {
                if (stream == null) {
                    loaded = new Root(1, 0, 0, 0, 0, 0, 0, Map.of(), 0, 0, 0, 0, 0, 0, 0, 0, List.of(), Map.of(), "empty", "empty");
                } else {
                    loaded = new Gson().fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), Root.class);
                    validate(loaded);
                    loaded.weapons().values().forEach(w -> w.roles().values().forEach(p ->
                            identities.putIfAbsent(p.function() + "|" + p.prototypeSha256(), p)));
                }
                try (var supplement = dev.capsulearena.content.PrivateContentStreams.open(CURRENT_RESOURCE)) {
                    if (supplement == null) {
                        currentLibrary = new CurrentLibrary(1, 0, 0, 0, 0, Map.of(), List.of(), Map.of(), "empty");
                    } else {
                        var currentPrograms = new Gson().fromJson(new InputStreamReader(
                                supplement, StandardCharsets.UTF_8), CurrentLibrary.class);
                        validateCurrentLibrary(currentPrograms, identities);
                        identities.putAll(currentPrograms.programs());
                        currentLibrary = currentPrograms;
                    }
                }
                try (var content = dev.capsulearena.content.PrivateContentStreams.open(CONTENT_RESOURCE)) {
                    var contentPrograms = content == null ? ContentLibrary.EMPTY : new Gson().fromJson(
                            new InputStreamReader(content, StandardCharsets.UTF_8), ContentLibrary.class);
                    validateContentLibrary(contentPrograms, identities);
                    identities.putAll(contentPrograms.programs());
                    contentLibrary = contentPrograms;
                }
                byProgramIdentity = Map.copyOf(identities);
                cached = loaded;
                return loaded;
            } catch (Exception exception) {
                throw new IllegalStateException(
                        "cannot load source special camera registry", exception);
            }
        }
    }

    private static void validate(Root root) {
        if (root == null || root.schemaVersion() != 1
                || root.weaponCount() != root.weapons().size()
                || root.literalCallCount() != root.callCount()
                || root.unresolvedArgumentCallCount() != 0
                || root.typedConsumerCallCount() != root.callCount()
                || root.luaOverloadBindingReverseRequiredCallCount() != 0
                || root.controlFlowProgramCount() != root.weaponCount()
                || root.controlFlowCameraCallAssignmentCount() != root.callCount()
                || root.controlFlowOpcodes() == null
                || !"source-corpus-camera-runtime-consumed-current-client-original-differential-open"
                .equals(root.runtimeStatus())) {
            throw new IllegalStateException("source special camera corpus drift");
        }
        int calls = 0;
        for (WeaponProfile weapon : root.weapons().values()) {
            if (weapon == null || weapon.roles() == null) {
                throw new IllegalStateException("invalid source camera weapon profile");
            }
            for (RoleProfile role : weapon.roles().values()) {
                calls += validateRole(role);
            }
        }
        if (calls != root.callCount()) {
            throw new IllegalStateException("source special camera call count drift");
        }
    }

    private static int validateRole(RoleProfile role) {
        if (role == null || role.function() == null || role.function().isBlank()
                || role.prototypeSha256() == null
                || role.prototypeSha256().length() != 64
                || role.controlFlowTemplateSha256() == null
                || role.controlFlowTemplateSha256().length() != 64) {
            throw new IllegalStateException("invalid source camera role identity");
        }
        if (role.controlFlow() == null || role.calls() == null
                || role.codeWords() == null || role.constantPool() == null
                || role.codeWords().size() != role.controlFlow().instructionCount()
                || role.maxStackSize() <= 0 || role.maxStackSize() > 250
                || role.parameterCount() <= 0
                || role.parameterCount() > role.maxStackSize()) {
            throw new IllegalStateException("source camera bytecode payload drift");
        }
        int previousPc = -1;
        for (CameraCall call : role.calls()) {
            if (!isSupportedSourceApi(call.api()) || call.pc() < previousPc) {
                throw new IllegalStateException("invalid source camera call sequence");
            }
            if ("SetAssailantLookAtRotate".equals(call.api())
                    && (!"method".equals(call.dispatch())
                    || !call.allArgumentsLiteral()
                    || !call.arguments().isEmpty())) {
                throw new IllegalStateException("look-at call signature drift");
            }
            previousPc = call.pc();
        }
        validateControlFlow(role);
        return role.calls().size();
    }

    private static void validateCurrentLibrary(CurrentLibrary library,
            Map<String,RoleProfile> historical) {
        if (library == null || library.schemaVersion() != 1
                || library.programs() == null
                || library.programs().size() != library.programCount()
                || library.formBindings() == null
                || library.formBindings().size() != library.additionalFormCount()
                || library.scriptSha256() == null
                || !"exact-current-scp-payload-not-original-client-or-pixel-parity"
                        .equals(library.claimStatus())) {
            throw new IllegalStateException("exact current camera library drift");
        }
        int calls = 0;
        for (var entry : library.programs().entrySet()) {
            var role = entry.getValue();
            calls += validateRole(role);
            if (!entry.getKey().equals(role.function()+"|"+role.prototypeSha256())
                    || historical.containsKey(entry.getKey())
                    || role.scriptFiles() == null || role.scriptFiles().isEmpty()
                    || !role.scriptFiles().stream().allMatch(s ->
                            library.scriptSha256().getOrDefault(s,"").matches("[a-f0-9]{64}"))) {
                throw new IllegalStateException("current camera program identity/source collision");
            }
        }
        var units = new java.util.HashSet<String>();
        var bound = new java.util.HashSet<String>();
        for (var binding : library.formBindings()) {
            var program = library.programs().get(binding.programIdentity());
            if (!units.add(binding.unit()) || program == null
                    || !program.scriptFiles().contains(binding.scriptFile())) {
                throw new IllegalStateException("current camera form binding drift");
            }
            bound.add(binding.programIdentity());
        }
        if (calls != library.cameraCallCount() || !bound.equals(library.programs().keySet())) {
            throw new IllegalStateException("current camera program/call coverage drift");
        }
    }

    /** Pack-supplied programs pass the same per-program checks as the original ones. Each is
     * keyed by its own function|prototype identity, never replaces an original or current
     * program, and is bound to the units whose slot 3 names it (one program per unit). */
    static void validateContentLibrary(ContentLibrary library,
            Map<String,RoleProfile> existing) {
        if (library == null || library.schemaVersion() != 1
                || library.programs() == null || library.formBindings() == null
                || library.programCount() != library.programs().size()
                || library.formBindingCount() != library.formBindings().size()) {
            throw new IllegalStateException("content camera program table drift");
        }
        for (var entry : library.programs().entrySet()) {
            var role = entry.getValue();
            validateRole(role);
            if (!entry.getKey().equals(role.function()+"|"+role.prototypeSha256())
                    || existing.containsKey(entry.getKey())
                    || role.scriptFiles() == null || role.scriptFiles().isEmpty()) {
                throw new IllegalStateException("content camera program identity/collision: " + entry.getKey());
            }
        }
        var units = new java.util.HashSet<String>();
        var bound = new java.util.HashSet<String>();
        for (var binding : library.formBindings()) {
            var program = library.programs().get(binding.programIdentity());
            if (binding.unit() == null || !units.add(binding.unit()) || program == null
                    || !program.scriptFiles().contains(binding.scriptFile())) {
                throw new IllegalStateException("content camera form binding drift");
            }
            bound.add(binding.programIdentity());
        }
        if (!bound.equals(library.programs().keySet())) {
            throw new IllegalStateException("content camera program bound to no unit");
        }
    }

    private static void validateControlFlow(RoleProfile role) {
        var flow = role.controlFlow();
        if (flow == null || flow.instructionCount() <= 0
                || flow.basicBlockCount() != flow.basicBlocks().size()
                || flow.cameraCallAssignmentCount() != role.calls().size()
                || !"exact-lua50-pc-graph-runtime-predicate-values-not-inferred"
                .equals(flow.claimStatus())) {
            throw new IllegalStateException("source camera control-flow drift");
        }
        var starts = new java.util.HashSet<Integer>();
        var assigned = new java.util.HashSet<Integer>();
        for (BasicBlock block : flow.basicBlocks()) starts.add(block.startPc());
        for (BasicBlock block : flow.basicBlocks()) {
            if (block.endPc() < block.startPc()
                    || !starts.containsAll(block.successorPcs())) {
                throw new IllegalStateException("source camera basic-block edge drift");
            }
            assigned.addAll(block.cameraCallPcs());
        }
        var callPcs = new java.util.HashSet<Integer>();
        for (CameraCall call : role.calls()) callPcs.add(call.pc());
        if (!assigned.equals(callPcs)) {
            throw new IllegalStateException("source camera call/block assignment drift");
        }
    }

    private static boolean isSupportedSourceApi(String api) {
        return switch (api) {
            case "SetCameraPos", "SetCameraPosEx", "SetDestOffsetPos",
                 "SetCameraRotate", "SetCameraNormal",
                 "SetAssailantLookAtRotate" -> true;
            default -> false;
        };
    }

    public record Root(int schemaVersion, int weaponCount, int callCount,
                       int literalCallCount, int unresolvedArgumentCallCount,
                       int controlFlowTemplateCount, int apiSequenceTemplateCount,
                       Map<String, Integer> signatureCallCounts,
                       int directSetterSignatureCallCount,
                       int luaTinkerNormalizedSignatureCallCount,
                       int typedConsumerCallCount,
                       int luaOverloadBindingReverseRequiredCallCount,
                       int controlFlowProgramCount,
                       int controlFlowBasicBlockCount,
                       int controlFlowBranchBlockCount,
                       int controlFlowCameraCallAssignmentCount,
                       List<String> controlFlowOpcodes,
                       Map<String, WeaponProfile> weapons,
                       String runtimeStatus, String claimStatus) {}
    public record WeaponProfile(Map<String, RoleProfile> roles) {}
    public record CurrentLibrary(int schemaVersion, int declaredFormCount,
                                 int additionalFormCount, int programCount,
                                 int cameraCallCount, Map<String,String> scriptSha256,
                                 List<CurrentFormBinding> formBindings,
                                 Map<String,RoleProfile> programs, String claimStatus) {}
    public record CurrentFormBinding(String unit, int sourceWeaponId,
                                     String programIdentity, String scriptFile) {}
    public record ContentLibrary(int schemaVersion, int programCount, int formBindingCount,
                                 Map<String,RoleProfile> programs,
                                 List<CurrentFormBinding> formBindings) {
        static final ContentLibrary EMPTY = new ContentLibrary(1, 0, 0, Map.of(), List.of());
    }
    public record RoleProfile(String function, List<String> scriptFiles,
                              String prototypeSha256,
                              String controlFlowTemplateSha256,
                              ControlFlowProgram controlFlow,
                              List<JsonElement> constantPool,
                              List<Long> codeWords,
                              int parameterCount, int maxStackSize,
                              List<CameraCall> calls) {}
    public record CameraCall(String api, String dispatch,
                             List<JsonElement> arguments,
                             boolean allArgumentsLiteral, int pc) {}
    public record ControlFlowProgram(int entryPc, int instructionCount,
                                     int basicBlockCount, int branchBlockCount,
                                     int cameraCallAssignmentCount,
                                     List<String> opcodes,
                                     List<BasicBlock> basicBlocks,
                                     String claimStatus) {}
    public record BasicBlock(int startPc, int endPc,
                             List<Integer> successorPcs,
                             List<Integer> cameraCallPcs) {}
}
