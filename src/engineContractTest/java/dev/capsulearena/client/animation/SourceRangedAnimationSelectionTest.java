package dev.capsulearena.client.animation;

import dev.capsulearena.content.ContentIdentity;
import com.google.gson.JsonParser;
import com.google.gson.JsonObject;
import dev.capsulearena.data.UnitDefinition;
import dev.capsulearena.movement.MovementState;
import dev.capsulearena.movement.SourceJumpActionRuntime;
import dev.capsulearena.movement.SourceTerrainFlags;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class SourceRangedAnimationSelectionTest {
    @Test void rawUnitSpec131IsPresentNumericAndByteWideRatherThanAZeroDefault() throws Exception {
        var original=JsonParser.parseString(Files.readString(Path.of(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/10001.json")))).getAsJsonObject();
        for(int value:new int[]{0,1,2,255}){
            var json=original.deepCopy();json.getAsJsonObject("movement").getAsJsonObject("sourceProfile")
                    .addProperty("sourceTransformIndexRaw",value);
            var unit=UnitDefinition.fromJson("explicit-131-"+value,json.toString());
            assertNotNull(unit);assertEquals(value,unit.getSourceMovementProfile().sourceTransformIndexRaw());
        }
        for(String literal:new String[]{"null","\"0\"","true","0.5","-1","256","4294967296"}){
            var json=original.deepCopy();json.getAsJsonObject("movement").getAsJsonObject("sourceProfile")
                    .add("sourceTransformIndexRaw",JsonParser.parseString(literal));
            assertNull(UnitDefinition.fromJson("invalid-131-"+literal,json.toString()));
        }
        var absent=original.deepCopy();absent.getAsJsonObject("movement").getAsJsonObject("sourceProfile")
                .remove("sourceTransformIndexRaw");
        assertNull(UnitDefinition.fromJson("missing-131",absent.toString()));
    }
    @Test void currentTableDisagreementsKeepTheirActualByteInsteadOfLegacyFallback() throws Exception {
        for(String id:new String[]{"17016","17054"}){
            var unit=definition(id);assertNotNull(unit);
            assertEquals(1,unit.getSourceMovementProfile().sourceTransformIndexRaw(),
                    "0237 byte is1; legacy0011 byte0 must not substitute");
        }
    }
    private JsonObject unit10058() throws Exception {
        return JsonParser.parseString(Files.readString(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/10058.json")))).getAsJsonObject();
    }
    private java.util.List<String> names(JsonObject unit,int slot) {
        return unit.getAsJsonObject("combat").getAsJsonObject("weaponSlots").getAsJsonObject(String.valueOf(slot))
                .getAsJsonArray("sourceAttackActionNames").asList().stream().map(v->v.getAsString()).toList();
    }
    private UnitDefinition definition(String id) throws Exception {
        return UnitDefinition.fromJson(id,Files.readString(Path.of(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/")+id+".json")));
    }
    @Test void ordinarySelectionRejectsAUnitProjectionPointingAtAnotherValidAni() throws Exception {
        var json=JsonParser.parseString(Files.readString(Path.of(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/10001.json")))).getAsJsonObject();
        json.getAsJsonObject("animations").addProperty("atk02_stay","2930");
        json.getAsJsonObject("runtimeResources").getAsJsonObject("animations")
                .addProperty("atk02_stay",(ContentIdentity.namespace()+":"+ContentIdentity.root()+"/animations/2930.ani"));
        var unit=UnitDefinition.fromJson("10001-wrong-valid-ani",json.toString());
        assertThrows(IllegalStateException.class,()->SourceRangedAnimationSelection.decideOrdinary(
                unit,unit.getCombatWeapon(1),MovementState.WAIT,4,0,0,
                SourceRangedAnimationDecision.D8cContact.UNKNOWN),
                "a valid ANI on another action cannot authorize the selected Common entry");
    }
    @Test void ordinarySelectionRejectsAnIdenticalPathFromAnotherNamespace() throws Exception {
        var json=JsonParser.parseString(Files.readString(Path.of(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/10001.json")))).getAsJsonObject();
        json.getAsJsonObject("runtimeResources").getAsJsonObject("animations")
                .addProperty("atk02_stay",("othermod:"+ContentIdentity.root()+"/animations/2925.ani"));
        var unit=UnitDefinition.fromJson("10001-wrong-namespace",json.toString());
        assertThrows(IllegalStateException.class,()->SourceRangedAnimationSelection.decideOrdinary(
                unit,unit.getCombatWeapon(1),MovementState.WAIT,4,0,0,
                SourceRangedAnimationDecision.D8cContact.UNKNOWN));
    }
    @Test void selected17026CarriesOnePackagedBindingThroughItsActionContextWithoutAuthorizingDelay() throws Exception {
        var unit=definition("17026");
        var decision=SourceRangedAnimationSelection.decideOrdinary(unit,unit.getCombatWeapon(2),
                MovementState.WAIT,0,0,0,SourceRangedAnimationDecision.D8cContact.UNKNOWN);
        var binding=decision.binding();assertNotNull(binding);
        assertEquals("2218",binding.model());assertEquals("atk01_stay03",binding.action());
        assertEquals("11709",binding.animation());assertEquals(6,binding.rawIndex());
        assertEquals(43,binding.inclusiveFrames());
        assertEquals("bf2a67d2d703ca4209cfd1f9bd3e3bf1fc78f735bc90c0000693cce54c133ab8",binding.animationSha256());
        assertTrue(binding.ownsProfile(binding.profile()));
        var context=new dev.capsulearena.combat.AttackFSM.SourceActionContext(binding,22);
        assertSame(binding,context.binding());assertSame(binding.profile(),context.profile());
        assertEquals(43,context.inclusiveFrames());assertEquals(22,context.presentationReleaseFrame());
        assertNull(dev.capsulearena.combat.SourceActionTiming.resolve(context.profile(),context.inclusiveFrames(),2.4f),
                "typed binding proves resource identity, not live dual-slot STOPDELAY ownership");
        var repeated=SourceRangedAnimationSelection.decideOrdinary(unit,unit.getCombatWeapon(2),
                MovementState.WAIT,0,0,0,SourceRangedAnimationDecision.D8cContact.UNKNOWN);
        assertSame(binding,repeated.binding(),"same immutable packaged catalog is reused");
    }
    @Test void canonicalContextRejectsForgedControlsFrameDomainAndDifferentModel() {
        var binding=dev.capsulearena.combat.SourceModelActionCatalog.packagedUnitModel("2218").action("atk01_stay03");
        var equalButNotOwned=new dev.capsulearena.combat.SourceActionTiming.Profile(binding.model(),binding.action(),binding.animation(),binding.profile().controls());
        assertEquals(binding.profile(),equalButNotOwned);
        assertThrows(IllegalArgumentException.class,()->new dev.capsulearena.combat.AttackFSM.SourceActionContext(
                binding.model(),binding.action(),binding.animation(),43,22,equalButNotOwned,binding));
        assertThrows(IllegalArgumentException.class,()->new dev.capsulearena.combat.AttackFSM.SourceActionContext(
                binding.model(),binding.action(),binding.animation(),42,22,binding.profile(),binding));
        assertThrows(IllegalArgumentException.class,()->new dev.capsulearena.combat.AttackFSM.SourceActionContext(
                "0209",binding.action(),binding.animation(),43,22,binding.profile(),binding));
    }
    @Test void v2SlotZeroUsesLiteralAtk01RunAndDashNotAnotherWeaponGroup() throws Exception {
        var unit=unit10058(); var names=names(unit,0);
        var left=SourceRangedAnimationAction.resolve(names,MovementState.RUN,4);
        var right=SourceRangedAnimationAction.resolve(names,MovementState.RUN,3);
        var animations=unit.getAsJsonObject("animations");
        assertEquals("atk01_run_left",left);assertEquals("22424",animations.get(left).getAsString());
        assertEquals("atk01_run_right",right);assertEquals("22425",animations.get(right).getAsString());
        var dash=SourceRangedAnimationAction.resolve(names,MovementState.BOOST_DASH,4);
        assertEquals("atk01_dash_left",dash);assertEquals("22419",animations.get(dash).getAsString());
    }
    @Test void staticScopedAndNonRunStatesDoNotGetFabricatedMovementAttack() throws Exception {
        var json=unit10058();
        assertEquals(0,json.getAsJsonObject("combat").getAsJsonObject("weaponSlots").getAsJsonObject("1").getAsJsonObject("sourceRuntimeFields").get("movingShot").getAsInt());
        var unit=UnitDefinition.fromJson("10058-overlay-scope",json.toString());
        assertEquals(SourceRangedAnimationDecision.Disposition.NOT_APPLICABLE,
                SourceRangedAnimationSelection.decideMovingOverlay(
                        unit,unit.getCombatWeapon(1),MovementState.RUN,4).disposition());
        var staticStanding=SourceRangedAnimationSelection.decideOrdinary(
                unit,unit.getCombatWeapon(1),MovementState.WAIT,4,0,0,
                SourceRangedAnimationDecision.D8cContact.UNKNOWN);
        assertEquals(SourceRangedAnimationDecision.Disposition.PLAY,
                staticStanding.disposition());
        assertEquals("atk04_stay",staticStanding.action());
        assertEquals(2,staticStanding.commandType());
        assertEquals(SourceRangedAnimationDecision.B39WriterPolicy.SET_ZERO,
                staticStanding.b39WriterPolicy());
        for(var state:new MovementState[]{MovementState.WAIT,MovementState.BOOST_START,MovementState.BOOST_END})
            assertEquals(SourceRangedAnimationDecision.Disposition.NOT_APPLICABLE,
                    SourceRangedAnimationSelection.decideMovingOverlay(
                            unit,unit.getCombatWeapon(0),state,4).disposition());
        assertEquals(SourceRangedAnimationDecision.Disposition.NOT_APPLICABLE,
                SourceRangedAnimationSelection.decideMovingOverlay(
                        unit,unit.getCombatWeapon(0),MovementState.RUN,0).disposition());
    }
    @Test void sourceDiagonalGroupsPreserveTheirForwardBackwardDirection() {
        var names=java.util.List.of("atk04_stay","atk04_run","atk04_dash");
        for(int direction:new int[]{1,5,7})assertEquals("atk04_run_forward",SourceRangedAnimationAction.resolve(names,MovementState.RUN,direction));
        for(int direction:new int[]{2,6,8})assertEquals("atk04_dash_backward",SourceRangedAnimationAction.resolve(names,MovementState.BOOST_DASH,direction));
    }

    @Test void completeSelectionMatchesAllRetainedOriginalRangeInitRows() throws Exception {
        // Replay the independent, immutable 1152-row native result, not a second
        // Java implementation of the expected branch. No original process starts.
        // Exact retained native rows, LF-normalized as a repository-owned test
        // resource. Original CRLF artifact SHA is 460862dc2c8f1da7c8548e4ee289ad000a321bdafd6b0254cf59df9e72fb62b4.
        byte[] csv;
        try(var stream=getClass().getResourceAsStream(("/"+ContentIdentity.namespace()+"/ranged-init-selection.csv"))){
            assertNotNull(stream);csv=stream.readAllBytes();
        }
        assertEquals("233ee1c2be93b1a5a77019863ee0d7bdbd8e7e66c0dff4f08f01b598179e3871",
                java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(csv)));
        int count=0;
        for(String line:new String(csv,java.nio.charset.StandardCharsets.UTF_8).lines().toList()) {
            String[] row=line.split(",",-1);if(!row[0].equals("init"))continue;
            var request=SourceRangedAnimationAction.select(
                    java.util.List.of("atk01_stay","atk01_run","atk01_dash"),
                    row[8].equals("1")?"atk01_jump":"",row[1].equals("1"),
                    row[2].equals("1"),row[3].equals("1"),row[4].equals("1"),
                    row[5].equals("1"),row[6].equals("1"),Integer.parseInt(row[7]));
            assertEquals(row[9],request.action(),line);
            assertEquals(Integer.parseInt(row[10]),request.commandType(),line);count++;
        }
        assertEquals(1152,count);
    }

    @Test void ordinaryMachineJumpUsesLiteralWeapon19cAndNotStandingRifle() throws Exception {
        var unit=JsonParser.parseString(Files.readString(Path.of(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/10001.json")))).getAsJsonObject();
        var weapon=unit.getAsJsonObject("combat").getAsJsonObject("weaponSlots").getAsJsonObject("1");
        assertEquals(41002,weapon.get("sourceWeaponId").getAsInt());
        var request=SourceRangedAnimationAction.select(names(unit,1),weapon.getAsJsonObject("sourceRuntimeFields")
                .get("meleeTrackingStartAction").getAsString(),true,false,false,true,false,true,4);
        assertEquals("atk02_jump",request.action());assertEquals(2,request.commandType());
        assertEquals("2930",unit.getAsJsonObject("animations").get(request.action()).getAsString());
        assertEquals("2925",weapon.getAsJsonObject("animations").get("range_fire").getAsString());
    }

    @Test void movingShotEmptyJumpRemainsExplicitLookupMissButNonmovingFallsBack() {
        var names=java.util.List.of("atk01_stay","atk01_run","atk01_dash");
        assertEquals(new SourceRangedAnimationAction.Request("",2),SourceRangedAnimationAction.select(
                names,"",true,false,false,true,false,true,1));
        assertEquals(new SourceRangedAnimationAction.Request("atk01_stay",2),SourceRangedAnimationAction.select(
                names,"",false,false,false,true,false,true,1));
    }

    @Test void ordinaryDecisionPreservesLiteralPlayAndB39Writer() throws Exception {
        var unit=definition("10001");var weapon=unit.getCombatWeapon(1);
        var standing=SourceRangedAnimationSelection.decideOrdinary(unit,weapon,
                MovementState.WAIT,4,0,0,
                SourceRangedAnimationDecision.D8cContact.UNKNOWN);
        assertEquals(SourceRangedAnimationDecision.Disposition.PLAY,standing.disposition());
        assertEquals("atk02_stay",standing.action());
        assertEquals(3,standing.commandType());
        assertEquals(SourceRangedAnimationDecision.B39WriterPolicy.PRESERVE_EXISTING,
                standing.b39WriterPolicy());

        var decision=SourceRangedAnimationSelection.decideOrdinary(unit,weapon,
                MovementState.WAIT,4,SourceJumpActionRuntime.JUMP,0,
                SourceRangedAnimationDecision.D8cContact.UNKNOWN);
        assertEquals(SourceRangedAnimationDecision.Disposition.PLAY,decision.disposition());
        assertEquals("atk02_jump",decision.action());
        assertEquals(2,decision.commandType());
        assertEquals(SourceRangedAnimationDecision.B39WriterPolicy.SET_ZERO,
                decision.b39WriterPolicy());
        assertNotNull(decision.animation());
        assertEquals(decision.selectionOrNull(),
                SourceRangedAnimationSelection.resolve(unit,weapon,MovementState.WAIT,4,
                        SourceJumpActionRuntime.JUMP,0));
    }

    @Test void literalLookupMissRetainsActionCommandAndRawPolicy() throws Exception {
        var json=JsonParser.parseString(Files.readString(Path.of(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/10001.json")))).getAsJsonObject();
        json.getAsJsonObject("animations").remove("atk02_jump");
        json.getAsJsonObject("runtimeResources").getAsJsonObject("animations").remove("atk02_jump");
        var unit=UnitDefinition.fromJson("10001-missing-jump",json.toString());
        assertNull(unit.getRuntimeResource("animation.atk02_jump"),"both literal resource carriers must be absent in the missing-action fixture");
        var decision=SourceRangedAnimationSelection.decideOrdinary(unit,unit.getCombatWeapon(1),
                MovementState.WAIT,4,SourceJumpActionRuntime.JUMP,0,
                SourceRangedAnimationDecision.D8cContact.UNKNOWN);
        assertEquals(SourceRangedAnimationDecision.Disposition.LOOKUP_MISS_RETAIN_RAW,
                decision.disposition());
        assertEquals("atk02_jump",decision.action());
        assertEquals(2,decision.commandType());
        assertEquals(SourceRangedAnimationDecision.B39WriterPolicy.SET_ZERO,
                decision.b39WriterPolicy());
        assertNull(decision.animation());
        assertNull(decision.selectionOrNull());

        var emptyJson=unit10058();
        emptyJson.getAsJsonObject("combat").getAsJsonObject("weaponSlots")
                .getAsJsonObject("0").getAsJsonObject("sourceRuntimeFields")
                .addProperty("meleeTrackingStartAction","");
        var emptyUnit=UnitDefinition.fromJson("10058-empty-jump",emptyJson.toString());
        var empty=SourceRangedAnimationSelection.decideOrdinary(emptyUnit,
                emptyUnit.getCombatWeapon(0),MovementState.WAIT,4,
                SourceJumpActionRuntime.JUMP,0,
                SourceRangedAnimationDecision.D8cContact.UNKNOWN);
        assertEquals(SourceRangedAnimationDecision.Disposition.LOOKUP_MISS_RETAIN_RAW,
                empty.disposition());
        assertEquals("",empty.action());assertEquals(2,empty.commandType());
    }

    @Test void flightRunJumpRequiresD8cWithoutCollapsingUnknownIntoMiss() throws Exception {
        var unit=definition("10001");var weapon=unit.getCombatWeapon(1);
        var unknown=SourceRangedAnimationSelection.decideOrdinary(unit,weapon,
                MovementState.RUN,4,SourceJumpActionRuntime.JUMP,SourceTerrainFlags.FLIGHT,
                SourceRangedAnimationDecision.D8cContact.UNKNOWN);
        assertEquals(SourceRangedAnimationDecision.Disposition.UNSUPPORTED_D8C,
                unknown.disposition());
        assertEquals("",unknown.action());assertEquals(0,unknown.commandType());
        assertEquals(SourceRangedAnimationDecision.B39WriterPolicy.UNRESOLVED_D8C,
                unknown.b39WriterPolicy());

        var noContact=SourceRangedAnimationSelection.decideOrdinary(unit,weapon,
                MovementState.RUN,4,SourceJumpActionRuntime.JUMP,SourceTerrainFlags.FLIGHT,
                SourceRangedAnimationDecision.D8cContact.NO_CONTACT);
        assertEquals(SourceRangedAnimationDecision.Disposition.PLAY,noContact.disposition());
        assertEquals("atk02_run_left",noContact.action());assertEquals(3,noContact.commandType());
        assertEquals(SourceRangedAnimationDecision.B39WriterPolicy.PRESERVE_EXISTING,
                noContact.b39WriterPolicy());

        var contact=SourceRangedAnimationSelection.decideOrdinary(unit,weapon,
                MovementState.RUN,4,SourceJumpActionRuntime.JUMP,SourceTerrainFlags.FLIGHT,
                SourceRangedAnimationDecision.D8cContact.CONTACT);
        assertEquals(SourceRangedAnimationDecision.Disposition.PLAY,contact.disposition());
        assertEquals("atk02_jump",contact.action());assertEquals(2,contact.commandType());
        assertEquals(SourceRangedAnimationDecision.B39WriterPolicy.SET_ZERO,
                contact.b39WriterPolicy());
    }

    @Test void boostWriterIsOneAndNonApplicableDoesNotInventStanding() throws Exception {
        var unit=definition("10001");var weapon=unit.getCombatWeapon(1);
        var boost=SourceRangedAnimationSelection.decideOrdinary(unit,weapon,
                MovementState.BOOST_DASH,4,SourceJumpActionRuntime.JUMP,
                SourceTerrainFlags.FLIGHT,SourceRangedAnimationDecision.D8cContact.UNKNOWN);
        assertEquals(SourceRangedAnimationDecision.Disposition.PLAY,boost.disposition());
        assertEquals("atk02_dash_left",boost.action());assertEquals(3,boost.commandType());
        assertEquals(SourceRangedAnimationDecision.B39WriterPolicy.SET_ONE,
                boost.b39WriterPolicy());

        var notApplicable=SourceRangedAnimationSelection.decideMovingOverlay(
                unit,weapon,MovementState.WAIT,4);
        assertEquals(SourceRangedAnimationDecision.Disposition.NOT_APPLICABLE,
                notApplicable.disposition());
        assertNull(notApplicable.selectionOrNull());
        assertNull(SourceRangedAnimationSelection.resolve(unit,weapon,MovementState.WAIT,4));

        var melee=SourceRangedAnimationSelection.decideOrdinary(unit,unit.getCombatWeapon(0),
                MovementState.WAIT,4,0,0,
                SourceRangedAnimationDecision.D8cContact.UNKNOWN);
        assertEquals(SourceRangedAnimationDecision.Disposition.NOT_APPLICABLE,
                melee.disposition());
        assertEquals(SourceRangedAnimationDecision.B39WriterPolicy.NOT_APPLICABLE,
                melee.b39WriterPolicy());
    }
}
