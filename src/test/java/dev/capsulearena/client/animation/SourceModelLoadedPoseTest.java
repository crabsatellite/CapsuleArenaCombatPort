package dev.capsulearena.client.animation;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.testsupport.OriginalNames;

import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.ZoaModParser;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SourceModelLoadedPoseTest {
    @Test void actualModelsRetainEverySerializedWorldMatrixBeforeGlobalAndFirstAnimationUpdate() throws Exception {
        int differentLocalChains = 0;
        for (String id : List.of(OriginalNames.modelId(11126), "4982", "5483", "2421", "5021", "2001", "2094", "4995", "2433",
                "4186", "4851", "4083", "6560", "5302", "5519", "6663")) {
            var model = new BakedArenaModel(ZoaModParser.parse(Files.readAllBytes(
                    Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/")+id+".mod")), id));
            var loaded = AnimationBinding.sourceModelLoadedPose(model);
            var updated = new AnimationBinding(AnimationClip.sourceModelRestOnly(),model);
            updated.applyToModel(new SkeletonPose(0));
            for (int node=0; node<model.getAllBones().size(); node++) {
                var source = model.getAllBones().get(node).restWorldTM;
                var actual = loaded.getCorrectedWorldTM(node);
                for (int k=0; k<16; k++) assertEquals(Float.floatToRawIntBits(source[k]),
                        Float.floatToRawIntBits(actual[k]),id+" node="+node+" coefficient="+k);
                if (!java.util.Arrays.equals(source,updated.getCorrectedWorldTM(node))) differentLocalChains++;
            }
        }
        assertTrue(differentLocalChains>0,"fixtures must distinguish load WorldTM from a premature LocalTM update");
    }
    @Test void loadedNodeStateIsInstanceOwnedAndTheFirstExplicitUpdateIsStillAllowed() throws Exception {
        var model = new BakedArenaModel(ZoaModParser.parse(Files.readAllBytes(
                Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/"+OriginalNames.modelId(11126)+".mod"))),OriginalNames.modelId(11126)));
        var first = AnimationBinding.sourceModelLoadedPose(model);
        var parked = AnimationBinding.sourceModelLoadedPose(model);
        var before = parked.copyCurrentWorldPose();
        first.applyToModel(new SkeletonPose(0));
        boolean changed=false;
        for (int node=0; node<before.length; node++) {
            assertArrayEquals(before[node],parked.getCorrectedWorldTM(node));
            assertArrayEquals(before[node],model.getAllBones().get(node).restWorldTM);
            changed |= !java.util.Arrays.equals(before[node],first.getCorrectedWorldTM(node));
        }
        assertTrue(changed);
    }
}
