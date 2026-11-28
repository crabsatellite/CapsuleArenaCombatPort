package dev.combatcontent.kernel;

import java.util.Objects;

/** Stateless resource operation. The caller retains the only magazine/accumulator owner. */
public final class MagazineRecharge {
    private MagazineRecharge() {}

    public enum Mode { NONE, PER_ROUND, EMPTY_MAGAZINE }
    public enum Overflow { DISCARD, CARRY }
    public enum Full { KEEP, CLEAR }
    public record State(int ammo, float accumulator) {}

    public record Policy(Mode mode, float threshold, int updatesPerAdvance, Overflow overflow, Full full) {
        public Policy {
            Objects.requireNonNull(mode); Objects.requireNonNull(overflow); Objects.requireNonNull(full);
            if (!Float.isFinite(threshold) || threshold < 0 || updatesPerAdvance < 1 || updatesPerAdvance > 1024)
                throw new IllegalArgumentException("invalid magazine recovery domain");
            if (mode == Mode.NONE && (threshold != 0 || updatesPerAdvance != 1 || overflow != Overflow.DISCARD || full != Full.KEEP))
                throw new IllegalArgumentException("noncanonical disabled magazine recovery");
            if (overflow == Overflow.CARRY && (mode != Mode.PER_ROUND || threshold <= 0 || full != Full.CLEAR))
                throw new IllegalArgumentException("carry recovery requires a positive per-round threshold and clear-on-full");
        }
        public static Policy none() { return new Policy(Mode.NONE, 0, 1, Overflow.DISCARD, Full.KEEP); }
    }

    public static State advance(Policy policy, int ammo, int capacity, float accumulator, float increment) {
        Objects.requireNonNull(policy);
        if (capacity < 0 || ammo < 0 || ammo > capacity || !Float.isFinite(accumulator) || accumulator < 0
                || !Float.isFinite(increment) || increment < 0)
            throw new IllegalArgumentException("invalid magazine recovery state");
        if (policy.mode() == Mode.NONE) return new State(ammo, accumulator);
        for (int update = 0; update < policy.updatesPerAdvance(); update++) {
            if (ammo >= capacity) {
                if (policy.full() == Full.CLEAR) accumulator = 0;
                break;
            }
            if (policy.mode() == Mode.EMPTY_MAGAZINE && ammo > 0) break;
            accumulator += increment;
            if (policy.overflow() == Overflow.DISCARD) {
                if (accumulator >= policy.threshold()) {
                    ammo = policy.mode() == Mode.PER_ROUND ? Math.min(capacity, ammo + 1) : capacity;
                    accumulator = 0;
                }
            } else {
                while (accumulator >= policy.threshold() && ammo < capacity) {
                    ammo++;
                    accumulator -= policy.threshold();
                }
            }
            if (ammo >= capacity && policy.full() == Full.CLEAR) accumulator = 0;
        }
        return new State(ammo, accumulator);
    }
}
