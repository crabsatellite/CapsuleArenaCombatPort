package dev.capsulearena.movement;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.UUID;

/**
 * Immutable server-published Jump authority. This is a transport/cache value,
 * not a prediction clock: it never applies latency offsets, advances a frame,
 * or replays an unobserved terminal.
 */
public record SourceJumpAuthoritySnapshot(
        int schemaVersion,
        boolean available,
        String unit,
        UUID driver,
        long epoch,
        long handle,
        int current,
        int pending,
        String model,
        String animation,
        int sourceStep,
        int sourceUpdate,
        float frame,
        float rate,
        boolean terminalObserved,
        int firstTerminalSourceStep,
        boolean rawStartRetained,
        long dispatchHandle,
        String disposition,
        long publicationGameTick,
        int publicationEntityTick) {
    public static final int SCHEMA_VERSION = 1;
    public static final int MAX_SERIALIZED_BYTES = 4096;
    private static final int MAX_ID_CHARS = 96;
    private static final int MAX_DISPOSITION_CHARS = 256;
    private static final Set<String> FIELDS = Set.of(
            "schemaVersion", "available", "unit", "driver", "epoch", "handle",
            "current", "pending", "model", "animation", "sourceStep", "sourceUpdate",
            "frame", "rate", "terminalObserved", "firstTerminalSourceStep",
            "rawStartRetained", "dispatchHandle", "disposition",
            "publicationGameTick", "publicationEntityTick");

    public SourceJumpAuthoritySnapshot {
        if (schemaVersion != SCHEMA_VERSION)
            throw new IllegalArgumentException("unsupported Jump authority schema " + schemaVersion);
        unit = boundedText("unit", unit, MAX_ID_CHARS);
        model = boundedText("model", model, MAX_ID_CHARS);
        animation = boundedText("animation", animation, MAX_ID_CHARS);
        disposition = boundedText("disposition", disposition, MAX_DISPOSITION_CHARS);
        if ((unit.isEmpty()) != (driver == null))
            throw new IllegalArgumentException("Jump authority unit and driver binding must both be present or absent");
        if (epoch < 0 || handle < 0 || dispatchHandle < 0)
            throw new IllegalArgumentException("Jump authority handles cannot be negative");
        if (sourceStep < 0 || sourceUpdate < 0 || sourceUpdate > sourceStep)
            throw new IllegalArgumentException("invalid Jump source step/update");
        if (publicationGameTick < 0 || publicationEntityTick < 0)
            throw new IllegalArgumentException("invalid Jump publication time");
        if (!Float.isFinite(frame) || !Float.isFinite(rate) || frame < 0 || rate < 0)
            throw new IllegalArgumentException("invalid Jump frame/rate");
        if (!state(current) || !state(pending))
            throw new IllegalArgumentException("unsupported Jump state");
        int effective = pending != SourceJumpActionRuntime.UNKNOWN ? pending : current;
        if (available != (effective != SourceJumpActionRuntime.UNKNOWN))
            throw new IllegalArgumentException("Jump availability disagrees with effective state");
        if (dispatchHandle != 0 && dispatchHandle != handle)
            throw new IllegalArgumentException("Jump dispatch handle is outside the published epoch");
        if (terminalObserved) {
            if (effective != SourceJumpActionRuntime.JUMP)
                throw new IllegalArgumentException("Jump terminal must publish effective Jump state");
            if (firstTerminalSourceStep < 1 || firstTerminalSourceStep > sourceStep)
                throw new IllegalArgumentException("invalid first Jump terminal source step");
        } else if (firstTerminalSourceStep != -1) {
            throw new IllegalArgumentException("non-terminal Jump snapshot cannot publish a terminal source step");
        }
        if (available) {
            if (unit.isEmpty() || epoch == 0 || handle == 0 || model.isEmpty()
                    || animation.isEmpty() || rate <= 0)
                throw new IllegalArgumentException("available Jump authority lacks exact owner/action clock");
        } else if (current != SourceJumpActionRuntime.UNKNOWN
                || pending != SourceJumpActionRuntime.UNKNOWN
                || handle != 0 || dispatchHandle != 0 || terminalObserved
                || rawStartRetained || sourceUpdate != 0 || frame != 0 || rate != 0) {
            throw new IllegalArgumentException("unavailable Jump authority carries a live clock");
        }
    }

    public static SourceJumpAuthoritySnapshot fromRuntime(
            SourceJumpActionRuntime.Snapshot source,
            long publicationGameTick,
            int publicationEntityTick) {
        if (source == null) throw new IllegalArgumentException("source Jump snapshot is required");
        return new SourceJumpAuthoritySnapshot(
                SCHEMA_VERSION, source.available(), source.unit(), source.driver(),
                source.epoch(), source.handle(), source.current(), source.pending(),
                source.model(), source.animation(), source.sourceStep(), source.sourceUpdate(),
                source.frame(), source.rate(), source.terminalObserved(),
                source.firstTerminalSourceStep(), source.rawStartRetained(),
                source.dispatchHandle(), source.disposition(),
                publicationGameTick, publicationEntityTick);
    }

    /** A bound unavailable publication can safely clear only that pilot/form cache. */
    public static SourceJumpAuthoritySnapshot unavailable(
            String unit,
            UUID driver,
            long epoch,
            String disposition,
            long publicationGameTick,
            int publicationEntityTick) {
        return new SourceJumpAuthoritySnapshot(
                SCHEMA_VERSION, false, unit, driver, epoch, 0,
                SourceJumpActionRuntime.UNKNOWN, SourceJumpActionRuntime.UNKNOWN,
                "", "", 0, 0, 0, 0, false, -1, false, 0,
                disposition, publicationGameTick, publicationEntityTick);
    }

    public int effectiveState() {
        return pending != SourceJumpActionRuntime.UNKNOWN ? pending : current;
    }

    public boolean boundTo(String expectedUnit, UUID expectedDriver) {
        return expectedUnit != null && !expectedUnit.isBlank()
                && expectedUnit.equals(unit) && expectedDriver != null
                && expectedDriver.equals(driver);
    }

    /**
     * Validate an atomic publication before replacing an entity cache.
     * Unavailable publications are accepted when bound and newer; they clear
     * authority rather than borrowing predicted or previously cached state.
     */
    public CacheDecision validateForCache(
            SourceJumpAuthoritySnapshot previous,
            String expectedUnit,
            UUID expectedDriver) {
        if (!boundTo(expectedUnit, expectedDriver))
            return CacheDecision.rejected(CacheStatus.OWNER_MISMATCH);
        if (previous == null)
            return CacheDecision.replacement();
        if (!previous.boundTo(expectedUnit, expectedDriver))
            return CacheDecision.rejected(CacheStatus.PREVIOUS_OWNER_MISMATCH);
        int publicationOrder = comparePublication(previous);
        if (publicationOrder < 0)
            return CacheDecision.rejected(CacheStatus.STALE_PUBLICATION);
        if (publicationOrder == 0 && equals(previous))
            return CacheDecision.duplicatePublication();
        if (epoch < previous.epoch)
            return CacheDecision.rejected(CacheStatus.STALE_EPOCH);
        if (epoch > previous.epoch)
            return CacheDecision.replacement();
        // A later outer publication can explicitly clear the epoch without a
        // live cursor, including lookup-miss and lifecycle invalidation.
        if (!available && publicationOrder > 0)
            return CacheDecision.replacement();
        if (sourceStep < previous.sourceStep)
            return CacheDecision.rejected(CacheStatus.STALE_SOURCE_STEP);
        // Within one MC publication tick, sourceStep is the finer ordering
        // axis. An unavailable value at a later step clears the cache without
        // pretending to retain a sourceUpdate cursor.
        if (!available && sourceStep > previous.sourceStep)
            return CacheDecision.replacement();
        if (sourceUpdate < previous.sourceUpdate)
            return CacheDecision.rejected(CacheStatus.STALE_SOURCE_UPDATE);
        if (sourceStep > previous.sourceStep || sourceUpdate > previous.sourceUpdate)
            return CacheDecision.replacement();
        if (publicationOrder == 0)
            return CacheDecision.rejected(CacheStatus.CONFLICTING_PUBLICATION);
        return CacheDecision.replacement();
    }

    public String encode() {
        JsonObject json = new JsonObject();
        json.addProperty("schemaVersion", schemaVersion);
        json.addProperty("available", available);
        json.addProperty("unit", unit);
        if (driver == null) json.add("driver", JsonNull.INSTANCE);
        else json.addProperty("driver", driver.toString());
        json.addProperty("epoch", epoch);
        json.addProperty("handle", handle);
        json.addProperty("current", current);
        json.addProperty("pending", pending);
        json.addProperty("model", model);
        json.addProperty("animation", animation);
        json.addProperty("sourceStep", sourceStep);
        json.addProperty("sourceUpdate", sourceUpdate);
        json.addProperty("frame", frame);
        json.addProperty("rate", rate);
        json.addProperty("terminalObserved", terminalObserved);
        json.addProperty("firstTerminalSourceStep", firstTerminalSourceStep);
        json.addProperty("rawStartRetained", rawStartRetained);
        json.addProperty("dispatchHandle", dispatchHandle);
        json.addProperty("disposition", disposition);
        json.addProperty("publicationGameTick", publicationGameTick);
        json.addProperty("publicationEntityTick", publicationEntityTick);
        String encoded = json.toString();
        requireBoundedBytes(encoded);
        return encoded;
    }

    public static SourceJumpAuthoritySnapshot decode(String encoded) {
        requireBoundedBytes(encoded);
        try {
            JsonElement parsed = JsonParser.parseString(encoded);
            if (!parsed.isJsonObject())
                throw new IllegalArgumentException("Jump authority payload must be an object");
            JsonObject json = parsed.getAsJsonObject();
            if (!FIELDS.containsAll(json.keySet()) || !json.keySet().containsAll(FIELDS))
                throw new IllegalArgumentException("Jump authority payload has missing or unknown fields");
            JsonElement driverValue = required(json, "driver");
            UUID driver = driverValue.isJsonNull()
                    ? null : UUID.fromString(string(json, "driver"));
            return new SourceJumpAuthoritySnapshot(
                    integer(json, "schemaVersion"), bool(json, "available"),
                    string(json, "unit"), driver, longValue(json, "epoch"),
                    longValue(json, "handle"), integer(json, "current"),
                    integer(json, "pending"), string(json, "model"),
                    string(json, "animation"), integer(json, "sourceStep"),
                    integer(json, "sourceUpdate"), decimal(json, "frame"),
                    decimal(json, "rate"), bool(json, "terminalObserved"),
                    integer(json, "firstTerminalSourceStep"),
                    bool(json, "rawStartRetained"), longValue(json, "dispatchHandle"),
                    string(json, "disposition"), longValue(json, "publicationGameTick"),
                    integer(json, "publicationEntityTick"));
        } catch (IllegalArgumentException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("invalid Jump authority payload", exception);
        }
    }

    public enum CacheStatus {
        ACCEPTED,
        DUPLICATE,
        OWNER_MISMATCH,
        PREVIOUS_OWNER_MISMATCH,
        STALE_PUBLICATION,
        CONFLICTING_PUBLICATION,
        STALE_EPOCH,
        STALE_SOURCE_STEP,
        STALE_SOURCE_UPDATE
    }

    public record CacheDecision(boolean accepted, boolean replace, CacheStatus status) {
        private static CacheDecision replacement() {
            return new CacheDecision(true, true, CacheStatus.ACCEPTED);
        }
        private static CacheDecision duplicatePublication() {
            return new CacheDecision(true, false, CacheStatus.DUPLICATE);
        }
        private static CacheDecision rejected(CacheStatus status) {
            return new CacheDecision(false, false, status);
        }
    }

    private int comparePublication(SourceJumpAuthoritySnapshot previous) {
        int gameTick = Long.compare(publicationGameTick, previous.publicationGameTick);
        return gameTick != 0 ? gameTick
                : Integer.compare(publicationEntityTick, previous.publicationEntityTick);
    }

    private static boolean state(int value) {
        return value == SourceJumpActionRuntime.UNKNOWN
                || value == SourceJumpActionRuntime.GROUND
                || value == SourceJumpActionRuntime.START
                || value == SourceJumpActionRuntime.JUMP
                || value == SourceJumpActionRuntime.LANDING;
    }

    private static String boundedText(String name, String value, int maximum) {
        if (value == null || value.length() > maximum)
            throw new IllegalArgumentException("invalid Jump authority " + name);
        for (int index = 0; index < value.length(); index++)
            if (Character.isISOControl(value.charAt(index)))
                throw new IllegalArgumentException("control character in Jump authority " + name);
        return value;
    }

    private static void requireBoundedBytes(String encoded) {
        if (encoded == null || encoded.isEmpty()
                || encoded.getBytes(StandardCharsets.UTF_8).length > MAX_SERIALIZED_BYTES)
            throw new IllegalArgumentException("Jump authority payload exceeds its transport bound");
    }

    private static JsonElement required(JsonObject json, String name) {
        JsonElement value = json.get(name);
        if (value == null) throw new IllegalArgumentException("missing Jump authority field " + name);
        return value;
    }

    private static JsonPrimitive primitive(JsonObject json, String name) {
        JsonElement value = required(json, name);
        if (!value.isJsonPrimitive())
            throw new IllegalArgumentException("Jump authority field is not primitive: " + name);
        return value.getAsJsonPrimitive();
    }

    private static String string(JsonObject json, String name) {
        JsonPrimitive value = primitive(json, name);
        if (!value.isString())
            throw new IllegalArgumentException("Jump authority field is not text: " + name);
        return value.getAsString();
    }

    private static boolean bool(JsonObject json, String name) {
        JsonPrimitive value = primitive(json, name);
        if (!value.isBoolean())
            throw new IllegalArgumentException("Jump authority field is not boolean: " + name);
        return value.getAsBoolean();
    }

    private static int integer(JsonObject json, String name) {
        long value = integral(json, name);
        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE)
            throw new IllegalArgumentException("Jump authority integer is out of range: " + name);
        return (int) value;
    }

    private static long longValue(JsonObject json, String name) {
        return integral(json, name);
    }

    private static long integral(JsonObject json, String name) {
        JsonPrimitive value = primitive(json, name);
        if (!value.isNumber())
            throw new IllegalArgumentException("Jump authority field is not numeric: " + name);
        String text = value.getAsString();
        if (!text.matches("-?(0|[1-9][0-9]*)"))
            throw new IllegalArgumentException("Jump authority field is not integral: " + name);
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("Jump authority integer is out of range: " + name, exception);
        }
    }

    private static float decimal(JsonObject json, String name) {
        JsonPrimitive value = primitive(json, name);
        if (!value.isNumber())
            throw new IllegalArgumentException("Jump authority field is not numeric: " + name);
        try {
            return Float.parseFloat(value.getAsString());
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("Jump authority decimal is invalid: " + name, exception);
        }
    }
}
