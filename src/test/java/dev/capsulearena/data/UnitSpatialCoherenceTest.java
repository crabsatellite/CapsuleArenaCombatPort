package dev.capsulearena.data;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import dev.capsulearena.combat.ArenaCombatSpatialAdapter;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class UnitSpatialCoherenceTest {
    @Test void everyGeneratedWeaponRangeSharesTheLiveWorldScale() throws Exception {
        int units=0,weapons=0,zeroRangeWeapons=0,statusFeatureSlots=0,actionMotionSlots=0;
        try(var paths=Files.list(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units")))) {
            for(Path path:paths.filter(p->p.toString().endsWith(".json")).toList()) {
                var json=JsonParser.parseString(Files.readString(path)).getAsJsonObject();units++;
                for(var entry:json.getAsJsonObject("combat").getAsJsonObject("weaponSlots").entrySet()) {
                    var slot=entry.getValue().getAsJsonObject();
                    assertTrue(slot.has("sourceRuntimeFields"),path+":"+entry.getKey()+" missing source fields");
                    int raw=slot.getAsJsonObject("sourceRuntimeFields").get("rangeRaw").getAsInt();
                    if(raw>0) {
                        assertTrue(slot.has("sourceRangeAdapter"),path+":"+entry.getKey()+" missing world adapter");
                        assertEquals(ArenaCombatSpatialAdapter.toMinecraftRange(raw),slot.get("range").getAsFloat(),1e-5,path+":"+entry.getKey());
                        assertEquals(ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK,
                                slot.getAsJsonObject("sourceRangeAdapter").get("sourceUnitsPerMinecraftBlock").getAsFloat());
                        assertEquals("source-world-unified-v2",slot.getAsJsonObject("sourceRangeAdapter").get("id").getAsString());
                    } else {
                        zeroRangeWeapons++;
                        assertEquals(0.0f,slot.get("range").getAsFloat(),0.0f,path+":"+entry.getKey());
                        assertEquals("literal-zero-nonspatial-utility-runtime-consumed",
                                slot.get("sourceRangeStatus").getAsString());
                        String delivery=slot.get("sourceDeliveryKind").getAsString();
                        if(delivery.equals("weapon_status_feature"))statusFeatureSlots++;
                        else if(delivery.equals("weapon_action_motion"))actionMotionSlots++;
                        else fail(path+":"+entry.getKey()+" unresolved zero-range delivery "+delivery);
                        assertFalse(slot.has("sourceRangeAdapter"));
                    }
                    weapons++;
                }
            }
        }
        assertEquals(1111,units);assertEquals(4158,weapons,"every packaged weapon slot, with no silent skips");
        assertEquals(4,zeroRangeWeapons,"literal zero-range slots never inherit spatial defaults");
        assertEquals(3,statusFeatureSlots,"28894 occurs on two forms and 29176 on one form");
        assertEquals(1,actionMotionSlots,"29317 is the sole OBS owner-motion utility");
    }
}
