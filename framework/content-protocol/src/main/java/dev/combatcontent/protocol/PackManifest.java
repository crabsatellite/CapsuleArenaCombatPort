package dev.combatcontent.protocol;

import com.google.gson.*;
import java.util.*;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** Explicit local pack membership. A license string is metadata, not permission proof. */
public record PackManifest(ContentId id, String license, List<Entry> entries) {
    public PackManifest {
        Objects.requireNonNull(id);
        if (license == null || license.isBlank() || license.length() > 256) throw bad("license declaration required");
        entries = List.copyOf(entries);
        if (entries.isEmpty() || entries.size() > 256) throw bad("pack entry bounds");
        var ids = new HashSet<ContentId>(); var paths = new HashSet<String>();
        for (var entry : entries)
            if (!ids.add(entry.id()) || !paths.add(entry.path())) throw bad("duplicate pack identity or path");
    }
    public record Entry(ContentId id, String kind, String path, String sha256) {
        public Entry {
            Objects.requireNonNull(id);
            if (!Set.of("model","model_rig","animation","animation_rig","presentation","hud","ribbon_trail","material_program","skin","morph","pose","texture","action","weapon","actor","assembly","form_set","reaction","model_effect","audio","feedback_cue","unit","table_fragment","host_data","media_index","mesh_data","presentation_program").contains(kind)) throw bad("unsupported pack kind: " + kind);
            if (path == null || path.length() > 256 || !ProtocolPatterns.PACK_PATH.matcher(path).matches()) throw bad("relative portable pack path required");
            for (var part : path.split("/")) {
                if (part.equals(".") || part.equals("..") || part.endsWith(".")) throw bad("ambiguous pack path segment");
                String base = part.split("\\.",2)[0];
                if (Set.of("con","prn","aux","nul").contains(base) || ProtocolPatterns.DEVICE_NAME.matcher(base).matches())
                    throw bad("nonportable device path");
            }
            if (sha256 == null || !ProtocolPatterns.SHA256.matcher(sha256).matches()) throw bad("SHA-256 required");
        }
    }
    public static PackManifest decode(byte[] bytes) {
        var root = parse(bytes); fields(root,"format","version","id","license","entries");
        if (!string(root.get("format")).equals("combat-pack") || integer(root.get("version")) != 1) throw bad("unsupported pack format/version");
        var entries = new ArrayList<Entry>();
        for (var element : array(root.get("entries"))) {
            var row = object(element); fields(row,"id","kind","path","sha256");
            entries.add(new Entry(new ContentId(string(row.get("id"))),string(row.get("kind")),string(row.get("path")),string(row.get("sha256"))));
        }
        return new PackManifest(new ContentId(string(root.get("id"))),string(root.get("license")),entries);
    }
    public byte[] encode() {
        var root = new JsonObject(); root.addProperty("format","combat-pack"); root.addProperty("version",1);
        root.addProperty("id",id.value()); root.addProperty("license",license); var rows = new JsonArray();
        for (var entry : entries) {
            var row = new JsonObject(); row.addProperty("id",entry.id().value()); row.addProperty("kind",entry.kind());
            row.addProperty("path",entry.path()); row.addProperty("sha256",entry.sha256()); rows.add(row);
        }
        root.add("entries",rows); return ProtocolJson.encode(root);
    }
}
