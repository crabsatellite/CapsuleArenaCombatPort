package dev.capsulearena.hud;

import dev.capsulearena.content.ContentIdentity;

import java.util.List;
import java.nio.file.Files;
import java.nio.file.Path;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceSkillHudTest {
    @Test void packagedReferenceCensusRetainsMissingPositiveSourceInsteadOfInventingAnIcon() throws Exception {
        int units=0,normalRefs=0;var missing=new java.util.ArrayList<String>();
        try(var paths=Files.list(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units")))) {
            for(Path path:paths.filter(p->p.toString().endsWith(".json")).toList()) {
                var combat=JsonParser.parseString(Files.readString(path)).getAsJsonObject().getAsJsonObject("combat");
                for(var ref:combat.getAsJsonObject("sourceCombat").getAsJsonArray("skillRefs")) {
                    if(ref.getAsInt()>0) {
                        if(SourceSkillHud.icon(ref.getAsInt())==null)missing.add(path.getFileName()+":"+ref);
                        else normalRefs++;
                    }
                }
                var special=combat.getAsJsonObject("weaponSlots").getAsJsonObject("3");
                assertNotNull(SourceSkillHud.specialIcon(special.getAsJsonObject("sourceRuntimeFields")
                        .get("rangeTypeRaw").getAsInt()),path+" special");
                units++;
            }
        }
        assertEquals(1111,units);assertEquals(2221,normalRefs);
        assertEquals(List.of("24795.json:69998"),missing);
        var census=JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"skill-hud-references.json")))).getAsJsonObject();
        assertFalse(census.get("allPackagedSkillSourcesPresent").getAsBoolean());
        assertEquals(1,census.get("missingRefCount").getAsInt());
        // This is a reference/crop gate, not 1111 executed render scenarios.
    }
    @Test void signedSourceCropsAndEquipmentAreNotPlaceholderIcons() {
        assertEquals(319,SourceSkillHud.size());
        var first=SourceSkillHud.icon(70004);
        assertArrayEquals(new int[]{108,4,48,48,512,512},new int[]{first.x(),first.y(),
                first.width(),first.height(),first.atlasWidth(),first.atlasHeight()});
        assertEquals((ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/skill-ui/1766.png"),first.resource());
        assertEquals(420,SourceSkillHud.icon(70047).x());
        assertEquals(108,SourceSkillHud.icon(70047).y());
        assertNotNull(SourceSkillHud.icon(75001));
        assertNull(SourceSkillHud.icon(0));
    }
    @Test void nativeThirdSkillUsesSpecialWeaponRangeTypeAndItsOwnTexture() {
        int[] kinds={1,2,3,4,5,6,7,8},x={4,56,108,56,56,56,56,160};
        for(int i=0;i<kinds.length;i++) {
            var icon=SourceSkillHud.specialIcon(kinds[i]);
            assertEquals(70072,icon.skillId());assertEquals(x[i],icon.x());assertEquals(4,icon.y());
            assertEquals((ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/skill-ui/10714.png"),icon.resource());
            assertFalse(icon.active(480,480,29999,2));assertTrue(icon.active(480,480,30000,2));
        }
        assertNull(SourceSkillHud.specialIcon(0));
        assertNotEquals(SourceSkillHud.icon(70072).resource(),SourceSkillHud.specialIcon(1).resource());
    }
    @Test void sparseSkillsDoNotMoveIntoAnotherNativeSlot() {
        var refs=List.of(70004,0,70047);
        assertEquals(0,SourceSkillHud.skillAt(refs,75001,1));
        assertEquals(70047,SourceSkillHud.skillAt(refs,75001,2));
        assertEquals(75001,SourceSkillHud.skillAt(refs,75001,3));
        assertEquals(0,SourceSkillHud.skillAt(List.of(70004),0,2));
        assertEquals(209,SourceSkillHud.x(3));
        assertThrows(IllegalArgumentException.class,()->SourceSkillHud.x(4));
    }
    @Test void unitSpStagesAndEquipmentAdmissionAreDistinct() {
        var ordinary=SourceSkillHud.icon(70004);
        for(int slot=0;slot<3;slot++) {
            int threshold=10000*(slot+1);
            assertFalse(ordinary.active(480,480,threshold-1,slot));
            assertTrue(ordinary.active(480,480,threshold,slot));
        }
        assertTrue(SourceSkillHud.icon(75001).active(480,480,0,3));
        assertFalse(ordinary.active(0,480,30000,0));
    }
    @Test void hpAdmissionUsesTruncationAndNeverGuessesUnknownModes() {
        var low=SourceSkillHud.icon(70047);
        assertFalse(low.active(480,480,30000,1));
        assertTrue(low.active(50.9f,100,20000,1));
        assertFalse(low.active(51,100,20000,1));
        assertFalse(low.active(25,100,19999,1));
        assertFalse(low.active(Float.NaN,100,30000,1));
        var unknown=new SourceSkillHud.Icon(1,"a",4,4,48,48,512,512,4,0,false);
        assertFalse(unknown.active(1,480,30000,0));
    }
    @Test void inactiveSuffixUsesTheCurrentTenThousandSpStageAndSeparateCropConversions(){
        for(int sp=0;sp<=30000;sp++)for(int slot=0;slot<4;slot++){
            var p=SourceSkillHud.progress(sp,slot,false);
            float fill=sp/10000==slot?(float)((sp%10000)*9.999999747378752e-5*48):0;
            assertEquals(Float.floatToRawIntBits(fill),Float.floatToRawIntBits(p.filledSourcePixels()));
            assertEquals((int)fill,p.sourceX());assertEquals((int)(48.0-fill),p.sourceWidth());
            assertEquals(0x99FFFFFF,p.tintArgb());assertEquals(48,p.sourceHeight());
        }
        assertEquals(24,SourceSkillHud.progress(5001,0,false).sourceX());
        assertEquals(23,SourceSkillHud.progress(5001,0,false).sourceWidth());
        assertEquals(0,SourceSkillHud.progress(9999,0,false).sourceWidth());
        assertFalse(SourceSkillHud.progress(15000,1,true).enabled());
        assertEquals(48,SourceSkillHud.progress(30000,1,false).sourceWidth(),"inactive HP-gated skill past its SP stage stays fully shaded");
        assertThrows(IllegalArgumentException.class,()->SourceSkillHud.progress(-1,0,false));
    }
}
