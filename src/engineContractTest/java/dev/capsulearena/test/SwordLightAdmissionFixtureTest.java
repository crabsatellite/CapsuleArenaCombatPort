package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.ZoaModParser;
import dev.capsulearena.animation.obs.ObsDataStore;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

/** Parses the actual fixture bytes through the real parser, no world/GL. */
class SwordLightAdmissionFixtureTest {
    @Test void differentLoadedBytesKeepAllOriginalNodesAndGeometry()throws Exception{
        byte[] bytes=Files.readAllBytes(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/3979.mod")));
        var parsed=ZoaModParser.parse(bytes,"3979.mod");var obs=ObsDataStore.parse(bytes,parsed.getKudizOffset());
        var original=new BakedArenaModel(parsed,obs);
        var different=ArenaSwordLightAdmissionClientTest.bakeDifferentFixture(bytes,"3979",(ContentIdentity.namespace()+":"+ContentIdentity.root()+"/models/3979.mod"),17);
        assertNotEquals(dev.capsulearena.data.SourceAssetIdentity.parsedBytes((ContentIdentity.namespace()+":"+ContentIdentity.root()+"/models/3979.mod"),bytes,17).sha256(),different.loadedAssetIdentity().sha256());
        assertEquals(17,different.loadedAssetIdentity().generation());
        assertEquals(original.getAllBones().size(),different.getAllBones().size());
        for(int i=0;i<original.getAllBones().size();i++){
            var a=original.getAllBones().get(i);var b=different.getAllBones().get(i);
            assertEquals(a.name,b.name);assertEquals(a.parentIdx,b.parentIdx);assertArrayEquals(a.restWorldTM,b.restWorldTM);
            if(a.meshGroups==null){assertNull(b.meshGroups);continue;}
            assertNotNull(b.meshGroups);assertEquals(a.meshGroups.size(),b.meshGroups.size());
            for(int j=0;j<a.meshGroups.size();j++){
                assertArrayEquals(a.meshGroups.get(j).positions,b.meshGroups.get(j).positions);
                assertArrayEquals(a.meshGroups.get(j).uvs,b.meshGroups.get(j).uvs);
            }
        }
        assertEquals(obs.getAnimations().keySet(),different.getObsDataStore().getAnimations().keySet());
    }
}
