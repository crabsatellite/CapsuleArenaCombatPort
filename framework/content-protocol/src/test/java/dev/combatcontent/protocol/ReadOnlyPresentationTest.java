package dev.combatcontent.protocol;

import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ReadOnlyPresentationTest {
    private static FolderPack pack()throws Exception{return FolderPack.load(Path.of("examples/articulated-probe"));}
    private static final ContentId A=new ContentId("motion:idle"),B=new ContentId("motion:walk_forward");
    private static ReadOnlyPresentation.Driver driver(FolderPack p){return new ReadOnlyPresentation.Driver(p,new ContentId("example:probe_presentation"),Map.of(A,"tool-a",B,"tool-b"));}
    @Test void existingCursorDeterminesAllSamplesAndReadsNeverAdvanceOrDispatchMarkers()throws Exception{
        var p=pack();var d=driver(p);byte[] before=ModelCodec.encode(d.model());
        for(int i=0;i<=120;i++){
            var c=new ReadOnlyPresentation.Cursor(A,7,i,120);var f=d.sample(c);assertEquals(f,d.sample(c));assertEquals(i,f.tick(),1e-12);
            double t=i<=60?i:120-i;double angle=t/60*Math.PI/2;
            assertEquals(1.2*Math.cos(angle),f.sockets().get("muzzle.primary").get(12),1e-5);
        }
        assertArrayEquals(before,ModelCodec.encode(d.model()));
        assertEquals(0,d.sample(new ReadOnlyPresentation.Cursor(A,7,0,0)).tick());
        assertEquals(60,d.sample(new ReadOnlyPresentation.Cursor(A,7,Double.MAX_VALUE/2,Double.MAX_VALUE)).tick());
        assertThrows(UnsupportedOperationException.class,()->d.sample(new ReadOnlyPresentation.Cursor(A,7,0,120)).sockets().clear());
    }
    @Test void sameClipDifferentActionEpochVisibilityAndSocketPoseStayExplicit()throws Exception{
        var d=driver(pack());var a=d.sample(new ReadOnlyPresentation.Cursor(A,1,15,30));var b=d.sample(new ReadOnlyPresentation.Cursor(B,2,15,30));
        assertEquals(a.animation(),b.animation());assertNotEquals(a.action(),b.action());assertEquals(2,b.owner().epoch());
        assertEquals(Set.of("tool-b"),a.hiddenMeshes());assertEquals(Set.of("tool-a"),b.hiddenMeshes());
        assertEquals(a.pose(),b.pose());assertEquals(a.pose().sockets().get("tip"),a.sockets().get("muzzle.primary"));
    }
    @Test void missingMappingsInvalidCursorsAndUnresolvedActionsAreNotFallbacks()throws Exception{
        var p=pack();var d=driver(p);
        assertThrows(IllegalArgumentException.class,()->d.sample(new ReadOnlyPresentation.Cursor(new ContentId("motion:unknown"),1,0,1)));
        for(double[] values:new double[][]{{-1,1},{2,1},{0,-1},{Double.NaN,1},{0,Double.POSITIVE_INFINITY}})
            assertThrows(IllegalArgumentException.class,()->new ReadOnlyPresentation.Cursor(A,1,values[0],values[1]));
        assertThrows(IllegalArgumentException.class,()->new ReadOnlyPresentation.Driver(p,new ContentId("example:probe_presentation"),Map.of(A,"missing")));
    }
}
