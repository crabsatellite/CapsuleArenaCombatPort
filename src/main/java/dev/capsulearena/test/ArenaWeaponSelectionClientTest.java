package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.vfx.SourceWeaponVisibility;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Real key callbacks / server selection / renderer draws, not an original pixel oracle.
 * Representative source templates complement, not replace, the 1111-form static audit. */
public final class ArenaWeaponSelectionClientTest {
    public static final String SCENARIO="runtime_input_weapon_selection";
    private static final String[] FORMS={"11063","10001","10014","14004","17025"};
    private static final int[] SLOTS={0,1,2,3,0};
    private static final List<JsonObject> artifacts=new ArrayList<>();
    private static JsonArray frames=new JsonArray();
    private static JsonObject lastDraw;
    private static int form,selection,stage,ticks,failures,ownerId=-1;
    private static long serial,fence,generation;
    private static boolean finished;
    private ArenaWeaponSelectionClientTest(){}
    public static boolean observes(UnitEntity g){
        return Boolean.getBoolean("capsulearena.tests.enabled")&&!finished&&stage>=2&&g.getId()==ownerId
                &&SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));
    }
    /** Independent front camera for inspection; no input/focus/window interaction. */
    public static dev.capsulearena.client.camera.ArenaCameraController.View cameraView(){
        var mc=Minecraft.getInstance();
        if(!(mc.player!=null&&mc.player.getVehicle() instanceof UnitEntity g&&observes(g)))return null;
        Vec3 focus=g.getBoundingBox().getCenter(),position=focus.add(0,.6,6);
        Vec3 d=focus.subtract(position).normalize();
        return new dev.capsulearena.client.camera.ArenaCameraController.View(position,180,
                (float)-Math.toDegrees(Math.asin(d.y)),d);
    }
    public static void observe(UnitEntity g,int slot,List<String> submitted,BakedArenaModel model,SourceWeaponVisibility.Mask mask){
        JsonObject row=new JsonObject();row.addProperty("form",g.getUnitId());row.addProperty("slot",slot);
        row.addProperty("tick",g.tickCount);row.addProperty("renderSerial",++serial);
        row.addProperty("selectionSequence",g.getSourceWeaponSelectionSequence());
        row.addProperty("state",g.getSyncedAttackFsmState().name());
        row.add("submittedMeshNodes",new Gson().toJsonTree(submitted));
        JsonObject flags=new JsonObject(),attachments=new JsonObject();
        for(var bone:model.getAllBones()) {
            int index=model.sourceIndex(bone);
            flags.addProperty(bone.name,mask.nodeVisible(index));
            attachments.addProperty(bone.name,mask.attachmentVisible(index));
        }
        row.add("nodeFlags",flags);row.add("attachmentFlags",attachments);
        JsonArray effects=new JsonArray();var manager=dev.capsulearena.vfx.ArenaEffectManager.getInstance();
        for(int id:manager.getEffectsForEntity(g.getId())) {
            var effect=manager.getEffect(id);if(effect==null||effect.getBoneName()==null)continue;
            var e=new JsonObject();e.addProperty("id",id);e.addProperty("node",effect.getBoneName());
            e.addProperty("path",effect.def.sourcePath);e.addProperty("renderEnabled",effect.isRenderEnabled());effects.add(e);
        }
        row.add("effects",effects);lastDraw=row;
    }
    public static Integer tick(){
        if(finished)return failures;
        var mc=Minecraft.getInstance();if(mc.player==null||mc.level==null)return null;
        var g=mc.player.getVehicle() instanceof UnitEntity unit?unit:null;
        if(++ticks>250)return fail("timeout form="+FORMS[form]+" stage="+stage+" draw="+lastDraw);
        try {
            if(stage==0){
                var request=new BareMetalCombatFixturePayload(FORMS[form],"visual_boost_no_target");
                generation=request.generation();PacketDistributor.sendToServer(request);next(1);
            }else if(stage==1&&g!=null&&g.getUnitId().equals(FORMS[form])&&g.getTestFixtureGeneration()==generation
                    &&g.hasAppliedUnitDefinition()&&g.onGround()&&ticks>=10){
                ownerId=g.getId();ArenaKeyboardFixture.tapSlot(SLOTS[selection]);next(2);
            }else if(stage==2&&g!=null&&g.getId()==ownerId&&ticks>=15&&serial>fence&&lastDraw!=null
                    &&g.getWeaponSlot()==SLOTS[selection]&&mc.player.getInventory().selected==SLOTS[selection]
                    &&lastDraw.get("slot").getAsInt()==SLOTS[selection]
                    &&lastDraw.get("state").getAsString().equals("IDLE")&&g.getSyncedAttackFsmState()==AttackState.IDLE){
                checkLiteralFlags();capture(mc);
                if(++selection==SLOTS.length){selection=0;lastDraw=null;if(++form==FORMS.length)return finish();next(0);}
                else {ArenaKeyboardFixture.tapSlot(SLOTS[selection]);next(2);}
            }
        }catch(Exception error){return fail(error.toString());}
        return null;
    }
    /** Expectations transcribed from the literal +326 groups and +E7A, not the production mask compiler. */
    private static void checkLiteralFlags(){
        int slot=SLOTS[selection];
        switch(FORMS[form]){
            case "11063" -> {flag("BS",false);flag("BR",slot<=1);flag("BS01",slot==2);flag("BS02",slot==2);flag("BZ",slot==3);}
            case "10001" -> {flag("BS2",slot==0||slot==3);flag("BR",slot==1||slot==2);flag("BS",slot==1||slot==2);}
            case "10014" -> {flag("BS_SP",false);flag("BS_L_on hand",slot==0||slot==3);flag("BS_R_on hand",slot==0||slot==3);flag("BR",slot==1);}
            case "14004" -> {flag("BS_R03",slot==0);flag("R03-hand",slot!=0);for(int n=1;n<=6;n++)flag("FUNNEL"+n,slot==2||slot==3&&n==6);}
            case "17025" -> {flag("drg14",false);flag("drg17",false);flag("Bipcore",true);flag("BS",slot==0||slot==3);flag("R_DH_RND",slot==1);}
        }
        if(lastDraw.getAsJsonArray("submittedMeshNodes").isEmpty())throw new IllegalStateException("renderer submitted no model");
        for(var value:lastDraw.getAsJsonArray("submittedMeshNodes"))
            if(!lastDraw.getAsJsonObject("nodeFlags").get(value.getAsString()).getAsBoolean())
                throw new IllegalStateException("hidden mesh submitted: "+value);
        // The sword01 effect belongs to the separately hidden unit 11063 BS root,
        // unlike the literal BS01/BS02 third-slot weapons.
        if(FORMS[form].equals("11063")&&slot!=2){
            for(var value:lastDraw.getAsJsonArray("effects")){
                var effect=value.getAsJsonObject();
                if(effect.get("node").getAsString().equals("sword01")&&effect.get("renderEnabled").getAsBoolean())
                    throw new IllegalStateException("hidden unit 11063 saber effect submitted in ranged bank");
            }
        }
    }
    private static void flag(String name,boolean expected){
        var flags=lastDraw.getAsJsonObject("nodeFlags");
        if(!flags.has(name)||flags.get(name).getAsBoolean()!=expected)
            throw new IllegalStateException(FORMS[form]+":"+SLOTS[selection]+" literal node "+name+" expected "+expected);
    }
    private static void capture(Minecraft mc)throws Exception{
        JsonObject row=lastDraw.deepCopy();row.addProperty("requestedSlot",SLOTS[selection]);
        Path path=mc.gameDirectory.toPath().resolve((ContentIdentity.researchPrefix()+"tests/weapon-selection-")+FORMS[form]+"-"+selection+"-"+UUID.randomUUID()+".png").toAbsolutePath().normalize();
        Files.createDirectories(path.getParent());try(var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())){image.writeToFile(path);}
        row.addProperty("framebuffer",path.toString());artifacts.add(artifact(path));frames.add(row);
    }
    private static JsonObject artifact(Path path)throws Exception{
        var row=new JsonObject();row.addProperty("path",path.toString());
        row.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));return row;
    }
    private static Integer fail(String reason){failures++;CapsuleArena.LOGGER.error("[Arena weapon selection] FAIL {}",reason);return finish();}
    private static Integer finish(){
        finished=true;try{
            var receipt=new JsonObject();receipt.addProperty("scenario",SCENARIO);receipt.addProperty("failures",failures);
            receipt.addProperty("passed",failures==0&&frames.size()==25);receipt.add("frames",frames);
            receipt.addProperty("scope","five source templates / 25 real key-selection renderer windows; not all-unit or original pixel parity");
            Path path=Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).resolve(("run/"+ContentIdentity.researchPrefix()+"tests/weapon-selection-")+UUID.randomUUID()+".json").toAbsolutePath().normalize();
            Files.createDirectories(path.getParent());Files.writeString(path,new GsonBuilder().setPrettyPrinting().create().toJson(receipt));artifacts.add(artifact(path));
        }catch(Exception error){failures++;CapsuleArena.LOGGER.error("weapon selection receipt failed",error);}
        if(failures==0)CapsuleArena.LOGGER.info("[Arena weapon selection] PASS five literal templates / 25 actual renderer windows");return failures;
    }
    private static void next(int value){stage=value;ticks=0;fence=serial;}
    public static List<JsonObject> artifacts(){return List.copyOf(artifacts);}
    public static void resetForBatch(){form=selection=stage=ticks=failures=0;ownerId=-1;serial=fence=generation=0;finished=false;lastDraw=null;frames=new JsonArray();artifacts.clear();}
}
