package dev.capsulearena.testsupport;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.capsulearena.combat.SourceCinematicCallbackPrograms;
import dev.capsulearena.combat.SourceRangedScriptPrograms;
import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.test.ArenaOriginalNames;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Names that come from the original content, for unit tests that must not spell them. A name a
 * test passes in is read from the content by numeric id (unit, weapon); a name a test expects is
 * compared through its pinned SHA-256 ({@link #sha256}).
 */
public final class OriginalNames {
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*");

    private OriginalNames() {}

    /** Lowercase hex SHA-256 of the UTF-8 bytes of {@code value}; a null value throws. */
    public static String sha256(String value) {
        return ArenaOriginalNames.sha256(value);
    }

    /** {@code text.contains(prefix + name + suffix)} for the {@code length}-char name whose SHA-256 is {@code sha256}. */
    public static boolean containsName(String text, String prefix, int length, String sha256, String suffix) {
        if (prefix.isEmpty()) throw new IllegalArgumentException("a non-empty prefix anchors the name");
        for (int at = text.indexOf(prefix); at >= 0; at = text.indexOf(prefix, at + 1)) {
            int start = at + prefix.length();
            int end = start + length;
            if (end <= text.length() && text.startsWith(suffix, end)
                    && sha256(text.substring(start, end)).equals(sha256)) return true;
        }
        return false;
    }

    /** {@code text} with every Java identifier whose SHA-256 is {@code sha256} replaced by {@code replacement}. */
    public static String replaceIdentifier(String text, String sha256, String replacement) {
        Matcher matcher = IDENTIFIER.matcher(text);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String identifier = matcher.group();
            matcher.appendReplacement(result, Matcher.quoteReplacement(
                    sha256(identifier).equals(sha256) ? replacement : identifier));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    /** The definition file of unit {@code unitId}, read where the tests read the content. */
    public static JsonObject unit(int unitId) {
        Path file = Path.of("content/original/assets", ContentIdentity.namespace(), ContentIdentity.root(),
                "units", unitId + ".json");
        try {
            return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        } catch (IOException error) {
            throw new UncheckedIOException("unit definition unavailable: " + file, error);
        }
    }

    /** The model id unit {@code unitId} declares ({@code model}). */
    public static String modelId(int unitId) {
        return unit(unitId).get("model").getAsString();
    }

    /** The animation weapon {@code weaponId} of unit {@code unitId} binds to {@code action}. */
    public static String weaponAnimation(int unitId, int weaponId, String action) {
        return weaponSlot(unitId, weaponId).getAsJsonObject("animations").get(action).getAsString();
    }

    /** The projectile initializer function of weapon {@code weaponId} of unit {@code unitId}. */
    public static String projectileInitFunction(int unitId, int weaponId) {
        return weaponSlot(unitId, weaponId).getAsJsonObject("sourceRuntimeFields")
                .get("projectileInitFunction").getAsString();
    }

    /** The ranged script function the script registry binds to weapon {@code weaponId} of unit {@code unitId}. */
    public static String rangedScriptFunction(int unitId, int weaponId) {
        String unit = Integer.toString(unitId);
        return only(SourceRangedScriptPrograms.slots().stream()
                .filter(slot -> slot.unit().equals(unit) && slot.weapon() == weaponId)
                .map(SourceRangedScriptPrograms.Slot::function).toList(),
                "ranged script function", unitId, weaponId);
    }

    /** The one cinematic callback the special of weapon {@code weaponId} of unit {@code unitId} installs. */
    public static String cinematicCallbackFunction(int unitId, int weaponId) {
        String unit = Integer.toString(unitId);
        return only(SourceCinematicCallbackPrograms.bindings().stream()
                .filter(binding -> binding.unit().equals(unit) && binding.sourceWeaponId() == weaponId)
                .flatMap(binding -> binding.setterCalls().stream())
                .map(SourceCinematicCallbackPrograms.SetterCall::function).distinct().toList(),
                "cinematic callback", unitId, weaponId);
    }

    private static JsonObject weaponSlot(int unitId, int weaponId) {
        JsonObject found = null;
        for (var entry : unit(unitId).getAsJsonObject("combat").getAsJsonObject("weaponSlots").entrySet()) {
            JsonObject slot = entry.getValue().getAsJsonObject();
            if (!slot.has("sourceWeaponId") || slot.get("sourceWeaponId").getAsInt() != weaponId) continue;
            if (found != null) throw new IllegalStateException("unit " + unitId + " declares weapon " + weaponId + " twice");
            found = slot;
        }
        if (found == null) throw new IllegalStateException("unit " + unitId + " declares no weapon " + weaponId);
        return found;
    }

    private static String only(List<String> values, String what, int unitId, int weaponId) {
        if (values.size() != 1)
            throw new IllegalStateException("unit " + unitId + " weapon " + weaponId + " has " + values.size() + " " + what + "s");
        return values.getFirst();
    }
}
