package dev.combatcontent.protocol;

import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ModelRigProtocolTest {
    private static ContentId id(String value){return new ContentId("author:"+value);}
    private static List<String> matrix(){float[] m=new float[16];for(int i=0;i<16;i++)m[i]=ModelDocument.IDENTITY.get(i);return ModelRigDocument.words(m);}
    private static ModelRigDocument.Node node(String name,String parent){return new ModelRigDocument.Node(name,parent,matrix(),matrix(),matrix(),ModelRigDocument.words(new float[]{1,1,1}),ModelRigDocument.words(new float[]{0,0,0,1}),ModelRigDocument.words(new float[]{0,0,0}));}
    @Test void forwardOrderIndependentReferencesAndOpaqueBinary32WordsSurviveRoundTrip()throws Exception{
        var base=node("child","later");var inverse=new ArrayList<>(base.inverseBindReference());inverse.set(3,"ffffffff");var position=new ArrayList<>(base.translationReference());position.set(0,"80000000");
        var child=new ModelRigDocument.Node(base.id(),base.parent(),base.localReference(),base.modelReference(),inverse,base.scaleReference(),base.rotationReference(),position);
        var rig=new ModelRigDocument(id("rig"),id("geometry"),List.of(child,node("later",null)));var decoded=ModelRigDocument.decode(rig.encode());assertEquals(rig,decoded);
        assertEquals("child",decoded.nodes().getFirst().id());assertEquals("later",decoded.nodes().getFirst().parent());assertEquals(0xffffffff,Float.floatToRawIntBits(ModelRigDocument.floats(decoded.nodes().getFirst().inverseBindReference())[3]));
        assertEquals(0x80000000,Float.floatToRawIntBits(ModelRigDocument.floats(decoded.nodes().getFirst().translationReference())[0]));assertThrows(UnsupportedOperationException.class,()->decoded.nodes().clear());
        assertEquals(List.of(),ModelRigDocument.decode(new ModelRigDocument(id("empty"),id("container"),List.of()).encode()).nodes());
        var geometry=ModelCodec.decode(java.nio.file.Files.readAllBytes(java.nio.file.Path.of("examples/articulated-probe/models/probe.cmodel.json")));var nodes=new ArrayList<ModelRigDocument.Node>();
        for(var g:geometry.nodes()){float[] local=new float[16];for(int i=0;i<16;i++)local[i]=g.localMatrix().get(i);var n=node(g.id(),g.parent());nodes.add(new ModelRigDocument.Node(n.id(),n.parent(),ModelRigDocument.words(local),n.modelReference(),n.inverseBindReference(),n.scaleReference(),n.rotationReference(),n.translationReference()));}
        new ModelRigDocument(id("bound"),geometry.id(),nodes).bind(geometry);
        assertThrows(IllegalArgumentException.class,()->new ModelRigDocument(id("wrong"),id("wrong_geometry"),nodes).bind(geometry));
    }
    @Test void malformedWordsUnknownProfilesAndInvalidHierarchyNeverBecomeAdmittedRigs(){
        assertThrows(IllegalArgumentException.class,()->new ModelRigDocument(id("rig"),id("mesh"),List.of(node("a","missing"))));
        assertThrows(IllegalArgumentException.class,()->new ModelRigDocument(id("rig"),id("mesh"),List.of(node("a","b"),node("b","a"))));
        assertThrows(IllegalArgumentException.class,()->new ModelRigDocument(id("rig"),id("mesh"),List.of(node("a",null),node("a",null))));
        var n=node("a",null);var shortWords=new ArrayList<>(n.localReference());shortWords.removeLast();assertThrows(IllegalArgumentException.class,()->new ModelRigDocument.Node(n.id(),n.parent(),shortWords,n.modelReference(),n.inverseBindReference(),n.scaleReference(),n.rotationReference(),n.translationReference()));
        var rig=new ModelRigDocument(id("rig"),id("mesh"),List.of(n));var json=new String(rig.encode(),StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class,()->ModelRigDocument.decode(json.replace("declared_order","inferred_order").getBytes(StandardCharsets.UTF_8)));
        assertThrows(IllegalArgumentException.class,()->ModelRigDocument.decode(json.replace("3f800000","3F800000").getBytes(StandardCharsets.UTF_8)));
    }
}
