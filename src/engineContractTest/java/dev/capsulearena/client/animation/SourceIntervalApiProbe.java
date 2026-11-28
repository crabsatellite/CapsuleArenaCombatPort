package dev.capsulearena.client.animation;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.format.*;
import java.nio.file.*;
import java.io.*;
import java.security.*;
import java.util.*;

/** Captures the actual owning APIs; no copied expected sampling arithmetic. */
public final class SourceIntervalApiProbe {
    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]), output = root.resolve("build/framework-p03h/" + args[1] + "-interval-apis.bin");
        int samples = 0, poses = 0;
        try (var out = new DataOutputStream(Files.newOutputStream(output, StandardOpenOption.CREATE_NEW))) {
            for (int width : new int[]{3, 4}) {
                float[] a = width == 3 ? new float[]{-0f, 1, -2} : new float[]{0, 0, 0, 1};
                float[] b = width == 3 ? new float[]{3, -0f, 5} : new float[]{0, 1, 0, 0};
                for (var keys : List.of(List.<ZoaAniFile.AniKeyframe>of(),
                        List.of(new ZoaAniFile.AniKeyframe(2, 4, a), new ZoaAniFile.AniKeyframe(8, 10, b)),
                        List.of(new ZoaAniFile.AniKeyframe(0, 4, a), new ZoaAniFile.AniKeyframe(4, 10, b)),
                        List.of(new ZoaAniFile.AniKeyframe(0, 8, a), new ZoaAniFile.AniKeyframe(2, 10, b)))) {
                    var times = new ArrayList<Float>(); for (int i = -16; i <= 192; i++) times.add(i / 16f);
                    times.addAll(List.of(-0f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY,
                            Math.nextDown(4f), Math.nextUp(4f), Math.nextDown(8f), Math.nextUp(8f)));
                    for (float time : times) { write(out, AnimationClip.sampleSourceTrack(keys, time, width, a)); samples++; }
                }
            }
            for (float q : new float[]{-0f, .5f, 1f, Math.nextDown(1f), Math.nextUp(1f), 1.01f})
                for (float t : new float[]{0f, -0f, .001f, .25f, .5f, .75f, 1f}) {
                    float[] value = new float[4]; AnimationSampler.slerp(new float[]{0, 0, 0, 1}, new float[]{q, -0f, 0, 1-q}, t, value); write(out, value); samples++;
                    write(out, AnimationSampler.composeSQT(new float[]{q, 1, -1}, value, new float[]{t, -0f, 3})); poses++;
                }
            var directory = root.resolve(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/animations"));
            List<Path> paths;
            try (var stream = Files.list(directory)) { paths = stream.filter(p -> p.toString().endsWith(".ani")).sorted().limit(4).toList(); }
            if (paths.size() != 4) throw new IllegalStateException("four actual ANI controls required");
            for (var path : paths) {
                byte[] bytes = Files.readAllBytes(path); var parsed = ZoaAniParser.parse(bytes, path.getFileName().toString());
                var clip = new AnimationClip(parsed); out.writeUTF(path.getFileName().toString()); out.write(MessageDigest.getInstance("SHA-256").digest(bytes));
                for (int bone = 0; bone < clip.getBoneCount(); bone++) for (int quarter = 0; quarter <= clip.getNumFrames() * 4; quarter++) {
                    var pose = clip.sampleSQT(bone, quarter / 4f); float[] matrix = new float[16]; pose.toMatrix(matrix); write(out, matrix); poses++;
                    write(out, clip.getBakedLocalTM(bone, quarter / 4)); samples++;
                }
            }
        }
        System.out.println("ACTUAL_INTERVAL_APIS samples=" + samples + " poses=" + poses + " sha256="
                + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(output))));
    }
    private static void write(DataOutputStream output, float[] values) throws IOException {
        output.writeInt(values.length); for (float value : values) output.writeInt(Float.floatToRawIntBits(value));
    }
}
