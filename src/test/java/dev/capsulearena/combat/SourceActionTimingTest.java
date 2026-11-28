package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SourceActionTimingTest {
    @org.junit.jupiter.api.AfterEach void releaseCorpusPlanCache() { SourceActionTiming.clearCachedPlans(); }
    private JsonObject weapon(String unit, int slot) throws Exception {
        return JsonParser.parseString(Files.readString(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/") + unit + ".json")))
                .getAsJsonObject().getAsJsonObject("combat").getAsJsonObject("weaponSlots").getAsJsonObject(Integer.toString(slot));
    }
    private SourceActionTiming.Profile control(JsonObject weapon, String token) {
        var timeline = weapon.getAsJsonObject("sourceActionTimeline").getAsJsonObject(token);
        String[] id = timeline.get("timelineId").getAsString().split(":", 2);
        return SourceActionControlRegistry.get(id[0], timeline.get("bindingObsAction").getAsString(),
                weapon.getAsJsonObject("animations").get(token).getAsString());
    }
    private SourceActionTiming.Control c(int frame, int ordinal, int type, float value) {
        return new SourceActionTiming.Control(frame, ordinal, type, value);
    }
    private SourceActionTiming.Profile profile(SourceActionTiming.Control... controls) {
        return new SourceActionTiming.Profile("literal", "action", "ani", List.of(controls));
    }
    @Test void everyPackagedOrdinaryMeleeStopClockRetainsItsMessagesAndMotion() throws Exception {
        int bindings = 0, moving = 0, undeclared = 0;
        var forms = new TreeSet<String>();
        var gson = new com.google.gson.Gson();
        try (var paths = Files.list(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units")))) {
            for (var path : paths.filter(p -> p.toString().endsWith(".json")).toList()) {
                var unit = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
                for (var entry : unit.getAsJsonObject("combat").getAsJsonObject("weaponSlots").entrySet()) {
                    var weapon = entry.getValue().getAsJsonObject();
                    if (!"melee".equals(weapon.get("sourceDeliveryKind").getAsString())) continue;
                    var source = gson.fromJson(weapon.get("sourceRuntimeFields"), WeaponSourceProfile.class);
                    if (!source.rangedScriptFunction().isBlank()) continue;
                    for (int combo = 1; combo <= weapon.get("comboMax").getAsInt(); combo++) {
                        String token = "stay" + combo;
                        if (!weapon.getAsJsonObject("sourceActionTimeline").has(token)) {
                            undeclared++;continue; // no admitted action, not a fabricated STOP clock
                        }
                        var controls = control(weapon, token);
                        if (controls == null || !controls.hasStopDelays()) continue;
                        int frames = weapon.getAsJsonObject("sourceAnimationFrames").get(token).getAsInt();
                        float rate = weapon.getAsJsonObject("sourceAnimationPlaybackRate").get(token).getAsFloat();
                        var slot = new WeaponSlot(WeaponType.MELEE,WeaponRank.C,10,3,0,0,5,
                                Map.of(token,controls.animation()),WeaponHitType.UNKNOWN,WeaponDeliveryKind.MELEE,
                                SpecialAttackFamily.NONE,weapon.get("sourceWeaponId").getAsInt(),source)
                                .withSourceAnimationFrames(Map.of(token,frames))
                                .withSourceActionControls(Map.of(token,controls));
                        String key = path.getFileName() + "/" + entry.getKey() + "/" + token;
                        var plan = slot.getSourceActionTiming(token,rate);
                        assertNotNull(plan,key);
                        assertEquals(plan,slot.getSourceSingleActionDrawTiming(token,rate),key);
                        var cursor = new SourceOwnerAxisMotionCursor(controls,frames,rate);
                        var messages = new ArrayList<SourceActionTiming.Message>();
                        var motions = new ArrayList<SourceActionTiming.Motion>();
                        for (int update = 1; update <= plan.terminalSourceUpdate(); update++) {
                            var receipt = cursor.advanceSourceUpdateReceipt();
                            assertEquals(plan.delayedFrames().get(update),receipt.frame(),key);
                            assertEquals(plan.delayedRates().get(update),receipt.rate(),key);
                            messages.addAll(receipt.messages());motions.addAll(receipt.motions());
                        }
                        assertEquals(plan.messages(),messages,key);assertEquals(plan.motions(),motions,key);
                        bindings++;if(source.movingShot()!=0)moving++;
                        forms.add(path.getFileName().toString());
                    }
                }
            }
        }
        assertTrue(bindings > 0 && moving > 0);
        System.out.println("ORDINARY_MELEE_STOP_CORPUS forms="+forms.size()+" bindings="+bindings+" nonzeroMovingShot="+moving+" undeclaredActions="+undeclared);
    }
    @Test void crossedRateChangesTheNextWholeAdvanceWithoutPerfectSubstepSplitting() {
        var p = SourceActionTiming.resolve(profile(c(0, 0, 17, .2f), c(1, 1, 12, 1)), 4, 2f);
        assertEquals(1, p.rates().getFirst().sourceUpdate());
        assertEquals(1, p.messages().getFirst().sourceUpdate(), "first 2x advance crosses frame1 before the .2 command");
        assertEquals(1, p.frameSourceUpdates().get(1));
        assertTrue(p.terminalSourceUpdate() > 10, "subsequent advances retain the absolute .2 override");
    }
    @Test void frameZeroAndSameFrameControlsRetainOrderAndLastAbsoluteWriter() {
        var p = SourceActionTiming.resolve(profile(c(0, 2, 17, .2f), c(0, 4, 17, 2f), c(1, 5, 12, 7)), 3, 1f);
        assertEquals(List.of(.2f, 2f), p.rates().stream().map(SourceActionTiming.RateWrite::value).toList());
        assertEquals(2, p.messages().getFirst().sourceUpdate());
        assertEquals(7, p.messages().getFirst().value());
        assertEquals(3, p.terminalSourceUpdate());
        assertThrows(IllegalArgumentException.class, () -> profile(c(0, 2, 12, 1), c(0, 2, 17, 1)));
    }
    @Test void unreachableEventsCannotBeBorrowedFromTheNextActionOrSoundCandidate() {
        var p = SourceActionTiming.resolve(profile(c(0, 0, 17, 2f), c(20, 1, 12, 1)), 3, 1f);
        assertEquals(-1, p.firstFactoryTick20());assertEquals(-1, p.tickAtFrame(20));
        assertTrue(p.messages().isEmpty());
        assertNull(SourceActionTiming.resolve(profile(c(2, 0, 18, 5)), 10, 1), "STOPDELAY is not silently ignored");
    }
    @Test void realRx78VulcanRetainsAllFiveNativeMessagesRatherThanAMadeUpCooldownTrain() {
        var profile = SourceActionControlRegistry.get("0209", "atk03_stay", "2931");
        var p = SourceActionTiming.resolve(profile, 16, 1.3f);
        assertEquals(List.of(2, 5, 8, 11, 14), p.messages().stream().map(SourceActionTiming.Message::frame).toList());
        assertEquals(List.of(1, 1, 1, 1, 1), p.messages().stream().map(SourceActionTiming.Message::value).toList());
        assertEquals(5, p.messages().size());assertEquals(2, p.firstFactoryTick20());
        assertNull(SourceActionControlRegistry.get("0209", "atk03_stay", "2925"));
        // These are source clock facts. Full multi-pulse/ammo/secondary factory
        // integration is a separate runtime claim, not proved by this plan.
    }
    @Test void observedEmptyMovingActionKeepsPresentationFramesOutsideTheMessageClock() {
        var profile = SourceActionControlRegistry.get(
                "1974", "atk03_run_forward", "9793");
        assertNotNull(profile);
        assertTrue(profile.controls().isEmpty());
        var plan = SourceActionTiming.resolveSampled(profile, 21, 1.0f);
        assertTrue(plan.messages().isEmpty());
        assertEquals(List.of(5, 8, 11, 14),
                SourceActionControlRegistry.presentationReleaseFrames(
                        "1974", "atk03_run_forward", "9793"));
        assertEquals(10, plan.sourceUpdateAtFrame(5));
        assertEquals(4, plan.tickAtFrame(5));
    }
    @Test void unit10002SniperThreeTimesObsRateActuallyShortensTheServerAction() throws Exception {
        var weapon = weapon("10002", 2);
        var controls = control(weapon, "snipe_fire");assertNotNull(controls);
        var p = SourceActionTiming.resolve(controls, weapon.getAsJsonObject("sourceAnimationFrames").get("snipe_fire").getAsInt(), 1);
        assertEquals(3, p.rates().getFirst().frame());assertEquals(3, p.rates().getFirst().value());
        assertTrue(p.durationTicks20() < ArenaTimebase.inclusiveAnimationFramesToMinecraftTicks(41, 1));
        assertEquals(1, p.messages().getFirst().frame());
    }
    @Test void unit10004FirstNativeShotPointIsNotItsEarlierFiringSound() throws Exception {
        var weapon = weapon("10004", 2);var controls = control(weapon, "range_fire");
        assertEquals(5, weapon.getAsJsonObject("sourceReleaseFrames").get("range_fire").getAsInt());
        assertEquals(30, controls.firstFactoryFrame());
        var p = SourceActionTiming.resolve(controls, weapon.getAsJsonObject("sourceAnimationFrames").get("range_fire").getAsInt(),
                weapon.getAsJsonObject("sourceAnimationPlaybackRate").get("range_fire").getAsFloat());
        assertTrue(p.firstFactoryTick20() > p.tickAtFrame(5));
    }
    @Test void rangedSpecialPreparationCorpusHasOneReachablePointAndRetainsLiteralRates() throws Exception {
        int forms=0, rates=0, emptyNodes=0;
        Set<Integer> weapons=new HashSet<>();
        try(var paths=Files.list(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units")))){
            for(var path:paths.filter(p->p.toString().endsWith(".json")).toList()){
                var unit=JsonParser.parseString(Files.readString(path)).getAsJsonObject();
                var weapon=unit.getAsJsonObject("combat").getAsJsonObject("weaponSlots").getAsJsonObject("3");
                if(!weapon.get("sourceDeliveryKind").getAsString().equals("special_ranged"))continue;
                forms++;weapons.add(weapon.get("sourceWeaponId").getAsInt());
                var controls=control(weapon,"sp_ranged_combo");assertNotNull(controls,path.toString());
                assertFalse(controls.hasStopDelays(),"this preparation corpus does not authorize a special delay adapter");
                assertEquals(1,controls.controls().stream().filter(c->c.type()==12&&c.message()==1).count());
                if(controls.hasRateCommands())rates++;
                int frames=weapon.getAsJsonObject("sourceAnimationFrames").get("sp_ranged_combo").getAsInt();
                var plan=SourceActionTiming.resolveSampled(controls,frames,1);
                assertEquals(plan.terminalSourceUpdate()+1,plan.delayedFrames().size());
                assertEquals(frames-1,plan.delayedFrameAtSourceUpdates(plan.terminalSourceUpdate()));
                assertEquals(1,plan.messages().stream().filter(m->m.value()==1).count(),path.toString());
                assertTrue(plan.firstFactoryTick20()>0);
                var nodes=unit.getAsJsonObject("vfxRuntime").getAsJsonArray("sourceWeaponAttachmentNodes").get(3).getAsString();
                if(nodes.isBlank())emptyNodes++;
                else assertEquals(1,Arrays.stream(nodes.split(";")).filter(n->!n.isBlank()).count());
            }
        }
        assertEquals(290,forms);assertEquals(270,weapons.size());assertEquals(285,rates);
        assertEquals(1,emptyNodes,"17021/43200 has no source factory member; no invented origin missile");
        var fa=weapon("10002",3);
        var plan=SourceActionTiming.resolve(control(fa,"sp_ranged_combo"),51,1);
        assertEquals(11,plan.firstFactoryTick20(),"rate2 command fires frame30 before legacy candidate tick20");
        var sampled=SourceActionTiming.resolveSampled(control(fa,"sp_ranged_combo"),51,1);
        assertTrue(sampled.delayedFrameAtSourceUpdates(21)>19,
                "a preparation snapshot received seven MC ticks late must not restart at frame zero");
    }
    @Test void singleActionDrawSamplesKeepTheExistingServerPlanAcrossThePackagedCorpus() throws Exception {
        int candidates=0, missingControl=0; var seen=new HashSet<String>();
        var tokens=List.of("range_fire","snipe_fire","stay1","stay2","stay3","stay4","stay5");
        try(var paths=Files.list(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units")))){
            for(var path:paths.filter(p->p.toString().endsWith(".json")).toList()){
                var unit=JsonParser.parseString(Files.readString(path)).getAsJsonObject();
                for(var entry:unit.getAsJsonObject("combat").getAsJsonObject("weaponSlots").entrySet()){
                    var w=entry.getValue().getAsJsonObject(); var fields=w.getAsJsonObject("sourceRuntimeFields");
                    for(var token:tokens){
                        boolean melee=w.get("type").getAsString().equalsIgnoreCase("melee")&&token.matches("stay[1-5]");
                        if(!melee&&(fields.get("movingShot").getAsInt()!=0||!fields.get("rangedScriptFunction").getAsString().isBlank()))continue;
                        if(!w.getAsJsonObject("sourceActionTimeline").has(token))continue;
                        var profile=control(w,token);if(profile==null){missingControl++;continue;}
                        if(melee&&fields.get("movingShot").getAsInt()!=0&&profile.hasStopDelays())continue;
                        int frames=w.getAsJsonObject("sourceAnimationFrames").get(token).getAsInt();
                        float rate=w.getAsJsonObject("sourceAnimationPlaybackRate").get(token).getAsFloat();
                        if(frames<1||rate<=0)continue;candidates++;
                        String key=profile.model()+":"+profile.action()+":"+profile.animation()+":"+frames+":"+rate;
                        if(!seen.add(key))continue;
                        var server=SourceActionTiming.resolve(profile,frames,rate,true);
                        var draw=profile.hasStopDelays()?server:SourceActionTiming.resolveSampled(profile,frames,rate);
                        assertNotNull(server,key);assertNotNull(draw,key);
                        assertEquals(server.terminalSourceUpdate(),draw.terminalSourceUpdate(),key);
                        assertEquals(server.messages(),draw.messages(),key);
                        assertEquals(server.rates(),draw.rates(),key);
                        assertEquals(server.motions(),draw.motions(),key);
                        assertEquals(frames-1,draw.delayedFrameAtSourceUpdates(draw.terminalSourceUpdate()),key);
                        var clock=new dev.capsulearena.client.animation.SourceActionDrawClock();
                        int late=draw.terminalSourceUpdate()/2;
                        var sample=clock.sample(new dev.capsulearena.client.animation.SourceActionDrawClock.Epoch(path.getFileName().toString(),1,profile.animation()),draw,late,.75f);
                        assertEquals(draw.delayedFrameAtSourceUpdates(late+2.25),sample.frame(),key);
                    }
                }
            }
        }
        assertTrue(candidates>0&&seen.size()>0);
        System.out.println("SINGLE_ACTION_DRAW_CORPUS candidates="+candidates+" unique="+seen.size()+" missingControl="+missingControl);
    }
    @Test void derivedPlanCacheIsBoundedAndEvictionCannotMutateAnActiveCursorPlan() {
        var held = SourceActionTiming.resolveSampled(profile(c(1, 0, 12, 1)), 6, 1);
        var cursor = new SourceOwnerAxisMotionCursor(held);
        for(int i=0;i<600;i++) SourceActionTiming.resolveSampled(
                new SourceActionTiming.Profile("cache-fixture-"+i,"action","ani",List.of()),6,1);
        assertTrue(SourceActionTiming.cachedPlanCount()<=256);
        assertEquals(held.messages(),List.of(new SourceActionTiming.Message(2,1,0,1)));
        cursor.advanceMinecraftTick(); assertEquals(3,cursor.sourceUpdate());
        SourceActionTiming.clearCachedPlans();
        assertEquals(0,SourceActionTiming.cachedPlanCount());
        cursor.advanceMinecraftTick(); assertEquals(6,cursor.sourceUpdate());
    }
    @Test void literalMeleeMovingShotByteCannotVetoItsExistingSingleActionClock() throws Exception {
        var source = new WeaponSourceProfile(
                1,1,0,800,0,0,"","",0,1,0,0,0,1,200,1000,0,0,1,60,100,70,"",
                "","","","","","",0,"","",Map.of(),"",1,"","","",0,0,0,0,"",0,
                List.of(),"not-applicable",ProjectileSubWeaponProfile.UNRESOLVED,"literal-test-profile");
        var w=weapon("10001",0);
        var slot=new WeaponSlot(WeaponType.MELEE,WeaponRank.C,10,3,0,0,5,Map.of("stay1","0632"),
                WeaponHitType.UNKNOWN,WeaponDeliveryKind.MELEE,SpecialAttackFamily.NONE,40001,source)
                .withSourceAnimationFrames(Map.of("stay1",w.getAsJsonObject("sourceAnimationFrames").get("stay1").getAsInt()))
                .withSourceActionControls(Map.of("stay1",control(w,"stay1")));
        assertTrue(slot.supportsSingleActionDelay("stay1"),"697DC0 command2, not ranged movingShot, owns ordinary melee");
        var server=slot.getSourceActionTiming("stay1",1);
        var draw=slot.getSourceSingleActionDrawTiming("stay1",1);
        assertNotNull(server);assertNotNull(draw);
        assertEquals(server.messages(),draw.messages());assertEquals(server.motions(),draw.motions());
        assertEquals(server.terminalSourceUpdate(),draw.terminalSourceUpdate());
        assertNull(slot.getSourceSingleActionDrawTiming("funnel_out",1));
        // Both current forms share the literal final action. With movingShot1,
        // the old ranged-only admission returned null and silently removed the
        // entire live melee cursor: no final contact or owner-axis writes.
        for (String unit : List.of("10233", "10241")) {
            var declared = weapon(unit, 1);
            var controls = control(declared, "stay5");
            assertEquals("6744", controls.model());
            assertEquals("atk02_stay05", controls.action());
            assertTrue(controls.hasStopDelays());
            var stopped = new WeaponSlot(WeaponType.MELEE,WeaponRank.C,10,3,0,0,5,
                    Map.of("stay5","38267"), WeaponHitType.UNKNOWN,WeaponDeliveryKind.MELEE,
                    SpecialAttackFamily.NONE,29007,source)
                    .withSourceAnimationFrames(Map.of("stay5",16))
                    .withSourceActionControls(Map.of("stay5", controls));
            var actual = stopped.getSourceActionTiming("stay5",1.6f);
            assertNotNull(actual, unit + " lost its STOPDELAY melee clock");
            assertEquals(11, actual.motions().size());
            assertEquals(113f, actual.motions().stream().map(SourceActionTiming.Motion::distanceRaw)
                    .reduce(0f,Float::sum));
            assertTrue(actual.messages().stream().anyMatch(m -> m.value()==1 && m.frame()==9));
            assertTrue(actual.delayedRates().contains(0f));
            assertEquals(actual, stopped.getSourceSingleActionDrawTiming("stay5",1.6f));
        }
    }
}
