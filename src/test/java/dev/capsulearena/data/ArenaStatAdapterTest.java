package dev.capsulearena.data;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArenaStatAdapterTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();

    @Test
    void sharedLinearScalePreservesHpDamageRatio() {
        float health = ArenaStatAdapter.toMinecraftHealth(11_500);
        float damage = ArenaStatAdapter.toMinecraftDamage(1_100);

        assertEquals(460.0f, health, 0.0001f);
        assertEquals(44.0f, damage, 0.0001f);
        assertEquals(1_100, ArenaStatAdapter.toSourceDamage(damage));
        assertEquals(1_080, ArenaStatAdapter.toSourceDamage(43.2f));
        assertEquals(1_100.0f / 11_500.0f, damage / health, 0.000001f);
    }

    @Test
    void completeClientRosterFitsMinecraftHealthBound() {
        assertEquals(844.0f,
                ArenaStatAdapter.toMinecraftHealth(ArenaStatAdapter.CURRENT_CLIENT_MAX_SOURCE_HP),
                0.0001f);
        assertThrows(IllegalArgumentException.class,
                () -> ArenaStatAdapter.toMinecraftHealth(30_000));
    }

    @Test
    void generatorUsesTheSameDeclaredScale() throws IOException {
        // The generator the content records for its combat runtime map (unit 10001).
        String generator = Files.readString(ROOT.resolve(dev.capsulearena.testsupport.OriginalNames
                .unit(10001).getAsJsonObject("combat").get("generatedBy").getAsString()));
        assertTrue(generator.contains("SOURCE_HP_DAMAGE_TO_MC = 0.04"));
        assertTrue(generator.contains("source-hp-damage-linear-v1"));
    }
}
