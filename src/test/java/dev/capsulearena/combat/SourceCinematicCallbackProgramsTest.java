package dev.capsulearena.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.Stream;
import dev.capsulearena.combat.SourceCinematicCallbackPrograms.BindingKey;
import dev.capsulearena.combat.SourceCinematicCallbackPrograms.ResolvedSite;
import org.junit.jupiter.api.Test;

class SourceCinematicCallbackProgramsTest {
    /** The program the generated artifact was read from (the runtime only requires a well-formed value). */
    private static final String SOURCE_EXE_SHA256 =
            "e2dba73c10302b50cb0e6f2e58dd0a14effa8d224989ae570a7f8e05af79ff92";

    @Test
    void mergedCatalogCountsAreDeclarativeAndEveryResolvedProgramHasAnExactSite() {
        var library = SourceCinematicCallbackPrograms.library();
        assertEquals(1, library.schemaVersion());
        assertEquals(SOURCE_EXE_SHA256,
                library.sourceExeSha256());
        assertEquals(library.callbackCount(), library.callbacks().size());
        assertEquals(library.formBindingCount(), library.formBindings().size());
        assertEquals(library.writerProgramCount(), library.writerPrograms().size());
        assertTrue(library.callbackCount() > 0);
        assertTrue(library.formBindingCount() > 0);
        assertTrue(library.writerProgramCount() > 0);

        // Current merged base+supplement snapshot. These are tests of the
        // generated source artifact, not constants used by the runtime loader.
        assertEquals(116, library.callbackCount());
        assertEquals(103, library.formBindingCount());
        assertEquals(92, library.writerProgramCount());
        assertEquals(208, SourceCinematicCallbackPrograms.resolvedSites().size());
        assertEquals(2, SourceCinematicCallbackPrograms.unresolvedSites().size());
        assertEquals(116, SourceCinematicCallbackPrograms.resolvedSites().stream()
                .map(site -> site.program().identity()).distinct().count());
    }

    @Test
    void sameCallbackNameInDifferentScpFilesNeverResolvesByNameAlone() {
        List<ResolvedSite> duplicates = SourceCinematicCallbackPrograms.resolvedSites()
                .stream()
                .filter(site -> site.program().function().equals("SpecialScriptFunc"))
                .filter(site -> site.binding().unit().equals("12023")
                        || site.binding().unit().equals("15019"))
                .toList();
        ResolvedSite unit12023 = duplicates.stream()
                .filter(site -> site.binding().unit().equals("12023"))
                .findFirst().orElseThrow();
        ResolvedSite unit15019 = duplicates.stream()
                .filter(site -> site.binding().unit().equals("15019"))
                .findFirst().orElseThrow();
        assertEquals("SpecialScriptFunc", unit12023.program().function());
        assertEquals("SpecialScriptFunc", unit15019.program().function());
        assertNotEquals(unit12023.program().scriptFile(), unit15019.program().scriptFile());
        assertNotEquals(unit12023.program().identity(), unit15019.program().identity());
        assertEquals("0439.scp",
                SourceCinematicCallbackPrograms.resolve(unit12023.key()).program().scriptFile());
        assertEquals("0322.scp",
                SourceCinematicCallbackPrograms.resolve(unit15019.key()).program().scriptFile());

        BindingKey crossed = new BindingKey(
                unit12023.key().form(),
                unit12023.key().sourceWeaponId(),
                unit15019.key().parentFunction(),
                unit15019.key().parentPrototypeSha256(),
                unit15019.key().setterPc(),
                "SpecialScriptFunc");
        assertThrows(IllegalArgumentException.class,
                () -> SourceCinematicCallbackPrograms.resolve(crossed));
    }

    @Test
    void everySingleKeyDimensionParticipatesInResolution() {
        ResolvedSite site = SourceCinematicCallbackPrograms.resolvedSites().getFirst();
        BindingKey key = site.key();
        Stream.of(
                new BindingKey("99999", key.sourceWeaponId(), key.parentFunction(),
                        key.parentPrototypeSha256(), key.setterPc(), key.callbackFunction()),
                new BindingKey(key.form(), key.sourceWeaponId() + 1, key.parentFunction(),
                        key.parentPrototypeSha256(), key.setterPc(), key.callbackFunction()),
                new BindingKey(key.form(), key.sourceWeaponId(), key.parentFunction() + "_wrong",
                        key.parentPrototypeSha256(), key.setterPc(), key.callbackFunction()),
                new BindingKey(key.form(), key.sourceWeaponId(), key.parentFunction(),
                        "0".repeat(64), key.setterPc(), key.callbackFunction()),
                new BindingKey(key.form(), key.sourceWeaponId(), key.parentFunction(),
                        key.parentPrototypeSha256(), key.setterPc() + 1, key.callbackFunction()),
                new BindingKey(key.form(), key.sourceWeaponId(), key.parentFunction(),
                        key.parentPrototypeSha256(), key.setterPc(),
                        key.callbackFunction() + "_wrong"))
                .forEach(wrong -> assertThrows(IllegalArgumentException.class,
                        () -> SourceCinematicCallbackPrograms.resolve(wrong), wrong.toString()));
    }

    @Test
    void missingCurrentSourceCallbackRemainsOpenAndRefusesExecutionResolution() {
        var open = SourceCinematicCallbackPrograms.unresolvedSites();
        assertEquals(2, open.size());
        for (var site : open) {
            assertEquals("22057", site.key().form());
            assertEquals("ASTREAF_GN_CANNON", site.key().callbackFunction());
            assertEquals("source-callback-missing-open", site.setter().resolution());
            var error = assertThrows(IllegalArgumentException.class,
                    () -> SourceCinematicCallbackPrograms.resolve(site.key()));
            assertTrue(error.getMessage().contains("remains OPEN"));
        }
    }
}
