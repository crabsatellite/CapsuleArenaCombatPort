package dev.capsulearena.client.camera;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.capsulearena.combat.SourceScriptAnimationGate;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** The built-in units' camera programs, as their content packs supply them: the table their spec rows build passes
 * the registry's checks, each slot-3 gate names its program, and the engine VM runs each program exactly as official
 * Lua 5.0.3 runs the unit's script text (scripts/compile_builtin_special.py records that run per viewpoint). */
class ContentCameraProgramsTest {
    private static final Path UNITS = Path.of("builtin/units");
    private static final String TABLE = "runtime/content_camera_programs.json";
    private static final List<String> SPECIALS = List.of("fish", "reset_dragon", "corona", "kurohane");

    private static JsonObject spec(String unit) throws Exception {
        return JsonParser.parseString(Files.readString(UNITS.resolve(unit).resolve("unit-spec.json"))).getAsJsonObject();
    }

    /** Slot 3's gate as the built unit has it: the pack builder names each token's clip from the spec's weapon
     * actions (token, action, clip), replacing the spec's placeholder animations. */
    private static SourceScriptAnimationGate gate(JsonObject spec) {
        var weapon = spec.getAsJsonObject("definition").getAsJsonObject("combat").getAsJsonObject("weaponSlots")
                .getAsJsonObject("3").deepCopy();
        var animations = new JsonObject();
        for (var token : spec.getAsJsonObject("weaponActions").getAsJsonObject("3").getAsJsonObject("tokens").entrySet())
            animations.add(token.getKey(), spec.getAsJsonObject("actions").get(token.getValue().getAsString()));
        weapon.add("animations", animations);
        return SourceScriptAnimationGate.fromWeapon(weapon);
    }

    /** The table as the pack rows merge it: one skeleton, every unit's program and binding. */
    private static SourceSpecialCameraRegistry.ContentLibrary library() throws Exception {
        var programs = new JsonObject();
        var bindings = new com.google.gson.JsonArray();
        for (String unit : SPECIALS) {
            var spec = spec(unit);
            for (var item : spec.getAsJsonArray("tableRows")) {
                var row = item.getAsJsonObject();
                if (!row.get("table").getAsString().equals(TABLE) || row.getAsJsonArray("path").isEmpty()) continue;
                String collection = row.getAsJsonArray("path").get(0).getAsString();
                if (collection.equals("programs")) programs.add(row.get("key").getAsString(), row.get("value"));
                else {
                    var binding = row.getAsJsonObject("value").deepCopy();
                    binding.addProperty("unit", spec.get("unitId").getAsString());
                    bindings.add(binding);
                }
            }
        }
        var root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("programCount", programs.size());
        root.addProperty("formBindingCount", bindings.size());
        root.add("programs", programs);
        root.add("formBindings", bindings);
        return new Gson().fromJson(root, SourceSpecialCameraRegistry.ContentLibrary.class);
    }

    @Test void builtInProgramsPassTheRegistryChecksAndBindTheirGates() throws Exception {
        var library = library();
        var existing = new HashMap<String, SourceSpecialCameraRegistry.RoleProfile>();
        SourceSpecialCameraRegistry.root().weapons().values().forEach(w -> w.roles().values().forEach(p ->
                existing.putIfAbsent(p.function() + "|" + p.prototypeSha256(), p)));
        existing.putAll(SourceSpecialCameraRegistry.currentLibrary().programs());
        SourceSpecialCameraRegistry.validateContentLibrary(library, existing);
        assertEquals(SPECIALS.size(), library.programs().size());
        for (String unit : SPECIALS) {
            var spec = spec(unit);
            var gate = gate(spec);
            assertTrue(gate.declared(), unit);
            assertNotNull(library.programs().get(gate.function() + "|" + gate.prototypeSha256()), unit);
        }
        // A program cannot replace an original one, and its key is its own identity.
        var original = existing.entrySet().iterator().next();
        var clash = new SourceSpecialCameraRegistry.ContentLibrary(1, 1, 0, Map.of(original.getKey(), original.getValue()), List.of());
        assertThrows(IllegalStateException.class, () -> SourceSpecialCameraRegistry.validateContentLibrary(clash, existing));
        var program = library.programs().values().iterator().next();
        var renamed = new SourceSpecialCameraRegistry.ContentLibrary(1, 1, 0, Map.of("Other|" + program.prototypeSha256(), program), List.of());
        assertThrows(IllegalStateException.class, () -> SourceSpecialCameraRegistry.validateContentLibrary(renamed, existing));
    }

    @Test void engineVmMatchesOfficialLuaForEveryBuiltInSpecialAndViewpoint() throws Exception {
        var library = library();
        for (String unit : SPECIALS) {
            var spec = spec(unit);
            var gate = gate(spec);
            var program = library.programs().get(gate.function() + "|" + gate.prototypeSha256());
            for (String mode : List.of("local", "target")) {
                String key = unit + "/" + mode;
                boolean target = mode.equals("target");
                var session = new SourceSpecialCameraScriptSession(program,
                        new SourceSpecialCameraStateMachine.NormalProfile(100, 300, 40, 1), !target, target);
                var cameraRows = new ArrayList<String[]>();
                var actionRows = new ArrayList<String[]>();
                var actionPcs = new ArrayList<Integer>();
                int clocks = 0, cameraCalls = 0;
                String[] complete = null;
                for (String line : Files.readAllLines(UNITS.resolve(unit).resolve("special-trace-" + mode + ".csv"))) {
                    String[] fields = line.split(",");
                    switch (fields[0]) {
                        case "trace" -> { cameraRows.add(fields); continue; }
                        case "action" -> { actionRows.add(fields); continue; }
                        case "complete" -> { complete = fields; continue; }
                        case "clock" -> { }
                        default -> { continue; }
                    }
                    int update = Integer.parseInt(fields[3]);
                    assertEquals(clocks++, update, key);
                    assertEquals(Integer.parseInt(fields[5]), session.combo(), key);
                    // The native caller admits Lua at update 0 and whenever the current action's handle has completed.
                    var result = update == 0 ? session.initializeNativeCallback((id, size) -> 0, 0)
                            : session.advanceNativeUpdate((id, size) -> 0, 0, fields[7].equals("1"));
                    assertEquals(fields[7].equals("1"), result != null, key);
                    assertEquals(Integer.parseInt(fields[6]), session.combo(), key);
                    assertEquals(fields[8].equals("1"), session.callbackActive(), key);
                    assertEquals(Long.parseLong(fields[4]), session.sourceTimeMillis(), key);
                    // The session's action list belongs to its last invocation.
                    assertEquals(actionRows.size(), result == null ? 0 : session.actionCallPcs().size(), key + " update " + update);
                    for (int i = 0; i < actionRows.size(); i++) {
                        assertEquals(Integer.parseInt(actionRows.get(i)[8]), session.actionCallPcs().get(i), key);
                        assertEquals(actionRows.get(i)[6], gate.actions().get(actionPcs.size()).name(), key);
                        actionPcs.add(session.actionCallPcs().get(i));
                    }
                    actionRows.clear();
                    var actual = result == null ? List.<SourceSpecialCameraScriptVm.CameraInvocation>of() : result.cameraInvocations();
                    assertEquals(cameraRows.size(), actual.size(), key + " update " + update);
                    for (int i = 0; i < actual.size(); i++) {
                        var row = cameraRows.get(i);
                        var call = actual.get(i);
                        assertEquals(update, Integer.parseInt(row[5]), key);
                        assertEquals(row[7], call.api(), key);
                        assertEquals(Integer.parseInt(row[8]), call.argumentCount(), key);
                        float[] scalars = {call.x(), call.y(), call.z(), call.a(), call.b()};
                        for (int j = 0; j < 5; j++) {
                            double expected = Double.parseDouble(row[9 + j]);
                            assertEquals(expected, scalars[j], Math.max(1e-5, Math.abs(expected) * 1e-6), key);
                        }
                        cameraCalls++;
                    }
                    cameraRows.clear();
                }
                assertNotNull(complete, key);
                assertEquals("active=0", complete[complete.length - 1], key);
                assertEquals("cameraCalls=" + cameraCalls, complete[6], key);
                assertEquals(gate.actions().stream().map(SourceScriptAnimationGate.Action::callPc).toList(), actionPcs, key);
                assertFalse(session.callbackActive(), key);
                assertTrue(clocks > 0, key);
            }
        }
    }
}
