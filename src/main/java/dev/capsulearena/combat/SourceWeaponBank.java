package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.function.IntToDoubleFunction;

/**
 * Persistent form-local weapon storage: 6BB150 initializes both banks once;
 * 6798F0/6B9600 select an existing bank, and 6B6570 ticks both normal triplets.
 * This holds capacity clocks, not a second attack FSM or queued attacks.
 */
public final class SourceWeaponBank {
    public record Definition(int defaultSlot, String alternateFormId) {}
    public record SlotState(int weaponId, int ammo, float reloadProgress, int cooldown) {}
    /** A2A +12/+0E/+0A; CFunnel+9F9 and CFang+DE9 retain the birth bank. */
    public record ActorOrigin(int bankIndex, int slot, int weaponId) {}
    private static final Map<String, Definition> DEFINITIONS = loadDefinitions();
    final WeaponSlot[] slots;
    final int[] cooldowns = new int[4];
    private final String formId;
    private final boolean alternate;
    private GuardSystem guardState;

    public SourceWeaponBank(String formId, boolean alternate, WeaponSlot... slots) {
        if (slots.length != 4) throw new IllegalArgumentException("source bank needs four slots");
        this.formId = formId;
        this.alternate = alternate;
        this.slots = slots.clone();
        for (WeaponSlot slot : slots)
            if (slot == null) throw new IllegalArgumentException("use an explicit disabled slot");
    }
    public String formId() { return formId; }
    public boolean alternate() { return alternate; }
    /** Native standard/alternate controllers persist across R and Tag. A new
     * attack FSM must not refill an already depleted form-local shield. */
    public GuardSystem guardState(SourceGuardProfile profile) {
        if (guardState == null) guardState = new GuardSystem(profile);
        return guardState;
    }
    public WeaponSlot slot(int index) { return slots[index]; }
    public int cooldown(int index) { return cooldowns[index]; }
    public ActorOrigin actorOrigin(WeaponSlot weapon) {
        for (int i = 0; i < 3; i++)
            if (slots[i] == weapon && isNormalActor(weapon))
                return new ActorOrigin(alternate ? 1 : 0, i, weapon.sourceWeaponId);
        return null;
    }
    public static boolean isNormalActor(WeaponSlot weapon) {
        return weapon != null && weapon.isEnabled()
                && weapon.getSpecialAttackFamily() == SpecialAttackFamily.NONE
                && (weapon.getDeliveryKind() == WeaponDeliveryKind.FUNNEL
                    || weapon.getDeliveryKind() == WeaponDeliveryKind.REMOTE_MELEE);
    }
    /** Exact bank/slot/id, not a weapon-id search across unrelated forms. */
    public static SourceWeaponBank resolveActorBank(Iterable<SourceWeaponBank> banks,
                                                   ActorOrigin origin) {
        if (origin == null || origin.bankIndex < 0 || origin.bankIndex > 1
                || origin.slot < 0 || origin.slot >= 3 || origin.weaponId <= 0) return null;
        SourceWeaponBank found = null;
        for (var bank : banks) {
            if ((bank.alternate ? 1 : 0) != origin.bankIndex) continue;
            var weapon = bank.slots[origin.slot];
            if (!isNormalActor(weapon) || weapon.sourceWeaponId != origin.weaponId) continue;
            if (found != null) return null;
            found = bank;
        }
        return found;
    }
    /** Pre-origin NBT compatibility is allowed only for one unambiguous actor slot. */
    public static ActorOrigin recoverLegacyActorOrigin(Iterable<SourceWeaponBank> banks,
                                                       int weaponId) {
        ActorOrigin found = null;
        for (var bank : banks) for (int i = 0; i < 3; i++) {
            var weapon = bank.slots[i];
            if (!isNormalActor(weapon) || weapon.sourceWeaponId != weaponId) continue;
            if (found != null) return null;
            found = new ActorOrigin(bank.alternate ? 1 : 0, i, weaponId);
        }
        return found;
    }
    public static Definition definition(String formId) {
        return DEFINITIONS.get(formId);
    }
    /** Ordinary CMissile holds its own type10 grid after R. Lookup is limited
     * to this unit's already-owned form banks, never a global weapon/item table.
     * Empty magazines and parked banks do not erase authored contact identity.
     */
    public static WeaponSlot findOwnedWeaponById(Iterable<SourceWeaponBank> banks,int weaponId){
        if(weaponId<=0)return null;
        for(var bank:banks)for(var weapon:bank.slots)
            if(weapon.getSourceWeaponId()==weaponId)return weapon;
        return null;
    }
    /** 0x006BB150 rebuilding this bank position for a new record: each populated slot gets its
     * record's full ammo while the reload accumulator (slot+4) and cooldown (slot+8) stay as the
     * position held them; an empty slot is cleared. {@code position} is the bank that held this
     * position before (null for a fresh position). */
    public void rebuildOver(SourceWeaponBank position) {
        if (position == null) return;
        for (int i = 0; i < 4; i++) {
            if (slots[i].sourceWeaponId <= 0) continue;
            slots[i].refillKeepingAccumulator(position.slots[i]);
            cooldowns[i] = position.cooldowns[i];
        }
    }
    /** How CUnit::Add (0x67A520) and its refill (0x693110) read a weapon's feature link (+0x84,
     * looked up as a type-0x0C record) at respawn. */
    public enum RespawnLink {
        /** No link, or a link that resolves to no type-0x0C record. */
        NONE,
        /** A type-0x0C record whose kind byte (+0xCA) is 7, 0x13 or 0x15. */
        KEPT,
        /** Any other type-0x0C record. */
        OTHER
    }

    public static RespawnLink respawnLink(int featureKindOrMinusOne, int featureId) {
        if (featureId == 0 || featureKindOrMinusOne < 0) return RespawnLink.NONE;
        return featureKindOrMinusOne == 7 || featureKindOrMinusOne == 0x13 || featureKindOrMinusOne == 0x15
                ? RespawnLink.KEPT : RespawnLink.OTHER;
    }

    /**
     * CUnit::Add (0x67A520) at respawn keeps both banks in place. Given fresh banks of the forms the
     * banks held ({@code standard} at native bank 0, {@code alternate} at bank 1) and the states the
     * banks had before, this leaves exactly what the original leaves:
     * <ul>
     * <li>0x693110 refills slots 0-2 of both banks to the record's ammo, except a {@code KEPT}
     *     link, which keeps its ammo;</li>
     * <li>each standard slot 0-2 then gets reload and cooldown 0, except a {@code KEPT} link,
     *     which keeps both (0x67A960..0x67AAB7);</li>
     * <li>each alternate slot 0-2 gets reload and cooldown 0 only when its link is {@code NONE};
     *     for an {@code OTHER} link the original writes zero into the standard slot's fields
     *     instead (0x67AB7C), so the alternate keeps both;</li>
     * <li>slot 3 of either bank is untouched.</li>
     * </ul>
     * The unit multipliers the refill applies to the standard bank's ranged types (+0xC6C/+0xC6E)
     * are 1 for every unit, so the record's ammo is the slot's maximum.
     *
     * @return false (nothing restored for that bank) if a bank's weapons differ from its states
     */
    public static boolean restoreForRespawn(SourceWeaponBank standard, List<SlotState> standardBefore,
                                            SourceWeaponBank alternate, List<SlotState> alternateBefore,
                                            java.util.function.Function<WeaponSlot, RespawnLink> linkOf) {
        var standardStates = new java.util.ArrayList<>(standard.snapshot());
        for (int i = 0; i < 3; i++) {
            var weapon = standard.slots[i];
            if (weapon.sourceWeaponId > 0
                    && linkOf.apply(weapon) == RespawnLink.KEPT)
                standardStates.set(i, standardBefore.get(i));
        }
        standardStates.set(3, standardBefore.get(3));
        java.util.List<SlotState> alternateStates = null;
        if (alternate != null && alternateBefore != null) {
            alternateStates = new java.util.ArrayList<>(alternate.snapshot());
            for (int i = 0; i < 3; i++) {
                var weapon = alternate.slots[i];
                if (weapon.sourceWeaponId <= 0) continue;
                var link = linkOf.apply(weapon);
                var fresh = alternateStates.get(i);
                var before = alternateBefore.get(i);
                boolean zero = link == RespawnLink.NONE;
                alternateStates.set(i, new SlotState(fresh.weaponId(),
                        link == RespawnLink.KEPT ? before.ammo() : fresh.ammo(),
                        zero ? 0f : before.reloadProgress(), zero ? 0 : before.cooldown()));
                if (link == RespawnLink.OTHER) {
                    var standardState = standardStates.get(i);
                    standardStates.set(i, new SlotState(standardState.weaponId(), standardState.ammo(), 0f, 0));
                }
            }
            alternateStates.set(3, alternateBefore.get(3));
        }
        boolean restored = standard.restore(standardStates);
        if (alternateStates != null) restored &= alternate.restore(alternateStates);
        return restored;
    }

    public List<SlotState> snapshot() {
        var result = new java.util.ArrayList<SlotState>(4);
        for (int i = 0; i < 4; i++)
            result.add(new SlotState(slots[i].sourceWeaponId, slots[i].getAmmoCurrent(),
                    slots[i].getReloadProgress(), cooldowns[i]));
        return List.copyOf(result);
    }
    public boolean restore(List<SlotState> states) {
        if (states.size() != 4) return false;
        for (int i = 0; i < 4; i++) {
            var state = states.get(i);
            if (state.weaponId != slots[i].sourceWeaponId || state.ammo < 0
                    || state.ammo > slots[i].ammoMax || state.cooldown < 0
                    || !Float.isFinite(state.reloadProgress) || state.reloadProgress < 0
                    || (slots[i].reloadTimeTicks > 0
                        ? state.reloadProgress >= slots[i].reloadTimeTicks
                        : state.reloadProgress != 0)) return false;
        }
        for (int i = 0; i < 4; i++) {
            var state = states.get(i);
            slots[i].restoreCapacityState(state.ammo, state.reloadProgress);
            cooldowns[i] = state.cooldown;
        }
        return true;
    }
    public void tickInactiveNormalWeapons(IntToDoubleFunction reloadRate) {
        tickInactiveNormalWeapons(reloadRate, false);
    }
    public void tickInactiveNormalWeapons(IntToDoubleFunction reloadRate, boolean inhibited) {
        for (int update = 0; update < SourceWeaponReload.UPDATES_PER_TICK; update++)
            advanceInactiveNormalWeapons(update, reloadRate, inhibited);
    }
    /** One source update of 0x6B6570 over this inactive bank: slots 0..2 count their
     * cooldown down and reload (native 6B6570 loops slots 0..2 in BOTH banks; the +88C
     * clock belongs to item slot 4, not key-4 fatal, which is bank slot 3). Slots share
     * no state, so updates 0..2 equal one whole tick slot by slot. */
    public void advanceInactiveNormalWeapons(int update, IntToDoubleFunction reloadRate, boolean inhibited) {
        for (int i = 0; i < 3; i++) {
            if (cooldowns[i] > 0) cooldowns[i]--;
            if (inhibited) slots[i].clearFromSourceReloadInhibition();
            else slots[i].advanceSourceReloadUpdate(update, (float) reloadRate.applyAsDouble(i), slots[i].reloadThreshold());
        }
    }
    /**
     * 6B6570's standard-bank loop in tag mode: three source updates, each over
     * slots 0..2 in order, so the carry (0x6B6895) sees every present slot of every
     * update, and a slot whose weapon arms the carry reads the carry's threshold
     * as the update reaches it. Without an armed carry and a carry weapon this
     * equals {@link WeaponSlot#tickReload(float)} slot by slot: slots share no state.
     * {@code increments} are the per-slot rates the caller resolved for this tick.
     */
    public void tickStandardReloadWithTagCarry(float[] increments, SourceTagCarryReload carry) {
        for (int update = 0; update < SourceWeaponReload.UPDATES_PER_TICK; update++)
            advanceStandardReloadWithTagCarry(update, increments, carry);
    }
    /** One source update of {@link #tickStandardReloadWithTagCarry}: slots 0..2 in order. */
    public void advanceStandardReloadWithTagCarry(int update, float[] increments, SourceTagCarryReload carry) {
        if (alternate || increments.length != 3 || carry == null)
            throw new IllegalArgumentException("tag carry advances the standard bank only");
        for (int i = 0; i < 3; i++) {
            var slot = slots[i];
            if (!slot.isEnabled()) continue;
            carry.observe(increments[i]);
            slot.advanceSourceReloadUpdate(update, increments[i],
                    carry.slotThreshold(slot.getSourceProfile().specialFeatureId(), slot.reloadThreshold()));
        }
    }
    /** {@link #tickInactiveNormalWeapons(IntToDoubleFunction, boolean)} for the standard bank in tag mode. */
    public void tickInactiveStandardWithTagCarry(IntToDoubleFunction reloadRate, boolean inhibited,
                                                 SourceTagCarryReload carry) {
        for (int update = 0; update < SourceWeaponReload.UPDATES_PER_TICK; update++)
            advanceInactiveStandardWithTagCarry(update, reloadRate, inhibited, carry);
    }
    /** One source update of {@link #tickInactiveStandardWithTagCarry}. */
    public void advanceInactiveStandardWithTagCarry(int update, IntToDoubleFunction reloadRate, boolean inhibited,
                                                    SourceTagCarryReload carry) {
        var increments = new float[3];
        for (int i = 0; i < 3; i++) {
            if (cooldowns[i] > 0) cooldowns[i]--;
            if (inhibited) slots[i].clearFromSourceReloadInhibition();
            else increments[i] = (float) reloadRate.applyAsDouble(i);
        }
        if (!inhibited) advanceStandardReloadWithTagCarry(update, increments, carry);
    }
    /** 0x667204..0x66724F: slot {@code index} of the standard bank takes the carry. */
    public boolean restoreTagCarry(int index, SourceTagCarryReload carry) {
        return !alternate && index >= 0 && index < 4 && carry != null
                && slots[index].restoreTagCarry(carry.count(), carry.accumulator());
    }
    private static Map<String, Definition> loadDefinitions() {
        String path = ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/weapon_banks.json");
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if (stream == null) throw new IllegalStateException("missing " + path);
            var root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            var result = new HashMap<String, Definition>();
            for (var entry : root.getAsJsonObject("profiles").entrySet()) {
                var value = entry.getValue().getAsJsonObject();
                result.put(entry.getKey(), new Definition(value.get("defaultSlot").getAsInt(),
                        value.get("alternateFormId").getAsString()));
            }
            return Map.copyOf(result);
        } catch (Exception error) {
            throw new IllegalStateException("source weapon bank definitions unavailable", error);
        }
    }
}
