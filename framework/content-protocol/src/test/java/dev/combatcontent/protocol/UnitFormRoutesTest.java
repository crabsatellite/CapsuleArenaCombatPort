package dev.combatcontent.protocol;

import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class UnitFormRoutesTest {
    private static byte[] table(String routes) {
        return ("""
                {"schemaVersion":1,"families":{"10001":[%s]}}
                """.formatted(routes)).getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void bindsOnlyExplicitReachableFormsAndRetainsTypedInput() {
        var graph = UnitFormRoutes.decode(table("""
                {"from":"10001","to":"10002","event":{"kind":"skill_active","skill":23}},
                {"from":"10002","to":"10003","event":{"kind":"manual"}},
                {"from":"10003","to":"10001","event":{"kind":"skill_inactive","skill":23}}
                """)).get("10001");
        assertEquals(Set.of("10001", "10002", "10003"), graph.members());
        assertEquals(new UnitFormRoutes.Route("10003", "10001", UnitFormRoutes.Trigger.SKILL_INACTIVE, 23),
                graph.routes().get(2));
        assertNull(graph.target("10001", route -> route.trigger() == UnitFormRoutes.Trigger.MANUAL));
        assertNull(graph.target("10001", route -> false), "a missing skill sample authorizes no route");
        assertEquals("10002", graph.target("10001", route -> route.trigger() == UnitFormRoutes.Trigger.SKILL_ACTIVE
                && route.value() == 23));
        assertEquals("10003", graph.target("10002", route -> route.trigger() == UnitFormRoutes.Trigger.MANUAL));
        assertEquals("10001", graph.target("10003", route -> route.trigger() == UnitFormRoutes.Trigger.SKILL_INACTIVE));
        assertTrue(UnitFormRoutes.decode(null).isEmpty());
    }

    @Test
    void refusesAmbiguousOrUnreachableEdgesAndExtraFields() {
        assertThrows(IllegalArgumentException.class, () -> UnitFormRoutes.decode(table("""
                {"from":"10001","to":"10002","event":{"kind":"manual"}},
                {"from":"10001","to":"10003","event":{"kind":"manual"}}
                """)));
        assertThrows(IllegalArgumentException.class, () -> UnitFormRoutes.decode(table("""
                {"from":"10002","to":"10003","event":{"kind":"manual"}}
                """)));
        assertThrows(IllegalArgumentException.class, () -> UnitFormRoutes.decode(table("""
                {"from":"10001","to":"10002","event":{"kind":"manual","skill":12}}
                """)));
    }
}
