package dev.capsulearena.battle;

import com.google.gson.JsonParser;
import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.content.PrivateContentStreams;
import dev.combatcontent.protocol.HostDataDocument;
import dev.combatcontent.protocol.NavigationMeshDocument;
import dev.combatcontent.protocol.ScriptAiProgram;
import dev.combatcontent.protocol.TacticalAiPolicy;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.LinkedHashMap;

/** Imported immutable policies. An active round keeps its selected policy for its lifetime. */
public final class AiPolicyRegistry {
    public static final java.util.List<String> DIFFICULTIES = java.util.List.of("easy", "medium", "hard");
    private AiPolicyRegistry() {}
    private static final class Library {
        static final Map<String, TacticalAiPolicy> POLICIES = load();
    }
    public static TacticalAiPolicy select(int difficulty) {
        if (difficulty < 0 || difficulty >= DIFFICULTIES.size()) throw new IllegalArgumentException("AI difficulty");
        var selected = Library.POLICIES.get(DIFFICULTIES.get(difficulty));
        if (selected == null) throw new IllegalStateException("AI policy pack does not provide " + DIFFICULTIES.get(difficulty));
        return selected;
    }
    record ScriptSelection(ScriptAiProgram program,NavigationMeshDocument navigation) {}

    /** The operator explicitly selects executable packs for each difficulty. */
    static ScriptSelection scriptFor(int difficulty) {
        String selected=System.getProperty("capsulearena.ai.script."+DIFFICULTIES.get(difficulty),"");
        if(selected.isBlank())return null;
        try {
            var pack=dev.combatcontent.protocol.FolderPack.load(java.nio.file.Path.of(selected));
            var documents=pack.hostData().values().stream()
                    .filter(d->ScriptAiProgram.PROFILE.equals(d.profile())).toList();
            if(documents.size()!=1)throw new IllegalArgumentException("Select a pack with exactly one script AI program");
            var meshes=pack.hostData().values().stream()
                    .filter(d->NavigationMeshDocument.PROFILE.equals(d.profile())).toList();
            if(meshes.size()>1)throw new IllegalArgumentException("Select at most one navigation mesh per script AI pack");
            var program=ScriptAiProgram.decode(documents.getFirst());
            var navigation=meshes.isEmpty()?null:NavigationMeshDocument.decode(meshes.getFirst());
            program.requireNavigationCompatibility(navigation);
            return new ScriptSelection(program,navigation);
        }catch(java.io.IOException failure){
            throw new IllegalStateException("Selected script AI pack unreadable",failure);
        }
    }
    private static Map<String, TacticalAiPolicy> load() {
        var result = new LinkedHashMap<String, TacticalAiPolicy>();
        String independent = System.getProperty("capsulearena.ai.pack", "");
        if (!independent.isBlank()) {
            try {
                var pack = dev.combatcontent.protocol.FolderPack.load(java.nio.file.Path.of(independent));
                for (var data : pack.hostData().values()) {
                    if (!TacticalAiPolicy.PROFILE.equals(data.profile())) continue;
                    var policy = TacticalAiPolicy.decode(data);
                    if (result.putIfAbsent(policy.difficulty(),policy) != null)
                        throw new IllegalArgumentException("ambiguous AI difficulty " + policy.difficulty());
                }
                return Map.copyOf(result);
            } catch (java.io.IOException e) {
                throw new IllegalStateException("selected AI policy pack unreadable",e);
            }
        }
        String path = "assets/" + ContentIdentity.namespace() + "/" + ContentIdentity.root() + "/runtime/ai_policies.json";
        try (var stream = PrivateContentStreams.open(path)) {
            if (stream == null) return Map.of();
            var table = JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            if (table.get("schemaVersion").getAsInt() != 1) throw new IllegalArgumentException("AI policy library version");
            for (var row : table.getAsJsonObject("policies").entrySet()) {
                var data = HostDataDocument.decode(row.getValue().toString().getBytes(StandardCharsets.UTF_8));
                if (!data.id().value().equals(row.getKey())) throw new IllegalArgumentException("AI policy identity mismatch");
                var policy = TacticalAiPolicy.decode(data);
                if (result.putIfAbsent(policy.difficulty(), policy) != null)
                    throw new IllegalArgumentException("ambiguous AI difficulty " + policy.difficulty());
            }
            return Map.copyOf(result);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("AI policy pack unreadable", e);
        }
    }
}
