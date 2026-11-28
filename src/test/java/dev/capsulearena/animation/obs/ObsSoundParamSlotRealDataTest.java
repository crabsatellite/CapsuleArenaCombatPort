package dev.capsulearena.animation.obs;

import dev.capsulearena.content.ContentIdentity;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
class ObsSoundParamSlotRealDataTest {
    @Test void realSniperActionUsesParamXNotSelfResourceIndexForSound() throws Exception {
        byte[] data=Files.readAllBytes(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/2298.mod")));
        var mod=dev.capsulearena.format.ZoaModParser.parse(data,"2298.mod");
        var store=ObsDataStore.parse(data,mod.getKudizOffset());
        System.out.println("model2298 kudiz="+mod.getKudizOffset()+" actions="+store.getAnimations().size());
        assertEquals(282065,mod.getKudizOffset(),"hash-pinned model structural offset");
        var action=store.getAnimation("atk02_sniper02");assertNotNull(action,"computed Kudiz offset must expose source action");
        var sound=action.getEventsAtFrame(4).stream().filter(e->e.resolvedType()==AnimEventType.SOUND).findFirst().orElseThrow();
        assertEquals(-1,sound.resourceIndex,"serialized -1 targets ThisEvent, not resource slot -1");
        assertEquals(1,sound.resourceSlotIndex());
        assertEquals("sdrs\\0003.zsd",action.getResourcePath(sound.resourceSlotIndex()));
    }
}
