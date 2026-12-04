package dev.capsulearena.content;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * The identity the original content input declares in {@value #FILE}: the resource namespace its
 * assets use, the sub-root its engine media live under ({@code <root>/units}, {@code textures/<root>/},
 * {@code sounds/<root>/}, sound events {@code <root>.sfx.…}) and the id of the private content mod
 * that may carry it. The framework holds none of these names; every content path and resource id it
 * builds goes through this class. A distribution with research data (oracles, status reports, test
 * outputs read by its audits) also declares the prefix of those folders and files
 * ({@code researchPrefix}).
 *
 * <p>Sources, all of which must agree when present: the {@value #PROPERTY} system property (a
 * descriptor file), the configured original content folder, the class path (the content folder on
 * a development class path), the installed content mod and every configured pack collection. With
 * none present the content is absent and the first use fails.
 */
public final class ContentIdentity {
    public static final String FILE = "content-identity.json";
    public static final String PROPERTY = "capsulearena.content.identity";
    public static final String FORMAT = "capsule-arena-content-identity";
    private static final Pattern NAME = Pattern.compile("[a-z0-9_.-]+");

    /** The declared values. */
    public record Values(String namespace, String root, String contentMod, String researchPrefix) {
        public Values {
            for (String value : List.of(namespace, root, contentMod))
                if (value == null || !NAME.matcher(value).matches())
                    throw new IllegalArgumentException("content identity names must match [a-z0-9_.-]+: " + value);
            if (researchPrefix != null && !NAME.matcher(researchPrefix).matches())
                throw new IllegalArgumentException("content identity names must match [a-z0-9_.-]+: " + researchPrefix);
        }
    }

    private static volatile Values values;
    private static volatile ModInput modInput;

    record ModInput(Values identity, Function<String, Path> findResource) {}

    static synchronized void bindModInput(Values identity, Function<String, Path> findResource) {
        if (modInput != null) throw new IllegalStateException("multiple installed mods declare the content identity");
        if (values != null && !values.equals(identity))
            throw new IllegalStateException("the installed mod and current content identities disagree");
        modInput = new ModInput(identity, Objects.requireNonNull(findResource));
    }

    static ModInput modInput() { return modInput; }

    private ContentIdentity() { }

    /** The content's resource namespace. */
    public static String namespace() { return get().namespace(); }

    /** The sub-root of the content's engine media inside its namespace. */
    public static String root() { return get().root(); }

    /** The id of the private content mod that can carry the content. */
    public static String contentMod() { return get().contentMod(); }

    /** The prefix of the distribution's research folders and files ({@code <prefix>map/…},
     * {@code <prefix>status/…}); only research checks use it. */
    public static String researchPrefix() {
        String prefix = get().researchPrefix();
        if (prefix == null) throw new IllegalStateException("the content declares no research data (" + FILE + " researchPrefix)");
        return prefix;
    }

    /** {@code <namespace>:<root>/<path>}: an engine media resource id. */
    public static String media(String path) { return namespace() + ":" + root() + "/" + path; }

    /** {@code assets/<namespace>/<root>/<path>}: an engine media path inside a resource folder. */
    public static String mediaAsset(String path) { return "assets/" + namespace() + "/" + root() + "/" + path; }

    /** {@code assets/<namespace>/<path>}: a path inside the content's namespace folder. */
    public static String asset(String path) { return "assets/" + namespace() + "/" + path; }

    public static Values get() {
        Values current = values;
        if (current == null) {
            synchronized (ContentIdentity.class) {
                current = values;
                if (current == null) values = current = locate();
            }
        }
        return current;
    }

    /** The values declared by a descriptor's bytes. */
    public static Values parse(InputStream in, String origin) throws IOException {
        return decode(readJson(in, origin), origin);
    }

    static Values readModDeclaration(InputStream in, String origin) throws IOException {
        var json = readJson(in, origin);
        var format = json.get("format");
        if (format == null || !format.isJsonPrimitive() || !FORMAT.equals(format.getAsString())) return null;
        return decode(json, origin);
    }

    private static JsonObject readJson(InputStream in, String origin) throws IOException {
        try (var reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        } catch (RuntimeException error) {
            throw new IOException("content identity unreadable: " + origin, error);
        }
    }

    private static Values decode(JsonObject json, String origin) throws IOException {
        if (!json.has("format") || !FORMAT.equals(json.get("format").getAsString())
                || !json.has("version") || json.get("version").getAsInt() != 1)
            throw new IOException("content identity format " + FORMAT + " version 1 required: " + origin);
        for (String key : List.of("namespace", "root", "contentMod"))
            if (!json.has(key)) throw new IOException("content identity lacks " + key + ": " + origin);
        return new Values(json.get("namespace").getAsString(), json.get("root").getAsString(),
                json.get("contentMod").getAsString(),
                json.has("researchPrefix") ? json.get("researchPrefix").getAsString() : null);
    }

    static boolean hasInstalledMod() {
        return modInput != null;
    }

    private static Values locate() {
        var found = new ArrayList<Values>();
        var origins = new ArrayList<String>();
        String property = System.getProperty(PROPERTY, "");
        if (!property.isBlank()) read(Path.of(property), found, origins, true);
        Path folder = OriginalContentRoot.get();
        if (folder != null) read(folder.resolve(FILE), found, origins, true);
        try (InputStream in = ContentIdentity.class.getResourceAsStream("/" + FILE)) {
            if (in != null) {
                found.add(parse(in, "class path"));
                origins.add("class path");
            }
        } catch (IOException error) {
            throw new IllegalStateException("content identity unreadable on the class path", error);
        }
        var installedMod = modInput;
        if (installedMod != null) {
            found.add(installedMod.identity());
            origins.add("installed content mod " + installedMod.identity().contentMod());
        }
        if (ContentPacks.configured())
            for (Path root : ContentPacks.effectiveRoots())
                read(root.resolve(FILE), found, origins, false);
        if (found.isEmpty())
            throw new IllegalStateException("Original content absent: no " + FILE + " in -D" + PROPERTY
                    + ", the content folder, the class path, the installed content mod or the content packs");
        for (int i = 1; i < found.size(); i++)
            if (!found.get(i).equals(found.get(0)))
                throw new IllegalStateException("content identities disagree: " + origins.get(0) + "=" + found.get(0)
                        + ", " + origins.get(i) + "=" + found.get(i));
        return found.get(0);
    }

    private static void read(Path file, List<Values> found, List<String> origins, boolean required) {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            if (required) throw new IllegalStateException("content identity missing: " + file);
            return;
        }
        try (InputStream in = Files.newInputStream(file)) {
            found.add(parse(in, file.toString()));
            origins.add(file.toString());
        } catch (IOException error) {
            throw new IllegalStateException("content identity unreadable: " + file, error);
        }
    }

    static synchronized void resetForTests() {
        values = null;
    }
}
