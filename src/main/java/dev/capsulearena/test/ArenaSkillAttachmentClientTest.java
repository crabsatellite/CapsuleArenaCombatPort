package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.network.BareMetalMovementLoadoutPayload;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** One world, all20 direct skill-ZFX forms, production S2C
 * activation/release, physical R, effect submission and actual world frames. */
public final class ArenaSkillAttachmentClientTest {
    public static final String SCENARIO="runtime_render_skill_attachment_lifecycle";
    private record Case(String base,String alternate,int skill,String path,int count,boolean deleted,int nodeMask) {
        boolean sharedPair(){return count==1&&!alternate.isEmpty();}
        boolean nodePresent(String form){return (nodeMask&(form.equals(base)?1:2))!=0;}
    }
    private static final List<Case> CASES=List.of(new Case("24003","",70135,"fxrs/2124.zfx",1,true,1),new Case("24005","",70135,"fxrs/2124.zfx",1,true,1),
        new Case("10225","10226",70139,"fxrs/2212.zfx",2,false,0),new Case("10238","10239",70139,"fxrs/2212.zfx",2,false,0),
        new Case("21004","21020",70139,"fxrs/2212.zfx",2,false,3),new Case("24607","24608",70139,"fxrs/2212.zfx",2,false,0),new Case("24013","24014",70135,"fxrs/2398.zfx",2,false,3),
        new Case("23002","23003",70157,"fxrs/1163.zfx",1,false,2),new Case("24006","24007",70135,"fxrs/2124.zfx",1,true,1),
        new Case("24720","24721",70275,"fxrs/2124.zfx",1,true,0),new Case("24753","24754",70135,"fxrs/2124.zfx",1,true,0));
    private static int index,stage,ticks,generation,failures;
    private static boolean done;
    private static Path output;
    private static ZipOutputStream archive;
    private static String frameFailure="";
    private static final List<JsonObject> FRAMES=new java.util.ArrayList<>(),ARTIFACTS=new java.util.ArrayList<>();
    private static final java.util.Set<String> PHASES=new java.util.HashSet<>();
    private static final java.util.Set<Integer> DRAW_IDS=new java.util.HashSet<>();
    private ArenaSkillAttachmentClientTest() { }
    public static void resetForBatch(){cleanup();index=stage=ticks=generation=failures=0;done=false;frameFailure="";FRAMES.clear();ARTIFACTS.clear();PHASES.clear();DRAW_IDS.clear();output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/skill-attachment-")+UUID.randomUUID());}
    public static Integer tick(){
        if(done)return failures;
        try {
            if(++ticks>400)throw new IllegalStateException("skill attachment timeout case="+index+" stage="+stage);
            if(!frameFailure.isEmpty())throw new IllegalStateException(frameFailure);
            var c=CASES.get(index);
            if(stage==0){var request=new BareMetalCombatFixturePayload(c.base(),"visual_melee_no_target");generation=request.generation();PacketDistributor.sendToServer(request);next(1);return null;}
            var owner=current();if(owner==null||owner.getTestFixtureGeneration()!=generation||!owner.hasAppliedUnitDefinition())return null;
            if(stage==1){if(ticks<12||!ready())return null;arrange(30,20000);next(2);return null;}
            if(stage==2){if(ticks<8||!owner.isSourceUnitSkillActive(c.skill())||!ready())return null;
                if(!c.alternate().isEmpty()){
                    int key=dev.capsulearena.client.ClientSetup.TRANSFORM_KEY.getKey().getValue();ArenaKeyboardFixture.key(key,org.lwjgl.glfw.GLFW.GLFW_PRESS);ArenaKeyboardFixture.key(key,org.lwjgl.glfw.GLFW.GLFW_RELEASE);next(3);
                }else{arrange(100,20000);next(4);}return null;}
            if(stage==3){if(!owner.getUnitId().equals(c.alternate())||!owner.getTransformAnimationAction().isBlank()||!ready())return null;arrange(100,20000);next(4);return null;}
            if(stage==4){if(ticks<8||Math.abs(owner.getHealth()/owner.getMaxHealth()*100-100)>.01||!ready())return null;
                if(c.sharedPair()){if(c.nodePresent(owner.getUnitId()))hide(owner,c);else back();}else{arrange(100,0);next(5);}return null;}
            if(stage==6){if(!owner.getUnitId().equals(c.base())||!owner.getTransformAnimationAction().isBlank()||!ready())return null;
                if(c.nodePresent(owner.getUnitId()))hide(owner,c);else{arrange(100,0);next(5);}return null;}
            if(stage==7){if(ticks<8||!ready())return null;MechVfx.setObsNodeVisible(owner.getId(),dev.capsulearena.vfx.SourceSkillAttachmentState.profiles(owner.getUnitId()).getFirst().node(),true);next(8);return null;}
            if(stage==8){if(ticks<8||!ready())return null;if(owner.getUnitId().equals(c.alternate()))back();else{arrange(100,0);next(5);}return null;}
            if(stage==5){if(ticks<8||owner.isSourceUnitSkillActive(c.skill())||!ready())return null;if(++index==CASES.size())return finish();next(0);}
            return null;
        }catch(Throwable e){failures++;CapsuleArena.LOGGER.error("[Arena skill attachment] failed",e);return finish();}
    }
    private static boolean ready(){return PHASES.contains(index+":"+stage);}
    private static void back(){int key=dev.capsulearena.client.ClientSetup.TRANSFORM_KEY.getKey().getValue();ArenaKeyboardFixture.key(key,org.lwjgl.glfw.GLFW.GLFW_PRESS);ArenaKeyboardFixture.key(key,org.lwjgl.glfw.GLFW.GLFW_RELEASE);next(6);}
    /** Declared client-only native OBS HIDE/SHOW arrange, through its actual
     * production visibility writer; not a direct particle clear/pause/reset. */
    private static void hide(UnitEntity owner,Case c){MechVfx.setObsNodeVisible(owner.getId(),dev.capsulearena.vfx.SourceSkillAttachmentState.profiles(owner.getUnitId()).getFirst().node(),false);next(7);}
    public static void observeParticleDraw(dev.capsulearena.vfx.ArenaEffect effect){
        if(done||!SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;
        var owner=current();if(owner!=null&&effect.entityId==owner.getId()&&MechVfx.skillAttachmentSnapshot(owner.getId()).stream().anyMatch(i->i.id()==effect.effectId))DRAW_IDS.add(effect.effectId);
    }
    public static void afterWorldFrame(net.minecraft.client.Camera camera,org.joml.Matrix4f view,org.joml.Matrix4f projection){
        if(done||stage<1||stage>8||index>=CASES.size()||!SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;
        var owner=current();if(owner==null||owner.getTestFixtureGeneration()!=generation)return;
        var draw=UnitMeshRenderer.lastActionDraw(owner);if(draw==null||draw.renderTick()!=owner.level().getGameTime())return;
        try {
            if(FRAMES.size()>=1200)throw new IllegalStateException("bounded skill-attachment frame window exceeded");
            var c=CASES.get(index);var children=MechVfx.skillAttachmentSnapshot(owner.getId());
            boolean active=owner.isSourceUnitSkillActive(c.skill()),steady=owner.getTransformAnimationAction().isBlank();
            boolean activeStage=stage>=2&&stage<=4||stage>=6&&stage<=8;
            boolean qualified=steady&&(stage==1&&!active&&owner.getSourceSp()==0||activeStage&&active||stage==5&&!active&&owner.getSourceSp()==0);
            if(stage==3&&!owner.getUnitId().equals(c.alternate())||stage==4&&owner.getHealth()<owner.getMaxHealth())qualified=false;
            if(stage==6&&(!owner.getUnitId().equals(c.base())||owner.getHealth()<owner.getMaxHealth()))qualified=false;
            if(qualified){
                if(activeStage){
                    if(children.size()!=c.count())throw new IllegalStateException("CSkill instance count or form retention differs");
                    for(var child:children){if(!child.present()||child.released()||!child.path().equals(c.path()))throw new IllegalStateException("CSkill path/latch missing");
                        boolean current=child.memberships().contains(owner.getUnitId());
                        if(current){if(child.parked()||!child.attached())throw new IllegalStateException("active CSkill child not admitted to model");}
                        else if(!child.parked())throw new IllegalStateException("parked CSkill child was simulated/rendered");
                        if(child.attached()!=!child.memberships().isEmpty())throw new IllegalStateException("literal CSkill node membership was lost or fabricated");}
                    if(c.nodePresent(owner.getUnitId())&&stage!=7&&children.stream().filter(i->i.memberships().contains(owner.getUnitId())).noneMatch(i->DRAW_IDS.contains(i.id())))qualified=false;
                    if(!c.nodePresent(owner.getUnitId())&&children.stream().anyMatch(i->DRAW_IDS.contains(i.id())))throw new IllegalStateException("missing exact CSkill node was replaced by a fabricated attachment");
                    if(stage==7&&children.stream().anyMatch(i->i.childRenderAdmitted()||DRAW_IDS.contains(i.id())))throw new IllegalStateException("hidden child still entered actual effect rendering");
                }
                if(stage==5){if(c.deleted()&&!children.isEmpty())throw new IllegalStateException("generic CSkill release did not delete");
                    if(!c.deleted()&&(children.size()!=c.count()||children.stream().anyMatch(i->!i.present()||!i.released()||!i.parked()||i.attached())))throw new IllegalStateException("CSkill release did not detach and retain objects");}
                if(qualified)PHASES.add(index+":"+stage);
            }
            if(archive==null){Files.createDirectories(output);archive=new ZipOutputStream(Files.newOutputStream(output.resolve("frames.zip")));}
            var gson=new GsonBuilder().create();var row=new JsonObject();row.addProperty("case",index);row.addProperty("stage",stage);row.addProperty("qualified",qualified);row.addProperty("form",owner.getUnitId());row.addProperty("skillActive",active);
            row.addProperty("sp",owner.getSourceSp());row.addProperty("hpPercent",owner.getHealth()/owner.getMaxHealth()*100);row.addProperty("gameTick",owner.level().getGameTime());row.addProperty("transformAction",owner.getTransformAnimationAction());
            row.add("children",gson.toJsonTree(children));row.add("actualParticleDrawIds",gson.toJsonTree(DRAW_IDS.stream().sorted().toList()));DRAW_IDS.clear();row.add("actionDraw",gson.toJsonTree(draw));
            byte[] bytes;try(var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){bytes=image.asByteArray();}
            String name=String.format("%04d.png",FRAMES.size());archive.putNextEntry(new ZipEntry(name));archive.write(bytes);archive.closeEntry();row.addProperty("file",name);row.addProperty("sha256",hash(bytes));
            row.add("camera",gson.toJsonTree(camera.getPosition()));row.add("view",gson.toJsonTree(view.get(new float[16])));row.add("projection",gson.toJsonTree(projection.get(new float[16])));FRAMES.add(row);
        }catch(Exception e){frameFailure=e.toString();}
    }
    private static Integer finish(){done=true;cleanup();
        try {Files.createDirectories(output);var gson=new GsonBuilder().setPrettyPrinting().create();var r=new JsonObject();r.addProperty("scenario",SCENARIO);r.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            r.addProperty("passed",failures==0);r.addProperty("frameFailure",frameFailure);r.add("cases",gson.toJsonTree(CASES));r.add("phases",gson.toJsonTree(PHASES.stream().sorted().toList()));r.add("frames",gson.toJsonTree(FRAMES));
            r.addProperty("scope","all20 direct skill forms, exact present8/absent12 nodes, production S2C activation/release, physical R both directions after healing, actual particle submissions; explicit native OBS visibility arrange; multiple-parent WORLD and original pixels OPEN");
            var p=output.resolve("receipt.json");Files.writeString(p,gson.toJson(r)+"\n");for(var file:List.of(p,output.resolve("frames.zip")))if(Files.isRegularFile(file)){
                var a=new JsonObject();a.addProperty("path",root().relativize(file).toString().replace('\\','/'));a.addProperty("sha256",hash(Files.readAllBytes(file)));a.addProperty("kind",file.equals(p)?"skill-attachment-trace":"skill-attachment-world-frames");ARTIFACTS.add(a);}
            CapsuleArena.LOGGER.info("[Arena skill attachment] passed={} phases={} frames={}",failures==0,PHASES,FRAMES.size());
        }catch(Exception e){failures++;CapsuleArena.LOGGER.error("skill attachment evidence failed",e);}return failures;}
    private static void arrange(float hp,int sp){PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload("skill-attachment:"+hp+":"+sp));}
    public static void cleanup(){if(archive!=null){try{archive.close();}catch(Exception e){frameFailure=e.toString();}archive=null;}}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    private static void next(int value){stage=value;ticks=0;DRAW_IDS.clear();}
    private static UnitEntity current(){var p=Minecraft.getInstance().player;return p!=null&&p.getVehicle() instanceof UnitEntity g?g:null;}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static String hash(byte[] bytes)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
}
