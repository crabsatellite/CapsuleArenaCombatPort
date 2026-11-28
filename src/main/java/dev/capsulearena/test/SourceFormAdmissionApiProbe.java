package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import dev.capsulearena.combat.SourceWeaponBank;
import dev.capsulearena.data.UnitDefinition;
import dev.capsulearena.entity.UnitEntity;

/** Opt-in characterization of the ACTUAL private receiver before/after extraction.
 * One grouped existing GameTest; no copied admission switch as an oracle. */
public final class SourceFormAdmissionApiProbe {
    private SourceFormAdmissionApiProbe(){}
    private static void require(boolean value,String message){if(!value)throw new IllegalStateException(message);}
    private static Set<Integer> samples(SourceWeaponBank bank){
        if(bank==null)return Set.of(0);int maximum=bank.slot(2).getAmmoMax();
        return new LinkedHashSet<>(List.of(0,Math.min(3,maximum),Math.min(4,maximum),maximum));
    }
    private static void setThird(SourceWeaponBank bank,int ammo){
        if(bank==null)return;var state=new ArrayList<>(bank.snapshot());var previous=state.get(2);
        state.set(2,new SourceWeaponBank.SlotState(previous.weaponId(),ammo,previous.reloadProgress(),previous.cooldown()));
        require(bank.restore(state),"literal private bank restore refused characterization sample");
    }
    private static JsonObject pool(SourceWeaponBank bank){
        var row=new JsonObject();row.addProperty("present",bank!=null);
        if(bank!=null){var slot=bank.slot(2);row.addProperty("enabled",slot.isEnabled());row.addProperty("capacity",slot.getAmmoMax());row.addProperty("ammo",slot.getAmmoCurrent());}return row;
    }
    public static void capture(GameTestHelper helper){
        if(!"true".equals(System.getenv("COMBAT_FORM_ADMISSION_PROBE")))return;
        try{
            var method=UnitEntity.class.getDeclaredMethod("passesSourceTransformRequestCondition",UnitDefinition.Transformation.class);method.setAccessible(true);
            JsonObject template;
            try(var stream=dev.capsulearena.content.PrivateContentStreams.open(("/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/16047.json"))){
                require(stream!=null,"declared condition template absent");template=JsonParser.parseString(new String(stream.readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject();
            }
            var conditions=new LinkedHashMap<Integer,UnitDefinition.Transformation>();
            for(int raw:new int[]{-1,0,1,2,3,4,5,6,19}){var json=template.deepCopy();json.getAsJsonObject("transformation").addProperty("targetRequestConditionRaw",raw);conditions.put(raw,UnitDefinition.fromJson("16047",json.toString()).getTransformation());}
            var rows=new JsonArray();int index=0;
            for(String id:List.of("10001","10082","16047","10215")){
                var entity=dev.capsulearena.ModEntities.UNIT_ENTITY.get().create(helper.getLevel());require(entity!=null,"registered fixture absent");
                entity.setUnitId(id);entity.setNoAi(true);entity.setNoGravity(true);entity.setPos(helper.absolutePos(new BlockPos(2+index++*5,2,10)).getCenter());helper.getLevel().addFreshEntity(entity);
                try{
                    var active=entity.getSourceWeaponBank(id);var definition=SourceWeaponBank.definition(id);var paired=definition==null?null:entity.getSourceWeaponBank(definition.alternateFormId());
                    require(active!=null&&entity.getAttackFSM().getWeaponSlot(2)==active.slot(2),"active source bank ownership differs");
                    float maximum=entity.getMaxHealth(),boundary=maximum*.4f;
                    for(float health:new float[]{0,Math.nextDown(boundary),boundary,Math.nextUp(boundary),maximum})for(int current:samples(active))for(int other:samples(paired)){
                        entity.setHealth(health);setThird(active,current);setThird(paired,other);
                        for(var condition:conditions.entrySet()){
                            var row=new JsonObject();row.addProperty("unit",id);row.addProperty("condition",condition.getKey());row.addProperty("healthBits",Float.floatToRawIntBits(entity.getHealth()));row.addProperty("maximumBits",Float.floatToRawIntBits(maximum));row.add("active",pool(active));row.add("paired",pool(paired));
                            row.addProperty("accepted",(boolean)method.invoke(entity,condition.getValue()));rows.add(row);
                        }
                    }
                }finally{entity.discard();}
            }
            var result=new JsonObject();result.addProperty("schemaVersion",1);result.addProperty("scope","actual private condition receiver, four literal bank fixtures and boundary inputs; not whole transform admission/original parity");result.addProperty("cases",rows.size());result.add("rows",rows);
            Path root=Path.of(System.getProperty("capsulearena.tests.projectRoot","."));Path output=root.resolve(("run/"+ContentIdentity.researchPrefix()+"tests/form-admission-apis-")+System.getenv("MINECRAFT_MOD_TEST_SESSION_ID")+".json");Files.createDirectories(output.getParent());
            byte[] bytes=new GsonBuilder().setPrettyPrinting().create().toJson(result).getBytes(StandardCharsets.UTF_8);Files.write(output,bytes,StandardOpenOption.CREATE_NEW);
            dev.capsulearena.CapsuleArena.LOGGER.info("[form admission actual API] cases={} path={} sha256={}",rows.size(),output,HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes)));
        }catch(Exception error){throw new IllegalStateException("actual form admission characterization failed",error);}
    }
}
