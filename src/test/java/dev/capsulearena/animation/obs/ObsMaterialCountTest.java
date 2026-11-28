package dev.capsulearena.animation.obs;

import org.junit.jupiter.api.Test;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;

/** LoadKudiz reads every material entry its count names; the count has no upper bound. */
class ObsMaterialCountTest {
    private static final int ENTRY = 0x144;

    /** Version word, then the Kudiz section: materials, Global_Script, one ordinary action. */
    private static byte[] model(int materials) {
        var buf = ByteBuffer.allocate(4 + 4 + materials * ENTRY + 4 + (4 + 0x80 + 1) + (4 + 0x80 + 0x80 + 1))
                .order(ByteOrder.LITTLE_ENDIAN);
        buf.putInt(0xC6E9).putInt(materials);
        for (int index = 0; index < materials; index++) {
            int start = buf.position();
            buf.putFloat(start + 0x140, 1.0f); // last of the 17 material fields
            buf.position(start + ENTRY);
        }
        buf.putInt(2);
        int globalStart = buf.position();
        buf.putInt(globalStart + 4 + 0x80 + 1);
        name(buf, "Global_Script");
        buf.put((byte) 0);
        buf.putInt(buf.capacity());
        name(buf, "stay1");
        name(buf, "anrs\\0001.ani");
        buf.put((byte) 0);
        return buf.array();
    }

    private static void name(ByteBuffer buf, String text) {
        int start = buf.position();
        buf.put(text.getBytes(StandardCharsets.UTF_16LE));
        buf.position(start + 0x80);
    }

    @Test void aMaterialTableBeyondSixtyFourEntriesStillReadsTheActionTable() {
        for (int materials : new int[]{3, 64, 65, 119}) {
            byte[] bytes = model(materials);
            for (var store : new ObsDataStore[]{ObsDataStore.parse(bytes, 4), ObsDataStore.parse(bytes)}) {
                assertEquals(materials, store.getMaterialCount(), "materials " + materials);
                assertTrue(store.hasCompleteCommonActionTable(), "materials " + materials);
                assertEquals(java.util.List.of("Global_Script", "stay1"),
                        store.getCommonActions().stream().map(ObsDataStore.CommonAction::action).toList());
            }
        }
    }

    @Test void aCountWhoseEntriesCannotFitIsRefused() {
        byte[] bytes = model(3);
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(4, 100_000);
        assertFalse(ObsDataStore.parse(bytes, 4).hasCompleteCommonActionTable());
    }
}
