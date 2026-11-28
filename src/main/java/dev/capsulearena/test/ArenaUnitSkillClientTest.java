package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.client.hud.ArenaBattleHudRenderer;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.network.BareMetalTestControlPayload;
import dev.capsulearena.network.BareMetalMovementLoadoutPayload;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.ArrayList;
import java.util.UUID;
import java.util.HexFormat;
import java.security.MessageDigest;

/** One mounted source actor, five HP/SP arrangements, real key/packet actions. */
public final class ArenaUnitSkillClientTest {
    public static final String SCENARIO="runtime_input_unit_skill_activation";
    private static final float[] HP={100,50,50,100,100};
    private static final int[] SP={0,0,20000,20000,19999},MASK={0,0,3,3,1};
    private static final float[] RATE={1,1,1.6f,1.6f,1.01f};
    private static final ArrayList<JsonObject> CAPTURES=new ArrayList<>(),ARTIFACTS=new ArrayList<>();
    private static final java.util.Queue<net.minecraft.client.resources.sounds.SoundInstance> SOUNDS=new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static final java.util.function.Consumer<net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent> AUDIO=event->{
        if(SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""))
                &&event.getSound().getLocation().getNamespace().equals(ContentIdentity.namespace()))SOUNDS.add(event.getSound());
    };
    private static int stage,ticks,phase,failures,sequenceBefore,ammoBefore,entityId,activeSounds;
    private static boolean done,captureRequested,captured;
    private static NativeImage beforeImage;
    private static Path output;
    private static JsonObject observation;
    private ArenaUnitSkillClientTest() {}
    public static void resetForBatch() {
        stage=ticks=phase=failures=activeSounds=0;entityId=-1;done=captureRequested=captured=false;
        CAPTURES.clear();ARTIFACTS.clear();SOUNDS.clear();
        if(beforeImage!=null)beforeImage.close();beforeImage=null;
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/unit-skill-")+UUID.randomUUID());
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(AUDIO);
    }
    public static List<JsonObject> artifacts() { return List.copyOf(ARTIFACTS); }
    public static Integer tick() {
        if(done)return failures;
        var mc=Minecraft.getInstance();
        try {
            if(++ticks>300)throw new IllegalStateException("unit skill stage timeout "+stage+" phase "+phase);
            var unit=current();
            if(stage==0) { PacketDistributor.sendToServer(new BareMetalTestControlPayload("10013"));next(1);return null; }
            if(stage==1) {
                if(unit==null || !unit.hasAppliedUnitDefinition() || !"10013".equals(unit.getUnitId()))return null;
                entityId=unit.getId();ArenaKeyboardFixture.tapSlot(1);next(2);return null;
            }
            if(unit==null || unit.getId()!=entityId)throw new IllegalStateException("skill fixture must reuse same mounted actor");
            if(stage==2) {
                if(unit.getWeaponSlot()!=1 || unit.getSyncedAttackFsmState()!=AttackState.IDLE)return null;
                if(unit.getAttackFSM().getWeaponSlot(1).getSourceWeaponId()!=41065)throw new IllegalStateException("wrong unit 10013 source weapon");
                PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload("unit-skills:"+HP[phase]+":"+SP[phase]));
                captured=false;next(3);return null;
            }
            if(stage==3) {
                if(unit.getSourceSp()!=SP[phase] || unit.getSourceActiveUnitSkillMask()!=MASK[phase]
                        ||Math.abs(unit.getHealth()/unit.getMaxHealth()*100-HP[phase])>.01f ||ticks<4)return null;
                captureRequested=true;next(4);return null;
            }
            if(stage==4) {
                if(!captured)return null;
                sequenceBefore=unit.getCombatActionSequence();ammoBefore=unit.getSyncedWeaponHudAmmoCurrent(1);
                if(ammoBefore<=0)return null;
                ArenaRuntimeTests.pressPrimaryAttack();next(5);return null;
            }
            if(stage==5) {
                if(unit.getCombatActionSequence()<=sequenceBefore ||unit.getSyncedAttackFsmState()!=AttackState.RANGE_ATTACK)return null;
                ArenaRuntimeTests.releasePrimaryAttack();
                float base=unit.getAttackFSM().getWeaponSlot(1).getSourceAnimationPlaybackRate("range_fire");
                float actual=unit.getSourceCombatAnimationPlaybackRate(),expected=base*RATE[phase];
                if(Math.abs(actual-expected)>.0002f)throw new IllegalStateException("actual source playback differs "+actual+" expected "+expected);
                if(unit.getSyncedWeaponHudAmmoCurrent(1)>=ammoBefore)throw new IllegalStateException("real input did not consume ammo");
                observation=CAPTURES.getLast();observation.addProperty("ammoBefore",ammoBefore);
                observation.addProperty("ammoAfter",unit.getSyncedWeaponHudAmmoCurrent(1));
                observation.addProperty("actionSequenceBefore",sequenceBefore);observation.addProperty("actionSequence",unit.getCombatActionSequence());
                observation.addProperty("basePlayback",base);observation.addProperty("actualPlayback",actual);observation.addProperty("expectedPlayback",expected);
                next(6);return null;
            }
            if(stage==6) {
                var draw=UnitMeshRenderer.lastActionDraw(unit);
                if(draw==null ||draw.sequence()!=unit.getCombatActionSequence() ||draw.draws()<2)return null;
                if(draw.rewinds()!=0 ||draw.unexpectedSwapDraws()!=0)throw new IllegalStateException("skill action render rewound/swapped");
                observation.addProperty("actualActionDraws",draw.draws());
                if(unit.getSyncedAttackFsmState()!=AttackState.IDLE ||ticks<8)return null;
                phase++;if(phase<HP.length)next(2);else { next(7);ArenaRuntimeTests.releasePrimaryAttack(); }
                return null;
            }
            if(stage==7) {
                SOUNDS.forEach(mc.getSoundManager()::stop);
                activeSounds=(int)SOUNDS.stream().filter(mc.getSoundManager()::isActive).count();
                if(activeSounds!=0)return null;
                return finish();
            }
            return null;
        }catch(Throwable error) {
            failures++;CapsuleArena.LOGGER.error("[Arena unit skills] actual-client failure",error);
            ArenaRuntimeTests.releasePrimaryAttack();SOUNDS.forEach(mc.getSoundManager()::stop);
            return finish();
        }
    }
    /** Captures bracket only the real skill draw, not a synthetic test renderer. */
    public static void beforeSkills(GuiGraphics graphics) {
        if(!SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")) || !captureRequested)return;
        graphics.flush();beforeImage=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
    }
    public static void afterSkills(GuiGraphics graphics) {
        if(beforeImage==null)return;
        graphics.flush();
        try(var before=beforeImage;var after=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            Files.createDirectories(output);var unit=current();
            Path beforePath=output.resolve("phase"+phase+"-before.png"),afterPath=output.resolve("phase"+phase+"-after.png");
            before.writeToFile(beforePath);after.writeToFile(afterPath);bind(beforePath);bind(afterPath);
            var row=new JsonObject();row.addProperty("phase",phase);row.addProperty("entityId",unit.getId());
            row.addProperty("health",unit.getHealth());row.addProperty("maximumHealth",unit.getMaxHealth());
            row.addProperty("sp",unit.getSourceSp());row.addProperty("activeMask",unit.getSourceActiveUnitSkillMask());
            row.add("activeIds",new GsonBuilder().create().toJsonTree(unit.getSourceActiveUnitSkillIds()));
            row.add("draws",new GsonBuilder().create().toJsonTree(ArenaBattleHudRenderer.lastSkillIconDraws()));
            row.addProperty("framebufferWidth",after.getWidth());row.addProperty("framebufferHeight",after.getHeight());
            row.addProperty("guiScale",Minecraft.getInstance().getWindow().getGuiScale());
            row.addProperty("beforePath",relative(beforePath));row.addProperty("afterPath",relative(afterPath));CAPTURES.add(row);
            captured=true;
        }catch(Throwable error){failures++;throw new IllegalStateException("skill GPU capture failed",error);}
        finally {beforeImage=null;captureRequested=false;}
    }
    private static Integer finish() {
        done=true;net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(AUDIO);
        if(beforeImage!=null)beforeImage.close();beforeImage=null;captureRequested=false;
        try {
            Files.createDirectories(output);var r=new JsonObject();r.addProperty("schemaVersion",1);
            r.addProperty("scenario",SCENARIO);r.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            r.addProperty("capturedAtUtc",Instant.now().toString());r.addProperty("passed",failures==0 &&CAPTURES.size()==5);
            r.addProperty("phaseCount",CAPTURES.size());r.addProperty("activeOwnedSoundsAfterReset",activeSounds);
            r.addProperty("inputScope","actual-KeyboardHandler-key2; synthetic-KeyMapping-attack; real-C2S-S2C; explicit-server-HP-SP-arrange-not-natural-gain");
            r.addProperty("scope","same-actor-five-state-skill-latches; actual-ammo-action-render-and-GPU-skill-crops; not-original-pixels-or-connected-PvP");
            var rows=new JsonArray();CAPTURES.forEach(rows::add);r.add("phases",rows);
            Path path=output.resolve("receipt.json");Files.writeString(path,new GsonBuilder().setPrettyPrinting().create().toJson(r)+"\n");bind(path);
            if(failures==0)CapsuleArena.LOGGER.info("[Arena unit skills] PASS five phases sameActor={} real-key2/attack action+GPU latches",entityId);
        }catch(Exception error){failures++;CapsuleArena.LOGGER.error("unit skill evidence failed",error);}
        return failures;
    }
    private static void bind(Path path)throws Exception {
        var a=new JsonObject();a.addProperty("path",relative(path));
        a.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));ARTIFACTS.add(a);
    }
    private static String relative(Path path) { return root().relativize(path).toString().replace('\\','/'); }
    private static Path root() { return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize(); }
    private static UnitEntity current() { return Minecraft.getInstance().player.getVehicle() instanceof UnitEntity g?g:null; }
    private static void next(int next) { stage=next;ticks=0; }
}
