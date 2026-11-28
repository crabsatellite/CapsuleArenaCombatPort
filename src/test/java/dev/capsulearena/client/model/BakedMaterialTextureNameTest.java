package dev.capsulearena.client.model;

import dev.capsulearena.animation.obs.ObsDataStore;
import dev.capsulearena.animation.obs.ObsResourceTable;
import dev.capsulearena.format.ZoaBone;
import dev.capsulearena.format.ZoaMaterial;
import dev.capsulearena.format.ZoaMesh;
import dev.capsulearena.format.ZoaModFile;
import dev.capsulearena.format.ZoaVertex;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Native LoadKudiz hands an action-table material override's texture path to
 * SetTexture whatever its leaf is. A model whose geometry table leaves the path
 * empty and whose override names "Txrs\skinO2.txr" draws that texture on that
 * material only; numeric leaves keep their existing key.
 */
class BakedMaterialTextureNameTest {
    private static float[] identity() {
        return new float[]{1,0,0,0, 0,1,0,0, 0,0,1,0, 0,0,0,1};
    }

    private static ZoaMaterial material(int index, String texture) {
        return new ZoaMaterial(index, new float[]{1,1,1,1}, new float[]{1,1,1,1}, new float[]{0,0,0,1},
                new float[]{0,0,0,1}, 0f, texture);
    }

    private static ZoaModFile model() {
        var vertices = new ZoaVertex[]{
                new ZoaVertex(0,0,0, 0,0,1, 0,0), new ZoaVertex(1,0,0, 0,0,1, 1,0),
                new ZoaVertex(0,1,0, 0,0,1, 0,1), new ZoaVertex(1,1,0, 0,0,1, 1,1),
                new ZoaVertex(2,0,0, 0,0,1, 0,0), new ZoaVertex(2,1,0, 0,0,1, 1,1)};
        short[] indices = {0,1,2, 1,3,2, 1,4,3, 4,5,3};
        var groups = new ZoaMesh.MaterialGroup[]{
                new ZoaMesh.MaterialGroup(0, 1, 0), new ZoaMesh.MaterialGroup(3, 1, 1),
                new ZoaMesh.MaterialGroup(6, 2, 2)};
        var mesh = new ZoaMesh(vertices, indices, groups, false);
        var bone = new ZoaBone(0, "Body", -1, ZoaBone.CLASS_MESH, false, new float[]{0,0,0},
                new float[]{0,0,0,1}, new float[]{1,1,1}, identity(), identity(), identity(), mesh);
        var materials = List.of(material(0, ""), material(1, "Txrs\\0487.txr"), material(2, ""));
        return new ZoaModFile("body.mod", materials, List.of(bone), 1, 1);
    }

    private static ObsDataStore overrides(List<ZoaMaterial> overrides) {
        return ObsDataStore.fromInputs(List.of(), Map.of(), 3, overrides, List.of(),
                ObsResourceTable.fromInputs(List.of(), Map.of()), List.of(), true, List.of());
    }

    private static List<String> textures(BakedArenaModel model) {
        var names = new ArrayList<String>();
        for (var bone : model.getMeshBones()) for (var group : bone.meshGroups) names.add(group.textureId);
        return names;
    }

    @Test void overrideNamedTexturesResolvePerMaterial() {
        var baked = new BakedArenaModel(model(), overrides(List.of(
                material(0, "Txrs\\skinO2.txr"), material(2, "Txrs\\skin118.txr"))));
        assertEquals(java.util.Arrays.asList("skino2", "0487", "skin118"), textures(baked));
    }

    @Test void numericLeavesAndUnresolvableLeavesAreUnchanged() {
        var plain = new BakedArenaModel(model(), overrides(List.of()));
        assertEquals(java.util.Arrays.asList(null, "0487", null), textures(plain));
        var odd = new BakedArenaModel(model(), overrides(List.of(material(0, "Txrs\\name #5.bmp.txr"))));
        assertEquals(java.util.Arrays.asList(null, "0487", null), textures(odd));
    }
}
