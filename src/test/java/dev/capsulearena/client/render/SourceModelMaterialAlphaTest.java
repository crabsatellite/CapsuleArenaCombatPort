package dev.capsulearena.client.render;

import dev.capsulearena.content.ContentIdentity;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
class SourceModelMaterialAlphaTest {
    @Test void everyFractionAndZeroUseTheOriginalAlphaQueue() {
        for(float alpha:new float[]{0,.05f,.2f,.95f,.99f,.99999f})assertTrue(SourceModelMaterialAlpha.translucent(alpha,1));
        assertFalse(SourceModelMaterialAlpha.translucent(1,1));
        assertTrue(SourceModelMaterialAlpha.translucent(1,.1f));
    }
    @Test void zeroAlphaIsNotMisdiagnosedAsBadMaterialData() {
        assertEquals(0,SourceModelMaterialAlpha.pack(0,0,0,0));
        assertEquals(0x00ffffff,SourceModelMaterialAlpha.pack(1,1,1,0));
        assertEquals(0x80ffffff,SourceModelMaterialAlpha.pack(1,1,1,.5f));
    }
    @Test void shaderUsesSourceReferenceEightInsteadOfVanillaPointOne() throws Exception {
        String shader=Files.readString(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/shaders/core/"+ContentIdentity.root()+"_model_material.fsh")));
        assertTrue(shader.contains("color.a<=8.0/255.0"));
        String render=Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        assertTrue(render.contains("liveMaterial.diffuse().a()"));
        assertTrue(render.contains("projection==null?modelOpacity:1f"));
        assertTrue(render.contains("materials.synchronizeDraw(submittedDistanceOpacity"));
        String emitter=Files.readString(Path.of("src/main/java/dev/capsulearena/client/render/ArenaVertexEmitter.java"));
        assertFalse(emitter.contains("a == 0 ? 255"));
    }
}
