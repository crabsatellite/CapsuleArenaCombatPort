package dev.combatcontent.protocol;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class MorphProtocolTest {
 private ModelDocument model()throws Exception{try(var stream=getClass().getResourceAsStream("/original-probe.cmodel.json")){return ModelCodec.decode(stream.readAllBytes());}}
 @Test void targetDeltasRoundtripAndCloseAgainstEveryMeshVertex()throws Exception{var m=model();var mesh=m.meshes().getFirst();var zeros=new ArrayList<List<Float>>();for(int i=0;i<mesh.vertices().size();i++)zeros.add(List.of(i==0?.2f:0f,0f,0f));var morph=new MorphDocument(new ContentId("example:probe_morph"),m.id(),List.of(new MorphDocument.Target("blink",List.of(new MorphDocument.MeshDelta(mesh.id(),zeros,null)))),List.of(.75f));morph.bind(m);assertEquals(morph,MorphDocument.decode(morph.encode()));assertEquals(.75f,morph.defaultWeights().getFirst());}
 @Test void presentationVersionFiveCarriesMorphReferenceWithoutChangingOlderVersions()throws Exception{var m=model();var mesh=m.meshes().getFirst();var zeros=new ArrayList<List<Float>>();for(int i=0;i<mesh.vertices().size();i++)zeros.add(List.of(0f,0f,0f));var morph=new MorphDocument(new ContentId("example:probe_morph"),m.id(),List.of(new MorphDocument.Target("blink",List.of(new MorphDocument.MeshDelta(mesh.id(),zeros,null)))),List.of(0f));var animation=new ContentId("example:probe_animation");var presentation=new PresentationDocument(new ContentId("example:probe_presentation"),m.id(),Map.of(),List.of(new PresentationDocument.Action("idle",animation,true,List.of())),null,null,null,morph.id());var json=JsonParser.parseString(new String(presentation.encode())).getAsJsonObject();assertEquals(5,json.get("version").getAsInt());assertEquals(presentation,PresentationDocument.decode(presentation.encode()));assertEquals(morph.id(),PresentationDocument.decode(presentation.encode()).morph());}
 @Test void versionTwoWeightTracksInterpolateAndVersionOneRemainsByteProfile()throws Exception{
  var m=model();var mesh=m.meshes().getFirst();var zeros=new ArrayList<List<Float>>();for(int i=0;i<mesh.vertices().size();i++)zeros.add(List.of(0f,0f,0f));
  var target=new MorphDocument.Target("blink",List.of(new MorphDocument.MeshDelta(mesh.id(),zeros,null)));
  var track=new MorphDocument.WeightTrack("blink",List.of(new MorphDocument.WeightKey(0f,0f),new MorphDocument.WeightKey(1f,1f)));
  var morph=new MorphDocument(new ContentId("example:probe_morph"),m.id(),List.of(target),List.of(0f),List.of(track));
  assertEquals(List.of(0f),morph.weights(0));assertEquals(List.of(.5f),morph.weights(.5));assertEquals(morph,MorphDocument.decode(morph.encode()));
  var old=new MorphDocument(new ContentId("example:old_morph"),m.id(),morph.targets(),List.of(0f));assertEquals(1,JsonParser.parseString(new String(old.encode())).getAsJsonObject().get("version").getAsInt());
 }
 @Test void malformedTargetOrWeightsRefuseBeforePublication()throws Exception{var m=model();var mesh=m.meshes().getFirst();var zeros=List.<List<Float>>of(List.of(0f,0f,0f));assertThrows(IllegalArgumentException.class,()->new MorphDocument(new ContentId("example:bad"),m.id(),List.of(new MorphDocument.Target("x",List.of(new MorphDocument.MeshDelta(mesh.id(),zeros,null)))),List.of(2f)));var many=new ArrayList<List<Float>>();for(int i=0;i<mesh.vertices().size()+1;i++)many.add(List.of(0f,0f,0f));var bad=new MorphDocument(new ContentId("example:bad"),m.id(),List.of(new MorphDocument.Target("x",List.of(new MorphDocument.MeshDelta(mesh.id(),many,null)))),List.of(0f));assertThrows(IllegalArgumentException.class,()->bad.bind(m));}
}
