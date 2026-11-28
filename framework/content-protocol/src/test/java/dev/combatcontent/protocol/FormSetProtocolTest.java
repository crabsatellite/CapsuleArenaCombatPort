package dev.combatcontent.protocol;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FormSetProtocolTest {
    @Test void authoredDirectedGraphsRoundTripWithoutInventingReverseEdges()throws Exception{
        var pack=FolderPack.load(Path.of("examples/workshop"));var both=pack.formSets().get(new ContentId("example:workshop_morph"));var one=pack.formSets().get(new ContentId("example:workshop_oneway"));
        assertEquals(both,FormSetDocument.decode(both.encode()));assertEquals(2,both.edges().size());assertEquals(1,one.edges().size());
        assertEquals(FormSetDocument.Commit.ENTRY,both.edges().get(0).commit());assertEquals(FormSetDocument.Commit.RELEASE,both.edges().get(1).commit());
        assertEquals("siege",both.edges().get(0).visual());assertEquals("siege",both.edges().get(1).visual());
        assertEquals(1,both.edges().getFirst().clockAdvancesPerStep());assertEquals(3,one.edges().getFirst().clockAdvancesPerStep());
        assertEquals(one,FormSetDocument.decode(one.encode()));
        assertTrue(new String(both.encode(),java.nio.charset.StandardCharsets.UTF_8).replaceAll("\\s+","").contains("\"version\":1"));
        assertTrue(new String(one.encode(),java.nio.charset.StandardCharsets.UTF_8).replaceAll("\\s+","").contains("\"version\":3"));
        var ungated=one.edges().stream().map(e->new FormSetDocument.Edge(e.id(),e.from(),e.to(),e.trigger(),e.visual(),e.pose(),e.clock(),e.commit(),e.initialRate(),e.coastingRetention(),e.clockAdvancesPerStep())).toList();
        var v2=new FormSetDocument(one.id(),one.initial(),one.forms(),ungated,one.pools(),one.vitals());assertEquals(v2,FormSetDocument.decode(v2.encode()));
        assertTrue(new String(v2.encode(),java.nio.charset.StandardCharsets.UTF_8).replaceAll("\\s+","").contains("\"version\":2"));
        var members=new HashMap<String,byte[]>();for(var e:pack.manifest().entries())members.put(e.path(),Files.readAllBytes(Path.of("examples/workshop").resolve(e.path())));
        assertEquals(pack,FolderPack.load(Files.readAllBytes(Path.of("examples/workshop/pack.json")),members));
    }
    @Test void graphReferencesAmbiguousInputsAndUnsupportedPoliciesFailBeforeInstallation()throws Exception{
        var pack=FolderPack.load(Path.of("examples/workshop"));var graph=pack.formSets().get(new ContentId("example:workshop_morph"));var edge=graph.edges().getFirst();
        assertThrows(IllegalArgumentException.class,()->new FormSetDocument(graph.id(),graph.initial(),graph.forms(),List.of(edge,edge),graph.pools(),graph.vitals()));
        assertThrows(IllegalArgumentException.class,()->new FormSetDocument(graph.id(),graph.initial(),graph.forms(),graph.edges(),"refill_on_change",graph.vitals()));
        var missing=new FormSetDocument(graph.id(),"scout",Map.of("scout",new ContentId("example:absent")),List.of(),graph.pools(),graph.vitals());
        assertThrows(IllegalArgumentException.class,()->missing.bind(pack.assemblies(),pack.presentations(),pack.actions()));
        var wrongPose=new FormSetDocument.Edge("bad","scout","siege","toggle","siege","absent",edge.clock(),edge.commit(),1,.8);
        var unbound=new FormSetDocument(graph.id(),graph.initial(),graph.forms(),List.of(wrongPose),graph.pools(),graph.vitals());
        assertThrows(IllegalArgumentException.class,()->unbound.bind(pack.assemblies(),pack.presentations(),pack.actions()));
        var encoded=new String(pack.formSets().get(new ContentId("example:workshop_oneway")).encode(),java.nio.charset.StandardCharsets.UTF_8).replaceAll("\\s+","");
        for(String invalid:List.of(encoded.replace("\"clockAdvancesPerStep\":3","\"clockAdvancesPerStep\":0"),encoded.replace("\"clockAdvancesPerStep\":3","\"clockAdvancesPerStep\":17"),encoded.replace("\"version\":3","\"version\":2"),encoded.replace("magazine_full","unknown_predicate")))
            assertThrows(IllegalArgumentException.class,()->FormSetDocument.decode(invalid.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        var absent=new FormSetDocument.Edge(edge.id(),edge.from(),edge.to(),edge.trigger(),edge.visual(),edge.pose(),edge.clock(),edge.commit(),edge.initialRate(),edge.coastingRetention(),edge.clockAdvancesPerStep(),new FormAdmission(List.of(new FormAdmission.MagazineFull(new FormAdmission.MagazineRef("absent","primary")))));
        var unboundResource=new FormSetDocument(graph.id(),graph.initial(),graph.forms(),List.of(absent),graph.pools(),graph.vitals());
        assertThrows(IllegalArgumentException.class,()->unboundResource.bind(pack.assemblies(),pack.presentations(),pack.actions()));
        assertThrows(IllegalArgumentException.class,()->new FormAdmission.HealthPercentBelow(101));
        assertThrows(IllegalArgumentException.class,()->new FormAdmission.MagazineAtLeast(new FormAdmission.MagazineRef("scout","primary"),-1));
    }
}
