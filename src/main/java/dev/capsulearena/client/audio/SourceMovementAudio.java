package dev.capsulearena.client.audio;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.content.PrivateContentStreams;
import dev.capsulearena.movement.MovementState;
import dev.capsulearena.movement.SourceJumpActionRuntime;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** CUnit 0x677360 owns the movement voices, independent of OBS one-shots. */
final class SourceMovementAudio {
    enum Mode { SILENT, THRUSTER, SPACE_IDLE }

    record Sound(String path, float near, float far) {
        Sound {
            if (path.isBlank() || !Float.isFinite(near) || !Float.isFinite(far) || near < 0 || far <= near)
                throw new IllegalArgumentException("invalid movement sound data");
        }
    }

    private record Profile(Sound thruster, Sound spaceIdle) {}
    private static Profile profile;
    private static boolean loaded;

    private SourceMovementAudio() {}

    static Mode select(MovementState move, AttackState attack, int jump, boolean space,
                       boolean rangedJumpHold, boolean airborneRangeInit) {
        boolean thrust = switch (move) {
            case BOOST_START, BOOST_DASH, THRUST_START, THRUST_DASH -> true;
            default -> false;
        };
        if (thrust || attack == AttackState.MELEE_TRACKING || jump == SourceJumpActionRuntime.START)
            return Mode.THRUSTER;
        // Move +0xC0, Jump +0x70, Attack +0x34 and Attack +0x998 (both terrain branches).
        if (rangedJumpHold)
            return move == MovementState.TRANSFORM_RECOVERY && airborneRangeInit ? Mode.THRUSTER : Mode.SILENT;
        if (jump != SourceJumpActionRuntime.JUMP) return Mode.SILENT;
        return space ? Mode.SPACE_IDLE : Mode.THRUSTER;
    }

    static Sound sound(Mode mode) {
        if (mode == Mode.SILENT) return null;
        if (!loaded) {
            profile = load();
            loaded = true;
        }
        if (profile == null) return null;
        return mode == Mode.THRUSTER ? profile.thruster() : profile.spaceIdle();
    }

    static void reload() {
        loaded = false;
        profile = null;
    }

    private static Profile load() {
        String path = "assets/" + ContentIdentity.namespace() + "/" + ContentIdentity.root()
                + "/runtime/unit_movement_audio.json";
        try (var data = PrivateContentStreams.open(path)) {
            if (data == null) return null;
            var table = JsonParser.parseString(new String(data.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            if (table.get("schemaVersion").getAsInt() != 1)
                throw new IllegalArgumentException("unsupported movement audio schema");
            return new Profile(readSound(table.getAsJsonObject("thruster")),
                    readSound(table.getAsJsonObject("spaceIdle")));
        } catch (IOException error) {
            throw new IllegalStateException("movement audio table could not load", error);
        }
    }

    private static Sound readSound(JsonObject row) {
        return new Sound(row.get("path").getAsString(), row.get("nearRaw").getAsFloat(), row.get("farRaw").getAsFloat());
    }
}
