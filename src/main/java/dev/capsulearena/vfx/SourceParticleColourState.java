package dev.capsulearena.vfx;

import java.util.List;

/** C3B060 colour, fade, root opacity and final packed +6C, in source byte space. */
public final class SourceParticleColourState {
    public record Colour(float r, float g, float b, float a) {
        public static final Colour WHITE = new Colour(255, 255, 255, 255);
    }
    public record Key(float time, Colour colour) {}
    public record Profile(boolean enabled, int style, float repeats, List<Key> keys,
                          boolean fadeIn, float inTime, Colour inFactor,
                          boolean fadeOut, float outTime, Colour outFactor) {
        public Profile { keys = List.copyOf(keys); }
    }
    private final Profile profile;
    public SourceParticleColourState(Profile profile) { this.profile = profile; }
    public static SourceParticleColourState from(ArenaEmitterDef def) {
        return new SourceParticleColourState(new Profile(def.useColorScale, def.drawStyle.value,
                def.colorScaleRepeats, def.colorScaleKeyframes.stream().map(k -> new Key(k.time(),
                new Colour(k.sourceR(), k.sourceG(), k.sourceB(), k.sourceAlpha()))).toList(),
                def.bFadeIn, def.fadeInEndTime, new Colour(def.colorAr, def.colorAg, def.colorAb, def.colorAa),
                def.bFadeOut, def.fadeOutStartTime, new Colour(def.colorBr, def.colorBg, def.colorBb, def.colorBa)));
    }

    public int packed(float age, float lifetime, float redMultiplier, float greenMultiplier,
                      float blueMultiplier, float opacity) {
        Colour value = Colour.WHITE;
        if (profile.enabled() && lifetime != 0) {
            float normalized = Math.clamp(age / lifetime, 0, 1);
            float progress = (profile.repeats() + 1) * normalized;
            float time = progress - (float) Math.floor(progress);
            Colour previous = Colour.WHITE;
            float previousTime = 0;
            for (var key : profile.keys()) {
                if (time <= key.time()) {
                    float ratio = key.time() == 0 ? 1 : (float) (((double) time - previousTime) / ((double) key.time() - previousTime));
                    value = new Colour(lerp(previous.r(), key.colour().r(), ratio),
                            lerp(previous.g(), key.colour().g(), ratio),
                            lerp(previous.b(), key.colour().b(), ratio),
                            profile.style() == 1 ? lerp(previous.a(), key.colour().a(), ratio) : 255);
                    break;
                }
                previous = key.colour();previousTime = key.time();
            }
        }
        float r = value.r() * redMultiplier, g = value.g() * greenMultiplier,
                b = value.b() * blueMultiplier, a = value.a();
        Colour factors = null;
        float progress = 0;
        if (profile.fadeOut() && age > profile.outTime() && lifetime != profile.outTime()) {
            // Native explicitly stores the numerator to float before division.
            float numerator = age - profile.outTime();
            progress = (float) ((double) numerator / ((double) lifetime - profile.outTime()));
            factors = profile.outFactor();
        } else if (profile.fadeIn() && age < profile.inTime() && profile.inTime() != 0) {
            float numerator = profile.inTime() - age;
            progress = numerator / profile.inTime();factors = profile.inFactor();
        }
        if (factors != null) {
            float amount = progress * 255;
            if (profile.style() == 2) {
                r = g = b = 127;
                a = (float) (255.0 - (double) factors.a() * amount); // no source clamp for modulated
            } else if (profile.style() == 1) {
                a = subtract(a, factors.a(), amount);
            } else {
                r = subtract(r, factors.r(), amount);g = subtract(g, factors.g(), amount);
                b = subtract(b, factors.b(), amount);a = subtract(a, factors.a(), amount);
            }
        }
        return channel(a * opacity) << 24 | channel(r * opacity) << 16
                | channel(g * opacity) << 8 | channel(b * opacity);
    }
    private static float lerp(float before, float after, float ratio) {
        return (float) ((double) before + (double) ratio * ((double) after - before));
    }
    private static float subtract(float value, float factor, float amount) {
        return (float) Math.clamp((double) value - (double) factor * amount, 0, 255);
    }
    private static int channel(float value) {
        if (!Float.isFinite(value)) throw new IllegalArgumentException("finite source colour required");
        return (int) (long) Math.floor((double) value + .5) & 255;
    }
}
