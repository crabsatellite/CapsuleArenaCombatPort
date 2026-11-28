package dev.capsulearena.client.camera;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import static org.junit.jupiter.api.Assertions.*;

class SourceSpecialCameraScriptSessionCorpusTest {
    @Test void everyAttributedLocalAndTargetLocalProgramExecutesThreeSourceSecondsFailClosed() {
        var failures = new ArrayList<String>();
        int programs = 0;
        for (var weaponEntry : SourceSpecialCameraRegistry.root().weapons().entrySet()) {
            int weaponId = Integer.parseInt(weaponEntry.getKey());
            for (var roleEntry : weaponEntry.getValue().roles().entrySet()) {
                for (boolean targetLocal : new boolean[]{false, true}) {
                    programs++;
                    try {
                        var session = new SourceSpecialCameraScriptSession(
                                weaponId, roleEntry.getKey(),
                                new SourceSpecialCameraStateMachine.NormalProfile(100, 300, 40, 1),
                                !targetLocal, targetLocal);
                        for (int update = 0; update < 180; update++) {
                            session.invokeSourceScript((id, size) -> 0, 0.0f);
                            session.advanceCameraSourceUpdate();
                        }
                    } catch (RuntimeException exception) {
                        failures.add(weaponId + ":" + roleEntry.getKey() + ":"
                                + roleEntry.getValue().function() + ":targetLocal="
                                + targetLocal + ":" + exception.getMessage());
                    }
                }
            }
        }
        assertEquals(1186, programs);
        assertEquals(2,failures.size(),String.join("\n",failures));
        assertTrue(failures.stream().anyMatch(value->value.startsWith(
                "43711:ranged:ARIOSASCALRONMSSpecialAttack:targetLocal=true:")
                &&value.contains("pCamersa pc=375")),String.join("\n",failures));
        assertTrue(failures.stream().anyMatch(value->value.startsWith(
                "43721:ranged:DIAOCHANQUBELEYSpecialAttack:targetLocal=true:")
                &&value.contains("pCamersa pc=372")),String.join("\n",failures));
    }
}
