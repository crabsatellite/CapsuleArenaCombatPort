package dev.capsulearena.client.camera;

import com.google.gson.JsonElement;
import java.util.List;

/**
 * Typed consumer for one already-selected source camera call. Branch and timer
 * scheduling intentionally remain outside this adapter.
 */
public final class SourceSpecialCameraCommandAdapter {
    private SourceSpecialCameraCommandAdapter() {}

    @FunctionalInterface
    public interface ChoiceResolver {
        int select(String sourceId, int valueCount);
    }

    public static void apply(SourceSpecialCameraRegistry.CameraCall call,
                             SourceSpecialCameraStateMachine camera,
                             ChoiceResolver choices,
                             float assailantTargetYawRadians) {
        if (call == null || camera == null || choices == null
                || !call.allArgumentsLiteral()) {
            throw new IllegalArgumentException("unselected or unresolved source camera call");
        }
        List<JsonElement> arguments = call.arguments();
        switch (call.api()) {
            case "SetCameraPos" -> {
                requireSize(call, 1, 2); camera.setCameraPos(vector(arguments.get(0)));
            }
            case "SetCameraPosEx" -> {
                requireSize(call, 1, 2); camera.setCameraPosEx(
                        vector(arguments.get(0)), arguments.size() == 1
                                ? 0.0f : scalar(arguments.get(1), choices));
            }
            case "SetDestOffsetPos" -> {
                requireSize(call, 1, 2); camera.setDestOffsetPos(vector(arguments.get(0)));
            }
            case "SetCameraRotate" -> {
                requireSize(call, 2, 2); camera.setCameraRotate(
                        scalar(arguments.get(0), choices),
                        scalar(arguments.get(1), choices));
            }
            case "SetCameraNormal" -> {
                requireSize(call, 1, 1); camera.setCameraNormal(
                        scalar(arguments.get(0), choices));
            }
            case "SetAssailantLookAtRotate" -> {
                requireSize(call, 0, 0);
                camera.setAssailantLookAtRotate(assailantTargetYawRadians);
            }
            default -> throw new IllegalArgumentException(
                    "unsupported source camera API " + call.api());
        }
    }

    private static SourceSpecialCameraStateMachine.Vector vector(JsonElement value) {
        if (value == null || !value.isJsonObject()) {
            throw new IllegalArgumentException("source camera vector argument missing");
        }
        var object = value.getAsJsonObject();
        if (!"vector3".equals(object.has("sourceType")
                ? object.get("sourceType").getAsString() : "")) {
            throw new IllegalArgumentException("source camera vector type drift");
        }
        return new SourceSpecialCameraStateMachine.Vector(
                object.get("x").getAsFloat(), object.get("y").getAsFloat(),
                object.get("z").getAsFloat());
    }

    private static float scalar(JsonElement value, ChoiceResolver choices) {
        if (value != null && value.isJsonPrimitive()
                && value.getAsJsonPrimitive().isNumber()) return value.getAsFloat();
        if (value == null || !value.isJsonObject()) {
            throw new IllegalArgumentException("source camera scalar argument missing");
        }
        var object = value.getAsJsonObject();
        if (!"finiteNumericChoice".equals(object.has("sourceType")
                ? object.get("sourceType").getAsString() : "")
                || !object.has("sourceId") || !object.has("values")
                || !object.get("values").isJsonArray()
                || object.getAsJsonArray("values").isEmpty()) {
            throw new IllegalArgumentException("source camera scalar type drift");
        }
        var values = object.getAsJsonArray("values");
        int selected = choices.select(object.get("sourceId").getAsString(), values.size());
        if (selected < 0 || selected >= values.size()) {
            throw new IllegalArgumentException("source camera choice out of range");
        }
        return values.get(selected).getAsFloat();
    }

    private static void requireSize(SourceSpecialCameraRegistry.CameraCall call,
                                    int minimum, int maximum) {
        if (call.arguments() == null || call.arguments().size() < minimum
                || call.arguments().size() > maximum) {
            throw new IllegalArgumentException("source camera signature drift " + call.api());
        }
    }
}
