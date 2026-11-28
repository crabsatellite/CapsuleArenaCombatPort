package dev.capsulearena.vfx;

import java.util.List;
import java.util.Set;
import java.util.function.BiPredicate;

/**
 * Adapts ZOA scene-graph visibility to the custom Minecraft ZFX renderer.
 *
 * <p>original attaches an effect as a child of a named {@code CNode}. Source
 * {@code CModel::SetNodeHide(..., recursive=true)} then hides that node and all
 * children, including attached effects. Weapon selection uses the same
 * hierarchy: hiding a weapon mesh must also hide an effect attached to a dummy
 * below that mesh. Minecraft renders our ZFX instances in a separate pass, so
 * this relationship has to be restored explicitly.</p>
 */
public final class SourceParticleVisibilityAdapter {

    /** Minimal source-order bone hierarchy entry. */
    public record BoneNode(String name, int parentIndex) {}

    private SourceParticleVisibilityAdapter() {}

    /**
     * Resolve whether an attached effect is eligible for render submission.
     * This adapter gates drawing only and preserves effect identity. Its current
     * keep-simulating policy is not a proved native hide/queue-traversal rule;
     * native inherited opacity and parent submission still need separate binding.
     */
    public static boolean isAttachmentVisible(
            String attachmentBone,
            int activeWeaponSlot,
            List<BoneNode> hierarchy,
            BiPredicate<String, Integer> weaponVisibility,
            Set<String> hiddenNodeRoots) {
        if (attachmentBone == null) return false;

        int boneIndex = findBoneIndex(hierarchy, attachmentBone);
        if (boneIndex < 0) {
            // CModel::AttachSceneObject returns false when the named node is absent.
            // Do not turn that failed source attachment into an entity-centre flash.
            return false;
        }

        Set<String> hidden = hiddenNodeRoots != null ? hiddenNodeRoots : Set.of();
        BiPredicate<String, Integer> weaponGate = weaponVisibility != null
                ? weaponVisibility : (name, slot) -> true;
        int remaining = hierarchy.size() + 1;
        while (boneIndex >= 0 && boneIndex < hierarchy.size() && remaining-- > 0) {
            BoneNode node = hierarchy.get(boneIndex);
            if (hidden.contains(node.name())
                    || !weaponGate.test(node.name(), activeWeaponSlot)) {
                return false;
            }
            boneIndex = node.parentIndex();
        }
        return remaining > 0;
    }

    /** Resolve model mesh visibility through the same recursive OBS hide roots. */
    public static boolean isModelNodeVisible(
            String nodeName,
            List<BoneNode> hierarchy,
            Set<String> hiddenNodeRoots) {
        return isAttachmentVisible(nodeName, -1, hierarchy,
                (name, slot) -> true, hiddenNodeRoots);
    }

    public static String normalize(String name) {
        return name == null ? "" : name;
    }

    private static int findBoneIndex(List<BoneNode> hierarchy, String boneName) {
        if (hierarchy == null || hierarchy.isEmpty()) return -1;
        for (int i = 0; i < hierarchy.size(); i++) {
            if (hierarchy.get(i).name().equals(boneName)) return i;
        }
        return -1;
    }
}
