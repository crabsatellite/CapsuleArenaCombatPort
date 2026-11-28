package dev.capsulearena.vfx;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class SourceSkillActivationFlashTest {
    @Test void literalInclusiveSelectionAndTransforms(){
        var r=dev.capsulearena.content.EngineResourcesFixture.TABLE;
        assertEquals("effects/skill.zfx",SourceSkillActivationFlash.path(r,70001));assertEquals("effects/skill.zfx",SourceSkillActivationFlash.path(r,99));
        assertEquals("effects/skill-alt.zfx",SourceSkillActivationFlash.path(r,100));assertEquals("effects/skill-alt.zfx",SourceSkillActivationFlash.path(r,199));
        assertEquals("effects/skill.zfx",SourceSkillActivationFlash.path(r,200));assertEquals("NULL",SourceSkillActivationFlash.NODE);assertEquals(.1f,SourceSkillActivationFlash.SCALE);assertEquals(10f,SourceSkillActivationFlash.Y);
    }
}
