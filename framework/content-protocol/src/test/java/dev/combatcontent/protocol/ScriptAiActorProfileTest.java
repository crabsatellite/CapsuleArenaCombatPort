package dev.combatcontent.protocol;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ScriptAiActorProfileTest {
    private static ScriptAiProgram program(List<ScriptAiProgram.ActorProfile> profiles, Map<String, String> methods) {
        byte[] script = "function Update(actor) end".getBytes(StandardCharsets.UTF_8);
        return new ScriptAiProgram(new ContentId("fixture:decision"), "lua-5.0.3", "Update",
                Map.of(), methods, new JsonObject(), List.of(new ScriptAiProgram.Script(
                        new ContentId("fixture:script"), FolderPack.sha256(script),
                        Base64.getEncoder().encodeToString(script))), profiles);
    }

    @Test void profiledAndUnprofiledProgramsRoundTripThroughHashedPacks() throws Exception {
        var profile = new ScriptAiProgram.ActorProfile(new ContentId("fixture:worker"), 7, "Worker", 123.5f, 8);
        for (var expected : List.of(program(List.of(), Map.of()),
                program(List.of(profile), Map.of("Length", "actor.getmeleeattacklength")))) {
            byte[] bytes = expected.document().encode();
            var manifest = new PackManifest(new ContentId("fixture:pack"), "CC0-1.0", List.of(
                    new PackManifest.Entry(expected.id(), "host_data", "program.json", FolderPack.sha256(bytes))));
            var pack = FolderPack.load(manifest.encode(), Map.of("program.json", bytes));
            assertEquals(expected, ScriptAiProgram.decode(pack.hostData().get(expected.id())));
            assertEquals(!expected.actorProfiles().isEmpty(), expected.document().data().has("actorProfiles"));
        }
    }

    @Test void refusesMissingOrAmbiguousBindingsAndInvalidLengths() {
        var first = new ScriptAiProgram.ActorProfile(new ContentId("fixture:first"), 7, "Worker", 10, 3);
        var duplicateUnit = new ScriptAiProgram.ActorProfile(new ContentId("fixture:second"), 7, "Pilot", 15, 4);
        assertThrows(IllegalArgumentException.class, () -> program(List.of(first, duplicateUnit), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> program(List.of(), Map.of("Length", "actor.getmeleeattacklength")));
        assertThrows(IllegalArgumentException.class, () -> program(List.of(first), Map.of("role", "actor.getid")));
        assertThrows(IllegalArgumentException.class, () -> new ScriptAiProgram.ActorProfile(
                first.id(), 7, "Worker", Float.POSITIVE_INFINITY, 0));
    }

    @Test void successionRequiresCompleteProfileCadenceAndPreservesExactPauseBases() {
        var id=new ContentId("fixture:worker");
        var methods=Map.of("Succession","actor.setsuccessionattackflg");
        var legacy=new ScriptAiProgram.ActorProfile(id,7,"Worker",120,8);
        assertThrows(IllegalArgumentException.class,()->program(List.of(legacy),methods));
        var timing=new ScriptAiProgram.AttackCadence(60,90);
        var authored=new ScriptAiProgram.ActorProfile(id,7,"Worker",120,8,timing);
        var expected=program(List.of(authored),methods);
        var decoded=ScriptAiProgram.decode(HostDataDocument.decode(expected.document().encode()));
        assertEquals(expected,decoded);
        assertEquals(timing,decoded.actorProfiles().getFirst().attackCadence());
        assertThrows(IllegalArgumentException.class,()->new ScriptAiProgram.AttackCadence(-1,60));
    }
}
