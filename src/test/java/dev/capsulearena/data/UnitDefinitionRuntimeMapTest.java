package dev.capsulearena.data;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.testsupport.OriginalNames;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class UnitDefinitionRuntimeMapTest {

    private static final Path ROOT = Path.of("").toAbsolutePath();

    private static JsonObject artifact(Path path) throws IOException {
        return JsonParser.parseString(Files.readString(path)).getAsJsonObject();
    }
    private record Body(String model,Map<String,String> animations,String item,String sha) {}

    /** Cheap cross-artifact identity gate, deliberately not gameplay evidence. */
    @Test void generatedBodyDependentsCannotRetainAnEarlierModelOrAnimation() throws Exception {
        Path assets=ROOT.resolve(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()));
        // Keep only small identity summaries, never1111 complete combat JSON
        // trees. The normal bounded test heap is part of this gate's contract.
        Map<String,Body> units=new HashMap<>();
        try(var paths=Files.list(assets.resolve("units"))){
            for(var path:paths.filter(p->p.toString().endsWith(".json")).toList()){
                String id=path.getFileName().toString().replace(".json","");var unit=artifact(path);
                Map<String,String> animations=new HashMap<>();
                unit.getAsJsonObject("animations").entrySet().forEach(e->animations.put(e.getKey(),e.getValue().getAsString()));
                units.put(id,new Body(unit.get("model").getAsString(),Map.copyOf(animations),
                        unit.getAsJsonObject("movement").getAsJsonObject("itemUse").get("animationId").getAsString(),
                        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)))));
            }
        }
        assertEquals(1111,units.size());
        for(String file:new String[]{"item_action_timing","jump_action_timing","weapon_selection"}){
            var profiles=artifact(assets.resolve("runtime/"+file+".json")).getAsJsonObject("profiles");
            assertEquals(units.keySet(),profiles.keySet(),file+" must cover exact live unit identities");
            for(var entry:profiles.entrySet()){
                var unit=units.get(entry.getKey());var profile=entry.getValue().getAsJsonObject();
                String action=file.equals("weapon_selection")?"swap01":"jump_01";
                String expected;
                if(file.equals("item_action_timing"))
                    expected=unit.item();
                else expected=unit.animations().getOrDefault(action,"");
                if(profile.has("model"))assertEquals(unit.model(),profile.get("model").getAsString(),file+":"+entry.getKey());
                assertEquals(expected,profile.get("animation").getAsString(),file+":"+entry.getKey()+" stale ANI");
            }
        }
        var transforms=artifact(assets.resolve("runtime/transform_action_timing.json")).getAsJsonObject("profiles");
        for(var entry:transforms.entrySet()){
            var profile=entry.getValue().getAsJsonObject();String carrier=profile.get("carrier").getAsString();
            var body=units.get(carrier);assertNotNull(body,entry.getKey());String action=profile.get("action").getAsString();
            assertEquals(body.model(),profile.get("model").getAsString(),entry.getKey()+" stale body");
            assertTrue(body.animations().containsKey(action),entry.getKey()+" fabricated transform action");
            assertEquals(body.animations().get(action),profile.get("animation").getAsString(),entry.getKey());
        }
        var nodePrograms=artifact(assets.resolve("runtime/weapon_node_scripts.json")).getAsJsonObject("profiles");
        for(var entry:nodePrograms.entrySet()){
            var profile=entry.getValue().getAsJsonObject();String form=profile.get("form").getAsString();
            assertEquals(units.get(form).model(),profile.get("model").getAsString(),entry.getKey());
            assertEquals(units.get(form).sha(),profile.get("unitSha256").getAsString(),entry.getKey()+" stale source binding");
        }
    }

    @Test
    void unitDefinitionDeclaresGeneratedRuntimeMapParser() throws IOException {
        String source = Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/data/UnitDefinition.java"));

        assertTrue(source.contains("getRuntimeResources"));
        assertTrue(source.contains("parseRuntimeResources"));
        assertTrue(source.contains("getMovementRuntime"));
        assertTrue(source.contains("getCombatWeapons"));
        assertTrue(source.contains("getCombatStaggerThreshold"));
        assertTrue(source.contains("getHitType"));
        assertTrue(source.contains("sourceHitTypeRaw"));
        assertTrue(source.contains("getTransformation"));
        assertTrue(source.contains("parseTransformation"));
        assertTrue(source.contains("parseCombatWeapons"));
        assertTrue(source.contains("sourceAnimationPlaybackRates"));
        assertTrue(source.contains("parseFloatMap"));
        assertTrue(source.contains("collisionRadiusRaw"));
        assertTrue(source.contains("meleeCollisionNodeNames"));
        assertTrue(source.contains("parseCombatStaggerThreshold"));
        assertTrue(source.contains("getEffectResource"));
        assertTrue(source.contains("getSoundEvent"));
        assertTrue(source.contains("isSourceSwordLightNode"));
        assertTrue(source.contains("parseSourceSwordLightNodes"));
        assertTrue(source.contains(
                "parseSourceScriptPostSequenceHoldTicks20"));
        assertTrue(source.contains("they are not original parity evidence"));
        assertTrue(source.contains("defaultValue"));
        assertFalse(source.contains("mid-tier C-rank unit"));
        assertFalse(source.contains("String fallback"));
        assertFalse(source.contains("int fallback"));
        assertFalse(source.contains("float fallback"));
    }

    @Test
    void defaultUnitCarriesGeneratedRuntimeMovementEffectsAndSounds() throws IOException {
        String json = Files.readString(ROOT.resolve(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/10001.json")));

        assertTrue(json.contains("\"runtimeResources\""));
        assertTrue(json.contains("\"movement\""));
        assertTrue(json.contains("\"combat\""));
        assertTrue(json.contains("\"weaponSlots\""));
        assertTrue(json.contains("\"staggerThreshold\""));
        assertTrue(json.contains("\"effects\""));
        assertTrue(json.contains("\"sounds\""));
        assertTrue(json.contains("\"vfxRuntime\""));
        assertTrue(json.contains("\"swordLightNodes\""));
        assertTrue(json.contains(
                "source-stopped-construction-persistent-cunit-ordinal-bank-explicit-controls-only"));
        assertTrue(json.contains("successful-visited-ordinal-starts-stopped"));
        assertTrue(json.contains("one-persistent-cunit-ten-ordinal-bank-not-per-form"));
        assertTrue(json.contains("all-authenticated-Global-resources-not-only-primary-node-subset"));
        assertTrue(json.contains("\"atk01_dash01\": \"0630\""));
        assertTrue(json.contains(("\"atk01_dash01\": \""+ContentIdentity.namespace()+":"+ContentIdentity.root()+"/animations/0630.ani\"")));
        // the runtime-map generator the content names (scripts/<name>, 34 characters)
        assertTrue(OriginalNames.containsName(json,"scripts/",34,"960ab8a6d41f86db531e54c747aa9aa49ac96ee3b51c83785c3a539a56868697",""));
        assertTrue(json.contains((ContentIdentity.namespace()+":"+ContentIdentity.root()+"/animations/0618.ani")));
        assertTrue(json.contains((ContentIdentity.namespace()+":"+ContentIdentity.root()+".sfx.0030")));
        assertFalse(OriginalNames.containsName(json,ContentIdentity.namespace()+":",12,"766d7655d040e6772495d1fc9f4811cf3de3c477f7093a383d0056f4fcacb88b",""));
    }

    @Test
    void unitDefinitionParserSourcesGeneratedCombatWeaponSlots() throws IOException {
        String source = Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/data/UnitDefinition.java"));

        assertTrue(source.contains("root.getAsJsonObject(\"combat\")"));
        assertTrue(source.contains("getFloatOr(root.getAsJsonObject(\"combat\"), \"staggerThreshold\", 20.0f)"));
        assertTrue(source.contains("combat.getAsJsonObject(\"weaponSlots\")"));
        assertTrue(source.contains("WeaponType.fromId(getStringOr(object, \"type\", \"melee\"))"));
        assertTrue(source.contains("WeaponRank.fromId(getStringOr(object, \"rank\", \"C\"))"));
        assertTrue(source.contains("weapons.putIfAbsent(0"));
        assertTrue(source.contains("weapons.putIfAbsent(1"));
        assertTrue(source.contains("weapons.putIfAbsent(2"));
        assertTrue(source.contains("weapons.putIfAbsent(3"));
    }

    @Test
    void unit10001RuntimeSlotsCarrySourceWeaponIdentityAndDispatchType() throws IOException {
        String json = Files.readString(ROOT.resolve(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/10001.json")));

        assertTrue(json.contains("\"rank\": \"b\""));
        assertTrue(json.contains("\"type\": \"scissors\""));
        assertTrue(json.contains("\"hp\": 480.0"));
        assertTrue(json.contains("\"attack\": 120"));
        assertTrue(json.contains("\"defense\": 120"));
        assertTrue(json.contains(
                "\"statsAdapterStatus\": \"source-consumed-movement-spatial-differential-open\""));
        String slots = weaponSlotsSection(json);
        assertTrue(slots.contains("\"sourceWeaponId\": 41001"));
        assertTrue(slots.contains("\"sourceWeaponId\": 41002"));
        assertTrue(slots.contains("\"sourceWeaponId\": 41003"));
        assertTrue(slots.contains("\"sourceDispatchStatus\": \"semantic-derived\""));
        assertTrue(slots.contains("\"sourceHitTypeRaw\": 3"));
        assertTrue(slots.contains("\"sourceHitType\": \"beam_energy\""));
        assertTrue(slots.contains("\"sourceSpecialAttackFamily\": \"special_melee\""));
        assertTrue(slots.contains("\"sourceRuntimeFields\""));
        assertTrue(slots.contains("\"rangeRaw\": 2800"));
        assertTrue(slots.contains("\"range\": 70.0"));
        assertTrue(slots.contains("\"sourceRangeAdapter\""));
        assertTrue(slots.contains("\"sourceUnitsPerMinecraftBlock\": 40.0"));
        assertTrue(slots.contains("\"muzzleEffectPath\": \"Fxrs\\\\0044.zfx\""));
        assertTrue(slots.contains("\"sourceAnimationFrames\""));
        assertTrue(slots.contains("\"sourceAnimationBaseTicks20\""));
        assertTrue(slots.contains("\"sourceAnimationPlaybackRate\""));
        assertTrue(slots.contains("\"sourceAnimationTicks20\""));
        assertTrue(slots.contains("\"sourceActionTimeline\""));
        assertTrue(slots.contains("\"sourceReleaseTicks20\""));
        assertTrue(slots.contains("\"sourceReleaseBaseTicks20\""));
        assertTrue(json.contains("\"stunScaleClassRaw\": 1"));
        assertTrue(unitJson("10043").contains("\"stunScaleClassRaw\": 2"));
    }

    @Test
    void meleeCollisionFieldsPreserveSphereAndNodeSourceCarriers() throws IOException {
        String unit10001 = weaponSlotsSection(unitJson("10001"));
        assertTrue(unit10001.contains("\"collisionRadiusRaw\": 0.0"));
        assertTrue(unit10001.contains("\"meleeCollisionNodeNames\": \"\""));

        String unit15010 = weaponSlotsSection(unitJson("15010"));
        assertTrue(unit15010.contains("\"sourceWeaponId\": 41063"));
        assertTrue(unit15010.contains("\"collisionHeightRaw\": 0.0"));
        assertTrue(unit15010.contains("\"collisionRadiusRaw\": 155.0"));
        assertTrue(unit15010.contains(
                "\"meleeCollisionNodeNames\": \"queen_obb_01\""));
    }

    @Test
    void transformedFormsCarryDirectedEdgesAndIndependentWeaponSets() throws IOException {
        String unit10082Ms = unitJson("10082");
        String unit10083Ma = unitJson("10083");
        String unit10055 = unitJson("10055");
        String unit10054 = unitJson("10054");

        assertTrue(unit10082Ms.contains("\"targetUnitId\": \"10083\""));
        assertTrue(unit10082Ms.contains("\"directionality\": \"bidirectional\""));
        assertTrue(unit10082Ms.contains("\"reciprocal\": true"));
        assertTrue(weaponSlotsSection(unit10082Ms).contains("\"sourceWeaponId\": 42643"));
        String maSlots = weaponSlotsSection(unit10083Ma);
        assertTrue(maSlots.contains("\"sourceWeaponId\": 42646"));
        assertTrue(maSlots.contains("\"sourceWeaponId\": 43480"));
        assertFalse(maSlots.contains("\"1\": {"));
        assertFalse(maSlots.contains("\"2\": {"));

        assertTrue(unit10055.contains("\"targetUnitId\": \"10054\""));
        assertTrue(unit10055.contains("\"directionality\": \"one-way\""));
        assertTrue(unit10055.contains("\"reciprocal\": false"));
        assertFalse(unit10054.contains("\"transformation\": {"));
    }

    @Test
    void transformedFormsCarryTargetConditionAndLocalReadyLatchContracts()
            throws IOException {
        String unit16047 = unitJson("16047");
        String unit16034 = unitJson("16034");
        String unit17004 = unitJson("17004");

        assertTrue(unit16047.contains("\"targetRequestConditionRaw\": 2"));
        assertTrue(unit16047.contains(
                "normal-bank third weapon current ammo equals source max ammo"));
        assertTrue(unit16034.contains("\"targetRequestConditionRaw\": 4"));
        assertTrue(unit16034.contains("normal-bank third weapon current ammo is at least 4"));
        assertTrue(unit17004.contains("\"targetRequestConditionRaw\": 3"));
        assertTrue(unit17004.contains("\"resetsLocalReadyOnAccept\": false"));
        assertTrue(unit16047.contains("\"localReadyThresholdSourceUpdates\": 25"));
        assertTrue(unit16047.contains("\"localReadyAfterSourceUpdates\": 26"));
        assertTrue(unit16047.contains("\"localReadyMinecraftTicks20\": 9"));
    }

    @Test
    void homingWeaponCarriesLiteralScriptInitializerIntoRuntimeMap() throws IOException {
        String unit17008 = unitJson("17008");
        String slots = weaponSlotsSection(unit17008);
        assertTrue(slots.contains("\"sourceWeaponId\": 41151"));
        assertTrue(slots.contains("\"sourceDeliveryKind\": \"homing_missile\""));
        assertTrue(slots.contains("\"projectileInitRaw\": 2"));
        assertTrue(slots.contains("\"projectileInitFunction\": \"Class3HomingMisaileInit\""));
    }

    @Test
    void emptyInitializerBazookaCarriesSourceLinearCmissileIdentity() throws IOException {
        String unit10022 = weaponSlotsSection(unitJson("10022"));
        assertTrue(unit10022.contains("\"sourceWeaponId\": 40006"));
        assertTrue(unit10022.contains(
                "\"sourceDeliveryKind\": \"linear_unguided_projectile\""));
        assertTrue(unit10022.contains(
                "\"sourceDeliveryRefinementStatus\": \"source-linear-cmissile-runtime-consumed\""));
        assertTrue(unit10022.contains("\"projectileInitFunction\": \"\""));
        assertTrue(unit10022.contains("\"speedRateRaw\": 60"));
    }

    @Test
    void sourceUnitSkillsCarryDynamicStunActivationAndReduction() throws IOException {
        String unit17017 = unitJson("17017");
        assertTrue(unit17017.contains("\"sourceUnitSkillModifiers\""));
        assertTrue(unit17017.contains("\"skillId\": 70053"));
        assertTrue(unit17017.contains("\"activationTypeRaw\": 2"));
        assertTrue(unit17017.contains("\"activationValueRaw\": 80"));
        assertTrue(unit17017.contains("\"stunReduction\": 0.1"));
        assertTrue(unit17017.contains("\"sniperDeliveryReduction\": 0.8"));
        assertTrue(unit17017.contains("\"targetFields\": \"CUnit+0xCAC..+0xCC4\""));

        String unit10020 = unitJson("10020");
        assertTrue(unit10020.contains("\"skillId\": 70035"));
        assertTrue(unit10020.contains("\"activationTypeRaw\": 0"));

        String unit15006 = unitJson("15006");
        assertTrue(unit15006.contains("\"skillId\": 70008"));
        assertTrue(unit15006.contains("\"beamHitReduction\": 0.44999998807907104"));
    }

    @Test
    void class1HomingInitializerCarriesExactScriptParameters() throws IOException {
        String unit10009 = weaponSlotsSection(unitJson("10009"));
        assertTrue(unit10009.contains("\"projectileInitFunction\": \"Class1HomingMisaileInit\""));
        assertTrue(unit10009.contains("\"projectileInitializerScript\": \"0632.scp\""));
        assertTrue(unit10009.contains("\"SetAddAngle\": 0.05"));
        assertTrue(unit10009.contains("\"SetMaxAngle\": 4"));
        assertTrue(unit10009.contains("\"SetHomingStartAngle\": 10"));
        assertTrue(unit10009.contains("\"SetMissileTailSize\": 15"));
    }

    @Test
    void unit10043SplitInitializerCarriesItsLiteralHomingSubWeaponProfile() throws IOException {
        String unit10043 = weaponSlotsSection(unitJson("10043"));
        assertTrue(unit10043.contains("\"sourceWeaponId\": 45054"));
        assertTrue(unit10043.contains("\"sourceDeliveryKind\": \"split_missile\""));
        assertTrue(unit10043.contains("\"SetSubWeaponID\": 45055"));
        assertTrue(unit10043.contains("\"SetSubWeaponNum\": 15"));
        assertTrue(unit10043.contains("\"projectileSubWeapon\""));
        assertTrue(unit10043.contains("\"weaponId\": 45055"));
        assertTrue(unit10043.contains("\"deliveryKind\": \"homing_missile\""));
        assertTrue(OriginalNames.containsName(unit10043,"\"projectileInitFunction\": \"",18,"93b8a4f3b90ec6a51e631ec17992c9232a17e122d7fdc92502a61e3e88d5ba44","\""));
        assertTrue(unit10043.contains("\"SetAddAngle\": 0.4"));
        assertTrue(unit10043.contains("\"SetMaxAngle\": 5"));
        assertTrue(unit10043.contains("\"projectileTrailTexturePath\": \"txrs\\\\2954.txr\""));
        assertTrue(unit10043.contains("\"projectileTrailSizeRaw\": 10"));
    }

    @Test
    void serverRushProfileIsVersionIsolatedFromCurrentClientKey4() throws IOException {
        String unit17029 = unitJson("17029");
        assertTrue(unit17029.contains("\"profileId\": \"server-rush-17029-46032\""));
        assertTrue(unit17029.contains("\"runtimePolicy\": \"explicit-alternate-snapshot-only\""));
        assertTrue(unit17029.contains("\"currentClientKey4WeaponId\": 43215"));
        assertTrue(unit17029.contains("\"weaponId\": 46032"));
        assertTrue(unit17029.contains("\"rangeTypeRaw\": 8"));

        String source = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/data/UnitDefinition.java"));
        assertTrue(source.contains("parseServerRushProfile(root)"));
        assertTrue(source.contains("getServerRushProfile()"));
        assertTrue(source.contains("explicit-alternate-snapshot-only"));
        String entity = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        assertTrue(entity.contains("ACTIVE_COMBAT_PROFILE_ID.equals(key)"));
        assertTrue(entity.contains("installServerRushProfileSlot()"));
    }

    @Test
    void sniperCarrierAttachmentsPreserveExactLookupMissesForOriginalDifferential()
            throws IOException {
        String matrix = Files.readString(ROOT.resolve(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/sniper_matrix.json")));
        assertTrue(matrix.contains("\"fireAttachExactVisualNodeCount\""));
        assertTrue(matrix.contains("\"unresolvedAttachmentProfiles\""));
        assertTrue(matrix.contains(
                "source-event-retained-exact-visual-node-miss-original-differential-open"));
        // Unit 21008 draws its own model 2987 since the 2026-11-18 matrix; the remaining exact
        // miss is unit 17040's beamrifle01 node (13 of its 14 source events resolve).
        assertTrue(matrix.contains("\"unitId\": \"17040\""));
        assertTrue(matrix.contains("\"exactVisualNodeCount\": 13"));
        assertTrue(matrix.contains("\"beamrifle01\""));
    }

    @Test
    void unit15018ExactAndUnit22055AliasedThirdPartyRushCarriersStayDistinct() throws IOException {
        String unit15018 = unitJson("15018");
        assertTrue(unit15018.contains("\"sourceSnapshot\": \"union-atad-53288-53289\""));
        assertTrue(unit15018.contains("\"unitKey4AssignmentExact\": true"));
        assertTrue(unit15018.contains("\"sp_rush\": \"11863\""));
        assertTrue(unit15018.contains("\"sp_rush_combo\": \"11864\""));
        assertTrue(unit15018.contains("\"eventCount\": 201"));
        assertTrue(unit15018.contains("\"endFrameExclusive\": 205"));
        assertTrue(unit15018.contains("\"playRate\": 2.0"));
        assertTrue(unit15018.contains("\"muzzleEffectPath\": \"Fxrs\\\\0455.zfx\""));
        assertTrue(unit15018.contains("\"secondarySoundPath\": \"sdrs\\\\0158.zsd\""));
        assertFalse(unitJson("17029").contains(
                "\"sourceSnapshot\": \"union-atad-53288-53289\""));
        assertFalse(unitJson("22055").contains(
                "\"unitKey4AssignmentExact\": true"));
        String unit22055 = unitJson("22055");
        assertTrue(unit22055.contains("\"identityAliasVerified\": true"));
        assertTrue(unit22055.contains("\"clientCarrierUnitId\": 15292"));
        assertTrue(unit22055.contains("\"weaponId\": 46054"));
        assertTrue(unit22055.contains("\"endFrameExclusive\": 230"));
        assertTrue(unit22055.contains("\"playRate\": 8.0"));
        assertTrue(unit22055.contains(
                "\"presentation\": \"union-client-reciprocal-form-id-alias-action-carrier\""));
    }

    @Test
    void unionRushDynamicPlaybackParsesAsLiteralHalfOpenSegments() throws IOException {
        String source = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/data/UnitDefinition.java"));
        assertTrue(source.contains("parseSourcePlaybackSegments"));
        assertTrue(source.contains("Map<String, List<SourcePlaybackSegment>>"));
        assertTrue(unitJson("15018").contains("\"endFrameExclusive\": 205"));
        assertTrue(unitJson("15018").contains("\"playRate\": 2.0"));
        assertTrue(unitJson("22055").contains("\"endFrameExclusive\": 230"));
        assertTrue(unitJson("22055").contains("\"playRate\": 8.0"));
    }

    private static String unitJson(String unitId) throws IOException {
        return Files.readString(ROOT.resolve(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/") + unitId + ".json"));
    }

    private static String weaponSlotsSection(String json) {
        int start = json.indexOf("\"weaponSlots\": {");
        int end = json.indexOf("\"sourceCombat\":", start);
        assertTrue(start >= 0 && end > start, "generated combat weaponSlots/sourceCombat boundary missing");
        return json.substring(start, end);
    }

    @Test
    void spawnCommandRejectsUnknownUnitIdsBeforeEntityMutation() throws IOException {
        String source = Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/command/ArenaCommands.java"));

        assertTrue(source.contains("if (UnitRegistry.getUnit(unitId) == null)"));
        assertTrue(source.contains("Unknown unit: "));
        assertTrue(source.indexOf("UnitRegistry.getUnit(unitId) == null")
                < source.indexOf("entity.setUnitId(unitId)"));
    }

    @Test
    void unitRegistryDoesNotReplaceGeneratedTruthWithEmptyReload() throws IOException {
        String source = Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/data/UnitRegistry.java"));

        assertTrue(source.contains("Map<String, UnitDefinition> previousUnits = new HashMap<>(UNITS)"));
        assertTrue(source.contains("UNITS.isEmpty() && !previousUnits.isEmpty()"));
        assertTrue(source.contains("Ignoring empty unit resource reload"));
        assertTrue(source.contains("UNITS.putAll(previousUnits)"));
        assertTrue(source.contains("loadBundledUnitsFromIndex"));
        assertTrue(source.contains("(\"assets/\"+ContentIdentity.namespace()+\"/\"+ContentIdentity.root()+\"/unit-index.json\")"));
    }
}
