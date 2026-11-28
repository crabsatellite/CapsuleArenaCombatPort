package dev.capsulearena.tools.convert;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The identity of the content these tools read and write, from the content's
 * {@code content-identity.json} named by the {@value #PROPERTY} system property: the resource
 * namespace of its assets and pack ids, and the sub-root of its engine media. The tools hold
 * none of these names.
 */
final class ToolContentIdentity {
    static final String PROPERTY = "capsulearena.content.identity";
    private static String namespace;
    private static String root;

    private ToolContentIdentity() { }

    static synchronized String namespace() {
        load();
        return namespace;
    }

    static synchronized String root() {
        load();
        return root;
    }

    private static void load() {
        if (namespace != null) return;
        String configured = System.getProperty(PROPERTY, "");
        if (configured.isBlank())
            throw new IllegalStateException("-D" + PROPERTY + " (the content's content-identity.json) required");
        JsonObject json;
        try {
            json = JsonParser.parseString(Files.readString(Path.of(configured))).getAsJsonObject();
        } catch (IOException | RuntimeException error) {
            throw new IllegalStateException("content identity unreadable: " + configured, error);
        }
        if (!json.has("format") || !"capsule-arena-content-identity".equals(json.get("format").getAsString())
                || !json.has("version") || json.get("version").getAsInt() != 1
                || !json.has("namespace") || !json.has("root"))
            throw new IllegalStateException("content identity format capsule-arena-content-identity version 1 required: " + configured);
        String ns = json.get("namespace").getAsString(), r = json.get("root").getAsString();
        if (!ns.matches("[a-z0-9_.-]+") || !r.matches("[a-z0-9_.-]+"))
            throw new IllegalStateException("content identity names must match [a-z0-9_.-]+: " + configured);
        namespace = ns;
        root = r;
    }
}
