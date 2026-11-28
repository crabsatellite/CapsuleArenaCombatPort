package dev.capsulearena.vfx;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
class SourceSkillAttachmentStateTest {
    private static final class Driver implements SourceSkillAttachmentState.Driver {
        int next;final List<String> events=new ArrayList<>();
        public SourceSkillAttachmentState.Creation create(SourceSkillAttachmentState.Profile p,List<String> forms){events.add("create:"+String.join(",",forms));return new SourceSkillAttachmentState.Creation(++next,forms,forms.getLast());}
        public void detach(int id){events.add("detach:"+id);}public void destroy(int id){events.add("destroy:"+id);}
    }
    @Test void distinctPairSurvivesPhysicalFormSwapWithoutReallocatingAndReleaseDoesNotStopOrDelete(){
        var s=new SourceSkillAttachmentState();var d=new Driver();var pair=List.of("21004","21020");
        s.synchronize("21004",pair,List.of(70139),d);assertEquals(List.of("create:21004","create:21020"),d.events);
        s.synchronize("21020",pair,List.of(70139),d);assertEquals(2,d.next);assertEquals(2,s.snapshot().size());
        s.synchronize("21020",pair,List.of(),d);assertEquals(List.of("create:21004","create:21020","detach:1","detach:2"),d.events);
        assertTrue(s.snapshot().stream().allMatch(SourceSkillAttachmentState.Instance::released));
        s.synchronize("21020",pair,List.of(70139),d);assertEquals(4,d.next);assertEquals(4,s.snapshot().size());
        s.clear(d);assertEquals(List.of("destroy:1","destroy:2","destroy:3","destroy:4"),d.events.subList(d.events.size()-4,d.events.size()));
    }
    @Test void genericSingleEyeIsDeletedAndSharedPairUsesOneInstanceWithOrderedMemberships(){
        var s=new SourceSkillAttachmentState();var d=new Driver();s.synchronize("24003",List.of("24003"),List.of(70135),d);
        s.synchronize("24003",List.of("24003"),List.of(),d);assertEquals(List.of("create:24003","detach:1","destroy:1"),d.events);assertTrue(s.snapshot().isEmpty());
        s.synchronize("24006",List.of("24006","24007"),List.of(70135),d);assertTrue(s.unconsumedShared().isEmpty());assertEquals(2,d.next);
        assertEquals(List.of("24006","24007"),s.snapshot().getFirst().memberships());assertEquals("24007",s.snapshot().getFirst().parentForm());
        s.synchronize("24007",List.of("24006","24007"),List.of(70135),d);assertEquals(2,d.next);
        s.synchronize("23003",List.of("23002","23003"),List.of(70157),d);assertTrue(s.unconsumedShared().isEmpty());assertEquals(3,d.next);
        assertEquals(List.of("23003","23002"),s.snapshot().getFirst().memberships());assertEquals("23002",s.snapshot().getFirst().parentForm());
    }
    @Test void profileCorpusPreservesExactNativeLocalTransformsAndSpecialUnitBranch(){
        var hand=SourceSkillAttachmentState.profiles("21004").getFirst();assertEquals("hand01",hand.node());assertEquals(2,hand.scale());assertFalse(hand.shared());
        var eye=SourceSkillAttachmentState.profiles("24013").getFirst();assertEquals("fxrs/2398.zfx",eye.path());assertEquals(10,eye.y());assertEquals(.1f,eye.scale());
        assertFalse(eye.deleteOnRelease());assertTrue(SourceSkillAttachmentState.profiles("22011").isEmpty());
        var wing=SourceSkillAttachmentState.profiles("23002").getFirst();assertEquals("wing_effect",wing.node());assertEquals(.02f,wing.scale());assertEquals(10,wing.y());
    }
}
