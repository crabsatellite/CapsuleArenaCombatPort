package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import dev.capsulearena.animation.obs.ObsDataStore;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.ZoaModParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ZfxMeshContainerCorpusTest {
    private static final Path ASSETS = Path.of(
            ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()));

    @Test
    void inventoryContainerModelsWhoseGeometryComesFromObsChildren() throws Exception {
        var corpus = JsonParser.parseString(Files.readString(
                ASSETS.resolve("mesh-client-corpus.json"))).getAsJsonObject();
        var models = new TreeSet<String>();
        for (var caseValue : corpus.getAsJsonArray("cases")) {
            for (var modelValue : caseValue.getAsJsonObject().getAsJsonArray("models")) {
                models.add(modelValue.getAsString());
            }
        }
        int zeroMeshModels = 0;
        var zeroMeshIds = new TreeSet<String>();
        for (String model : models) {
            byte[] bytes = Files.readAllBytes(ASSETS.resolve("models").resolve(model));
            var parsed = ZoaModParser.parse(bytes, model);
            var obs = ObsDataStore.parse(bytes, parsed.getKudizOffset());
            BakedArenaModel baked;
            try { baked = new BakedArenaModel(parsed, obs); }
            catch (IllegalArgumentException error) {
                throw new IllegalArgumentException("source model="+model+" baseMaterials="+parsed.getMaterials().size()
                        +" kudizMaterials="+obs.getMaterialCount()+" kudizOffset="+parsed.getKudizOffset(),error);
            }
            if (model.equals("5196.mod")) {
                for (var bone : baked.getMeshBones()) {
                    for (var group : bone.meshGroups) {
                        System.out.println("ZFX_MESH_5196 bone=" + bone.name
                                + " texture=" + group.textureId
                                + " faces=" + group.faceCount
                                + " vertices=" + group.positions.length / 3);
                    }
                }
            }
            if (!baked.getMeshBones().isEmpty()) continue;
            zeroMeshModels++;
            zeroMeshIds.add(model);
            System.out.println("ZFX_MESH_CONTAINER model=" + model
                    + " resources=" + obs.getResourceTable()
                    + " animations=" + obs.getAnimations().keySet());
            for (var animation : obs.getAnimations().values()) {
                System.out.println("  action=" + animation.getAnimationName()
                        + " ani=" + animation.getAnimationPath()
                        + " resources=" + animation.getResourceTable()
                        + " events=" + animation.getEvents());
            }
        }
        System.out.println("ZFX_MESH_CONTAINER_COUNT=" + zeroMeshModels);
        assertEquals(380, models.size());
        assertEquals(1, zeroMeshModels);
        assertEquals(new TreeSet<>(java.util.Set.of("2528.mod")), zeroMeshIds);
        assertTrue(Files.isRegularFile(ASSETS.resolve("models/2528.mod")));
    }
}
