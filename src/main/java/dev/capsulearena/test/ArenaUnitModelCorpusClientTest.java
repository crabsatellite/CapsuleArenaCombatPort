package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.data.UnitDefinition;
import dev.capsulearena.data.UnitRegistry;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.HexFormat;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Current production renderer load/draw gate across every packaged unit ID. */
public final class ArenaUnitModelCorpusClientTest {
    public static final String SCENARIO = "runtime_render_unit_model_corpus";
    private static final java.util.Map<String,List<JsonObject>> ARTIFACTS = new HashMap<>();
    private static final List<UnitDefinition> UNITS = new ArrayList<>();
    private static int stage, ticks, failures, generation, index, entityId, renderedCount, modelLoadFailures,
            weaponSlotChecks, operabilityFailures;
    private static boolean done;
    private static Path output;
    private static JsonArray failuresJson, operabilityFailuresJson;
    private static JsonArray unitIdentities;
    private static String unitManifestSha256;
    private static int verifiedHistoricalResources;
    private static final String HISTORICAL_MANIFEST_SHA256="b5e09b5345e2942bc4055312a3dc0dc8709fbba76b8f67a6632348f6124b9715";
    private static final Map<String,String> HISTORICAL_MODELS=Map.of("12027","tw20120113_3173",
            "12028","tw20120113_3177","20011","tw20120113_2824","20014","tw20120113_3174");

    private ArenaUnitModelCorpusClientTest() {}
    public static boolean handles(String value) { return SCENARIO.equals(value); }
    public static List<JsonObject> artifacts(String value) { return ARTIFACTS.getOrDefault(value, List.of()); }

    public static void resetForBatch() {
        stage = ticks = failures = generation = index = entityId = renderedCount = modelLoadFailures = 0;
        weaponSlotChecks = operabilityFailures = 0;
        done = false; failuresJson = new JsonArray(); operabilityFailuresJson = new JsonArray(); ARTIFACTS.remove(SCENARIO);
        output = root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/unit-model-corpus-") + UUID.randomUUID());
        UNITS.clear(); UNITS.addAll(UnitRegistry.getAllUnits());
        UNITS.sort(Comparator.comparing(UnitDefinition::getUnitId));
        unitIdentities=new JsonArray();unitManifestSha256="";verifiedHistoricalResources=0;
        try { verifyLoadedSourceIdentities(); }
        catch(Exception error){throw new IllegalStateException("unit corpus source admission failed",error);}
    }

    public static Integer tick() {
        if (done) return failures;
        Minecraft mc = Minecraft.getInstance();
        try {
            if (++ticks > 3000) throw new IllegalStateException("unit model corpus timeout index=" + index);
            if (stage == 0) {
                if (UNITS.size() != 1111) throw new IllegalStateException("unit corpus size=" + UNITS.size());
                var request = new BareMetalCombatFixturePayload("10001", "visual_melee_no_target");
                generation = request.generation(); PacketDistributor.sendToServer(request); stage = 1; ticks = 0; return null;
            }
            UnitEntity owner = current();
            if (owner == null || owner.getTestFixtureGeneration() != generation || !owner.hasAppliedUnitDefinition()) return null;
            if (stage == 1) { entityId = owner.getId(); stage = 2; ticks = 0; }
            if (index >= UNITS.size()) return finish();
            UnitDefinition definition = UNITS.get(index);
            if (!definition.getUnitId().equals(owner.getUnitId())) {
                int requested = index;
                mc.getSingleplayerServer().execute(() -> {
                    var serverOwner = mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID()).getVehicle();
                    if (serverOwner instanceof UnitEntity g) g.setUnitId(definition.getUnitId());
                });
                if (requested == index) ticks = 0;
                return null;
            }
            var drawnModel = UnitMeshRenderer.lastRenderedModel(entityId);
            var drawnAnimation = UnitMeshRenderer.lastRenderedAnimation(entityId);
            if (drawnModel != null && drawnModel.equals(definition.getModelLocation()) && drawnAnimation != null
                    &&definition.getUnitId().equals(UnitMeshRenderer.lastResolvedBodyUnit(entityId))) {
                if (!weaponHudMatchesDefinition(owner, definition)) {
                    if (ticks <= 25) return null;
                    operabilityFailures++;
                    JsonObject row = new JsonObject(); row.addProperty("unit", definition.getUnitId());
                    row.add("weapons", operabilitySnapshot(owner, definition));
                    operabilityFailuresJson.add(row);
                }
                var identity=unitIdentities.get(index).getAsJsonObject();
                identity.addProperty("drawnModel",drawnModel.toString());
                identity.addProperty("drawnAnimation",drawnAnimation.toString());
                renderedCount++; index++; ticks = 0;
            } else if (ticks > 25) {
                modelLoadFailures++;
                JsonObject row = new JsonObject(); row.addProperty("unit", definition.getUnitId());
                row.addProperty("expectedModel", definition.getModelLocation().toString());
                row.addProperty("drawnModel", drawnModel == null ? "" : drawnModel.toString());
                row.addProperty("drawnAnimation", drawnAnimation == null ? "" : drawnAnimation.toString());
                failuresJson.add(row); index++; ticks = 0;
            }
            return null;
        } catch (Throwable error) {
            failures++; CapsuleArena.LOGGER.error("[Arena unit model corpus] failed index={}", index, error);
            return finish();
        }
    }

    private static Integer finish() {
        done = true;
        try {
            Files.createDirectories(output);
            JsonObject receipt = new JsonObject(); receipt.addProperty("schemaVersion", 1);
            receipt.addProperty("scenario", SCENARIO); receipt.addProperty("sessionId", System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            receipt.addProperty("capturedAtUtc", Instant.now().toString()); receipt.addProperty("passed",
                    failures == 0 && modelLoadFailures == 0 && operabilityFailures == 0);
            receipt.addProperty("unitCount", UNITS.size()); receipt.addProperty("renderedCount", renderedCount);
            receipt.addProperty("modelLoadFailureCount", modelLoadFailures);
            receipt.addProperty("weaponSlotChecks", weaponSlotChecks);
            receipt.addProperty("operabilityFailureCount", operabilityFailures);
            receipt.add("failures", failuresJson); receipt.add("operabilityFailures", operabilityFailuresJson);
            receipt.addProperty("operabilityPassed", operabilityFailures == 0);
            receipt.addProperty("unitDefinitionManifestSha256",unitManifestSha256);
            receipt.addProperty("historicalPackageManifestSha256",HISTORICAL_MANIFEST_SHA256);
            receipt.addProperty("historicalResourcesVerifiedThroughResourceManager",verifiedHistoricalResources);
            receipt.addProperty("historicalScope","qualified historical bodies with current combat producers; not original historical parity");
            receipt.add("unitResourceIdentities",unitIdentities);
            receipt.addProperty("inputScope", "server-arranged-unit-id-S2C; actual-production-UnitMeshRenderer-model-and-animation-draw");
            receipt.addProperty("scope", "all-1111-unit-model-resource-animation-draw-and-synced-weapon-HUD-operability; representative physical weapon firing remains a separate gate; not-original-pixels");
            Path path = output.resolve("receipt.json");
            Files.writeString(path, new GsonBuilder().setPrettyPrinting().create().toJson(receipt) + "\n");
            JsonObject artifact = new JsonObject(); artifact.addProperty("path", root().relativize(path).toString().replace('\\', '/'));
            artifact.addProperty("kind", "actual-unit-model-corpus-identity-receipt");
            artifact.addProperty("sha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));
            ARTIFACTS.put(SCENARIO, List.of(artifact));
            if (failures == 0 && modelLoadFailures == 0 && operabilityFailures == 0)
                CapsuleArena.LOGGER.info("[Arena unit model corpus] PASS units={} rendered={} weaponSlots={} failures=0", UNITS.size(), renderedCount, weaponSlotChecks);
        } catch (Exception error) { failures++; CapsuleArena.LOGGER.error("unit model corpus evidence failed", error); }
        return failures + modelLoadFailures + operabilityFailures;
    }

    private static UnitEntity current() { return Minecraft.getInstance().player.getVehicle() instanceof UnitEntity g ? g : null; }
    private static String sha(byte[] bytes)throws Exception{
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
    /** Read-only identity instrumentation; never installs/replaces runtime data. */
    private static void verifyLoadedSourceIdentities()throws Exception{
        var mc=Minecraft.getInstance();var aggregate=MessageDigest.getInstance("SHA-256");
        for(var definition:UNITS){
            String id=definition.getUnitId();
            byte[] expected=Files.readAllBytes(root().resolve(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/")+id+".json"));
            Path external=mc.gameDirectory.toPath().resolve((ContentIdentity.namespace()+"/units/")+id+".json");
            byte[] actual;
            if(Files.isRegularFile(external))actual=Files.readAllBytes(external);
            else try(var input=mc.getResourceManager().open(ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(),(ContentIdentity.root()+"/units/")+id+".json"))){actual=input.readAllBytes();}
            String digest=sha(actual);
            if(!sha(expected).equals(digest))throw new IllegalStateException("unrecorded unit override: "+id);
            var parsed=UnitDefinition.fromJson(id,new String(actual,StandardCharsets.UTF_8));
            if(parsed==null||!parsed.getModelId().equals(definition.getModelId())
                    ||!parsed.getRuntimeResources().equals(definition.getRuntimeResources()))
                throw new IllegalStateException("loaded unit retained another body/resource view: "+id);
            if(HISTORICAL_MODELS.containsKey(id)&&!HISTORICAL_MODELS.get(id).equals(definition.getModelId()))
                throw new IllegalStateException("historical unit mapped to another model: "+id);
            if(!HISTORICAL_MODELS.containsKey(id)&&definition.getModelId().startsWith("tw20120113_"))
                throw new IllegalStateException("undeclared historical unit body: "+id);
            var row=new JsonObject();row.addProperty("unit",id);row.addProperty("unitJsonSha256",digest);
            row.addProperty("model",definition.getModelId());row.addProperty("expectedModel",definition.getModelLocation().toString());
            row.addProperty("externalUnitOverride",Files.isRegularFile(external));unitIdentities.add(row);
            aggregate.update((id+"\0"+digest+"\n").getBytes(StandardCharsets.UTF_8));
        }
        unitManifestSha256=HexFormat.of().formatHex(aggregate.digest());
        byte[] manifest;
        try(var input=mc.getResourceManager().open(ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(),(ContentIdentity.root()+"/historical-assets.json")))){manifest=input.readAllBytes();}
        if(!HISTORICAL_MANIFEST_SHA256.equals(sha(manifest)))throw new IllegalStateException("historical package manifest differs");
        var assets=JsonParser.parseString(new String(manifest,StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("assets");
        if(assets.size()!=421)throw new IllegalStateException("historical payload inventory differs");
        for(var element:assets){
            var asset=element.getAsJsonObject();String path=asset.get("path").getAsString();
            if(!path.startsWith(("assets/"+ContentIdentity.namespace()+"/")))throw new IllegalStateException("historical namespace differs");
            try(var input=mc.getResourceManager().open(ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(),path.substring(("assets/"+ContentIdentity.namespace()+"/").length())))){
                byte[] raw=input.readAllBytes();
                if(raw.length!=asset.get("bytes").getAsLong()||!sha(raw).equals(asset.get("sha256").getAsString()))
                    throw new IllegalStateException("historical payload differs in actual ResourceManager: "+path);
            }
            verifiedHistoricalResources++;
        }
    }
    private static boolean weaponHudMatchesDefinition(UnitEntity owner, UnitDefinition definition) {
        boolean complete = true;
        for (var entry : definition.getCombatWeapons().entrySet()) {
            int slot = entry.getKey();
            if (slot < 0 || slot > 3) { complete = false; continue; }
            weaponSlotChecks++;
            var expected = entry.getValue();
            boolean matches = owner.isSyncedWeaponHudSlotEnabled(slot)
                    && owner.getSyncedWeaponHudSourceWeaponId(slot) == expected.getSourceWeaponId()
                    && owner.getSyncedWeaponHudAmmoMax(slot) == expected.getAmmo();
            complete &= matches;
        }
        return !definition.getCombatWeapons().isEmpty() && complete;
    }
    private static JsonArray operabilitySnapshot(UnitEntity owner, UnitDefinition definition) {
        JsonArray rows = new JsonArray();
        for (var entry : definition.getCombatWeapons().entrySet()) {
            int slot = entry.getKey(); var row = new JsonObject(); row.addProperty("slot", slot);
            row.addProperty("expectedWeapon", entry.getValue().getSourceWeaponId());
            row.addProperty("actualWeapon", owner.getSyncedWeaponHudSourceWeaponId(slot));
            row.addProperty("expectedAmmoMax", entry.getValue().getAmmo());
            row.addProperty("actualAmmoMax", owner.getSyncedWeaponHudAmmoMax(slot));
            row.addProperty("enabled", owner.isSyncedWeaponHudSlotEnabled(slot)); rows.add(row);
        }
        return rows;
    }
    private static Path root() { return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP, ".")).toAbsolutePath().normalize(); }
}
