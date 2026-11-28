package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import dev.combatcontent.kernel.RibbonTrail.Point;
import dev.capsulearena.vfx.SourceSwordLightGeometry;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.zip.GZIPInputStream;

/** Replays actual x86 DLL buffers against the same geometry kernel used by the renderer. */
public final class NativeSwordLightOracle {
    private NativeSwordLightOracle() {}
    public static Result verify(Path root) throws Exception {
        var meta = JsonParser.parseString(Files.readString(root.resolve(
                (ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"sword-light-geometry-oracle.json")))).getAsJsonObject();
        Path path = root.resolve(meta.get("fixturePath").getAsString());
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));
        require(hash.equals(meta.get("fixtureSha256").getAsString()), "fixture hash drift");
        int inputs = 0, snapshots = 0, vertices = 0;
        double maxPositionError = 0, maxUvError = 0;
        SourceSwordLightGeometry geometry = null;
        String profileKey = "";
        Point center = Point.ZERO, edge = Point.ZERO;
        try (var reader = new BufferedReader(new InputStreamReader(new GZIPInputStream(
                Files.newInputStream(path)), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String[] row = line.split(",");
                String context = String.join(",", java.util.Arrays.copyOf(row, Math.min(6, row.length)));
                if (row[0].equals("input")) {
                    String key = row[1] + ":" + row[2];
                    if (!key.equals(profileKey)) {
                        geometry = new SourceSwordLightGeometry(f(row[7]), f(row[8]),
                                bits(row[9]), bits(row[10]), row[5].equals("1"));
                        profileKey = key;
                    }
                    int event = Integer.parseInt(row[4]);
                    if (event == 1) geometry.play();
                    if (event == 2) geometry.stop();
                    center = new Point(f(row[11]), f(row[12]), f(row[13]));
                    Point direction = new Point(f(row[14]), f(row[15]), f(row[16])).normalize();
                    edge = center.add(direction.scale(f(row[6])));
                    geometry.update();
                    inputs++;
                } else if (row[0].equals("state")) {
                    require(geometry != null, "state before profile");
                    if (row[4].equals("push")) geometry.push(center, edge);
                    int[] actual = {geometry.pairCount() * 2, geometry.tailVertexCount(),
                            geometry.controlCount(), geometry.deadVertexCount(), geometry.active() ? 1 : 0};
                    for (int i = 0; i < actual.length; i++) {
                        int expected = Integer.parseInt(row[5 + i]);
                        require(actual[i] == expected, context + " field=" + i + " expected=" + expected + " actual=" + actual[i]);
                    }
                    snapshots++;
                } else if (row[0].equals("vertex")) {
                    int index = Integer.parseInt(row[5]);
                    var pair = geometry.pair(index / 2);
                    boolean atCenter = (index & 1) == 0;
                    Point actual = atCenter ? pair.center() : pair.edge();
                    double error = Math.max(Math.abs(actual.x() - f(row[6])),
                            Math.max(Math.abs(actual.y() - f(row[7])), Math.abs(actual.z() - f(row[8]))));
                    maxPositionError = Math.max(maxPositionError, error);
                    require(error <= 0.002, context + " position errorRaw=" + error + " actual=" + actual);
                    int color = atCenter ? pair.centerColor() : pair.edgeColor();
                    require(color == bits(row[9]), context + " color expected=" + row[9] + " actual=" + Integer.toHexString(color));
                    if (row.length == 12) {
                        double uvError = Math.max(Math.abs(pair.u() - f(row[10])),
                                Math.abs((atCenter ? pair.centerV() : pair.edgeV()) - f(row[11])));
                        maxUvError = Math.max(maxUvError, uvError);
                        require(uvError <= 1.0e-6, context + " UV error=" + uvError);
                    }
                    vertices++;
                }
            }
        }
        require(inputs == meta.get("inputCount").getAsInt() && inputs == 1152,
                "incomplete native input replay");
        require(snapshots == 2304 && vertices == meta.get("vertexCount").getAsInt(),
                "incomplete native vertex replay");
        return new Result(inputs, snapshots, vertices, maxPositionError, maxUvError);
    }
    private static int bits(String s) { return (int) Long.parseLong(s, 16); }
    private static float f(String s) { return Float.intBitsToFloat(bits(s)); }
    private static void require(boolean condition, String detail) {
        if (!condition) throw new IllegalStateException("native CSwordLight differential: " + detail);
    }
    public record Result(int inputs, int snapshots, int vertices, double maxPositionErrorRaw, double maxUvError) {}
}
