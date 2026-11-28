package dev.capsulearena.client;

import dev.capsulearena.content.ContentIdentity;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import dev.capsulearena.CapsuleArena;

import java.io.IOException;

/** Client shader handles for source-specific render states not covered by vanilla particles. */
public final class ArenaShaders {
    private static ShaderInstance particleAlphaTestShader;
    private static ShaderInstance swordLightTexturedShader;
    private static ShaderInstance swordLightColorShader;
    private static ShaderInstance targetReticleShader;
    private static ShaderInstance sourceUiShader;
    private static ShaderInstance modelMaterialShader;

    private ArenaShaders() {}

    public static void onRegisterShaders(RegisterShadersEvent event) {
        try {
            event.registerShader(new ShaderInstance(event.getResourceProvider(),
                    ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(),(ContentIdentity.root()+"_model_material")),
                    DefaultVertexFormat.NEW_ENTITY),shader->modelMaterialShader=shader);
            event.registerShader(new ShaderInstance(event.getResourceProvider(),
                            ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(), (ContentIdentity.root()+"_source_ui")),
                            DefaultVertexFormat.POSITION_TEX_COLOR), shader -> sourceUiShader = shader);
            event.registerShader(
                    new ShaderInstance(event.getResourceProvider(),
                            ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(), (ContentIdentity.root()+"_target_reticle")),
                            DefaultVertexFormat.POSITION_TEX_COLOR),
                    shader -> targetReticleShader = shader);
            event.registerShader(
                    new ShaderInstance(
                            event.getResourceProvider(),
                            ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(), (ContentIdentity.root()+"_particle_alpha_test")),
                            DefaultVertexFormat.PARTICLE),
                    shader -> particleAlphaTestShader = shader);
            event.registerShader(
                    new ShaderInstance(event.getResourceProvider(),
                            ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(), (ContentIdentity.root()+"_sword_light_textured")),
                            DefaultVertexFormat.POSITION_TEX_COLOR),
                    shader -> swordLightTexturedShader = shader);
            event.registerShader(
                    new ShaderInstance(event.getResourceProvider(),
                            ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(), (ContentIdentity.root()+"_sword_light_color")),
                            DefaultVertexFormat.POSITION_COLOR),
                    shader -> swordLightColorShader = shader);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to register source alpha-test shaders", e);
        }
    }

    public static ShaderInstance particleAlphaTestShader() {
        return particleAlphaTestShader;
    }

    public static ShaderInstance targetReticleShader() { return targetReticleShader; }
    public static ShaderInstance sourceUiShader() { return sourceUiShader; }
    public static ShaderInstance modelMaterialShader(){return modelMaterialShader;}

    public static ShaderInstance swordLightShader(boolean textured) {
        return textured ? swordLightTexturedShader : swordLightColorShader;
    }
}
