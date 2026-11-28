package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Full-corpus gates for source ZFX binaries and generated weapon effect references. */
class ZfxCorpusContractTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();
    private static final Path ZFX_ROOT = ROOT.resolve(
            ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/fxrs"));
    private static final Path UNIT_ROOT = ROOT.resolve(
            ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units"));
    private static final Pattern WEAPON_EFFECT_PATH = Pattern.compile(
            "\\\"(?:muzzleEffectPath|impactEffectPath)\\\"\\s*:\\s*\\\"([^\\\"]*)\\\"");

    @Test
    void everyGeneratedWeaponEffectReferenceResolvesToAnImportedZfx() throws Exception {
        int nonBlankReferences = 0;
        List<String> missing = new ArrayList<>();
        try (Stream<Path> stream = Files.list(UNIT_ROOT)) {
            for (Path unit : stream.filter(path -> Files.isRegularFile(path)
                            && path.getFileName().toString().endsWith(".json"))
                    .sorted().toList()) {
                Matcher matcher = WEAPON_EFFECT_PATH.matcher(Files.readString(unit));
                while (matcher.find()) {
                    String sourcePath = matcher.group(1).replace("\\\\", "/")
                            .replace('\\', '/').trim();
                    if (sourcePath.isBlank()) continue;
                    nonBlankReferences++;
                    String relative = sourcePath.toLowerCase();
                    if (relative.startsWith("fxrs/")) {
                        relative = relative.substring("fxrs/".length());
                    }
                    if (!relative.endsWith(".zfx")) {
                        relative += ".zfx";
                    }
                    if (!Files.isRegularFile(ZFX_ROOT.resolve(relative))) {
                        missing.add(unit.getFileName() + " -> " + sourcePath);
                    }
                }
            }
        }

        System.out.printf("Weapon ZFX references: nonBlank=%d missing=%d%n",
                nonBlankReferences, missing.size());
        assertTrue(nonBlankReferences > 0, "generated weapon maps exposed no source ZFX references");
        assertTrue(missing.isEmpty(), () -> "weapon ZFX references without imported sources: "
                + missing.stream().limit(20).toList());
    }
}
