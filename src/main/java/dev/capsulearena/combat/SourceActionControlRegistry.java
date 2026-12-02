package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Immutable source model/action identity; no native model/device loading. */
public final class SourceActionControlRegistry {
    private record ReleaseProfile(String animation, List<Integer> frames) {}
    private record Catalog(
            Map<String, Map<String, SourceActionTiming.Profile>> models,
            Map<String, Map<String, ReleaseProfile>> releases,
            Map<String, Map<String, SourceActionTiming.Profile>>
                    cinematicActions) {}
    private static final Catalog CATALOG = load();
    private static final Map<String, Map<String, SourceActionTiming.Profile>> MODELS =
            CATALOG.models();
    private static final Map<String, Map<String, ReleaseProfile>> RELEASES =
            CATALOG.releases();
    private static final Map<String, Map<String, SourceActionTiming.Profile>>
            CINEMATIC_ACTIONS = CATALOG.cinematicActions();
    private static final Map<String, Integer> ANIMATION_FRAMES = new LinkedHashMap<>(256, .75f, true);
    private static final int ANIMATION_FRAME_CACHE_LIMIT = 256;
    private SourceActionControlRegistry() { }
    public static SourceActionTiming.Profile get(String model, String action, String animation) {
        var profile = MODELS.getOrDefault(model, Map.of()).get(action);
        // A same-name action on a different ANI/carrier is not a substitute.
        return profile != null && profile.animation().equals(animation) ? profile : null;
    }
    /**
     * Exact action carrier admitted by an attributed cinematic ChangeAnim
     * sequence. Unlike {@link #get}, this can return a profile with an empty
     * control list when the packaged OBS entry exists but has no self controls.
     * It is deliberately separate so sparse ordinary-action binding semantics
     * do not broaden.
     */
    public static SourceActionTiming.Profile getCinematic(
            String model, String action, String animation) {
        var profile = CINEMATIC_ACTIONS.getOrDefault(
                model, Map.of()).get(action);
        return profile != null && profile.animation().equals(animation)
                ? profile : null;
    }
    /** Compatibility name for the generated cinematic-only exact packaged
     * lookup. Empty-control actions are admitted only when the attributed
     * script generator proved the exact model/action/ANI tuple. */
    public static SourceActionTiming.Profile cinematicLiteral(
            String model, String action, String animation) {
        return getCinematic(model, action, animation);
    }
    /** Literal SOUND/non-booster ATTACH presentation frames for this exact
     * OBS action. These are not reclassified as native factory messages. */
    public static List<Integer> presentationReleaseFrames(
            String model, String action, String animation) {
        var release = RELEASES.getOrDefault(model, Map.of()).get(action);
        return release != null && release.animation().equals(animation)
                ? release.frames() : List.of();
    }
    public static Map<String, SourceActionTiming.Profile> bind(String defaultModel,
            Map<String, String> animations, Map<String, String> actions, Map<String, String> carriers) {
        var result = new LinkedHashMap<String, SourceActionTiming.Profile>();
        actions.forEach((token, action) -> {
            var profile = get(carriers.getOrDefault(token, defaultModel), action, animations.get(token));
            if (profile != null) result.put(token, profile);
        });
        return Map.copyOf(result);
    }
    /** Literal inclusive ANI frame domain. ZoaAniParser reads byte5 as the
     * final zero-based frame, so playback contains byte5+1 samples. */
    public static int inclusiveAnimationFrames(String animation) {
        if (animation == null || !animation.matches("[A-Za-z0-9_-]+"))
            throw new IllegalArgumentException("nonliteral source animation id");
        int frames = tryInclusiveAnimationFrames(animation);
        if (frames <= 0)
            throw new IllegalStateException("missing or invalid source ANI " + animation);
        return frames;
    }

    /** Non-throwing lookup returning 0 when a custom/non-ANI clip has no source .ani header. */
    public static int tryInclusiveAnimationFrames(String animation) {
        if (animation == null || !animation.matches("[A-Za-z0-9_-]+")) return 0;
        synchronized (ANIMATION_FRAMES) {
            Integer found = ANIMATION_FRAMES.get(animation);
            if (found != null) return found;
        }
        String path = ("assets/" + ContentIdentity.namespace() + "/" + ContentIdentity.root() + "/animations/") + animation + ".ani";
        int frames;
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if (stream == null) return 0;
            byte[] header = stream.readNBytes(13);
            if (header.length != 13 || header[0] != 'Z' || header[1] != 'O'
                    || header[2] != 'A' || header[3] != 0) return 0;
            frames = Byte.toUnsignedInt(header[5]) + 1;
        } catch (Exception error) {
            return 0;
        }
        synchronized (ANIMATION_FRAMES) {
            Integer found = ANIMATION_FRAMES.get(animation);
            if (found != null) return found;
            ANIMATION_FRAMES.put(animation, frames);
            while (ANIMATION_FRAMES.size() > ANIMATION_FRAME_CACHE_LIMIT)
                ANIMATION_FRAMES.remove(ANIMATION_FRAMES.keySet().iterator().next());
        }
        return frames;
    }
    public static void clearAnimationFrameCache() {
        synchronized (ANIMATION_FRAMES) {
            ANIMATION_FRAMES.clear();
        }
    }
    private static Catalog load() {
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/model_action_controls.json"))) {
            if (stream == null) throw new IllegalStateException("missing source action control carrier");
            var root = JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            if (root.get("schemaVersion").getAsInt() != 2) throw new IllegalStateException("source action schema drift");
            if (!dev.capsulearena.content.RuntimeTableIdentity.wellFormed(root.get("sourceExeSha256").getAsString()))
                throw new IllegalStateException("source action client identity drift");
            var models = new HashMap<String, Map<String, SourceActionTiming.Profile>>();
            var releases = new HashMap<String, Map<String, ReleaseProfile>>();
            root.getAsJsonObject("models").entrySet().forEach(model -> {
                var actions = new HashMap<String, SourceActionTiming.Profile>();
                var actionReleases = new HashMap<String, ReleaseProfile>();
                model.getValue().getAsJsonObject().entrySet().forEach(action -> {
                    var data = action.getValue().getAsJsonObject();var controls = new ArrayList<SourceActionTiming.Control>();
                    for (var value : data.getAsJsonArray("controls")) {
                        var row = value.getAsJsonArray();
                        if (row.size() != 4) throw new IllegalStateException("source control tuple width");
                        controls.add(new SourceActionTiming.Control(row.get(0).getAsInt(), row.get(1).getAsInt(), row.get(2).getAsInt(), row.get(3).getAsFloat()));
                    }
                    String animation = data.get("animation").getAsString();
                    actions.put(action.getKey(), new SourceActionTiming.Profile(
                            model.getKey(), action.getKey(), animation, controls));
                    var frames = new ArrayList<Integer>();
                    for (var value : data.getAsJsonArray(
                            "presentationReleaseFrames")) {
                        int frame = value.getAsInt();
                        if (frame < 0 || !frames.isEmpty()
                                && frame <= frames.getLast())
                            throw new IllegalStateException(
                                    "source presentation release order differs");
                        frames.add(frame);
                    }
                    if (!frames.isEmpty())
                        actionReleases.put(action.getKey(),
                                new ReleaseProfile(animation,
                                        List.copyOf(frames)));
                });
                models.put(model.getKey(), Map.copyOf(actions));
                if (!actionReleases.isEmpty())
                    releases.put(model.getKey(), Map.copyOf(actionReleases));
            });
            var cinematicActions =
                    new HashMap<String,
                            Map<String, SourceActionTiming.Profile>>();
            var cinematicRoot = root.getAsJsonObject("cinematicActions");
            if (cinematicRoot == null)
                throw new IllegalStateException(
                        "missing exact cinematic action carrier");
            cinematicRoot.entrySet().forEach(model -> {
                var actions =
                        new HashMap<String, SourceActionTiming.Profile>();
                model.getValue().getAsJsonObject().entrySet()
                        .forEach(action -> {
                            var data = action.getValue().getAsJsonObject();
                            var controls =
                                    new ArrayList<SourceActionTiming.Control>();
                            for (var value :
                                    data.getAsJsonArray("controls")) {
                                var row = value.getAsJsonArray();
                                if (row.size() != 4)
                                    throw new IllegalStateException(
                                            "cinematic control tuple width");
                                controls.add(new SourceActionTiming.Control(
                                        row.get(0).getAsInt(),
                                        row.get(1).getAsInt(),
                                        row.get(2).getAsInt(),
                                        row.get(3).getAsFloat()));
                            }
                            actions.put(action.getKey(),
                                    new SourceActionTiming.Profile(
                                            model.getKey(),
                                            action.getKey(),
                                            data.get("animation")
                                                    .getAsString(),
                                            controls));
                        });
                cinematicActions.put(model.getKey(),
                        Map.copyOf(actions));
            });
            return new Catalog(Map.copyOf(models), Map.copyOf(releases),
                    Map.copyOf(cinematicActions));
        } catch (Exception error) { throw new IllegalStateException("source action controls cannot load", error); }
    }
}
