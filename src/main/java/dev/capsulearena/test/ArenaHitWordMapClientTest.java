package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Natural original-key4 standard-map contact -> direct native bitmap word.
 * No word injection, forced hit, damage call or script event injection. */
public final class ArenaHitWordMapClientTest {
    public static final String SCENARIO="runtime_input_hit_words_map";
    public static final String RUSH_SCENARIO="runtime_input_hit_words_rush";
    public static final String RANGED_SCENARIO="runtime_input_hit_words_ranged";
    private static final List<JsonObject> artifacts=new ArrayList<>();
    private static final Map<String,List<JsonObject>> scenarioArtifacts=new HashMap<>();
    private static int stage,ticks,failures;private static long generation,births;
    private static boolean finished,entered;private static Path output;
    private static boolean rush,ranged;private static String scenario=SCENARIO;
    private ArenaHitWordMapClientTest(){}
    public static Integer tick(){
        if(finished)return failures;
        var mc=Minecraft.getInstance();if(mc.player==null||mc.level==null)return null;
        var g=mc.player.getVehicle() instanceof UnitEntity owner?owner:null;
        if(++ticks>500)return fail("map word timeout stage="+stage+" "+waiting(g));
        try{
            if(stage==0){
                var request=new BareMetalCombatFixturePayload(ranged?"10002":rush?"15018":"15001",ranged?"special_ranged":rush?"server_rush":"special_map_weapon");generation=request.generation();
                PacketDistributor.sendToServer(request);next(1);
            }else if(stage==1&&g!=null&&g.getTestFixtureGeneration()==generation&&g.getUnitId().equals(ranged?"10002":rush?"15018":"15001")
                    &&g.getSourceSp()==30000&&g.hasAppliedUnitDefinition()&&ticks>=10){
                output=mc.gameDirectory.toPath().resolve((ContentIdentity.researchPrefix()+"tests/map-hit-word-")+UUID.randomUUID()).toAbsolutePath().normalize();
                Files.createDirectories(output);births=dev.capsulearena.client.hud.ArenaHitWordRenderer.birthCount();
                ArenaHitWordClientChecks.begin(output);ArenaKeyboardFixture.tapSlot(3);next(2);
            }else if(stage==2&&g!=null&&ticks>=8&&g.getWeaponSlot()==3&&mc.player.getInventory().selected==3
                    &&g.getSyncedAttackFsmState()==AttackState.IDLE){
                ArenaRuntimeTests.pressPrimaryAttack(3);next(3);
            }else if(stage==3&&g!=null){
                entered|=g.getSyncedAttackFsmState()!=AttackState.IDLE;
                if(entered&&g.getSyncedAttackFsmState()==AttackState.IDLE&&(ranged||rush||g.getSourceMapDamageHitCount()>0)
                        &&ArenaHitWordClientChecks.passed()&&dev.capsulearena.client.hud.ArenaHitWordRenderer.activeCount()==0){
                    if(dev.capsulearena.client.hud.ArenaHitWordRenderer.birthCount()<=births)return fail("no natural direct map word");
                    for(var frame:ArenaHitWordClientChecks.frames())for(var draw:frame.getAsJsonObject().getAsJsonArray("actualWordDraws")){
                        int id=draw.getAsJsonObject().get("gridId").getAsInt();
                        if(id!=110001&&id!=110002)return fail("map mode0/multiplier1/no-guard source selector drift: "+id);
                        if(ranged&&Math.abs(draw.getAsJsonObject().get("scale").getAsFloat()-1.5f)>1e-5)
                            return fail("native ranged callback explicit1.5 scale drift");
                    }
                    if(ranged&&ArenaHitWordClientChecks.frames().asList().stream().noneMatch(v->v.getAsJsonObject().get("cinematic").getAsBoolean()
                            &&v.getAsJsonObject().get("changedPixels").getAsInt()>0))return fail("ranged callback word never reached real black-stage GPU");
                    return finish(g);
                }
            }
        }catch(Exception error){return fail(error.toString());}
        return null;
    }
    /** What the current stage still waits for, for a timeout report. */
    private static String waiting(UnitEntity g){
        if(g==null)return "vehicle=none";
        return "unit="+g.getUnitId()+" generation="+g.getTestFixtureGeneration()+"/"+generation+" sp="+g.getSourceSp()
                +" slot="+g.getWeaponSlot()+" state="+g.getSyncedAttackFsmState()+" entered="+entered
                +" mapHits="+g.getSourceMapDamageHitCount()+" wordChecks="+ArenaHitWordClientChecks.passed()
                +" activeWords="+dev.capsulearena.client.hud.ArenaHitWordRenderer.activeCount()
                +" births="+(dev.capsulearena.client.hud.ArenaHitWordRenderer.birthCount()-births);
    }
    private static Integer fail(String text){failures++;CapsuleArena.LOGGER.error("[Arena map hit word] FAIL {}",text);return finish(null);}
    private static Integer finish(UnitEntity g){
        finished=true;ArenaRuntimeTests.releasePrimaryAttack();ArenaHitWordClientChecks.end();
        try{
            var receipt=new JsonObject();receipt.addProperty("scenario",scenario);receipt.addProperty("failures",failures);
            receipt.addProperty("directSourceCall",ranged?"6BC9C0/A68 ->6C8BE0/6C8ECE instant-ray notification adapter":rush?"6BDFA0 ->6BE28D":"6C2370 -> 6C5380");receipt.addProperty("wordBirths",dev.capsulearena.client.hud.ArenaHitWordRenderer.birthCount()-births);
            receipt.addProperty("mapHits",g==null?0:g.getSourceMapDamageHitCount());receipt.add("nativeWordFrames",ArenaHitWordClientChecks.frames());
            receipt.addProperty("scope","source direct-call predicate / natural key4 / real bitmap GPU; not original pixels");
            if(output!=null){
                var path=output.resolve("receipt.json");Files.writeString(path,new GsonBuilder().setPrettyPrinting().create().toJson(receipt));
                var artifact=new JsonObject();artifact.addProperty("path",path.toString());artifact.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));artifacts.add(artifact);
                for(var value:ArenaHitWordClientChecks.frames())for(String key:List.of("before","after"))artifacts.add(value.getAsJsonObject().getAsJsonObject(key).deepCopy());
            }
        }catch(Exception error){failures++;CapsuleArena.LOGGER.error("map word receipt failed",error);}
        scenarioArtifacts.put(scenario,List.copyOf(artifacts));
        if(failures==0)CapsuleArena.LOGGER.info("[Arena direct hit word] PASS scenario={} / natural key4 / four GPU windows",scenario);return failures;
    }
    private static void next(int value){stage=value;ticks=0;}
    public static void cleanup(){ArenaRuntimeTests.releasePrimaryAttack();ArenaHitWordClientChecks.end();}
    public static void resetForBatch(){cleanup();stage=ticks=failures=0;generation=births=0;finished=entered=false;output=null;artifacts.clear();}
    public static boolean handles(String value){return SCENARIO.equals(value)||RUSH_SCENARIO.equals(value)||RANGED_SCENARIO.equals(value);}
    public static void resetForScenario(String value){resetForBatch();scenario=value;rush=RUSH_SCENARIO.equals(value);ranged=RANGED_SCENARIO.equals(value);}
    public static List<JsonObject> artifacts(String value){return scenarioArtifacts.getOrDefault(value,List.of());}
}
