package dev.capsulearena.hud;

import java.util.ArrayList;
import java.util.List;

/**
 * A98580..A9A910 native cursor updates/draws. AA2040 restriction and AA20A0
 * funnel-result events are distinct producers, never inferred from ammo.
 */
public final class SourceWeaponCursorState {
    /** Engine resource roles of the cursor atlases ({@code runtime/engine_resources.json}). */
    public static final String CURSOR_ATLAS = "cursorAtlas";
    public static final String SCOPE_CURSOR_ATLAS = "scopeCursorAtlas";
    public static final String CURSOR_LABEL_ATLAS = "cursorLabelAtlas";

    public record Sprite(String atlasRole, int u, int v, int width, int height,
                         float centerY, float pivotX, float pivotY,
                         float scale, float radians, int alpha, int rgb) {
        public Sprite(String atlasRole, int u, int v, int width, int height,
                      float centerY, float pivotX, float pivotY,
                      float scale, float radians, int alpha) {
            this(atlasRole, u, v, width, height, centerY, pivotX, pivotY, scale, radians, alpha, 0xFFFFFF);
        }
    }
    public record Snapshot(int type, int phase, float scale, int specialPhase,
                           float glowScale, boolean primaryAllowed, boolean funnelAccepted,
                           int warningAlpha, int warningAge, List<Sprite> sprites) {
        public Snapshot { sprites = List.copyOf(sprites); }
    }
    private final SourceWeaponCursorRegistry.Profile profile;
    private int phase = 1, specialPhase;
    private float scale = 1, glowScale = 2, innerScale, outerScale;
    private int innerAlpha, outerAlpha;
    private float innerRotation, outerRotation;
    private boolean glowSettled;
    private boolean primaryAllowed = true, funnelAccepted = true, warningRising;
    private int warningAlpha = 255, warningAge, rgb = 0xFFFFFF;

    public SourceWeaponCursorState(SourceWeaponCursorRegistry.Profile profile) {
        this.profile = profile;
    }

    public void special(boolean selected) { specialPhase = selected ? 1 : 4; }
    /** AA2040 writes +32 and +38 together to every normal/transformed cursor. */
    public void primaryAllowed(boolean allowed) {
        primaryAllowed = allowed;
        rgb = allowed ? 0xFFFFFF : 0xFF0000;
    }
    /** AA20A0 changes only +33; it does not reset blink alpha or its age. */
    public void funnelResult(boolean accepted) { funnelAccepted = accepted; }

    /** Exactly one source update; caller supplies the 60Hz clock, not render FPS. */
    public void update(boolean acquired) {
        int family = family();
        if (family == 9) return; // scope virtual+8 is C0E3B0 (no-op)
        int previousPhase = phase;
        float step = family == 1 ? .16f : .19f;
        float limit = family == 1 ? 1.5f : family == 2 ? 2.06f : 1.45f;
        switch (phase) {
            case 1 -> { if (acquired) { scale = 1; phase = 2; } }
            case 2 -> {
                if (!acquired) phase = 4;
                else if (family == 4) phase = 3;
                else if ((scale += step) >= limit) { scale = 1; phase = 3; }
            }
            case 3 -> {
                if (!acquired) { scale = family == 4 ? 1 : limit; phase = 4; }
            }
            case 4 -> {
                if (acquired) phase = 2;
                else if (family == 4 || (scale -= step) <= 1) { scale = 1; phase = 1; }
            }
            default -> throw new IllegalStateException("native cursor phase");
        }
        if (phase == 2 && acquired) { glowScale = 2; glowSettled = false; }
        if (!glowSettled) {
            glowScale = Math.clamp(glowScale - .2f, 1, 2);
            glowSettled = glowScale == 1;
        }
        // Type8's phase2 handler rearms +33 before A98730's shared blink.
        if (family == 8 && previousPhase == 2) funnelAccepted = true;
        if (!primaryAllowed || !funnelAccepted) {
            warningAlpha = Math.clamp(warningAlpha + (warningRising ? 8 : -8), 0, 255);
            if (warningAlpha == 0) warningRising = true;
            if (warningAlpha == 255) warningRising = false;
        }
        if (family == 8 && !funnelAccepted) {
            if (phase == 1 && ++warningAge > 60) {
                warningAge = 0;
                warningAlpha = 0;
                funnelAccepted = true;
            }
            // Literal A9A910 writes +32 alone: it does NOT recolor +38.
            if (!funnelAccepted && !primaryAllowed) primaryAllowed = true;
        }
        if (family == 8) outerRotation -= .017453292f;
        switch (specialPhase) {
            case 1 -> {
                innerScale = 0; outerScale = 2;
                innerAlpha = outerAlpha = 0; specialPhase = 2;
            }
            case 2 -> {
                innerScale = Math.clamp(innerScale + .09f, 0, 1);
                outerScale = Math.clamp(outerScale - .09f, 1, 2);
                innerAlpha = outerAlpha = Math.clamp(outerAlpha + 5, 0, 255);
                if (innerScale == 1 && outerScale == 1 && outerAlpha == 255) specialPhase = 3;
            }
            case 4 -> {
                innerScale = Math.clamp(innerScale - .09f, 0, 1);
                outerScale = Math.clamp(outerScale + .09f, 1, 2);
                innerAlpha = outerAlpha = Math.clamp(outerAlpha - 10, 0, 255);
                if (innerScale == 0 && outerScale == 2 && outerAlpha == 0) specialPhase = 0;
            }
            default -> {}
        }
        innerRotation += .017453292f;
        outerRotation -= .017453292f;
    }

    private int family() {
        return switch (profile.type()) { case 5 -> 2; case 6 -> 3; default -> profile.type(); };
    }

    public Snapshot snapshot(boolean scoped) {
        List<Sprite> out = new ArrayList<>();
        if (scoped) {
            out.add(new Sprite(SCOPE_CURSOR_ATLAS, 264, 8, 206, 206, 383, 103, 103, 1, 0, 255));
            out.add(new Sprite(SCOPE_CURSOR_ATLAS, 8, 8, 250, 250, 383, 125, 125, 1, 0, 255));
            tintPrimarySprites(out);
            return snapshot(9, out);
        }
        int family = family();
        if (family == 0) return snapshot(0, out);
        boolean locked = phase == 3;
        switch (family) {
            case 1 -> add(out, locked ? 121 : 34, locked ? 49 : 80,
                    locked ? 93 : 62, locked ? 93 : 62, 384,
                    locked ? 46.5f : 31, locked ? 46.5f : 31, scale, 0, 255);
            case 2 -> add(out, locked ? 349 : 257, locked ? 252 : 303,
                    locked ? 103 : 50, locked ? 100 : 49, 383,
                    locked ? 51.5f : 25, locked ? 50 : 24.5f, scale, 0, 255);
            case 3 -> add(out, locked ? 114 : 33, locked ? 263 : 293,
                    locked ? 93 : 64, locked ? 93 : 64, 382,
                    locked ? 46.5f : 32, locked ? 46.5f : 32, scale, 0, 255);
            case 4 -> add(out, locked ? 903 : 785, locked ? 356 : 260,
                    97, locked ? 64 : 97, 384, 48.5f, locked ? 15 : 48.5f, scale, 0, 255);
            case 8 -> {
                if (phase == 4) add(out, 33, 293, 64, 64, 382, 32, 32, scale, 0, 255);
                else add(out, locked ? 280 : 102, locked ? 111 : 180,
                        locked ? 97 : 36, locked ? 97 : 35, locked ? 383 : 385,
                        locked ? 48.5f : 18, locked ? 48.5f : 17.5f, scale, outerRotation, 255);
            }
            default -> throw new IllegalArgumentException("unsupported source cursor " + family);
        }
        if (family != 1) add(out, 237, 138, 4, 4, 384, 2, 2, 1, 0, 255);
        tintPrimarySprites(out);
        if (specialPhase != 0) {
            add(out, 25, 460, 440, 440, 384, 220, 220, outerScale, outerRotation, outerAlpha);
            add(out, 510, 438, 465, 465, 384, 232.5f, 232.5f, innerScale, innerRotation, innerAlpha);
        }
        if (locked) {
            if (!glowSettled) {
                for (int i = 1; i <= 5; i++)
                    add(out, 629, 231, 124, 124, 384, 62, 62, glowScale + i * .08f, 0, 140 - i * 20);
                for (int i = 1; i <= 5; i++)
                    add(out, 482, 226, 126, 134, 384, 63, 67, glowScale + i * .08f, 0, 140 - i * 20);
            }
            add(out, 629, 231, 124, 124, 384, 62, 62, glowScale, 0, 255);
            add(out, 482, 226, 126, 134, 384, 63, 67, glowScale, 0, 255);
        }
        if (!primaryAllowed)
            add(out, 257, 397, 148, 23, 460, 74, 11.5f, 1, 0, warningAlpha);
        if (profile.type() == 5 || profile.type() == 6)
            add(out, 35, 50, 65, 12, 437, 31.5f, 5, 1, 0, 255);
        else if (family == 2 && profile.auxiliaryLabel())
            out.add(new Sprite(CURSOR_LABEL_ATLAS, 16, 11, 67, 16, 437, 31.5f, 5, 1, 0, 255));
        if (family == 8 && !funnelAccepted)
            add(out, 65, 397, 148, 23, 430, 74, 11.5f, 1, 0, warningAlpha);
        return snapshot(profile.type(), out);
    }

    private Snapshot snapshot(int type, List<Sprite> sprites) {
        return new Snapshot(type, phase, scale, specialPhase, glowScale,
                primaryAllowed, funnelAccepted, warningAlpha, warningAge, sprites);
    }

    private void tintPrimarySprites(List<Sprite> sprites) {
        if (rgb == 0xFFFFFF) return;
        for (int i = 0; i < sprites.size(); i++) {
            var s = sprites.get(i);
            sprites.set(i, new Sprite(s.atlasRole(), s.u(), s.v(), s.width(), s.height(),
                    s.centerY(), s.pivotX(), s.pivotY(), s.scale(), s.radians(), s.alpha(), rgb));
        }
    }

    private static void add(List<Sprite> out, int u, int v, int w, int h,
                            float y, float px, float py, float scale, float angle, int alpha) {
        out.add(new Sprite(CURSOR_ATLAS, u, v, w, h, y, px, py, scale, angle, alpha));
    }
}
