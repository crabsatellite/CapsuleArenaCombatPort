package dev.capsulearena.client.render;

import dev.capsulearena.content.ContentIdentity;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class SourceMaterialLightingTest {
    private SourceModelMaterialState.Material material(float diffuse,float emit,float alpha) {
        var d=new SourceModelMaterialState.Colour(diffuse,.2f,.3f,alpha);
        var e=new SourceModelMaterialState.Colour(emit,0,0,.001f);
        return new SourceModelMaterialState.Material(d,d,d,e,20);
    }
    @Test void nonblackDiffuseAndSmallEmissiveAreSeparateWithoutThresholdOrRgbReplacement() {
        var m=material(.4f,.02f,.3f);var p=SourceModelMaterialState.projectForMinecraftLighting(m);
        assertEquals(SourceModelMaterialAlpha.pack(.4f,.2f,.3f,.3f),p.color());
        assertEquals(.02f,p.emissive().r());assertEquals(.001f,p.emissive().a());
        assertEquals(0x4d66334d,p.color());
        var dark=SourceModelMaterialState.projectForMinecraftLighting(material(0,.02f,1));
        assertEquals(0,dark.color()>>>16&255);assertEquals(.02f,dark.emissive().r());
    }
    @Test void emissionIsBoundAtActualRenderTypeSetupNotBeforeDeferredSubmission() throws Exception {
        String types=Files.readString(Path.of("src/main/java/dev/capsulearena/client/render/ArenaRenderTypes.java"));
        assertTrue(types.contains("float r,float g,float b"));
        assertTrue(types.contains("shader.safeGetUniform(\"MaterialEmission\").set(key.r(),key.g(),key.b())"));
        String shader=Files.readString(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/shaders/core/"+ContentIdentity.root()+"_model_material.fsh")));
        assertTrue(shader.contains("color.rgb+=texel.rgb*MaterialEmission*ColorModulator.rgb"));
        assertTrue(shader.indexOf("color*=lightMapColor")<shader.indexOf("color.rgb+=texel.rgb*MaterialEmission"));
        assertTrue(shader.contains("color.a<=8.0/255.0"));
        String state=Files.readString(Path.of("src/main/java/dev/capsulearena/client/render/SourceModelMaterialState.java"));
        assertFalse(state.contains("<0.1f"));assertFalse(state.contains("fullBright"));
    }
}
