package dev.combatcontent.protocol;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class SkinProtocolTest {
 private ModelDocument model()throws Exception{try(var stream=getClass().getResourceAsStream("/original-probe.cmodel.json")){return ModelCodec.decode(stream.readAllBytes());}}
 private SkinDocument skin(ModelDocument m,String node,int count){var ji=new ArrayList<List<Integer>>();var wi=new ArrayList<List<Float>>();for(int i=0;i<count;i++){ji.add(List.of(0,0,0,0));wi.add(List.of(1f,0f,0f,0f));}return new SkinDocument(new ContentId("example:bad"),m.id(),List.of(new SkinDocument.Joint(node,ModelDocument.IDENTITY)),List.of(new SkinDocument.MeshWeights(m.meshes().getFirst().id(),ji,wi)));}
 @Test void fourInfluenceWeightedMeshClosesAndBindsToTheExactRigidModel()throws Exception{var m=model();var s=skin(m,m.nodes().getFirst().id(),m.meshes().getFirst().vertices().size());s.bind(m);assertEquals(s,SkinDocument.decode(s.encode()));}
 @Test void malformedWeightsAndUnboundJointsRefuseBeforePackPublication()throws Exception{var m=model();assertThrows(IllegalArgumentException.class,()->skin(m,"missing",m.meshes().getFirst().vertices().size()).bind(m));assertThrows(IllegalArgumentException.class,()->skin(m,m.nodes().getFirst().id(),1).bind(m));}
}
