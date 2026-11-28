package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.testsupport.OriginalNames;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class SourceMapWeaponTimingTest {
    @Test void launcherUsesRealComboMessagesInsteadOfFrameZeroPresentationSound() {
        assertEquals(227,SourceMapWeaponTiming.size());
        var p=SourceMapWeaponTiming.find("15001",43003);assertNotNull(p);
        assertEquals(61,p.introFrameCount());assertEquals(241,p.comboFrameCount());
        assertEquals(3,p.firstAttackTick());assertEquals(20,p.attackPointFrames().size());
        assertTrue(p.stopsAtTick(136));assertEquals(160,p.comboDurationTicks());
    }
    @Test void mapWeaponsNamingAScriptKeepTheirLiteralMapActions() {
        // The map path never runs the script (0x6B92A0 case 3 -> 0x6C7040 -> 0x6C73B0).
        for(var key:new String[][]{{"16005","43044"},{"10005","43010"},{"10037","43187"}}) {
            var p=SourceMapWeaponTiming.find(key[0],Integer.parseInt(key[1]));assertNotNull(p,key[0]);
            assertFalse(SourceMapWeaponTiming.isDeferred(key[0],Integer.parseInt(key[1])));
            assertEquals(20,p.attackPointFrames().size());assertEquals(1,p.stopFrames().size());
        }
        assertNull(SourceMapWeaponTiming.find("15030",43219));
        assertTrue(SourceMapWeaponTiming.isDeferred("15030",43219));
        var recovered=SourceMapWeaponTiming.find("21008",43315);assertNotNull(recovered);
        assertFalse(SourceMapWeaponTiming.isDeferred("21008",43315));
        assertFalse(recovered.attackPointFrames().isEmpty());
    }
    private static <T> Map<String,T> map(JsonObject object,Function<JsonElement,T> convert) {
        Map<String,T> result=new HashMap<>();
        object.entrySet().forEach(e->result.put(e.getKey(),convert.apply(e.getValue())));
        return result;
    }
    @Test void everyCurrentMapWeaponHasOneMatchingCarrierOrExplicitDeferredDisposition()throws Exception {
        var covered=new HashSet<String>();int deferred=0;
        try(var paths=Files.list(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units")))) {
            for(var path:paths.filter(p->p.toString().endsWith(".json")).toList()) {
                String unit=path.getFileName().toString().replace(".json","");
                var root=JsonParser.parseString(Files.readString(path)).getAsJsonObject();
                for(var entry:root.getAsJsonObject("combat").getAsJsonObject("weaponSlots").entrySet()) {
                    var w=entry.getValue().getAsJsonObject();
                    if(!w.has("sourceDeliveryKind")||!w.get("sourceDeliveryKind").getAsString().equals("special_map_weapon"))continue;
                    int id=w.get("sourceWeaponId").getAsInt();
                    var profile=SourceMapWeaponTiming.find(unit,id);
                    if(profile==null) {
                        assertTrue(SourceMapWeaponTiming.isDeferred(unit,id),"unclassified current binding "+unit+":"+id);
                        deferred++;continue;
                    }
                    assertFalse(SourceMapWeaponTiming.isDeferred(unit,id));
                    profile.validateCarrier(map(w.getAsJsonObject("animations"),JsonElement::getAsString),
                            map(w.getAsJsonObject("sourceAnimationFrames"),JsonElement::getAsInt),
                            map(w.getAsJsonObject("sourceAnimationPlaybackRate"),JsonElement::getAsFloat));
                    covered.add(unit+":"+id);
                }
            }
        }
        assertEquals(SourceMapWeaponTiming.profiles().keySet(),covered,"no silently retained obsolete weapon ids");
        assertEquals(228,covered.size()+deferred);assertEquals(1,deferred);
        assertNull(SourceMapWeaponTiming.find("12002",43034));
        assertNull(SourceMapWeaponTiming.find("15018",43202));
        assertNotNull(SourceMapWeaponTiming.find("12002",43008));
    }
    @Test void staleAnimationsFramesAndPlaybackRatesCannotReuseAProfile() {
        var p=SourceMapWeaponTiming.find("11127",29401);
        var animations=new HashMap<>(Map.of("sp_map","45262","sp_map_combo",OriginalNames.weaponAnimation(11127,29401,"sp_map_combo")));
        var frames=new HashMap<>(Map.of("sp_map",61,"sp_map_combo",241));
        var rates=new HashMap<>(Map.of("sp_map",1f,"sp_map_combo",1f));
        p.validateCarrier(animations,frames,rates);
        animations.put("sp_map_combo","45262");
        assertThrows(IllegalStateException.class,()->p.validateCarrier(animations,frames,rates));
        animations.put("sp_map_combo",OriginalNames.weaponAnimation(11127,29401,"sp_map_combo"));frames.put("sp_map_combo",240);
        assertThrows(IllegalStateException.class,()->p.validateCarrier(animations,frames,rates));
        frames.put("sp_map_combo",241);rates.put("sp_map_combo",2f);
        assertThrows(IllegalStateException.class,()->p.validateCarrier(animations,frames,rates));
    }
}
