package dev.capsulearena.movement;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * One authoritative Jump publication plus the bounded post-Jump samples that
 * occurred during its Minecraft tick. Samples are presentation history only:
 * this value never advances a source clock or manufactures a terminal.
 */
public record SourceJumpAuthorityBatch(
        int schemaVersion,
        SourceJumpAuthoritySnapshot latest,
        List<SourceJumpAuthoritySnapshot> samples,
        SourceJumpAuthoritySnapshot terminal) {
    public static final int SCHEMA_VERSION = 2;
    public static final int MAX_SAMPLES = 3;
    public static final int MAX_SERIALIZED_BYTES = 16 * 1024;
    private static final Set<String> FIELDS =
            Set.of("schemaVersion", "latest", "samples", "terminal");

    public SourceJumpAuthorityBatch(
            SourceJumpAuthoritySnapshot latest,
            List<SourceJumpAuthoritySnapshot> samples) {
        this(SCHEMA_VERSION, latest, samples, null);
    }

    public SourceJumpAuthorityBatch(
            SourceJumpAuthoritySnapshot latest,
            List<SourceJumpAuthoritySnapshot> samples,
            SourceJumpAuthoritySnapshot terminal) {
        this(SCHEMA_VERSION, latest, samples, terminal);
    }

    public SourceJumpAuthorityBatch {
        if (schemaVersion != SCHEMA_VERSION)
            throw new IllegalArgumentException(
                    "unsupported Jump authority batch schema " + schemaVersion);
        latest = requireStrictAuthority("latest", latest);
        if (samples == null)
            throw new IllegalArgumentException("Jump authority samples are required");
        if (samples.size() > MAX_SAMPLES)
            throw new IllegalArgumentException("Jump authority batch exceeds three source samples");
        samples = samples.stream()
                .map(sample -> requireStrictAuthority("sample", sample))
                .toList();
        terminal = terminal == null
                ? null : requireStrictAuthority("terminal", terminal);

        int previousSourceStep = -1;
        for (SourceJumpAuthoritySnapshot sample : samples) {
            if (!sameAuthority(sample, latest))
                throw new IllegalArgumentException(
                        "Jump authority sample crosses owner, form, or epoch");
            if (sample.publicationGameTick() != latest.publicationGameTick()
                    || sample.publicationEntityTick() != latest.publicationEntityTick())
                throw new IllegalArgumentException(
                        "Jump authority sample crosses publication tick");
            if (sample.sourceStep() < previousSourceStep)
                throw new IllegalArgumentException(
                        "Jump authority sample source steps are not monotonic");
            previousSourceStep = sample.sourceStep();
        }
        if (!samples.isEmpty() && laterThan(samples.getLast(), latest))
            throw new IllegalArgumentException(
                    "last Jump authority sample is later than latest");
        if (terminal != null) {
            if (!samePresentationAuthority(terminal, latest))
                throw new IllegalArgumentException(
                        "sticky Jump terminal crosses owner, form, epoch, model, or animation");
            if (!terminal.available() || !terminal.rawStartRetained()
                    || !terminal.terminalObserved())
                throw new IllegalArgumentException(
                        "sticky Jump terminal is not an observed retained terminal");
            if (terminal.sourceStep() > latest.sourceStep())
                throw new IllegalArgumentException(
                        "sticky Jump terminal is later than latest");
        }
    }

    public static SourceJumpAuthorityBatch of(
            SourceJumpAuthoritySnapshot latest,
            List<SourceJumpAuthoritySnapshot> samples) {
        return new SourceJumpAuthorityBatch(latest, samples);
    }

    public static SourceJumpAuthorityBatch of(
            SourceJumpAuthoritySnapshot latest,
            List<SourceJumpAuthoritySnapshot> samples,
            SourceJumpAuthoritySnapshot terminal) {
        return new SourceJumpAuthorityBatch(latest, samples, terminal);
    }

    /**
     * Selects a retained source sample without extrapolation. The exact
     * partial-tick endpoint belongs to the authoritative latest publication.
     */
    public SourceJumpAuthoritySnapshot presentation(float partialTick) {
        if (!Float.isFinite(partialTick))
            throw new IllegalArgumentException(
                    "Jump authority presentation partial tick must be finite");
        if (!latest.available() || samples.isEmpty()) return latest;
        float clamped = Math.max(0.0f, Math.min(1.0f, partialTick));
        int index = (int) Math.floor(clamped * samples.size());
        return index >= samples.size() ? latest : samples.get(index);
    }

    public String encode() {
        JsonObject json = new JsonObject();
        json.addProperty("schemaVersion", schemaVersion);
        json.add("latest", JsonParser.parseString(latest.encode()));
        JsonArray history = new JsonArray();
        for (SourceJumpAuthoritySnapshot sample : samples)
            history.add(JsonParser.parseString(sample.encode()));
        json.add("samples", history);
        if (terminal == null) json.add("terminal", JsonNull.INSTANCE);
        else json.add("terminal", JsonParser.parseString(terminal.encode()));
        String encoded = json.toString();
        requireBoundedBytes(encoded);
        return encoded;
    }

    public static SourceJumpAuthorityBatch decode(String encoded) {
        requireBoundedBytes(encoded);
        try {
            JsonElement parsed = JsonParser.parseString(encoded);
            if (!parsed.isJsonObject())
                throw new IllegalArgumentException(
                        "Jump authority batch payload must be an object");
            JsonObject json = parsed.getAsJsonObject();
            if (!FIELDS.containsAll(json.keySet())
                    || !json.keySet().containsAll(FIELDS))
                throw new IllegalArgumentException(
                        "Jump authority batch payload has missing or unknown fields");
            int schemaVersion = integer(json, "schemaVersion");
            JsonElement latestValue = required(json, "latest");
            if (!latestValue.isJsonObject())
                throw new IllegalArgumentException(
                        "Jump authority batch latest must be an object");
            JsonElement samplesValue = required(json, "samples");
            if (!samplesValue.isJsonArray())
                throw new IllegalArgumentException(
                        "Jump authority batch samples must be an array");
            JsonArray history = samplesValue.getAsJsonArray();
            if (history.size() > MAX_SAMPLES)
                throw new IllegalArgumentException(
                        "Jump authority batch exceeds three source samples");
            var samples = new java.util.ArrayList<SourceJumpAuthoritySnapshot>(
                    history.size());
            for (JsonElement sample : history) {
                if (!sample.isJsonObject())
                    throw new IllegalArgumentException(
                            "Jump authority sample must be an object");
                samples.add(SourceJumpAuthoritySnapshot.decode(sample.toString()));
            }
            JsonElement terminalValue = required(json, "terminal");
            if (!terminalValue.isJsonNull() && !terminalValue.isJsonObject())
                throw new IllegalArgumentException(
                        "Jump authority batch terminal must be null or an object");
            SourceJumpAuthoritySnapshot terminal = terminalValue.isJsonNull()
                    ? null : SourceJumpAuthoritySnapshot.decode(
                            terminalValue.toString());
            return new SourceJumpAuthorityBatch(
                    schemaVersion,
                    SourceJumpAuthoritySnapshot.decode(latestValue.toString()),
                    samples,
                    terminal);
        } catch (IllegalArgumentException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException(
                    "invalid Jump authority batch payload", exception);
        }
    }

    private static SourceJumpAuthoritySnapshot requireStrictAuthority(
            String name,
            SourceJumpAuthoritySnapshot authority) {
        if (authority == null)
            throw new IllegalArgumentException(
                    "Jump authority batch " + name + " is required");
        // Preserve the snapshot transport's exact field, type, and size checks.
        return SourceJumpAuthoritySnapshot.decode(authority.encode());
    }

    private static boolean sameAuthority(
            SourceJumpAuthoritySnapshot sample,
            SourceJumpAuthoritySnapshot latest) {
        return sample.epoch() == latest.epoch()
                && sample.unit().equals(latest.unit())
                && Objects.equals(sample.driver(), latest.driver());
    }

    private static boolean samePresentationAuthority(
            SourceJumpAuthoritySnapshot sample,
            SourceJumpAuthoritySnapshot latest) {
        return sameAuthority(sample, latest)
                && sample.model().equals(latest.model())
                && sample.animation().equals(latest.animation());
    }

    private static boolean laterThan(
            SourceJumpAuthoritySnapshot sample,
            SourceJumpAuthoritySnapshot latest) {
        if (sample.sourceStep() != latest.sourceStep())
            return sample.sourceStep() > latest.sourceStep();
        // Lifecycle invalidation can clear sourceUpdate to zero without
        // advancing sourceStep; that final unavailable value is still newer.
        return latest.available()
                && sample.sourceUpdate() > latest.sourceUpdate();
    }

    private static void requireBoundedBytes(String encoded) {
        if (encoded == null || encoded.isEmpty()
                || encoded.getBytes(StandardCharsets.UTF_8).length
                > MAX_SERIALIZED_BYTES)
            throw new IllegalArgumentException(
                    "Jump authority batch payload exceeds its transport bound");
    }

    private static JsonElement required(JsonObject json, String name) {
        JsonElement value = json.get(name);
        if (value == null)
            throw new IllegalArgumentException(
                    "missing Jump authority batch field " + name);
        return value;
    }

    private static int integer(JsonObject json, String name) {
        JsonElement element = required(json, name);
        if (!element.isJsonPrimitive())
            throw new IllegalArgumentException(
                    "Jump authority batch field is not primitive: " + name);
        JsonPrimitive value = element.getAsJsonPrimitive();
        if (!value.isNumber())
            throw new IllegalArgumentException(
                    "Jump authority batch field is not numeric: " + name);
        String text = value.getAsString();
        if (!text.matches("-?(0|[1-9][0-9]*)"))
            throw new IllegalArgumentException(
                    "Jump authority batch field is not integral: " + name);
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(
                    "Jump authority batch integer is out of range: " + name,
                    exception);
        }
    }
}
