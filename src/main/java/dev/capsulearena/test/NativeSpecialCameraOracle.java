package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.client.camera.SourceSpecialCameraStateMachine;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;

/** Differential replay of the real six-setter/Update native camera sequence. */
public final class NativeSpecialCameraOracle {
    private NativeSpecialCameraOracle() {}
    public record Result(int states, int exactFloatFields, double maximumError) {}

    public static Result verify(Path root) throws Exception {
        String data;
        try (var input = new GZIPInputStream(Files.newInputStream(
                root.resolve((ContentIdentity.researchPrefix()+"map/native-camera/special-camera.csv.gz"))))) {
            data = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        if (!data.contains("integrity,specialCameraSourceBodiesUnchanged=1")) {
            throw new IllegalStateException("native special camera integrity missing");
        }
        List<String[]> rows = new ArrayList<>();
        for (String line : data.split("\\R")) {
            String[] columns = line.split(",");
            if (columns.length > 3 && columns[0].equals("state")
                    && columns[1].equals("027F")) rows.add(columns);
        }
        require(rows.size() == 14, "native state window incomplete");
        var camera = new SourceSpecialCameraStateMachine(
                new SourceSpecialCameraStateMachine.NormalProfile(100, 300, 40, 1));
        int index = 0, exact = 0; double maximum = 0;
        camera.setCameraPos(v(10, 20, 30));
        maximum = compare(camera.snapshot(), rows.get(index++), maximum); exact += 14;
        camera.setDestOffsetPos(v(40, 50, 60));
        maximum = compare(camera.snapshot(), rows.get(index++), maximum); exact += 14;
        camera.setCameraPosEx(v(110, 220, 330), 0.25f);
        maximum = compare(camera.snapshot(), rows.get(index++), maximum); exact += 14;
        for (int step = 0; step < 4; step++) {
            camera.advanceSourceUpdate();
            maximum = compare(camera.snapshot(), rows.get(index++), maximum); exact += 14;
        }
        camera.setCameraRotate(90, 0.05f);
        maximum = compare(camera.snapshot(), rows.get(index++), maximum); exact += 14;
        camera.setAssailantLookAtRotate(1.5707963705f);
        maximum = compare(camera.snapshot(), rows.get(index++), maximum); exact += 14;
        for (int step = 0; step < 4; step++) {
            camera.advanceSourceUpdate();
            maximum = compare(camera.snapshot(), rows.get(index++), maximum); exact += 14;
        }
        camera.setCameraNormal(45);
        maximum = compare(camera.snapshot(), rows.get(index++), maximum); exact += 14;
        return new Result(index, exact, maximum);
    }

    private static double compare(SourceSpecialCameraStateMachine.Snapshot value,
                                  String[] row, double maximum) {
        float[] actual = {
                value.position().x(), value.position().y(), value.position().z(),
                value.destination().x(), value.destination().y(), value.destination().z(),
                value.target().x(), value.target().y(), value.target().z(),
                value.rotationRadians(), value.rotationRate(), value.rotationAux(),
                value.fovRadians(), value.targetRate()
        };
        for (int field = 0; field < actual.length; field++) {
            float expected = Float.intBitsToFloat(
                    Integer.parseUnsignedInt(row[4 + field], 16));
            double error = Math.abs((double) expected - actual[field]);
            maximum = Math.max(maximum, error);
            require(Float.floatToRawIntBits(expected) == Float.floatToRawIntBits(actual[field]),
                    row[2] + " step=" + row[3] + " field=" + field
                            + " expected=" + expected + " actual=" + actual[field]);
        }
        require((row[18].equals("1")) == value.smoothCamera(), row[2] + " smooth flag");
        require((row[19].equals("1")) == value.targetActive(), row[2] + " target flag");
        return maximum;
    }

    private static SourceSpecialCameraStateMachine.Vector v(float x, float y, float z) {
        return new SourceSpecialCameraStateMachine.Vector(x, y, z);
    }
    private static void require(boolean value, String message) {
        if (!value) throw new IllegalStateException("native special camera: " + message);
    }
}
