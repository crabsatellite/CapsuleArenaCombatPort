package dev.capsulearena.client.animation;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.format.ZoaAniParser;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import static org.junit.jupiter.api.Assertions.*;
class AnimationCrossfadeBoneIdentityTest {
    private static final Path ROOT=Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/animations"));
    @Test void realScopePairCrossfadesByBoneNameNotArrayIndex() throws Exception {
        var outgoing=new AnimationClip(ZoaAniParser.parse(Files.readAllBytes(ROOT.resolve("22597.ani")),"22597"));
        var active=new AnimationClip(ZoaAniParser.parse(Files.readAllBytes(ROOT.resolve("22598.ani")),"22598"));
        assertFalse(Arrays.equals(outgoing.getBoneNames(),active.getBoneNames()),"fixture must exercise different source array order");
        var a=new SkeletonPose(outgoing.getBoneCount());a.computeFromClip(outgoing,outgoing.getNumFrames());
        var b=new SkeletonPose(active.getBoneCount());b.computeFromClip(active,0);
        var result=new SkeletonPose(active.getBoneCount());result.blendFromByBoneName(a,outgoing,b,0,active);
        int matched=0;
        for(int i=0;i<active.getBoneCount();i++) {
            int j=outgoing.getBoneIndex(active.getBoneNames()[i]);if(j<0)continue;matched++;
            assertArrayEquals(a.getLocalTM(j),result.getLocalTM(i),2e-5f,"bone "+active.getBoneNames()[i]);
        }
        System.out.println("scope crossfade bone overlap="+matched+" outgoing="+outgoing.getBoneCount()+" active="+active.getBoneCount());
        assertTrue(matched>10,"real scope pair must exercise shared named bones; matched="+matched);
        result.blendFromByBoneName(a,outgoing,b,1,active);
        for(int i=0;i<active.getBoneCount();i++)assertArrayEquals(b.getLocalTM(i),result.getLocalTM(i),2e-5f);
    }
}
