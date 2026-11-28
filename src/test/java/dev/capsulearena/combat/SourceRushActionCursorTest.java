package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SourceRushActionCursorTest {
    @Test void everyCurrentRushSlotBindsItsOwnPairedActionsIncludingSharedAni() throws Exception {
        var assignments = new java.util.TreeSet<Integer>();
        try (var files = java.nio.file.Files.list(java.nio.file.Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units")))) {
            for (var path : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                var unit = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(path)).getAsJsonObject();
                var slots = unit.getAsJsonObject("combat").getAsJsonObject("weaponSlots");
                for (var entry : slots.entrySet()) {
                    var data = entry.getValue().getAsJsonObject();
                    var fields = data.getAsJsonObject("sourceRuntimeFields");
                    if (fields == null || fields.get("attackStyleRaw").getAsInt() != 2
                            || fields.get("rangeTypeRaw").getAsInt() != 8) continue;
                    var source = new com.google.gson.Gson().fromJson(data.getAsJsonObject("sourceRuntimeFields"), WeaponSourceProfile.class);
                    int id = Integer.parseInt(path.getFileName().toString().replace(".json", ""));
                    String model = unit.get("model").getAsString();
                    var animations = new HashMap<String, String>(); var frames = new HashMap<String, Integer>();
                    var controls = new HashMap<String, SourceActionTiming.Profile>();
                    for (var token : List.of("sp_rush", "sp_rush_combo")) {
                        String ani = data.getAsJsonObject("animations").get(token).getAsString();
                        String action = data.getAsJsonArray("sourceAttackActionNames").get(token.equals("sp_rush") ? 0 : 1).getAsString();
                        animations.put(token, ani); frames.put(token, data.getAsJsonObject("sourceAnimationFrames").get(token).getAsInt());
                        controls.put(token, SourceActionControlRegistry.get(model, action, ani));
                    }
                    var slot = new WeaponSlot(WeaponType.RUSH, WeaponRank.C, 260, 20, 1, 67, 1, animations,
                            WeaponHitType.UNKNOWN, WeaponDeliveryKind.SPECIAL_RUSH, SpecialAttackFamily.SPECIAL_RUSH,
                            data.get("sourceWeaponId").getAsInt(), source).withSourceAnimationFrames(frames)
                            .withSourceActionControls(controls).withSourceRushIdentity(id, model);
                    assertTrue(slot.hasAttributedSourceRushMotion(), "current default carrier excluded: " + id);
                    var prepare = slot.getSourceRushActionTiming("sp_rush", 1);
                    var combo = slot.getSourceRushActionTiming("sp_rush_combo", 1);
                    assertTrue(prepare.motions().isEmpty(), "prepare must not borrow combo motion: " + id);
                    assertEquals(201, combo.motions().size(), "owner forward stream " + id);
                    var cursor = new SourceRushActionCursor(combo);
                    int queries = 0, finishes = 0;
                    while (cursor.sourceUpdate() < combo.terminalSourceUpdate())
                        for (var step : cursor.advanceMinecraftTick()) for (var message : step.messages()) {
                            if (message.value() == 1) queries++;
                            if (message.value() == 5) finishes++;
                        }
                    assertEquals(20, queries, "contact query count " + id);
                    assertEquals(1, finishes, "finish query count " + id);
                    slot.withSourceRushIdentity(id, "0000"); assertFalse(slot.hasAttributedSourceRushMotion());
                    assignments.add(id);
                }
            }
        }
        assertEquals(Set.of(10227,10250,15018,17029,17086,21035,22055,24208,24427,24607,24726,24729,25011), assignments);
        assertFalse(RushRuntime.hasAuthenticatedActionCarrier(17029, 46032, "sp_rush",
                SourceActionControlRegistry.get("2216", "atk00_stay01", "11863")), "same template on wrong model is not attribution");
    }
    @Test void defaultUnit15018ClockRequiresOwningIdentityAndBothExactPackagedActions() throws Exception {
        com.google.gson.JsonObject unit;
        try(var input=getClass().getClassLoader().getResourceAsStream(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/15018.json"))){
            assertNotNull(input);
            unit=com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(input,java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
        }
        var data=unit.getAsJsonObject("combat").getAsJsonObject("weaponSlots").getAsJsonObject("3");
        var source=new com.google.gson.Gson().fromJson(data.getAsJsonObject("sourceRuntimeFields"),WeaponSourceProfile.class);
        var animations=new HashMap<String,String>();var frames=new HashMap<String,Integer>();
        data.getAsJsonObject("animations").entrySet().forEach(e->animations.put(e.getKey(),e.getValue().getAsString()));
        data.getAsJsonObject("sourceAnimationFrames").entrySet().forEach(e->frames.put(e.getKey(),e.getValue().getAsInt()));
        var controls=Map.of("sp_rush",SourceActionControlRegistry.get("2216","atk00_stay01","11863"),
                "sp_rush_combo",SourceActionControlRegistry.get("2216","atk00_stay02","11864"));
        var slot=new WeaponSlot(WeaponType.RUSH,WeaponRank.C,260,20,1,67,1,animations,
                WeaponHitType.UNKNOWN,WeaponDeliveryKind.SPECIAL_RUSH,SpecialAttackFamily.SPECIAL_RUSH,
                data.get("sourceWeaponId").getAsInt(),source).withSourceAnimationFrames(frames).withSourceActionControls(controls);
        assertNull(slot.getSourceRushActionTiming("sp_rush",1),"a claim string alone supplies no unit identity");
        slot.withSourceRushIdentity(15018,"2216");
        assertTrue(slot.hasAttributedSourceRushMotion());
        assertEquals("source-literal-runtime-adapter-open",slot.getSourceProfile().claimStatus());
        var prepare=slot.getSourceRushActionTiming("sp_rush",1);
        assertEquals(16,prepare.terminalSourceUpdate(),"initial advance precedes the frame0 absolute PLAYRATE(8)");
        assertEquals(6,prepare.durationTicks20());
        assertEquals(149,slot.getSourceRushActionTiming("sp_rush_combo",1).durationTicks20());
        slot.withSourceRushIdentity(17029,"2216");assertFalse(slot.hasAttributedSourceRushMotion());
        slot.withSourceRushIdentity(15018,"0000");assertFalse(slot.hasAttributedSourceRushMotion());
        slot.withSourceRushIdentity(15018,"2216").withSourceActionControls(Map.of("sp_rush",controls.get("sp_rush")));
        assertFalse(slot.hasAttributedSourceRushMotion(),"a missing combo cannot be blessed by carrier identity");
    }
    @Test void fastTailDrawDoesNotRoundAccumulatedUpdateToFloat32() {
        float partial=.33999932f;
        double exact=414+(double)partial*3;
        assertEquals(exact,SourceActionTiming.clientDrawSourceUpdates(414,partial),0);
        assertNotEquals((double)(414+partial*3),exact);
    }
    @Test void unit15018UsesTwentyIndependentDamageQueriesThenOneNoHpFinish() {
        var profile=SourceActionControlRegistry.get("2216","atk00_stay02","11864");assertNotNull(profile);
        var plan=SourceActionTiming.resolveSampled(profile,241,1);assertNotNull(plan);
        var cursor=new SourceRushActionCursor(plan);var pulses=new ArrayList<Integer>();var finishes=new ArrayList<Integer>();
        double movement=0;int updates=0;
        for(int tick=0;tick<plan.durationTicks20()+2;tick++)for(var step:cursor.advanceMinecraftTick()){
            assertTrue(step.sourceUpdate()>updates);updates=step.sourceUpdate();movement+=step.forwardRaw();
            for(var message:step.messages()) {
                if(message.value()==1)pulses.add(message.frame());if(message.value()==5)finishes.add(message.frame());
            }
        }
        assertEquals(java.util.stream.IntStream.range(0,20).map(i->4+10*i).boxed().toList(),pulses);
        assertEquals(List.of(204),finishes);assertEquals(2814,movement);assertEquals(70.35,movement/40,1e-8);
        assertTrue(cursor.advanceMinecraftTick().isEmpty());
    }
    @Test void damageListIsLocalToOneMessageNotTheWholeRush() {
        var runtime=new RushRuntime();runtime.begin(46042,0,0,0,0);
        runtime.beginDamagePulse();assertTrue(runtime.admitPulseTarget(10));assertFalse(runtime.admitPulseTarget(10));
        runtime.markDamageForTarget(10);runtime.beginDamagePulse();assertTrue(runtime.admitPulseTarget(10));
        assertEquals(2,runtime.getDamagePulseCount());assertTrue(runtime.hasDamageForTarget(10));
        runtime.beginFinishQuery();assertTrue(runtime.admitPulseTarget(10));assertEquals(1,runtime.getFinishQueryCount());
    }
    @Test void duplicateFinishDeclarationsRemainOneConsumerCallPerSourceUpdate() {
        // Use a synthetic plan to test the consumer independently of corpus ids.
        var message=new SourceActionTiming.Message(1,204,0,5);
        var plan=new SourceActionTiming.Plan(1,List.of(message,message),List.of(),List.of(),List.of(),
                List.of(0f,204f),List.of(1f,1f));
        var steps=new SourceRushActionCursor(plan).advanceMinecraftTick();
        assertEquals(1,steps.size());assertEquals(1,steps.getFirst().messages().size());
    }
    @Test void directStyleTwoRangeEightPacketHasTheSameNativeTwoTruncationsAndDivisor() {
        var packet=SourceMapDamagePacket.resolve(6500,0,0,1,false,false,false);
        assertEquals(6500f/21f,packet.fraction(),.00003f);
        assertTrue(packet.packetInteger()<400&&packet.packetInteger()>200);
        assertEquals(0,SourceHitReactionProfile.fromRushDamagePulse(slot()).stunAppliedRaw());
        assertEquals(SourceUnitHurtState.NORMAL,SourceHitReactionProfile.fromRushDamagePulse(slot()).unitHurtState());
        assertEquals(SourceUnitHurtState.KNOCKDOWN,SourceHitReactionProfile.fromVersionedRushSlot(slot()).unitHurtState());
    }
    private WeaponSlot slot(){return new WeaponSlot(WeaponType.RUSH,WeaponRank.C,325,20,1,67,1,Map.of(),
            WeaponHitType.UNKNOWN,WeaponDeliveryKind.SPECIAL_RUSH,SpecialAttackFamily.SPECIAL_RUSH,46042,WeaponSourceProfile.UNRESOLVED);}
}
