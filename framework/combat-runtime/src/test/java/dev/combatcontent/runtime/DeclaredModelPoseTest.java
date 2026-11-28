package dev.combatcontent.runtime;

import dev.combatcontent.protocol.*;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class DeclaredModelPoseTest {
    private static List<String> words(float... v) { return ModelRigDocument.words(v); }
    private static List<String> matrix(float x) { var m=new ArrayList<>(ModelDocument.IDENTITY);m.set(12,x);float[] a=new float[16];for(int i=0;i<16;i++)a[i]=m.get(i);return words(a); }
    private static ModelRigDocument rig(ModelDocument model) {
        var byName=new HashMap<String,ModelDocument.Node>();model.nodes().forEach(n->byName.put(n.id(),n));var nodes=new ArrayList<ModelRigDocument.Node>();
        for(String id:List.of("arm","body","root")){var n=byName.get(id);float[] local=new float[16];for(int i=0;i<16;i++)local[i]=n.localMatrix().get(i);nodes.add(new ModelRigDocument.Node(id,n.parent(),words(local),matrix(-.25f),matrix(0),words(1,1,1),words(0,0,0,1),words(local[12],local[13],local[14])));}
        return new ModelRigDocument(new ContentId("author:rig"),model.id(),nodes);
    }
    @Test void externalRigReadsAndRejectedOrDuplicateUpdatesDoNotAdvanceItsSingleOwner() throws Exception {
        var pack=FolderPack.load(Path.of("../content-protocol/examples/articulated-probe"));var model=pack.models().values().iterator().next();
        var rig=ModelRigDocument.decode(rig(model).encode());var state=new DeclaredModelPose(rig);assertEquals(1,state.revision());
        var local=new LinkedHashMap<String,float[]>();var sqt=new LinkedHashMap<String,float[]>();
        for(var n:rig.nodes()){local.put(n.id(),ModelRigDocument.floats(n.localReference()));sqt.put(n.id(),new float[]{1,1,1,0,0,0,1,0,0,0});}
        Object clip=new Object();state.advance(1,clip,local,sqt);
        assertEquals(-.25f,state.pose(model).nodes().get("arm").get(12));assertEquals(0,state.pose(model).nodes().get("root").get(12));
        for(int i=0;i<50;i++)state.pose(model);assertEquals(2,state.revision());
        assertThrows(IllegalStateException.class,()->state.advance(1,clip,local,sqt));assertEquals(2,state.revision());
        local.get("root")[12]=Float.POSITIVE_INFINITY;assertThrows(IllegalArgumentException.class,()->state.advance(2,clip,local,sqt));assertEquals(2,state.revision());local.get("root")[12]=.5f;
        state.advance(2,clip,local,sqt);assertEquals(3,state.revision());assertEquals(-.25f,state.pose(model).nodes().get("arm").get(12));
        state.advance(3,clip,local,sqt);assertEquals(0,state.pose(model).nodes().get("arm").get(12));
        assertEquals(state.pose(model).nodes().get("arm").get(12)+1.2f,state.pose(model).sockets().get("tip").get(12));
        var other=new DeclaredModelPose(rig);assertEquals(1,other.revision());assertEquals(-.25f,other.pose(model).nodes().get("root").get(12));
    }
}
