package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.ZoaModParser;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceParticleVisibilityAdapterTest {

    private static final List<SourceParticleVisibilityAdapter.BoneNode> UNIT_10001_WEAPON_BRANCH = List.of(
            new SourceParticleVisibilityAdapter.BoneNode("root", -1),
            new SourceParticleVisibilityAdapter.BoneNode("BS", 0),
            new SourceParticleVisibilityAdapter.BoneNode("BS2", 1),
            new SourceParticleVisibilityAdapter.BoneNode("beam sword", 2),
            new SourceParticleVisibilityAdapter.BoneNode("BR", 0));

    @Test
    void childEffectInheritsSelectedWeaponMeshVisibility() {
        var weaponVisibility = (java.util.function.BiPredicate<String, Integer>)
                (name, slot) -> !"BS".equals(name) || slot == 0;

        assertTrue(SourceParticleVisibilityAdapter.isAttachmentVisible(
                "beam sword", 0, UNIT_10001_WEAPON_BRANCH, weaponVisibility, Set.of()));
        assertFalse(SourceParticleVisibilityAdapter.isAttachmentVisible(
                "beam sword", 1, UNIT_10001_WEAPON_BRANCH, weaponVisibility, Set.of()));
    }

    @Test
    void recursiveObsHideSuppressesDescendantEffectWithoutDestroyingItsIdentity() {
        assertFalse(SourceParticleVisibilityAdapter.isAttachmentVisible(
                "beam sword", 0, UNIT_10001_WEAPON_BRANCH, (name, slot) -> true,
                Set.of(SourceParticleVisibilityAdapter.normalize("BS2"))));
        assertTrue(SourceParticleVisibilityAdapter.isAttachmentVisible(
                "beam sword", 0, UNIT_10001_WEAPON_BRANCH, (name, slot) -> true, Set.of()));
    }

    @Test
    void missingSourceAttachmentFailsClosedInsteadOfFlashingAtEntityOrigin() {
        assertFalse(SourceParticleVisibilityAdapter.isAttachmentVisible(
                "missing bone", 0, UNIT_10001_WEAPON_BRANCH, (name, slot) -> true, Set.of()));
        assertFalse(SourceParticleVisibilityAdapter.isAttachmentVisible(
                "NULL", 0, UNIT_10001_WEAPON_BRANCH, (name, slot) -> true, Set.of()));
    }

    @Test
    void cmodelNodeNamesAreExactCaseAndWhitespaceSensitive() {
        assertTrue(SourceParticleVisibilityAdapter.isAttachmentVisible(
                "BS", 0, UNIT_10001_WEAPON_BRANCH, (name, slot) -> true, Set.of()));
        assertFalse(SourceParticleVisibilityAdapter.isAttachmentVisible(
                "bs", 0, UNIT_10001_WEAPON_BRANCH, (name, slot) -> true, Set.of()));
        assertFalse(SourceParticleVisibilityAdapter.isAttachmentVisible(
                " BS", 0, UNIT_10001_WEAPON_BRANCH, (name, slot) -> true, Set.of()));
        var withNull = new java.util.ArrayList<>(UNIT_10001_WEAPON_BRANCH);
        withNull.add(new SourceParticleVisibilityAdapter.BoneNode("NULL", -1));
        assertTrue(SourceParticleVisibilityAdapter.isAttachmentVisible(
                "NULL", 0, withNull, (name, slot) -> true, Set.of()));
    }

    @Test
    void packagedCaseCollisionRetainsBothLiteralNodes() throws Exception {
        Path modelPath = Path.of("").toAbsolutePath().resolve(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/3613.mod"));
        BakedArenaModel model = new BakedArenaModel(ZoaModParser.parse(
                Files.readAllBytes(modelPath), "3613.mod"));
        assertTrue(model.hasSourceNodeExact("gn01"));
        assertTrue(model.hasSourceNodeExact("GN01"));
        assertFalse(model.hasSourceNodeExact("Gn01"));
        assertTrue(model.getSourceNodeByExactName("gn01")
                != model.getSourceNodeByExactName("GN01"));
    }

    @Test
    void packagedUnit10001FlatModDoesNotEstablishTheSupplementalObsController() throws Exception {
        Path root = Path.of("").toAbsolutePath();
        Path modelPath = root.resolve(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/0209.mod"));
        BakedArenaModel model = new BakedArenaModel(ZoaModParser.parse(
                Files.readAllBytes(modelPath), "0209.mod"));
        List<SourceParticleVisibilityAdapter.BoneNode> hierarchy = IntStream.range(
                        0, model.getAllBones().size())
                .mapToObj(index -> {
                    var bone = model.getAllBones().get(index);
                    return new SourceParticleVisibilityAdapter.BoneNode(
                            bone.name, bone.parentIdx);
                })
                .toList();
        var sourceWeaponGate = (java.util.function.BiPredicate<String, Integer>)
                (name, slot) -> !"BS".equals(name) || slot == 0;
        String ancestry = ancestryOf(hierarchy, "beam sword");

        assertTrue(SourceParticleVisibilityAdapter.isAttachmentVisible(
                "beam sword", 0, hierarchy, sourceWeaponGate, Set.of()));
        assertTrue(SourceParticleVisibilityAdapter.isAttachmentVisible(
                "beam sword", 1, hierarchy, sourceWeaponGate, Set.of()),
                "the MOD is source-flat (" + ancestry
                        + "); node ancestry alone cannot establish which controller owns OBS ZFX");
    }

    private static String ancestryOf(
            List<SourceParticleVisibilityAdapter.BoneNode> hierarchy, String name) {
        int index = IntStream.range(0, hierarchy.size())
                .filter(i -> hierarchy.get(i).name().equalsIgnoreCase(name))
                .findFirst().orElse(-1);
        java.util.ArrayList<String> names = new java.util.ArrayList<>();
        int remaining = hierarchy.size() + 1;
        while (index >= 0 && index < hierarchy.size() && remaining-- > 0) {
            var node = hierarchy.get(index);
            names.add(node.name());
            index = node.parentIndex();
        }
        return String.join(" <- ", names);
    }
}
