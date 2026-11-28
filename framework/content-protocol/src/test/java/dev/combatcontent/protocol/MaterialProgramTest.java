package dev.combatcontent.protocol;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MaterialProgramTest {
    @Test void orderedExternalPassesCloseThroughPresentationAndCanonicalPackWhileOldSchemasStayExact()throws Exception{
        var pack=FolderPack.load(Path.of("examples/workshop"));var program=pack.materialPrograms().get(new ContentId("example:workshop_surface_layers"));assertEquals(program,MaterialProgramDocument.decode(program.encode()));assertEquals(pack,PackInput.canonical(pack).load());
        assertEquals(2,program.surfaces().getFirst().passes().size());assertEquals(List.of(0f,1f,.125f,-1f,0f,1.125f),program.surfaces().getFirst().passes().getFirst().uvTransform());
        var presentation=pack.presentations().get(new ContentId("example:workshop_surface_presentation"));assertEquals(presentation,PresentationDocument.decode(presentation.encode()));assertTrue(new String(presentation.encode()).contains("\"version\": 3"));presentation.bind(pack.models().get(presentation.model()),pack.animations(),pack.materialPrograms(),pack.textures());
        assertNull(pack.presentations().get(new ContentId("example:workshop_presentation")).materialProgram());assertArrayEquals(Files.readAllBytes(Path.of("examples/workshop/robot.cpresentation.json")),pack.presentations().get(new ContentId("example:workshop_presentation")).encode());
    }
    @Test void strictPoliciesAndCompleteMaterialTextureClosureRefuseBeforeActivation()throws Exception{
        var pack=FolderPack.load(Path.of("examples/workshop"));var p=pack.materialPrograms().get(new ContentId("example:workshop_surface_layers"));var model=pack.models().get(p.model());
        assertThrows(IllegalArgumentException.class,()->p.bind(model,Map.of()));var incomplete=new MaterialProgramDocument(p.id(),p.model(),p.shading(),p.ordering(),p.surfaces().subList(1,p.surfaces().size()));assertThrows(IllegalArgumentException.class,()->incomplete.bind(model,pack.textures()));
        var pass=p.surfaces().getFirst().passes().getFirst();assertThrows(IllegalArgumentException.class,()->new MaterialProgramDocument.Pass(pass.id(),pass.texture(),pass.color(),pass.emission(),pass.uvTransform(),"multiply",null,true,true,"back"));assertThrows(IllegalArgumentException.class,()->new MaterialProgramDocument.Pass(pass.id(),null,pass.color(),pass.emission(),pass.uvTransform(),"opaque",null,false,true,"back"));
        var json=JsonParser.parseString(new String(p.encode())).getAsJsonObject();json.addProperty("shaderSource","void main(){}");assertThrows(IllegalArgumentException.class,()->MaterialProgramDocument.decode(json.toString().getBytes()));
        var presentation=pack.presentations().get(new ContentId("example:workshop_surface_presentation"));assertThrows(IllegalArgumentException.class,()->presentation.bind(model,pack.animations(),Map.of(),pack.textures()));
    }
}
