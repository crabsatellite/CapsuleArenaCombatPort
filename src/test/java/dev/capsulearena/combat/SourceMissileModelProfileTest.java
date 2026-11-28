package dev.capsulearena.combat;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceMissileModelProfileTest {
    @Test void type22Event3KeepsTheLiteralScaleBeforeConstructorFallback(){
        var zero=SourceMissileModelProfile.forWeapon(28379);
        assertEquals(10,zero.scaleRaw());assertEquals(0,zero.event3ScaleRaw());
        assertEquals(10,SourceMissileModelProfile.forWeapon(43005).event3ScaleRaw());
    }
    @Test void modelColumnIsNotTheTraceScaleAndTypesDoNotInventUniformOne() {
        assertEquals(932,SourceMissileModelProfile.size());
        assertEquals(7,SourceMissileModelProfile.forWeapon(28982).scaleRaw());
        assertEquals(13,SourceMissileModelProfile.forWeapon(40137).scaleRaw());
        assertEquals(12,SourceMissileModelProfile.forWeapon(41133).scaleRaw());
        assertEquals(10,SourceMissileModelProfile.forWeapon(45041).scaleRaw());
        assertEquals(.325f,ArenaCombatSpatialAdapter.toMinecraftModelScale(13),1e-7f);
    }
    @Test void worldConversionPreservesZeroAndSmallScaleInsteadOfClampingIt() {
        assertEquals(0,ArenaCombatSpatialAdapter.toMinecraftModelScale(0));
        assertEquals(.0025f,ArenaCombatSpatialAdapter.toMinecraftModelScale(.1f),1e-8f);
        assertThrows(IllegalArgumentException.class,()->ArenaCombatSpatialAdapter.toMinecraftModelScale(Float.NaN));
    }
    @Test void constructorFallbackHasItsOwnNamedEffectAndExplicitModelsDoNot() {
        var fallback=SourceMissileModelProfile.forWeapon(41008);
        assertEquals("standard-fallback-fixed10",fallback.sourceBranch());
        assertEquals("effects/missile-fallback.zfx",fallback.fallbackEffectPath(dev.capsulearena.content.EngineResourcesFixture.TABLE));
        assertEquals("tale_01",fallback.fallbackEffectNode());
        assertEquals(1.3f,fallback.impactScaleRaw(),1e-7f);
        assertNotEquals(fallback.scaleRaw(),fallback.impactScaleRaw());
        assertEquals("",SourceMissileModelProfile.forWeapon(28982).fallbackEffectPath(dev.capsulearena.content.EngineResourcesFixture.TABLE));
        assertEquals("",SourceMissileModelProfile.forWeapon(40137).fallbackEffectPath(dev.capsulearena.content.EngineResourcesFixture.TABLE));
    }
    @Test void activeItemConstructorUses0068NotTheNumericIdInOrdinary0238() {
        assertNull(SourceMissileModelProfile.forWeapon(48019));
        assertEquals(70,SourceMissileModelProfile.forCombatItemWeapon(48019).scaleRaw());
        assertEquals(2.5f,SourceMissileModelProfile.forCombatItemWeapon(48019).impactScaleRaw());
        assertEquals(10,SourceMissileModelProfile.forCombatItemWeapon(48020).scaleRaw());
        assertEquals("mdrs\\2258.mod",SourceMissileModelProfile.forCombatItemWeapon(48020).modelPath());
        assertEquals(10,SourceMissileModelProfile.forCombatItemWeapon(48025).scaleRaw());
        assertNull(SourceMissileModelProfile.forCombatItemWeapon(41008));
    }
    @Test void everyOriginalRowFollowsTheConstructorBranchRule(){
        int rows=0;
        for(var table:List.of(SourceMissileModelProfile.originalProfiles(),SourceMissileModelProfile.originalItemProfiles()))
            for(var p:table.values()){assertTrue(SourceMissileModelProfile.followsConstructor(p,
                    dev.capsulearena.content.EngineResourcesFixture.imported()),String.valueOf(p.weaponId()));rows++;}
        assertEquals(935,rows);
    }
    private static JsonObject table(JsonObject... rows){
        var root=new JsonObject();var profiles=new JsonArray();for(var row:rows)profiles.add(row);
        root.addProperty("schemaVersion",1);root.addProperty("profileCount",profiles.size());root.add("profiles",profiles);return root;
    }
    private static JsonObject row(int weapon,String model,float scale,String branch,float event3){
        var row=new JsonObject();row.addProperty("weaponId",weapon);row.addProperty("modelPath",model);row.addProperty("scaleRaw",scale);
        row.addProperty("sourceBranch",branch);row.addProperty("impactScaleRaw",1.5f);row.addProperty("event3ScaleRaw",event3);return row;
    }
    @Test void contentRowsTakeTheirConstructorBranchAndNeverAnOriginalWeapon(){
        var original=SourceMissileModelProfile.originalProfiles();
        var fallback=SourceMissileModelProfile.contentTable(table(row(990014,"models/standard.mod",10,"standard-fallback-fixed10",10)),original,dev.capsulearena.content.EngineResourcesFixture.TABLE).get(990014);
        assertEquals("effects/missile-fallback.zfx",fallback.fallbackEffectPath(dev.capsulearena.content.EngineResourcesFixture.TABLE));
        assertEquals(1,SourceMissileModelProfile.contentTable(table(row(990015,"models/explicit.mod",7,"explicit-model",7)),original,dev.capsulearena.content.EngineResourcesFixture.TABLE).size());
        // Off its branch: a fallback at another scale, an explicit model whose scale is not its literal one.
        assertThrows(IllegalStateException.class,()->SourceMissileModelProfile.contentTable(table(row(990014,"models/standard.mod",7,"standard-fallback-fixed10",7)),original,dev.capsulearena.content.EngineResourcesFixture.TABLE));
        assertThrows(IllegalStateException.class,()->SourceMissileModelProfile.contentTable(table(row(990014,"models/explicit.mod",10,"explicit-model",7)),original,dev.capsulearena.content.EngineResourcesFixture.TABLE));
        // An original weapon id, a repeated id, a wrong count.
        assertThrows(IllegalStateException.class,()->SourceMissileModelProfile.contentTable(table(row(41008,"models/standard.mod",10,"standard-fallback-fixed10",10)),original,dev.capsulearena.content.EngineResourcesFixture.TABLE));
        var twice=row(990014,"models/standard.mod",10,"standard-fallback-fixed10",10);
        assertThrows(IllegalStateException.class,()->SourceMissileModelProfile.contentTable(table(twice,twice),original,dev.capsulearena.content.EngineResourcesFixture.TABLE));
        var miscounted=table(twice);miscounted.addProperty("profileCount",2);
        assertThrows(IllegalStateException.class,()->SourceMissileModelProfile.contentTable(miscounted,original,dev.capsulearena.content.EngineResourcesFixture.TABLE));
    }
    /** The built-in ranged specials' capture missiles, as their packs' rows supply them: no literal model, so the
     * empty-model fallback, with the weapon's own impact scale. */
    @Test void builtInCaptureMissilesAreTheEmptyModelFallback() throws Exception {
        var rows=new JsonArray();var weapons=new java.util.HashMap<Integer,JsonObject>();
        for(String unit:List.of("fish","reset_dragon","corona","kurohane")){
            var spec=JsonParser.parseString(Files.readString(Path.of("builtin/units",unit,"unit-spec.json"))).getAsJsonObject();
            var weapon=spec.getAsJsonObject("definition").getAsJsonObject("combat").getAsJsonObject("weaponSlots").getAsJsonObject("3");
            for(var item:spec.getAsJsonArray("tableRows")){
                var r=item.getAsJsonObject();
                if(r.get("table").getAsString().equals("runtime/content_missile_models.json")&&!r.getAsJsonArray("path").isEmpty())rows.add(r.get("value"));
            }
            if(weapon.get("sourceSpecialAttackFamily").getAsString().equals("special_ranged"))weapons.put(weapon.get("sourceWeaponId").getAsInt(),weapon);
        }
        var root=new JsonObject();root.addProperty("schemaVersion",1);root.addProperty("profileCount",rows.size());root.add("profiles",rows);
        var content=SourceMissileModelProfile.contentTable(root,SourceMissileModelProfile.originalProfiles(),
                dev.capsulearena.content.EngineResourcesFixture.imported());
        assertEquals(weapons.keySet(),content.keySet());
        for(var entry:weapons.entrySet()){
            var fields=entry.getValue().getAsJsonObject("sourceRuntimeFields");var p=content.get(entry.getKey());
            assertFalse(fields.has("projectileModelPath")&&!fields.get("projectileModelPath").getAsString().isEmpty());
            assertEquals("standard-fallback-fixed10",p.sourceBranch());
            assertEquals(fields.get("projectileScaleRaw").getAsFloat(),p.impactScaleRaw());
        }
    }
}
