package dev.capsulearena.hud;

import dev.capsulearena.data.HudPersona;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The events and shows of one piloted unit's {@link HudPersona}, from one {@link Observation} per client tick (20 Hz)
 * and the server's kill notices. Pure: the renderer draws what {@link #shows()} and the getters return. A show's
 * time runs only while the HUD is visible, so one fired during a special's cinematic (which hides the HUD) is seen
 * in full when it ends. Variants are chosen deterministically from the unit, the rule and its occurrence (stamps:
 * from the target), so a replay draws the same texts.
 */
public final class PersonaHudRuntime {
    public static final int TICKS_PER_SECOND = 20;
    /** Fade-in and fade-out of a timed show, in ticks. */
    public static final int FADE_IN = 3, FADE_OUT = 5;

    /** One client tick of the piloted unit. {@code heldTargets}: units whose special-hurt owner is this unit. */
    public record Observation(int unitId, boolean hudVisible, float specialFraction, int specialSequence,
                              int specialHitTargets, List<Integer> heldTargets, int[] ammoCurrent, int[] ammoMax,
                              boolean guarding, float boostFraction, boolean idle, int damageSequence,
                              int damageRaw, float healthFraction, int ammoResets) {
        public Observation {
            heldTargets = List.copyOf(heldTargets);
            ammoCurrent = ammoCurrent.clone();
            ammoMax = ammoMax.clone();
            if (ammoCurrent.length != 4 || ammoMax.length != 4) throw new IllegalArgumentException("four weapon slots");
        }
    }

    /** A rule's text on screen: one sprite per line, at its place ({@code targetId} for stamps, else -1). */
    public record Show(String place, List<String> sprites, float alpha, int targetId) {}

    private static final class Active {
        final String place;
        final List<String> sprites;
        final int duration;
        int elapsed;

        Active(String place, List<String> sprites, int duration) {
            this.place = place;
            this.sprites = sprites;
            this.duration = duration;
        }
    }

    private final HudPersona persona;
    private Observation previous;
    private final Map<String, Active> active = new LinkedHashMap<>();
    private final Map<Integer, Long> lastFired = new HashMap<>();
    private final Map<Integer, Integer> occurrences = new HashMap<>();
    private final Set<Integer> heldEver = new LinkedHashSet<>();
    private int unit = -1;
    private long tick;
    private int idleTicks;
    private long damageTotal;
    private int kills;
    private List<Integer> held = List.of();

    public PersonaHudRuntime(HudPersona persona) {
        this.persona = Objects.requireNonNull(persona);
    }

    public HudPersona persona() {
        return persona;
    }

    public int unitId() {
        return unit;
    }

    public long tick() {
        return tick;
    }

    /** One client tick of the piloted unit. */
    public void observe(Observation o) {
        Observation p = previous;
        if (p != null && p.unitId() != o.unitId()) throw new IllegalStateException("persona runtime belongs to one unit");
        unit = o.unitId();
        tick++;
        held = o.heldTargets();
        heldEver.addAll(held);
        if (p == null) fire("mount", o);
        else {
            for (HudPersona.Rule rule : persona.rules()) {
                boolean happened = switch (rule.on()) {
                    case "special_charging" -> p.specialFraction() < rule.value() && o.specialFraction() >= rule.value()
                            && o.specialFraction() < 1;
                    case "special_ready" -> p.specialFraction() < 1 && o.specialFraction() >= 1;
                    case "special_used" -> o.specialSequence() != p.specialSequence();
                    case "special_hit" -> p.specialHitTargets() == 0 && o.specialHitTargets() > 0;
                    case "weapon_empty" -> o.ammoMax()[rule.slot()] > 0 && p.ammoCurrent()[rule.slot()] > 0
                            && o.ammoCurrent()[rule.slot()] == 0;
                    case "all_weapons_empty" -> allEmpty(o) && !allEmpty(p);
                    case "ammo_reset" -> o.ammoResets() > p.ammoResets();
                    case "guard" -> !p.guarding() && o.guarding();
                    case "boost_low" -> p.boostFraction() >= rule.value() && o.boostFraction() < rule.value();
                    case "idle" -> o.idle() && idleTicks + 1 == ticks(rule.value());
                    default -> false; // mount: first observation; kill: notices; special_target: stamps
                };
                if (happened) fire(rule, o);
            }
            if (o.damageSequence() != p.damageSequence() && o.damageRaw() > 0) damageTotal += o.damageRaw();
        }
        idleTicks = o.idle() ? idleTicks + 1 : 0;
        if (o.hudVisible()) {
            active.values().forEach(a -> a.elapsed++);
            active.values().removeIf(a -> a.elapsed >= a.duration);
        }
        previous = o;
    }

    /** The server's notice that this unit destroyed {@code victimId}. */
    public void kill(int victimId) {
        kills++;
        if (previous != null) fire("kill", previous);
    }

    /** Timed shows by place, then a stamp per held target. */
    public List<Show> shows() {
        List<Show> out = new ArrayList<>();
        for (Active a : active.values()) out.add(new Show(a.place, a.sprites, alpha(a), -1));
        for (int r = 0; r < persona.rules().size(); r++) {
            HudPersona.Rule rule = persona.rules().get(r);
            if (!rule.show().equals("stamp")) continue;
            for (int target : held) out.add(new Show("stamp", pick(rule, r, target), 1f, target));
        }
        return Collections.unmodifiableList(out);
    }

    /** The sprite an element shows now: its ticker show while one is active, else its cycle's current sprite. */
    public String elementSprite(HudPersona.Element element, List<Show> shows) {
        if (element.slot().equals("ticker"))
            for (Show s : shows) if (s.place().equals("ticker")) return s.sprites().getFirst();
        if (element.cycleSeconds() <= 0 || element.sprites().size() == 1) return element.sprites().getFirst();
        long period = Math.max(1, ticks(element.cycleSeconds()));
        return element.sprites().get((int) ((tick / period) % element.sprites().size()));
    }

    /** The element's turn now, in degrees. */
    public double elementTurn(HudPersona.Element element, float partialTick) {
        return element.spinDegreesPerSecond() * (tick + partialTick) / TICKS_PER_SECOND;
    }

    /** The counter's value now. */
    public long counterValue(HudPersona.Counter counter) {
        double source = switch (counter.source()) {
            case "damage" -> damageTotal;
            case "kills" -> kills;
            case "special_targets" -> heldEver.size();
            case "hp_percent" -> previous == null ? 0 : Math.round(previous.healthFraction() * 100);
            default -> throw new IllegalStateException(counter.source());
        };
        return Math.round(counter.base() + counter.per() * source);
    }

    /** The stage sprite for the special gauge now, or {@code null} below the first threshold. */
    public String stageSprite() {
        HudPersona.Stages stages = persona.stages();
        if (stages == null || previous == null) return null;
        String sprite = null;
        for (int i = 0; i < stages.thresholds().size(); i++)
            if (previous.specialFraction() >= stages.thresholds().get(i)) sprite = stages.sprites().get(i);
        return sprite;
    }

    /** The digit sprites of a counter value, with thousands separators. */
    public List<String> digits(long value) {
        String text = String.format(java.util.Locale.ROOT, "%,d", value);
        List<String> out = new ArrayList<>();
        for (char c : text.toCharArray()) {
            String sprite = persona.digits().get(c);
            if (sprite == null) throw new IllegalStateException("persona digit absent: " + c);
            out.add(sprite);
        }
        return out;
    }

    private void fire(String event, Observation o) {
        for (int r = 0; r < persona.rules().size(); r++)
            if (persona.rules().get(r).on().equals(event)) fire(persona.rules().get(r), o);
    }

    private void fire(HudPersona.Rule rule, Observation o) {
        int r = persona.rules().indexOf(rule);
        Long last = lastFired.get(r);
        if (last != null && tick - last < ticks(rule.cooldown())) return;
        lastFired.put(r, tick);
        int n = occurrences.merge(r, 1, Integer::sum);
        active.put(rule.show(), new Active(rule.show(), pick(rule, r, n), Math.max(1, ticks(rule.seconds()))));
    }

    private List<String> pick(HudPersona.Rule rule, int ruleIndex, int key) {
        List<String> out = new ArrayList<>();
        for (int line = 0; line < rule.lines().size(); line++) {
            List<String> variants = rule.lines().get(line);
            out.add(variants.get(Math.floorMod(Objects.hash(unit, ruleIndex, line, key), variants.size())));
        }
        return List.copyOf(out);
    }

    private static boolean allEmpty(Observation o) {
        boolean any = false;
        for (int slot = 0; slot < 3; slot++) {
            if (o.ammoMax()[slot] <= 0) continue;
            any = true;
            if (o.ammoCurrent()[slot] > 0) return false;
        }
        return any;
    }

    private static float alpha(Active a) {
        float in = Math.min(1f, (a.elapsed + 1) / (float) FADE_IN);
        float out = Math.min(1f, (a.duration - a.elapsed) / (float) FADE_OUT);
        return Math.max(0f, Math.min(in, out));
    }

    private static int ticks(double seconds) {
        return (int) Math.round(seconds * TICKS_PER_SECOND);
    }
}
