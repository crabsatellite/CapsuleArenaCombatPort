package dev.capsulearena.client.audio;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class SourceSharedSound2DTest {
    static final class Voice implements SourceSharedSound2D.Voice {
        boolean playing=true,retired;
        final SourceSoundStartFence fence=new SourceSoundStartFence();
        public SourceSoundStartFence startFence(){return fence;}
        public boolean samplePendingOrPlaying(){return playing;}
        public void retireSource(){retired=true;playing=false;}
        public boolean channelPlayingOnAudioThread(){return playing;}
        public void onHostPlaybackRejected(String reason){retireSource();}
    }
    @AfterEach void clean(){SourceSharedSound2D.clearScene();}
    @Test void weaponAndUiCompeteInTheSameFourSamples(){
        SourceSharedSound2D.clearScene();var pool=SourceSharedSound2D.pool();
        for(int i=0;i<4;i++){var s=pool.select(0,i%2==0?"weapon":"acquired",SourceSharedSound2D.Voice::samplePendingOrPlaying,SourceSharedSound2D.Voice::retireSource);s.bind(new Voice());}
        assertNull(pool.select(0,"acquired",SourceSharedSound2D.Voice::samplePendingOrPlaying,SourceSharedSound2D.Voice::retireSource));
        assertEquals(4,SourceSharedSound2D.snapshot().stream().filter(SourceHitSoundPool.Snapshot::playing).count());
    }
    @Test void retainedAttackHandleCanRestartWhileNewUiIsDropped(){
        SourceSharedSound2D.clearScene();var pool=SourceSharedSound2D.pool();long attack=0;Voice first=null;
        for(int i=0;i<4;i++){var s=pool.select(0,"same",SourceSharedSound2D.Voice::samplePendingOrPlaying,SourceSharedSound2D.Voice::retireSource);var v=new Voice();s.bind(v);if(i==0){attack=s.handle();first=v;}}
        var selected=pool.select(attack,"new-file",SourceSharedSound2D.Voice::samplePendingOrPlaying,SourceSharedSound2D.Voice::retireSource);
        assertEquals(0,selected.index());assertEquals(attack,selected.handle());assertTrue(first.retired);
    }
    @Test void uiNeverRetainsHandleAndSceneTeardownClearsBothProducers(){
        SourceSharedSound2D.clearScene();var pool=SourceSharedSound2D.pool();var first=pool.select(0,"acquired",SourceSharedSound2D.Voice::samplePendingOrPlaying,SourceSharedSound2D.Voice::retireSource);var old=new Voice();first.bind(old);
        var second=pool.select(0,"acquired",SourceSharedSound2D.Voice::samplePendingOrPlaying,SourceSharedSound2D.Voice::retireSource);second.bind(new Voice());assertNotEquals(first.handle(),second.handle());
        SourceSharedSound2D.clearScene();assertTrue(old.retired);assertTrue(SourceSharedSound2D.snapshot().stream().allMatch(s->s.handle()==0&&!s.playing()));
    }
    @Test void productionUiAndHitsShareAllocatorAndUiUsesOriginalBus()throws Exception{
        String hit=Files.readString(Path.of("src/main/java/dev/capsulearena/client/audio/SourceHitConfirmationSoundInstance.java"));String cue=Files.readString(Path.of("src/main/java/dev/capsulearena/client/audio/SourceAcquiredSoundInstance.java"));
        assertTrue(hit.contains("SourceSharedSound2D.pool()"));assertTrue(cue.contains("SourceSharedSound2D.pool().select(0,"));assertTrue(cue.contains("super(sound,SoundSource.NEUTRAL"));
        String reticle=Files.readString(Path.of("src/main/java/dev/capsulearena/client/hud/ArenaTargetReticleRenderer.java"));assertTrue(reticle.contains("SourceAcquiredSoundInstance.play(owner.getId())"));assertFalse(reticle.contains("SimpleSoundInstance"));
    }
}
