package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import dev.combatcontent.protocol.ActionDocument;
import dev.combatcontent.bridge.ActionClockDocuments;
import dev.combatcontent.kernel.SampledActionClock;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Latched directed transform carrier. Native entry rate is captured after the
 * early model commit, then literal PLAYRATE controls own subsequent advances. */
public final class SourceTransformActionTimeline {
    public record Profile(String source,String target,int bank,String carrier,String model,String action,String animation,
                          int frames,boolean commitBeforeAnimation,List<List<JsonElement>> controls) {
        public SourceActionTiming.Profile sourceControls() {
            return new SourceActionTiming.Profile(model,action,animation,controls.stream().map(c->new SourceActionTiming.Control(
                    c.get(0).getAsInt(),c.get(1).getAsInt(),c.get(2).getAsInt(),c.get(3).getAsFloat())).toList());
        }
        public SourceActionTiming.Plan plan(float initialRate) {return SourceActionTiming.resolve(sourceControls(),frames,initialRate);}
        public int durationTicks20(float initialRate) {return plan(initialRate).durationTicks20();}
        /** Private identity/opcode projection; the consumer receives the same neutral document as authored actors. */
        public ActionDocument document(){return SourceActionClockAdapter.document(sourceControls(),frames);}
    }
    public static final class Clock {
        private final Profile profile;
        private final float initialRate;
        private final SampledActionClock<ActionDocument.Control> clock;
        public Clock(Profile profile,float initialRate) {
            this.profile=Objects.requireNonNull(profile);this.initialRate=initialRate;
            Objects.requireNonNull(profile.plan(initialRate),"unsupported transform clock");
            clock=new SampledActionClock<>(ActionClockDocuments.definition(profile.document()),initialRate);
        }
        public boolean advanceSourceUpdate() {return clock.advance().terminal();}
        public int sourceUpdates() {return clock.snapshot().step();}
        public Profile profile() {return profile;}
        public float initialRate() {return initialRate;}
    }
    private record Library(int schemaVersion,String sourceExeSha256,int directedEdgeCount,int branchCount,
                           int resolvedProfileCount,int missingProfileCount,Map<String,Profile> profiles,
                           int overlayEdgeCount,int overlayResolvedProfileCount,int overlayMissingProfileCount,
                           int overlayPlayrateProfileCount) {}
    private record RouteKey(String source, String target, int bank) {}
    private record WithoutChangeAction(String source, String target, String model) {}
    private record RoutedLibrary(int schemaVersion, List<Profile> profiles, List<WithoutChangeAction> withoutChangeMa,
                                 List<WithoutChangeAction> withoutChangeMs) {}
    static final class RoutedTiming {
        private final Map<RouteKey, Profile> animations;
        private final Map<RouteKey, String> missingActions;

        RoutedTiming(Map<RouteKey, Profile> animations, Map<RouteKey, String> missingActions) {
            this.animations = animations;
            this.missingActions = missingActions;
        }

        Map<RouteKey, Profile> animations() { return animations; }
        Map<RouteKey, String> missingActions() { return missingActions; }
    }
    private static final Map<String,Profile> PROFILES=load();
    private static final RoutedTiming ROUTED = loadRouted();
    private SourceTransformActionTimeline() {}
    private static String key(String source,boolean alternate) {return source+"#"+(alternate?1:0);}
    public static Profile get(String source,boolean alternate) {return PROFILES.get(key(source,alternate));}
    public static Profile get(String source,String action) {
        if("change_ma".equals(action))return get(source,false);
        if("change_ms".equals(action))return get(source,true);
        return null;
    }
    public static Profile get(String source, String target, boolean alternate) {
        return get(source, target, alternate ? "change_ms" : "change_ma");
    }

    public static Profile get(String source, String target, String action) {
        int bank;
        if ("change_ma".equals(action)) bank = 0;
        else if ("change_ms".equals(action)) bank = 1;
        else return null;
        var explicit = ROUTED.animations().get(new RouteKey(source, target, bank));
        // Unrouted actors retain their previous bank clock and the caller's
        // existing source/target/carrier validation.
        return explicit != null ? explicit : get(source, bank != 0);
    }

    /** Bank zero commits first, then the original empty-animation Wait path can complete it. */
    public static boolean withoutChangeMa(String source, dev.capsulearena.data.UnitDefinition target, boolean alternate) {
        if (alternate || target == null) return false;
        return matchesMissingAction(ROUTED, source, target.getUnitId(), 0, "change_ma",
                target.getModelId(), target.getNamedAnimationIds());
    }

    /** Bank one holds commit until Wait completes when the source model has no change_ms action. */
    public static boolean withoutChangeMs(dev.capsulearena.data.UnitDefinition source, String targetUnitId, boolean alternate) {
        if (!alternate || source == null || targetUnitId == null) return false;
        return matchesMissingAction(ROUTED, source.getUnitId(), targetUnitId, 1, "change_ms",
                source.getModelId(), source.getNamedAnimationIds());
    }

    static boolean matchesMissingAction(RoutedTiming routed, String sourceId, String targetId, int bank,
                                        String action, String carrierModelId, Map<String, String> animations) {
        if (routed == null || sourceId == null || targetId == null || carrierModelId == null || animations == null) {
            return false;
        }
        String model = routed.missingActions().get(new RouteKey(sourceId, targetId, bank));
        return model != null && model.equals(carrierModelId) && !animations.containsKey(action);
    }

    public static Map<String,Profile> profiles(){return PROFILES;}
    public static float frameAtTicks(Profile profile,float initialRate,double elapsedTicks) {
        if(!Double.isFinite(elapsedTicks))throw new IllegalArgumentException("invalid transform clock time");
        return frameAtSourceUpdates(profile, initialRate, Math.max(0,elapsedTicks)*3);
    }
    /** Server-published 60 Hz advances; no subtraction across world clocks. */
    public static float frameAtSourceUpdates(Profile profile,float initialRate,double sourceUpdates) {
        if(!Double.isFinite(sourceUpdates))throw new IllegalArgumentException("invalid transform source update");
        double updates=Math.clamp(sourceUpdates,0,profile.plan(initialRate).terminalSourceUpdate());
        var definition=ActionClockDocuments.definition(profile.document());
        var initial=new SampledActionClock<>(definition,initialRate).snapshot();
        return SampledActionClock.project(definition,initial,updates).frame();
    }
    private static RoutedTiming loadRouted() {
        String path = "assets/" + ContentIdentity.namespace() + "/" + ContentIdentity.root()
                + "/runtime/form_route_action_timing.json";
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if (stream == null) return new RoutedTiming(Map.of(), Map.of());
            var library = new Gson().fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), RoutedLibrary.class);
            return parseRoutedLibrary(library);
        } catch (java.io.IOException error) {
            throw new IllegalStateException("route clock table unavailable", error);
        }
    }

    static RoutedTiming parseRoutedJsonForTest(String json) {
        return parseRoutedLibrary(new Gson().fromJson(json, RoutedLibrary.class));
    }

    private static RoutedTiming parseRoutedLibrary(RoutedLibrary library) {
        if (library == null || library.schemaVersion() != 1 || library.profiles() == null
                || library.profiles().size() > 16384)
            throw new IllegalStateException("invalid route clock table");
        var profiles = new HashMap<RouteKey, Profile>();
        for (var p : library.profiles()) {
            if (p == null || !numericId(p.source()) || !numericId(p.target()) || p.source().equals(p.target())
                    || p.bank() < 0 || p.bank() > 1 || p.commitBeforeAnimation() != (p.bank() == 0)
                    || !(p.bank() == 0 ? "change_ma" : "change_ms").equals(p.action())
                    || !(p.bank() == 0 ? p.target() : p.source()).equals(p.carrier())
                    || p.frames() < 1 || p.animation() == null || p.animation().isBlank()
                    || p.model() == null || p.model().isBlank() || p.controls() == null
                    || p.controls().stream().anyMatch(c -> c == null || c.size() != 4 || c.get(2).getAsInt() != 17))
                throw new IllegalStateException("invalid exact form route clock");
            var pair = get(p.source(), p.bank() != 0);
            if (pair != null && pair.target().equals(p.target()) && !pair.equals(p))
                throw new IllegalStateException("route clock conflicts with an existing exact pair");
            if (profiles.putIfAbsent(new RouteKey(p.source(), p.target(), p.bank()), p) != null)
                throw new IllegalStateException("duplicate exact form route clock");
        }
        var missing = new HashMap<RouteKey, String>();
        registerMissingActions(library.withoutChangeMa(), 0, profiles, missing);
        registerMissingActions(library.withoutChangeMs(), 1, profiles, missing);
        return new RoutedTiming(Map.copyOf(profiles), Map.copyOf(missing));
    }

    private static void registerMissingActions(List<WithoutChangeAction> routes, int bank,
                                               Map<RouteKey, Profile> profiles, Map<RouteKey, String> missing) {
        if (routes == null) return;
        if (routes.size() > 8192)
            throw new IllegalStateException("excessive empty-animation route declarations");
        boolean alternate = bank != 0;
        for (var route : routes) {
            if (route == null || !numericId(route.source()) || !numericId(route.target())
                    || route.source().equals(route.target()) || route.model() == null || route.model().isBlank())
                throw new IllegalStateException("invalid empty-animation route declaration");
            var key = new RouteKey(route.source(), route.target(), bank);
            var pair = get(route.source(), alternate);
            if (profiles.containsKey(key) || pair != null && pair.target().equals(route.target())
                    || missing.putIfAbsent(key, route.model()) != null)
                throw new IllegalStateException("conflicting empty-animation route declaration");
        }
    }

    private static boolean numericId(String value) {
        return value != null && value.matches("[1-9][0-9]{0,8}");
    }

    private static Map<String,Profile> load() {
        String path=("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/transform_action_timing.json");
        try(var stream=dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if(stream==null)return Map.of();
            var library=new Gson().fromJson(new InputStreamReader(stream,StandardCharsets.UTF_8),Library.class);
            if(library.schemaVersion()!=2
                    ||library.branchCount()!=2*library.directedEdgeCount()
                    ||library.profiles().size()!=library.resolvedProfileCount()
                    ||!dev.capsulearena.content.RuntimeTableIdentity.wellFormed(library.sourceExeSha256()))
                throw new IllegalStateException("transform clock source domain drift");
            int rates=0;
            for(var e:library.profiles().entrySet()) {
                var p=e.getValue();if(!e.getKey().equals(key(p.source(),p.bank()!=0))||p.bank()<0||p.bank()>1
                        ||p.commitBeforeAnimation()!=(p.bank()==0)
                        ||!(p.bank()==0?"change_ma":"change_ms").equals(p.action())
                        ||p.frames()<1||p.animation().isBlank()||p.model().isBlank()
                        ||p.controls().stream().anyMatch(c->c.size()!=4||c.get(2).getAsInt()!=17))throw new IllegalStateException("invalid transform clock carrier");
                if(!p.controls().isEmpty())rates++;
            }
            return Map.copyOf(library.profiles());
        }catch(Exception e){throw new IllegalStateException("transform source clock unavailable",e);}
    }
}
