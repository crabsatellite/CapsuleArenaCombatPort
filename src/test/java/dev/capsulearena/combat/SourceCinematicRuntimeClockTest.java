package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import dev.capsulearena.client.camera.SourceSpecialCameraRegistry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Minecraft selected-action adapter coverage, not native whole-model parity. */
class SourceCinematicRuntimeClockTest {
    private static final Path UNITS=Path.of(
            ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units"));

    @Test
    void unit17018UsesOneExactSourceUpdateClockForCallbackAndMessage()
            throws Exception {
        var fixture=fixture("17018");
        var runtime=fixture.slot().getSourceCinematicTimeline(10);

        assertNotNull(runtime);
        assertEquals(List.of(60,80,88,2,179),
                runtime.actionSourceUpdates());
        assertEquals(List.of(20,27,30,1,60),runtime.actionTicks20());
        assertEquals(List.of(30,90,170,258,260),
                runtime.actions().stream()
                        .map(SourceCinematicTimeline.ActionStart::sourceUpdate)
                        .toList());
        assertEquals(10,runtime.initialRemainingTicks20());
        assertEquals(30,runtime.firstActionUpdate(),
                "the initial 30 source updates remain the packet/preparation adapter");
        assertEquals(439,runtime.finalAnimationEndUpdate());
        assertEquals(454,runtime.terminalUpdate());

        assertEquals(runtime,SourceCinematicTimeline
                .resolveMinecraftSelectedActionUpdates(
                        fixture.gate(),fixture.animations(),fixture.frames(),
                        fixture.rates(),fixture.controls(),10));
        var messages=SourceCinematicTerminalMessage
                .minecraftSingleActionAdapter(
                        runtime,fixture.slot(),fixture.model());
        assertTrue(messages.supported(),String.valueOf(messages.unsupported()));
        assertEquals(List.of(437),messages.events().stream()
                .map(SourceCinematicTerminalMessage.Event::sourceUpdate)
                .toList());
        assertTrue(437<runtime.finalAnimationEndUpdate());
        assertTrue(runtime.finalAnimationEndUpdate()<runtime.terminalUpdate());

        var legacy=SourceCinematicTimeline.resolve(
                fixture.gate(),nominalTicks(fixture),10);
        assertNotNull(legacy);
        assertEquals(List.of(102,81,90,3,162),
                legacy.actionSourceUpdates(),
                "the public tick20 oracle remains quantized by construction");
        assertEquals(List.of(30,132,213,303,306),
                legacy.actions().stream()
                        .map(SourceCinematicTimeline.ActionStart::sourceUpdate)
                        .toList());
        assertEquals(468,legacy.finalAnimationEndUpdate());
        assertEquals(483,legacy.terminalUpdate());
    }

    @Test
    void stopDelayUsesOnlyTheNamedMinecraftSelectedActionAdapter()
            throws Exception {
        var fixture=fixture("10002");
        var runtime=fixture.slot().getSourceCinematicTimeline(0);

        assertNotNull(runtime);
        var adapted=SourceCinematicTerminalMessage
                .minecraftSingleActionAdapter(
                        runtime,fixture.slot(),fixture.model());
        assertTrue(adapted.supported(),String.valueOf(adapted.unsupported()));
        assertEquals(1,adapted.events().size());
        assertTrue(adapted.events().getFirst().sourceUpdate()
                <runtime.finalAnimationEndUpdate());
        assertTrue(runtime.finalAnimationEndUpdate()<runtime.terminalUpdate());
        var strict=SourceCinematicTerminalMessage.resolve(
                runtime,fixture.slot());
        assertFalse(strict.supported());
        assertEquals(
                SourceCinematicTerminalMessage.Reason
                        .UNSUPPORTED_STOP_DELAY_CLOCK,
                strict.unsupported().reason(),
                "the runtime adapter does not claim native whole-model ownership");
    }

    @Test
    void unionCarrierAliasesKeepExactIdentityAndAmbiguityStillFailsClosed()
            throws Exception {
        Map<String,Map<String,String>> aliases=Map.of(
                "union-atad-59012",Map.of(
                        "atk0_stay01","45038","atk0_stay02","45039",
                        "atk0_stay03","45040","atk0_stay04","45041",
                        "atk0_stay05","45042","atk0_stay06","45043",
                        "atk0_stay07","45044","atk0_stay08","45045",
                        "atk0_stay09","45046"),
                "tw20120113_3174",Map.of(
                        "atk0_stay07","tw20120113_18127","atk0_stay08","tw20120113_18128",
                        "atk0_stay09","tw20120113_18129"));
        for(var model:aliases.entrySet())for(var identity:model.getValue().entrySet()){
            var profile=SourceActionControlRegistry.cinematicLiteral(
                    model.getKey(),identity.getKey(),identity.getValue());
            assertNotNull(profile,model.getKey()+":"+identity.getKey());
            assertEquals(model.getKey(),profile.model());
            assertEquals(identity.getKey(),profile.action());
            assertEquals(identity.getValue(),profile.animation());
            assertNull(SourceActionControlRegistry.cinematicLiteral(
                    model.getKey(),identity.getKey(),
                    identity.getValue()+"_wrong"));
        }
        assertTrue(SourceActionControlRegistry.cinematicLiteral(
                "union-atad-59012","atk0_stay05","45042")
                .controls().isEmpty());
        assertTrue(SourceActionControlRegistry.cinematicLiteral(
                "tw20120113_3174","atk0_stay08","tw20120113_18128")
                .controls().isEmpty());
        assertNull(SourceActionControlRegistry.get(
                "union-atad-59012","atk0_stay05","45042"));
        assertNull(SourceActionControlRegistry.get(
                "tw20120113_3174","atk0_stay08","tw20120113_18128"));
        assertNull(SourceActionControlRegistry.cinematicLiteral(
                "union-atad-56227","atk0_stay08","18128"),
                "retired semantic carrier cannot replace the qualified historical body");
        for(String unit:List.of("10205","10206","20014"))
            assertNotNull(fixture(unit).slot()
                    .getSourceCinematicTimeline(0),unit);

        var gate=new SourceScriptAnimationGate("ambiguous-fixture","fixture",
                List.of(
                        new SourceScriptAnimationGate.Action(
                                0,10,"seed_a","seed1"),
                        new SourceScriptAnimationGate.Action(
                                1,20,"seed_b","seed2"),
                        new SourceScriptAnimationGate.Action(
                                2,30,"atk0_dash03","target")));
        var animations=Map.of(
                "seed1","seed_ani_1",
                "seed2","seed_ani_2",
                "target","2939");
        var controls=Map.of(
                "seed1",new SourceActionTiming.Profile(
                        "0003","seed_a","seed_ani_1",List.of()),
                "seed2",new SourceActionTiming.Profile(
                        "1227","seed_b","seed_ani_2",List.of()));
        var ambiguous=assertThrows(IllegalStateException.class,
                ()->SourceCinematicTimeline
                        .resolveMinecraftSelectedActionProfiles(
                                gate,animations,controls));
        assertTrue(ambiguous.getMessage().contains(
                "matchingModels=[0003, 1227]"));

        var missingGate=new SourceScriptAnimationGate(
                "missing-fixture","fixture",
                List.of(
                        new SourceScriptAnimationGate.Action(
                                0,10,"seed_a","seed"),
                        new SourceScriptAnimationGate.Action(
                                1,20,"not_a_real_action","missing")));
        var missing=assertThrows(IllegalStateException.class,
                ()->SourceCinematicTimeline
                        .resolveMinecraftSelectedActionProfiles(
                                missingGate,
                                Map.of("seed","seed_ani",
                                        "missing","not_a_real_ani"),
                                Map.of("seed",new SourceActionTiming.Profile(
                                        "0003","seed_a","seed_ani",
                                        List.of()))));
        assertAll(
                ()->assertTrue(missing.getMessage().contains(
                        "function=missing-fixture")),
                ()->assertTrue(missing.getMessage().contains(
                        "token=missing")),
                ()->assertTrue(missing.getMessage().contains(
                        "action=not_a_real_action")),
                ()->assertTrue(missing.getMessage().contains(
                        "ANI=not_a_real_ani")),
                ()->assertTrue(missing.getMessage().contains(
                        "attributedModels=[0003]")));
    }

    @Test
    void bothProductionGettersNameTheSameExactRuntimeEntryPointInSource()
            throws Exception {
        String weaponSlot=Files.readString(Path.of(
                "src/main/java/dev/capsulearena/combat/WeaponSlot.java"))
                .replaceAll("\\s+","");
        String unitDefinition=Files.readString(Path.of(
                "src/main/java/dev/capsulearena/data/UnitDefinition.java"))
                .replaceAll("\\s+","");
        assertTrue(weaponSlot.contains(
                "returnSourceCinematicTimeline.resolveMinecraftSelectedActionUpdates("
                        +"sourceScriptAnimationGate,animations,sourceAnimationFrames,"
                        +"sourceAnimationPlaybackRates,sourceActionControls,"
                        +"initialRemainingTicks);"));
        assertTrue(unitDefinition.contains(
                "returndev.capsulearena.combat.SourceCinematicTimeline."
                        +"resolveMinecraftSelectedActionUpdates("
                        +"sourceScriptAnimationGate,animations,sourceAnimationFrames,"
                        +"sourceAnimationPlaybackRates,sourceActionControls,"
                        +"initialRemainingTicks);"));
    }

    @Test
    void corpusReportsExactOrdinaryLiteralStopDelayAndOpenDomains()
            throws Exception {
        int exactPrograms=0,supportedForms=0,ordinaryRows=0,literalRows=0;
        int stopDelayForms=0,stopDelayRows=0;
        int declaredOrdinaryRows=0,declaredLiteralRows=0;
        Map<String,List<Integer>> excludedRows=new LinkedHashMap<>();
        List<String> noPreparation=new ArrayList<>();
        List<String> openCarrier=new ArrayList<>();
        try(var files=Files.list(UNITS)) {
            for(var path:files.filter(p->p.toString().endsWith(".json"))
                    .sorted().toList()) {
                String unit=path.getFileName().toString()
                        .replace(".json","");
                String json=Files.readString(path);
                JsonObject root=JsonParser.parseString(json).getAsJsonObject();
                if(!root.has("combat"))continue;
                var slots=root.getAsJsonObject("combat")
                        .getAsJsonObject("weaponSlots");
                if(slots==null||!slots.has("3"))continue;
                var raw=slots.getAsJsonObject("3");
                var gate=SourceScriptAnimationGate.fromWeapon(raw);
                if(!gate.declared()
                        ||SourceSpecialCameraRegistry.runtimeProgram(-1,gate)
                                ==null)continue;
                exactPrograms++;
                var fixture=fixture(unit,json);
                int boundRows=0;
                for(var action:gate.actions())
                    if(fixture.controls().containsKey(action.token()))boundRows++;
                int unboundRows=gate.actions().size()-boundRows;
                declaredOrdinaryRows+=boundRows;
                declaredLiteralRows+=unboundRows;
                SourceCinematicTimeline timeline;
                try {
                    timeline=fixture.slot().getSourceCinematicTimeline(0);
                } catch(IllegalStateException error) {
                    openCarrier.add(unit);
                    excludedRows.put(unit,List.of(boundRows,unboundRows));
                    assertTrue(error.getMessage().contains(
                            "exact cinematic selected-action clock unavailable"),
                            unit+": "+error.getMessage());
                    continue;
                }
                if(timeline==null) {
                    noPreparation.add(unit);
                    excludedRows.put(unit,List.of(boundRows,unboundRows));
                    continue;
                }
                supportedForms++;
                var profiles=SourceCinematicTimeline
                        .resolveMinecraftSelectedActionProfiles(
                                gate,fixture.animations(),
                                fixture.controls());
                boolean formHasStopDelay=false;
                for(int i=0;i<gate.actions().size();i++) {
                    String token=gate.actions().get(i).token();
                    if(fixture.controls().containsKey(token))
                        ordinaryRows++;
                    else literalRows++;
                    if(profiles.get(i).hasStopDelays()) {
                        stopDelayRows++;
                        formHasStopDelay=true;
                    }
                }
                if(formHasStopDelay)stopDelayForms++;
            }
        }
        System.out.printf(
                "CINEMATIC_RUNTIME_CLOCK exactPrograms=%d supported=%d "
                        +"ordinaryRows=%d cinematicLiteralRows=%d "
                        +"stopDelayForms=%d stopDelayRows=%d "
                        +"noPreparation=%s openCarrier=%s "
                        +"declaredOrdinaryRows=%d declaredUnboundRows=%d "
                        +"excludedRows=%s%n",
                exactPrograms,supportedForms,ordinaryRows,literalRows,
                stopDelayForms,stopDelayRows,noPreparation,openCarrier,
                declaredOrdinaryRows,declaredLiteralRows,excludedRows);
        assertEquals(868,exactPrograms);
        assertEquals(867,supportedForms);
        // Supported schedules only: the no-preparation form below is not a
        // valid runtime plan. Independently censused from the exact
        // model/action/ANI index, not nominal timeline rows or action names.
        // Literal historical body selection moves one 12027 corpus row
        // into its real model's ordinary control vocabulary, not an extra action.
        assertEquals(4061,ordinaryRows);
        assertEquals(1338,literalRows);
        assertEquals(4064,declaredOrdinaryRows);
        assertEquals(1341,declaredLiteralRows);
        assertEquals(Map.of(
                "20016",List.of(3,3)),excludedRows);
        assertEquals(declaredOrdinaryRows,ordinaryRows
                +excludedRows.values().stream().mapToInt(r->r.getFirst()).sum());
        assertEquals(declaredLiteralRows,literalRows
                +excludedRows.values().stream().mapToInt(r->r.getLast()).sum());
        assertEquals(70,stopDelayForms);
        assertEquals(113,stopDelayRows);
        assertEquals(List.of("20016"),noPreparation);
        assertTrue(openCarrier.isEmpty());
    }

    /** 10205's sp_melee_script5 is its carrier's atk0_stay05, which has no self controls. The
     * executed timeline resolves it among the gate's bound carriers; the terminal message must
     * use the same profile, or the cinematic final is refused and lands no damage. */
    @Test
    void emptyControlCarrierScriptActionKeepsTheCinematicFinal() throws Exception {
        var fixture=fixture("10205");
        assertNull(fixture.slot().getSourceActionControl("sp_melee_script5"),
                "fixture: the carrier action has no bound control profile");
        var profile=fixture.slot().getSourceCinematicActionProfile("sp_melee_script5");
        assertNotNull(profile);
        assertEquals("union-atad-59012",profile.model());
        assertEquals("atk0_stay05",profile.action());
        assertEquals("45042",profile.animation());
        assertTrue(profile.controls().isEmpty());
        assertEquals(fixture.slot().getSourceActionControl("sp_melee_script4"),
                fixture.slot().getSourceCinematicActionProfile("sp_melee_script4"),
                "a bound profile is returned unchanged");
        var runtime=fixture.slot().getSourceCinematicTimeline(0);
        assertNotNull(runtime);
        var messages=SourceCinematicTerminalMessage.minecraftSingleActionAdapter(
                runtime,fixture.slot(),fixture.model());
        assertTrue(messages.supported(),String.valueOf(messages.unsupported()));
    }

    private record Fixture(String model,SourceScriptAnimationGate gate,
                           Map<String,String> animations,
                           Map<String,Integer> frames,
                           Map<String,Float> rates,
                           Map<String,SourceActionTiming.Profile> controls,
                           WeaponSlot slot) {
    }

    private static Fixture fixture(String unit)throws Exception {
        return fixture(unit,Files.readString(UNITS.resolve(unit+".json")));
    }

    private static Fixture fixture(String unit,String json) {
        JsonObject root=JsonParser.parseString(json).getAsJsonObject();
        JsonObject weapon=root.getAsJsonObject("combat")
                .getAsJsonObject("weaponSlots").getAsJsonObject("3");
        var gate=SourceScriptAnimationGate.fromWeapon(weapon);
        var animations=strings(weapon.getAsJsonObject("animations"));
        var frames=integers(
                weapon.getAsJsonObject("sourceAnimationFrames"));
        var rates=floats(
                weapon.getAsJsonObject("sourceAnimationPlaybackRate"));
        Map<String,SourceActionTiming.Profile> controls=
                new LinkedHashMap<>();
        JsonObject timelines=weapon.getAsJsonObject(
                "sourceActionTimeline");
        for(var action:gate.actions()) {
            JsonObject carrier=timelines.getAsJsonObject(action.token());
            if(carrier==null)continue;
            String model=carrier.get("timelineId").getAsString()
                    .split(":",2)[0];
            var profile=SourceActionControlRegistry.get(
                    model,carrier.get("bindingObsAction").getAsString(),
                    animations.get(action.token()));
            if(profile!=null)controls.put(action.token(),profile);
        }
        var slot=new WeaponSlot(
                WeaponType.RANGE,WeaponRank.C,1,1,0,1,1,animations)
                .withSourceAnimationFrames(frames)
                .withSourceAnimationPlaybackRates(rates)
                .withSourceActionControls(controls)
                .withSourceScriptAnimationGate(gate);
        return new Fixture(root.get("model").getAsString(),gate,
                Map.copyOf(animations),Map.copyOf(frames),
                Map.copyOf(rates),Map.copyOf(controls),slot);
    }

    private static Map<String,String> strings(JsonObject object) {
        Map<String,String> result=new LinkedHashMap<>();
        object.entrySet().forEach(entry->result.put(
                entry.getKey(),entry.getValue().getAsString()));
        return result;
    }

    private static Map<String,Integer> integers(JsonObject object) {
        Map<String,Integer> result=new LinkedHashMap<>();
        object.entrySet().forEach(entry->result.put(
                entry.getKey(),entry.getValue().getAsInt()));
        return result;
    }

    private static Map<String,Float> floats(JsonObject object) {
        Map<String,Float> result=new LinkedHashMap<>();
        object.entrySet().forEach(entry->result.put(
                entry.getKey(),entry.getValue().getAsFloat()));
        return result;
    }

    private static List<Integer> nominalTicks(Fixture fixture) {
        return fixture.gate().actions().stream().map(action->
                ArenaTimebase.inclusiveAnimationFramesToMinecraftTicks(
                        fixture.frames().get(action.token()),
                        fixture.rates().get(action.token()))).toList();
    }
}
