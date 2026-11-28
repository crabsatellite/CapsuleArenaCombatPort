package dev.capsulearena.data;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceActionRouteUnionTest {
    @Test void routeViewKeepsAnimationOnlyActionOnlyAndCarrierOnlyMetadata() throws Exception {
        var json = JsonParser.parseString(Files.readString(Path.of(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/10001.json")))).getAsJsonObject();
        var weapon = json.getAsJsonObject("combat").getAsJsonObject("weaponSlots").getAsJsonObject("1");
        var animations = new JsonObject(); animations.addProperty("animation-only", "0661");
        weapon.add("animations", animations);
        var timeline = new JsonObject();
        var action = new JsonObject(); action.addProperty("bindingObsAction", "wait_01");
        var carrier = new JsonObject(); carrier.addProperty("animationCarrierModelId", "foreign-bank");
        timeline.add("action-only", action); timeline.add("carrier-only", carrier);
        weapon.add("sourceActionTimeline", timeline);
        var definition = UnitDefinition.fromJson("10001", json.toString()); assertNotNull(definition);
        var parsed = definition.getCombatWeapon(1); assertNotNull(parsed);
        var routes = parsed.getSourceActionRoutes();
        var byToken = routes.stream().collect(Collectors.toMap(
                UnitDefinition.CombatWeapon.SourceActionRoute::token, Function.identity()));
        assertEquals(3, routes.size());
        assertEquals("0661", byToken.get("animation-only").animationId());
        assertNull(byToken.get("animation-only").obsAction());
        assertEquals("wait_01", byToken.get("action-only").obsAction());
        assertNull(byToken.get("action-only").animationId());
        assertEquals("foreign-bank", byToken.get("carrier-only").carrierModelId());
        assertNull(byToken.get("carrier-only").animationId());
        assertThrows(UnsupportedOperationException.class, routes::clear);
        timeline.remove("carrier-only"); // parsed immutable route does not follow JSON edits
        assertEquals("foreign-bank", parsed.getSourceActionRoutes().stream()
                .filter(r -> r.token().equals("carrier-only")).findFirst().orElseThrow().carrierModelId());
    }

    @Test void existingPackagedWeaponRoutesAreConsistentWithPerTokenAccessors() throws Exception {
        var root = Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units"));
        for (String id : new String[]{"10001", "10002", "10414"}) {
            var file = root.resolve(id + ".json"); if (!Files.exists(file)) continue;
            var definition = UnitDefinition.fromJson(id, Files.readString(file)); assertNotNull(definition);
            for (var weapon : definition.getCombatWeapons().values()) {
                var routes = weapon.getSourceActionRoutes(); assertFalse(routes.isEmpty());
                assertEquals(routes.size(), routes.stream().map(UnitDefinition.CombatWeapon.SourceActionRoute::token).distinct().count());
                for (var route : routes) {
                    assertEquals(weapon.getAnimations().get(route.token()), route.animationId());
                    assertEquals(weapon.getSourceObsAction(route.token()), route.obsAction());
                    assertEquals(weapon.getSourceAnimationCarrierModel(route.token()), route.carrierModelId());
                }
            }
        }
    }
}
