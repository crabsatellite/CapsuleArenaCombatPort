package dev.capsulearena.combat;

import java.util.Arrays;
import java.util.function.IntFunction;

/** Server observations for timed and weapon-driven form routes within one actor's live form. */
public final class SourceFormRouteObservation {
    private static final int ORDINARY_WEAPON_SLOTS = 3;
    private static final long NANOS_PER_MILLISECOND = 1_000_000;
    private static final long WEAPON_OBSERVATION_NANOS = 8_000_000_000L;

    public record Magazine(int weapon, int ammo) {}

    private final Magazine[] magazines = new Magazine[ORDINARY_WEAPON_SLOTS];
    private Object world;
    private Object magazineOwner;
    private String room;
    private String form;
    private long entered;
    private long weaponObserved;
    private int weaponSlot;

    public void clear() {
        world = null;
        magazineOwner = null;
        room = null;
        form = null;
        Arrays.fill(magazines, null);
        consumeWeapon();
    }

    /** Returns an observed debit's one-based slot, or zero if the sample cannot establish it. */
    public int observe(Object world, String room, String form, Object magazineOwner, long now, int selected,
                       IntFunction<Magazine> readMagazine) {
        if (this.world != world || !room.equals(this.room) || !form.equals(this.form)) {
            clear();
            this.world = world;
            this.room = room;
            this.form = form;
            entered = now;
        }
        if (this.magazineOwner != magazineOwner) {
            Arrays.fill(magazines, null);
            consumeWeapon();
            this.magazineOwner = magazineOwner;
        }
        if (weaponSlot != 0 && now - weaponObserved > WEAPON_OBSERVATION_NANOS) consumeWeapon();
        int spent = 0;
        for (int i = 0; i < magazines.length; i++) {
            Magazine previous = magazines[i];
            Magazine current = readMagazine.apply(i);
            if (i == selected && previous != null && current != null && current.weapon() > 0
                    && previous.weapon() == current.weapon() && current.ammo() >= 0 && current.ammo() < previous.ammo())
                spent = i + 1;
            magazines[i] = current;
        }
        return spent;
    }

    public void retainWeapon(int slot, long now) {
        if (form != null && weaponSlot == 0 && slot >= 1 && slot <= ORDINARY_WEAPON_SLOTS) {
            weaponSlot = slot;
            weaponObserved = now;
        }
    }

    public boolean hasWeapon(int slot, long now) {
        return form != null && slot != 0 && weaponSlot == slot
                && now - weaponObserved >= 0 && now - weaponObserved <= WEAPON_OBSERVATION_NANOS;
    }

    public void consumeWeapon() {
        weaponSlot = 0;
    }

    public boolean elapsed(int milliseconds, long now) {
        return form != null && now - entered >= milliseconds * NANOS_PER_MILLISECOND;
    }
}
