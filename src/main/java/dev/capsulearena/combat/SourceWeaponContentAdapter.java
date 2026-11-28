package dev.capsulearena.combat;

import dev.combatcontent.protocol.*;
import dev.capsulearena.data.UnitDefinition;
import java.nio.charset.StandardCharsets;

/** Private translation only. Source identity/ABI and action/delivery bindings stay outside the protocol. */
public final class SourceWeaponContentAdapter {
    private SourceWeaponContentAdapter() {}
    public static WeaponDocument document(UnitDefinition.CombatWeapon weapon) {
        var source = SourceWeaponReload.definition(weapon.getSourceWeaponId());
        var recovery = new WeaponDocument.Recovery(source.modeRaw() == 0 ? WeaponDocument.RecoveryMode.PER_ROUND
                : WeaponDocument.RecoveryMode.EMPTY_MAGAZINE,source.thresholdRaw(),SourceWeaponReload.UPDATES_PER_TICK,
                WeaponDocument.Overflow.DISCARD,WeaponDocument.Full.KEEP);
        String key = weapon.getDamage()+"/"+weapon.getRange()+"/"+weapon.getAmmo()+"/"+weapon.getCooldownTicks()+"/"+weapon.getComboMax()+"/"+recovery;
        var id = new ContentId("compat:weapon/"+FolderPack.sha256(key.getBytes(StandardCharsets.UTF_8)));
        return new WeaponDocument(id,weapon.getDamage(),weapon.getRange(),weapon.getAmmo(),.05,weapon.getCooldownTicks(),Math.max(1,Math.min(5,weapon.getComboMax())),recovery);
    }
}
