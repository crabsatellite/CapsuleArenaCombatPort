package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceStageRulesTest {
    private static final SourceStageRules.Rule RULE = new SourceStageRules.Rule("1", "2", 70001, 85);

    @Test void eligibleOnlyWithTheRecordedEdgeTheLatchedSkillAndIntegerHpAtOrBelowThePercent() {
        assertTrue(RULE.eligible("2", true, 850, 1000));   // 85000 <= 85000
        assertFalse(RULE.eligible("2", true, 851, 1000));
        assertTrue(RULE.eligible("2", true, 1, 1000));
        assertFalse(RULE.eligible("2", false, 100, 1000)); // skill not latched
        assertFalse(RULE.eligible("3", true, 100, 1000));  // edge differs
        assertFalse(RULE.eligible("2", true, 0, 1000));    // no HP
        assertFalse(RULE.eligible("2", true, 1001, 1000)); // HP above maximum
        assertFalse(RULE.eligible("2", true, 1, 0));
    }
}
