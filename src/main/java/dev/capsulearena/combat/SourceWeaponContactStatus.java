package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** 004CF5C0 -> 004C1CD0 -> 0064CD30 -> 006CD800, not combo-zero self activation. */
public final class SourceWeaponContactStatus {
    public record Profile(int statusId, int feature, int target, int durationTicks,
                          boolean vaccineRemovable, boolean supported) {}
    private static final Map<Integer, Profile> PROFILES = new HashMap<>();
    private static final Map<Integer, Boolean> VACCINE_FLAGS = new HashMap<>();
    private static final Map<Integer, Boolean> HURT_FLAGS = new HashMap<>();
    /** Victim (UseTarget 3) feature consumers this framework implements. The
     * registry's flag predates them, so a profile with one of these features
     * is admitted even where the registry still marks it unsupported. */
    private static final java.util.Set<Integer> IMPLEMENTED_VICTIM_FEATURES = java.util.Set.of(SourceStatusPull.FEATURE);
    private static boolean loaded;
    private SourceWeaponContactStatus() {}
    private static synchronized void load() {
        if (loaded) return;
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(
                ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/weapon-contact-status.json"))) {
            if (stream == null) throw new IllegalStateException("missing contact status source registry");
            var root = JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            if (root.get("schemaVersion").getAsInt() != 1) throw new IllegalStateException("contact status schema differs");
            for (var entry : root.getAsJsonObject("profiles").entrySet()) {
                var p = entry.getValue().getAsJsonObject(); int id = Integer.parseInt(entry.getKey());
                var source = SourceCombatItemRegistry.getStatusProfile(id);
                if (source == null || source.featureRaw() != p.get("featureRaw").getAsInt()
                        || source.useTargetRaw() != p.get("useTargetRaw").getAsInt()
                        || source.durationTicks20() != p.get("durationTicks20").getAsInt())
                    throw new IllegalStateException("contact status profile drift " + id);
                boolean implemented = source.useTargetRaw() == 3 && IMPLEMENTED_VICTIM_FEATURES.contains(source.featureRaw());
                PROFILES.put(id, new Profile(id, source.featureRaw(), source.useTargetRaw(), source.durationTicks20(),
                        p.get("vaccineRemovableRaw").getAsInt() == 1,
                        p.get("contactConsumerSupported").getAsBoolean() || implemented));
            }
            for (var entry : root.getAsJsonObject("vaccineFlags").entrySet())
                VACCINE_FLAGS.put(Integer.parseInt(entry.getKey()), entry.getValue().getAsInt() == 1);
            for (var entry : root.getAsJsonObject("hurtFlags").entrySet())
                HURT_FLAGS.put(Integer.parseInt(entry.getKey()), entry.getValue().getAsInt() == 1);
            loaded = true;
        } catch (Exception error) { throw new IllegalStateException("cannot load contact status source registry", error); }
    }
    public static Profile profile(int id) { load(); return PROFILES.get(id); }
    public static boolean vaccineRemovable(int id) { load(); return VACCINE_FLAGS.getOrDefault(id, false); }
    /** Type12+C5 -> active effect+8E, independent of Feature and Vaccine. */
    public static boolean hurtOverride(int id) { load(); return HURT_FLAGS.getOrDefault(id, false); }
    /** 693430 consults the victim effect bank; CMissile's64F6B0 does not. */
    public static int commandHurtType(WeaponSlot slot, SourceHitReactionProfile.CommandSource family, boolean victimHurtOverride) {
        if(family!=SourceHitReactionProfile.CommandSource.TARGET_AWARE_RAY
                &&family!=SourceHitReactionProfile.CommandSource.RAY_WITHOUT_TARGET
                &&family!=SourceHitReactionProfile.CommandSource.MOVING_PROJECTILE)
            throw new IllegalArgumentException("not a ray/missile hurt resolver");
        var source=slot.getSourceProfile();
        if(!hurtOverride(source.specialFeatureId()))return source.hurtTypeRaw();
        // Current84 packaged actor slots have no C5 override. Native object0
        // is not the collision victim; its lookup/effect binding is unproved.
        if(family==SourceHitReactionProfile.CommandSource.RAY_WITHOUT_TARGET)
            throw new IllegalStateException("unbound native object0 hurt override");
        return family!=SourceHitReactionProfile.CommandSource.TARGET_AWARE_RAY || !victimHurtOverride ? 1 : 0;
    }
    /** Feature 33: 0x6CD800 drags the victim toward its attacker. */
    public static boolean pullsTowardAttacker(int id) {
        return feature(id, SourceStatusPull.FEATURE);
    }
    public static boolean boostZero(int id) {
        return feature(id, 5);
    }
    public static boolean supported(int id) { var p = profile(id); return p != null && p.supported(); }
    public static boolean feature(int id, int feature) {
        var p = profile(id); return p != null && p.supported() && p.feature() == feature;
    }
    public static int admittedVictimStatus(WeaponSlot slot) {
        return slot == null ? 0 : admittedVictimStatus(slot.getSourceWeaponId(), slot.getSourceProfile().specialFeatureId());
    }
    public static int admittedVictimStatus(int weaponId, int id) {
        if (weaponId <= 0 || weaponId >= 48000 && weaponId <= 48999) return 0;
        var p = profile(id);
        return p != null && p.supported() && p.target() == 3 ? id : 0;
    }
}
