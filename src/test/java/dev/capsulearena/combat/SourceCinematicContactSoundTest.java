package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;
import com.google.gson.*;
import java.nio.file.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class SourceCinematicContactSoundTest {
    @Test void oneRangedObsMemberRetainsIndependentTargetCallsOnTheSameOwner(){
        var cursor=new SourceCinematicContactSound.Cursor();var owner=UUID.randomUUID();
        var marker=new SourceCinematicContactSound.Marker(1,0,10,3,60,0);
        assertEquals(1,cursor.admit(owner,marker,11));
        assertEquals(2,cursor.admit(owner,marker,12),"6C85D0 visits the second victim too");
        assertEquals(0,cursor.admit(owner,marker,11),"same target replay is still rejected");
        assertEquals(0,cursor.admit(owner,marker,12));
    }
    @Test void allUnchangedNativeRepeatedContactsMatchLocalPathAndKindsIndependentlyOfGraphics()throws Exception{
        var r=JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"cinematic-contact-sound.json")))).getAsJsonObject();int calls=0;
        for(var c0:r.getAsJsonArray("nativeCases")){var c=c0.getAsJsonObject();assertEquals(c.get("admitted").getAsBoolean(),SourceCinematicContactSound.nativeAdmission(c.get("local").getAsBoolean(),c.get("pathPresent").getAsBoolean()?"sdrs\\0158.zsd":"",c.get("targetKind").getAsInt()));calls++;}
        assertEquals(160,calls);assertFalse(r.get("originalParity").getAsBoolean());assertEquals(0,r.getAsJsonObject("rules").get("delaySeconds").getAsInt());
    }
    @Test void sameFileAndSameFrameDistinctOrdinalsPlayButReplayedMarkerDoesNot(){
        var id=UUID.randomUUID();var cursor=new SourceCinematicContactSound.Cursor();var a=new SourceCinematicContactSound.Marker(1,0,10,0,60);var b=new SourceCinematicContactSound.Marker(1,0,10,1,60);
        assertEquals(1,cursor.admit(id,a));assertEquals(0,cursor.admit(id,a));assertEquals(2,cursor.admit(id,b));
        assertEquals(3,cursor.admit(id,new SourceCinematicContactSound.Marker(2,0,10,0,60)));assertEquals(0,cursor.admit(id,a));
    }
    @Test void livingMobExtensionIsExplicitAndNeverMakesRemotePlaybackLocal(){
        assertFalse(SourceCinematicContactSound.nativeAdmission(true,"sdrs\\0158.zsd",0));
        assertTrue(SourceCinematicContactSound.admission(true,"sdrs\\0158.zsd",0,true));
        assertFalse(SourceCinematicContactSound.admission(false,"sdrs\\0158.zsd",0,true));
        assertFalse(SourceCinematicContactSound.admission(true,"",7,false));
    }
    @Test void localProducerDoesNotManufactureNetworkPayloadOrChangeNetworkSequenceGate()throws Exception{
        String s=Files.readString(Path.of("src/main/java/dev/capsulearena/client/audio/SourceHitConfirmationSoundInstance.java"));
        String body=s.substring(s.indexOf("public static CinematicSubmission submitCinematic"),s.indexOf("private static SourceHitConfirmationSoundInstance play"));
        assertFalse(body.contains("HitConfirmationSoundPayload("));assertFalse(body.contains("OWNER_SEQUENCES"));assertTrue(body.contains("SourceHitSoundCaller(owner.getUUID(),owner.getUUID())"));
        assertTrue(s.contains("contact.sequence() <= OWNER_SEQUENCES.getOrDefault"));assertTrue(s.contains("POOL.select(requested, contact.sourcePath()"));
    }
    @Test void originalPositivePrimaryAndEmptyPrimaryWith0158SecondaryAreDifferentConsumers()throws Exception{
        var r=JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"cinematic-contact-sound.json")))).getAsJsonObject().getAsJsonObject("sourceFields");
        assertTrue(r.get("boundUnitCount").getAsInt()>1000);assertTrue(r.get("secondaryOnlyUnitCount").getAsInt()>800);
        for(String u:java.util.List.of("10003","11020","11126","16028")){
            var row=r.getAsJsonArray("bindings").asList().stream().map(JsonElement::getAsJsonObject).filter(v->v.get("form").getAsString().equals(u)).findFirst().orElseThrow();
            assertEquals("",row.get("path120").getAsString());assertEquals("sdrs\\0158.zsd",row.get("path5B9").getAsString());
        }
        String driver=Files.readString(Path.of("src/main/java/dev/capsulearena/client/render/SourceCinematicTargetEffects.java"));assertTrue(driver.contains("row.soundPath=weapon.getSourceProfile().soundPath()"));assertFalse(driver.contains("row.soundPath=raw.secondarySoundPath()"));assertTrue(driver.contains("SourceCinematicWeaponSource.selectedAt"));
    }
}
