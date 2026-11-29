package dev.capsulearena.data;

import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CreativeFormVisibilityTest {
    @Test
    void listedInitialFormsHideTheirRelatedStagesInEitherDirection() {
        var targets = Map.of(
                "start", "middle",
                "middle", "end",
                "end", "",
                "otherStart", "",
                "otherStage", "otherStart",
                "standalone", "");
        assertEquals(Set.of("middle", "end", "otherStage"),
                CreativeFormVisibility.hiddenForms(targets, Set.of("start", "otherStart"), Set.of()));
    }

    @Test
    void preservesIndependentStartsAndRequiresEvidenceForAmbiguousFamilies() {
        var targets = Map.of("first", "second", "second", "first", "unknownA", "unknownB", "unknownB", "unknownA",
                "other", "unregistered");
        assertEquals(Set.of(), CreativeFormVisibility.hiddenForms(targets, Set.of("first", "second"), Set.of()));
    }

    @Test
    void keepsExistingDeploymentEvidenceWhenCatalogueHintsAreAbsent() {
        assertEquals(Set.of("alternate"), CreativeFormVisibility.hiddenForms(
                Map.of("start", "alternate", "alternate", "start"), Set.of(), Set.of("alternate")));
    }
}
