package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.client.render.SourceModelMaterialState;
import dev.capsulearena.client.render.SourceNodeRenderPolicy;
import dev.capsulearena.entity.UnitEntity;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import java.util.HashSet;
import java.util.Set;

/** Actual natural source-node draw/flush observation, not a whole visual oracle. */
public final class ArenaNodePassClientChecks {
    private static String unit, node;
    private static int properties;
    private static JsonArray draws = new JsonArray(), gpu = new JsonArray();
    private static final Set<Long> ticks = new HashSet<>();
    private static final Set<String> textures = new HashSet<>();
    private static boolean stopped;
    private static int setupCalls;
    private static boolean lifecycle;
    private static JsonArray lifecycleFrames=new JsonArray();
    private static long lifecycleTick=Long.MIN_VALUE;
    private static int hiddenRun, skillShown, skillHiddenAfter;
    private ArenaNodePassClientChecks() {}

    public static void reset(String suffix) {
        unit = node = null;
        if (suffix.equals("node_screen")) { unit="10102";node="eye01";properties=84; }
        if (suffix.equals("node_double_sided")) { unit="17048";node="Box*";properties=5; }
        if (suffix.equals("node_static_unit17025")) {unit="17025";node="drg14";properties=20;}
        lifecycle=suffix.equals("node_lifecycle_unit17025");
        if(lifecycle){unit="17025";node="drg14";properties=20;}
        lifecycleFrames=new JsonArray();lifecycleTick=Long.MIN_VALUE;
        hiddenRun=skillShown=skillHiddenAfter=0;
        draws=new JsonArray();gpu=new JsonArray();ticks.clear();textures.clear();stopped=false;setupCalls=0;
    }
    public static boolean observesVisibility(UnitEntity entity) {
        var player=Minecraft.getInstance().player;
        return lifecycle&&!stopped&&player!=null&&player.getVehicle()==entity&&unit.equals(entity.getUnitId());
    }
    /** Called after actual production mesh submission, with its literal OBS
     * frame. Missing drg draws are checked against a positively drawn body. */
    public static void observeVisibility(UnitEntity entity,BakedArenaModel model,
            dev.capsulearena.vfx.SourceWeaponVisibility.Mask mask,java.util.List<String> submitted,
            String action,float frame) {
        if(!observesVisibility(entity)||entity.level().getGameTime()==lifecycleTick)return;
        lifecycleTick=entity.level().getGameTime();
        boolean visible=mask.nodeVisible(model.sourceIndex(model.getSourceNodeByExactName("drg14")));
        // Bipcore is an animation root with no submitted mesh groups in2276.
        // Require independent authored body meshes, not a root-name surrogate.
        boolean drawn=submitted.contains("drg14"),body=submitted.containsAll(
                java.util.List.of("01_head","02","L12","R12"));
        String movement=entity.getVisualMovementFsmState().name();
        if(movement.equals("RUN")&&!visible&&!drawn&&body)hiddenRun++;
        if("atk0_stay03".equals(action)&&frame>=79&&frame<120&&visible&&drawn&&body)skillShown++;
        if("atk0_stay03".equals(action)&&frame>=120&&!visible&&!drawn&&body)skillHiddenAfter++;
        var row=new JsonObject();row.addProperty("tick",lifecycleTick);row.addProperty("action",action);
        row.addProperty("sourceFrame",frame);row.addProperty("movement",movement);row.addProperty("visible",visible);
        row.addProperty("drawn",drawn);row.addProperty("bodyDrawn",body);
        row.add("submittedMeshNodes",new com.google.gson.Gson().toJsonTree(submitted));lifecycleFrames.add(row);
    }
    public static boolean lifecycleComplete(){return hiddenRun>=3&&skillShown>=3&&skillHiddenAfter>=1;}
    public static JsonObject lastLifecycleFrame(){return lifecycleFrames.isEmpty()?new JsonObject():lifecycleFrames.get(lifecycleFrames.size()-1).getAsJsonObject().deepCopy();}
    public static void observeSetup(SourceNodeRenderPolicy policy) {
        if(unit!=null&&!stopped&&policy.equals(SourceNodeRenderPolicy.fromProperties(properties)))setupCalls++;
    }
    public static void observeDraw(UnitEntity entity,BakedArenaModel.BakedBone bone,
            BakedArenaModel.BakedMeshGroup group,SourceModelMaterialState.Material material,
            int color,RenderType type,SourceNodeRenderPolicy policy,float[] worldTM,String bindingStatus) {
        var mc=Minecraft.getInstance();
        if(unit==null||stopped||mc.player==null||mc.player.getVehicle()!=entity||!unit.equals(entity.getUnitId())
                ||!(node.equals(bone.name)||node.equals("Box*")&&bone.name.matches("Box(0[1-9]|1[0-4])"))
                ||draws.size()>=24||material==null)return;
        long tick=entity.level().getGameTime();
        if(!ticks.add(tick))return;
        String texture=group.textureId==null?"":((ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/")+group.textureId+".png");
        textures.add(texture);
        var row=new JsonObject();row.addProperty("tick",tick);row.addProperty("unit",unit);row.addProperty("node",bone.name);
        row.addProperty("properties",bone.sourceProperties);row.addProperty("textureFactor",bone.sourceTextureFactor);
        row.addProperty("slot",entity.getWeaponSlot());
        row.addProperty("movement",entity.getVisualMovementFsmState().name());
        row.addProperty("bindingStatus",bindingStatus);
        row.add("nodeWorldTM",new com.google.gson.Gson().toJsonTree(worldTM));
        row.add("entityPosition",new com.google.gson.Gson().toJsonTree(new double[]{entity.getX(),entity.getY(),entity.getZ()}));
        row.addProperty("texture",texture);row.addProperty("faces",group.faceCount);row.addProperty("argb",color);
        row.addProperty("renderType",type.toString());row.addProperty("sourceBlend",policy.sourceBlendRaw());
        row.addProperty("destinationBlend",policy.destinationBlendRaw());row.addProperty("cull",policy.cullRaw());
        var submitted=policy.submit(material);
        row.add("drawMaterial",new com.google.gson.Gson().toJsonTree(material.values()));
        row.add("submittedMaterial",new com.google.gson.Gson().toJsonTree(submitted.values()));
        draws.add(row);
    }
    /** Output state runs after cull and blend setup, at the actual buffer flush. */
    public static void observeGpu(ResourceLocation texture,SourceNodeRenderPolicy policy) {
        if(unit==null||stopped||gpu.size()>=24||!textures.contains(texture.toString())
                ||!policy.equals(SourceNodeRenderPolicy.fromProperties(properties)))return;
        var row=new JsonObject();row.addProperty("texture",texture.toString());
        row.addProperty("blendEnabled",GL11.glIsEnabled(GL11.GL_BLEND));
        row.addProperty("source",GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB));
        row.addProperty("destination",GL11.glGetInteger(GL14.GL_BLEND_DST_RGB));
        row.addProperty("cullEnabled",GL11.glIsEnabled(GL11.GL_CULL_FACE));
        var shader=com.mojang.blaze3d.systems.RenderSystem.getShader();
        row.addProperty("shader",shader==null?"":shader.getName());gpu.add(row);
    }
    public static JsonObject finish() {
        stopped=true;
        var policy=SourceNodeRenderPolicy.fromProperties(properties);
        int source=policy.blend()==SourceNodeRenderPolicy.Blend.SCREEN?GL11.GL_ONE_MINUS_DST_COLOR:GL11.GL_SRC_ALPHA;
        int destination=policy.blend()==SourceNodeRenderPolicy.Blend.NORMAL?GL11.GL_ONE_MINUS_SRC_ALPHA:GL11.GL_ONE;
        boolean passed=unit==null||draws.size()>=3&&setupCalls>0&&!gpu.isEmpty()
                &&draws.asList().stream().allMatch(v->v.getAsJsonObject().get("properties").getAsInt()==properties)
                &&gpu.asList().stream().allMatch(v->{var r=v.getAsJsonObject();return r.get("blendEnabled").getAsBoolean()
                    &&r.get("source").getAsInt()==source&&r.get("destination").getAsInt()==destination
                    &&r.get("cullEnabled").getAsBoolean()==policy.cull()&&r.get("shader").getAsString().contains((ContentIdentity.root()+"_model_material"));});
        if(lifecycle)passed&=lifecycleComplete();
        var result=new JsonObject();result.addProperty("passed",passed);result.addProperty("unit",unit);result.addProperty("node",node);
        result.addProperty("properties",properties);result.addProperty("setupCalls",setupCalls);
        result.add("draws",draws.deepCopy());result.add("gpu",gpu.deepCopy());result.addProperty("originalPixelParity",false);
        if(lifecycle){result.add("lifecycleFrames",lifecycleFrames.deepCopy());result.addProperty("hiddenRunFrames",hiddenRun);
            result.addProperty("skillShownFrames",skillShown);result.addProperty("skillHiddenAfterFrames",skillHiddenAfter);}
        return result;
    }
}
