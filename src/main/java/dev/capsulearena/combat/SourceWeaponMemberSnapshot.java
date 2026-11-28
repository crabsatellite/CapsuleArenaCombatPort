package dev.capsulearena.combat;

import java.util.*;

/** An authenticated pose bank: ordinary Unit+902+slot*200 ordinals OR the
 * exact declared ordinary Lua query bank. Sampling never implies a factory call. No
 * first-available-barrel substitution. An absent node uses native fallback. */
public record SourceWeaponMemberSnapshot(int memberIndex, String nodeName, SourceHardpointSnapshot pose) {
    public static final int MAX_MEMBERS = 64; // Ordinary max19, exact direct-Lua max34; bounded MC transport, not a native list cap.
    public static boolean validBatch(List<SourceWeaponMemberSnapshot> samples, int entity, String form, int slot,
                                     int ammo, List<String> sourceNodes) {
        if (samples == null || samples.size() > MAX_MEMBERS) return false;
        var seen = new HashSet<Integer>();
        for (var sample : samples) {
            if (sample == null || sample.pose() == null || sample.memberIndex() < 0 || sample.memberIndex() >= sourceNodes.size()
                    || !sourceNodes.get(sample.memberIndex()).equals(sample.nodeName()) || !seen.add(sample.memberIndex())
                    || !sample.pose().matches(entity, form, slot, ammo)) return false;
        }
        return true;
    }
}
