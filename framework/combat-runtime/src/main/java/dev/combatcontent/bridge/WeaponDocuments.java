package dev.combatcontent.bridge;

import dev.combatcontent.kernel.MagazineRecharge;
import dev.combatcontent.protocol.WeaponDocument;

/** Shared resource-policy compiler; no game, private profile or script dependency. */
public final class WeaponDocuments {
    private WeaponDocuments() {}
    public static MagazineRecharge.Policy recovery(WeaponDocument document) {
        var r = document.recovery();
        return new MagazineRecharge.Policy(MagazineRecharge.Mode.valueOf(r.mode().name()),r.threshold(),r.updatesPerStep(),
                MagazineRecharge.Overflow.valueOf(r.overflow().name()),MagazineRecharge.Full.valueOf(r.full().name()));
    }
}
