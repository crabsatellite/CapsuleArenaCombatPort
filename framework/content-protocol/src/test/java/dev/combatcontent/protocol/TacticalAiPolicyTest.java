package dev.combatcontent.protocol;

import org.junit.jupiter.api.Test;
import java.util.Map;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class TacticalAiPolicyTest {
    private TacticalAiPolicy policy() {
        return new TacticalAiPolicy(new ContentId("example:ai/medium"),"medium","opportunity",600,2500,
                450,600,1500,700,3000,.2f,.18f,true,false,false,true,true,"defensive");
    }
    @Test void importsAnIndependentHashedProfileThroughTheExistingPackTransport() throws Exception {
        var expected = policy();
        byte[] bytes = expected.document().encode();
        var manifest = new PackManifest(new ContentId("example:ai"),"CC0-1.0",List.of(
                new PackManifest.Entry(expected.id(),"host_data","medium.ai.json",FolderPack.sha256(bytes))));
        var loaded = FolderPack.load(manifest.encode(),Map.of("medium.ai.json",bytes));
        assertEquals(expected,TacticalAiPolicy.decode(loaded.hostData().get(expected.id())));
        bytes[bytes.length / 2] ^= 1;
        assertThrows(java.io.IOException.class,()->FolderPack.load(manifest.encode(),Map.of("medium.ai.json",bytes)));
    }
    @Test void malformedCapabilitiesAndNegativeTimingsAreRefusedAtImport() {
        var row = policy().document().data();
        row.addProperty("attackIntervalMs",-1);
        assertThrows(IllegalArgumentException.class,()->TacticalAiPolicy.decode(
                new HostDataDocument(policy().id(),TacticalAiPolicy.PROFILE,row)));
        row.addProperty("attackIntervalMs",600); row.addProperty("strafe",1);
        assertThrows(IllegalArgumentException.class,()->TacticalAiPolicy.decode(
                new HostDataDocument(policy().id(),TacticalAiPolicy.PROFILE,row)));
    }
}
