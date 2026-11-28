package dev.capsulearena.tools.convert;

import com.google.gson.*;
import dev.combatcontent.protocol.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class WaveAudioConverterTest {
    @TempDir Path directory;
    static byte[] wave(int bits, int channels, byte[] pcm) {
        return ByteBuffer.allocate(44 + pcm.length).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x46464952).putInt(36 + pcm.length).putInt(0x45564157).putInt(0x20746d66).putInt(16)
                .putShort((short) 1).putShort((short) channels).putInt(22050).putInt(22050 * channels * bits / 8)
                .putShort((short) (channels * bits / 8)).putShort((short) bits).putInt(0x61746164).putInt(pcm.length).put(pcm).array();
    }
    @Test void sampleValuesInterleavingRateAndFramesArePreserved() {
        var id = new ContentId("author:audio");
        byte[] original = {0, 0, -1, 127, 0, -128, 1, 0};
        var pcm16 = WaveAudioConverter.convert(id, wave(16, 2, original)).audio();
        assertArrayEquals(original, pcm16.pcm()); assertEquals(2, pcm16.frames()); assertEquals(22050, pcm16.sampleRate());
        var pcm8 = WaveAudioConverter.convert(id, wave(8, 1, new byte[]{0, 127, (byte) 128, (byte) 255})).audio();
        assertArrayEquals(new byte[]{0, (byte) 128, 0, -1, 0, 0, 0, 127}, pcm8.pcm());
        assertEquals(4, pcm8.frames()); assertEquals(pcm8, AudioDocument.decode(pcm8.encode()));
    }
    @Test void malformedUnsupportedAndAmbiguousCarriersAreRefused() {
        byte[] valid = wave(16, 1, new byte[]{1, 0}); var id = new ContentId("author:audio");
        for (int at : List.of(0, 4, 8, 20, 22, 28, 32, 34, 40)) {
            byte[] invalid = valid.clone(); invalid[at] ^= 4;
            assertThrows(IllegalArgumentException.class, () -> WaveAudioConverter.convert(id, invalid), "offset " + at);
        }
        assertThrows(IllegalArgumentException.class, () -> WaveAudioConverter.convert(id, wave(16, 2, new byte[]{1, 0})));
        byte[] tail = Arrays.copyOf(valid, valid.length + 2);
        assertThrows(IllegalArgumentException.class, () -> WaveAudioConverter.convert(id, tail));
        assertThrows(IllegalArgumentException.class, () -> WaveAudioConverter.convert(id, new byte[]{'I','D','3'}));
    }
    @Test void wholeRecipeAdmittedBeforeOutputAndPackContainsRealProtocolBytes() throws Exception {
        byte[] wave = wave(16, 1, new byte[]{1, 0}); Files.write(directory.resolve("source.wav"), wave);
        var root = new JsonObject(); root.addProperty("schemaVersion", 1); root.addProperty("licenseDeclaration", "Authored test samples");
        var rows = new JsonArray(); var row = new JsonObject(); row.addProperty("input", "source.wav");
        row.addProperty("sha256", FolderPack.sha256(wave)); row.addProperty("id", "author:audio"); row.addProperty("event", "author:release"); rows.add(row); root.add("inputs", rows);
        Path recipe = directory.resolve("recipe.json"), pack = directory.resolve("pack"); Files.writeString(recipe, root.toString());
        AudioPackImporter.run(new String[]{recipe.toString(), pack.toString()}, System.out);
        var report = JsonParser.parseString(Files.readString(pack.resolve("conversion-report.json"))).getAsJsonObject().getAsJsonArray("assets").get(0).getAsJsonObject();
        var decoded = AudioDocument.decode(Files.readAllBytes(pack.resolve(report.get("asset").getAsString())));
        assertArrayEquals(new byte[]{1, 0}, decoded.pcm()); assertTrue(Files.isRegularFile(pack.resolve("pack.mcmeta")));
        assertTrue(Files.readString(pack.resolve("assets/author/sounds.json")).contains("\"replace\": true"));
        assertThrows(FileAlreadyExistsException.class, () -> AudioPackImporter.run(new String[]{recipe.toString(), pack.toString()}, System.out));
        row.addProperty("sha256", "0".repeat(64)); Files.writeString(recipe, root.toString()); Path refused = directory.resolve("refused");
        assertThrows(java.io.IOException.class, () -> AudioPackImporter.run(new String[]{recipe.toString(), refused.toString()}, System.out)); assertFalse(Files.exists(refused));
        row.addProperty("sha256", FolderPack.sha256(wave)); rows.add(row.deepCopy()); Files.writeString(recipe, root.toString());
        assertThrows(IllegalArgumentException.class, () -> AudioPackImporter.run(new String[]{recipe.toString(), refused.toString()}, System.out)); assertFalse(Files.exists(refused));
    }
}
