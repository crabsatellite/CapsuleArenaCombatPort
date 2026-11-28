package dev.combatcontent.protocol;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PresentationProgramProtocolTest {
    private static ContentId id(String name){return new ContentId("author:"+name);}
    @Test void compiledIdentityMultiplicityNegativeGroupsAndRawParametersRemainDistinctWhileInvalidLinksRefuse(){
        var words=ModelRigDocument.words(new float[]{-0f,Float.intBitsToFloat(0xffffffff),2,3,4,5,6,7});var event=new PresentationProgramDocument.Event("event",-2,id("handler"),id("node"),words);
        var resource0=new PresentationProgramDocument.Resource("reserved",id("sound"),id("asset"),true);var resource1=new PresentationProgramDocument.Resource("ordinary",id("sound"),id("asset"),false);
        var action=new PresentationProgramDocument.Action(id("initialize"),null,0,true,List.of(new PresentationProgramDocument.LocalResource(id("asset"),"reserved"),new PresentationProgramDocument.LocalResource(id("asset"),"ordinary")),List.of(new PresentationProgramDocument.Group(-2,List.of(event))));
        var doc=new PresentationProgramDocument(id("program"),id("model"),0,List.of(),List.of(),List.of(id("asset")),List.of(resource0,resource1),List.of(action),List.of(new PresentationProgramDocument.Selection(0,action.id(),null,List.of(new PresentationProgramDocument.Control(-1,0,id("rate"),"80000000")))),true);
        var decoded=PresentationProgramDocument.decode(doc.encode());assertEquals(doc,decoded);assertEquals(2,decoded.resources().size());assertEquals(-2,decoded.actions().getFirst().groups().getFirst().frame());assertEquals("ffffffff",decoded.actions().getFirst().groups().getFirst().events().getFirst().arguments().get(1));assertThrows(UnsupportedOperationException.class,()->decoded.actions().clear());
        var missing=new PresentationProgramDocument.Action(id("bad"),null,0,false,List.of(new PresentationProgramDocument.LocalResource(id("asset"),"absent")),List.of());assertThrows(IllegalArgumentException.class,()->new PresentationProgramDocument(id("bad"),id("model"),0,List.of(),List.of(),List.of(),List.of(resource0),List.of(missing),List.of(),true));
        var wrongAsset=new PresentationProgramDocument.Action(id("bad"),null,0,false,List.of(new PresentationProgramDocument.LocalResource(id("other"),"reserved")),List.of());assertThrows(IllegalArgumentException.class,()->new PresentationProgramDocument(id("bad"),id("model"),0,List.of(),List.of(),List.of(),List.of(resource0),List.of(wrongAsset),List.of(),true));
        assertThrows(IllegalArgumentException.class,()->new PresentationProgramDocument.Action(id("order"),null,0,false,List.of(),List.of(new PresentationProgramDocument.Group(1,List.of()),new PresentationProgramDocument.Group(-1,List.of()))));
        assertThrows(IllegalArgumentException.class,()->new PresentationProgramDocument.Event("bad",0,id("handler"),null,List.of("00000000")));
    }
}
