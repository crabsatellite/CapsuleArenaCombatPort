package dev.capsulearena.animation.obs;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.format.ZoaModParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Inventory evidence for target-side hurt OBS SOUND producers. */
class HurtReactionSoundCoverageTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();

    @Test
    void representativeFormsExposeTheirLiteralHurtSoundEvents() throws Exception {
        int actions = 0;
        int sounds = 0;
        for (String modelId : List.of("0209", "0155", "4360", "4361", "5447", "5448")) {
            Path path = ROOT.resolve(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/") + modelId + ".mod");
            var bytes = Files.readAllBytes(path);
            var model = ZoaModParser.parse(bytes, modelId + ".mod");
            var store = ObsDataStore.parse(bytes, model.getKudizOffset());
            for (String action : List.of("hurt_melee", "hurt_special", "knockdown")) {
                var data = store.getAnimation(action);
                if (data == null) continue;
                actions++;
                for (var events : data.getEvents().values()) {
                    for (var event : events) {
                        if (event.resolvedType() == AnimEventType.SOUND) {
                            sounds++;
                            System.out.printf("hurt-sound model=%s action=%s frame=%d slot=%d path=%s%n",
                                    modelId, action, data.getEvents().entrySet().stream()
                                            .filter(e -> e.getValue().contains(event)).mapToInt(java.util.Map.Entry::getKey)
                                            .findFirst().orElse(-1), event.resourceSlotIndex(),
                                    data.getResourcePath(event.resourceSlotIndex()));
                        }
                    }
                }
            }
        }
        assertTrue(actions >= 5, "representative forms must expose hurt reaction actions");
        System.out.printf("hurt-reaction-observation actions=%d soundEvents=%d%n", actions, sounds);
    }
}
