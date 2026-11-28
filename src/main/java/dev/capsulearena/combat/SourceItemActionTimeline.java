package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import dev.capsulearena.data.UnitDefinition;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Exact item-only ChangeAni(rate1) and source message clock. No invented
 * SOUND/release candidate. Null handles remain the explicitly retained MC
 * first-update adapter pending native zero-handle caller differential. */
public final class SourceItemActionTimeline {
    public record Profile(String model,String action,String animation,int frames,float initialRate,
                          boolean nullHandle,SourceActionTiming.Profile controls) {
        public SourceActionTiming.Plan plan() {
            return nullHandle ? null : SourceActionTiming.resolve(controls,frames,initialRate);
        }
        public int durationTicks20() { return nullHandle ? 1 : Math.max(1,plan().durationTicks20()); }
        public List<Integer> releaseTicks20() {
            return nullHandle ? List.of(1) : plan().messages().stream()
                    .filter(m->m.value()==1||m.value()==7||m.value()==8)
                    .map(m->ArenaTimebase.sourceTicksToMinecraftTicks(m.sourceUpdate())).toList();
        }
    }
    public static final class Cursor {
        private final Profile profile;
        private final SourcePrimaryAttackCursor messages;
        private int ticks;
        private boolean cancelled;
        public Cursor(Profile profile) { this.profile=Objects.requireNonNull(profile);messages=profile.nullHandle()?null:new SourcePrimaryAttackCursor(profile.plan()); }
        public List<SourceActionTiming.Message> advance() {
            if(cancelled||ticks>=profile.durationTicks20())return List.of();
            ticks++;
            // Marker -1 is an explicit compatibility update, never an ANI frame.
            return messages==null?List.of(new SourceActionTiming.Message(1,-1,0,1)):messages.advanceMinecraftTick();
        }
        public void cancel() {cancelled=true;if(messages!=null)messages.cancel();}
        public int remainingTicks() {return cancelled?0:Math.max(0,profile.durationTicks20()-ticks);}
        public int elapsedTicks() {return ticks;}
        public Profile profile() {return profile;}
    }
    private static final Map<String,Profile> PROFILES=load();
    private SourceItemActionTimeline() { }
    public static Profile get(UnitDefinition unit) {
        if(unit==null)return null;var p=PROFILES.get(unit.getUnitId());
        return p!=null&&p.model().equals(unit.getModelId())
                &&p.action().equals(unit.getMovementRuntime().get("itemUse.action"))
                &&p.animation().equals(unit.getMovementRuntime().get("itemUse.animationId"))?p:null;
    }
    public static Map<String,Profile> profiles() {return PROFILES;}
    /** Presentation interpolation of the same declared60Hz source updates.
     * Frame writes apply after each full source advance, not halfway through it.
     * An offscreen/missed render cannot extend the authoritative item action. */
    public static float frameAtTicks(Profile profile,double elapsedTicks) {
        if(profile.nullHandle()||!Double.isFinite(elapsedTicks))return 0;
        return frameAtSourceUpdates(profile,Math.max(0,elapsedTicks)*3);
    }
    public static float frameAtSourceUpdates(Profile profile,double sourceUpdates) {
        if(profile.nullHandle()||!Double.isFinite(sourceUpdates))return 0;
        double updates=Math.max(0,sourceUpdates);
        int whole=(int)Math.min(profile.plan().terminalSourceUpdate(),Math.floor(updates)),cursor=0;
        float frame=0,rate=profile.initialRate(),terminal=profile.frames()-1;
        for(int step=1;step<=whole;step++) {
            frame=Math.min(terminal,SourceActionTiming.advanceFrame(frame,rate));
            while(cursor<profile.controls().controls().size()&&profile.controls().controls().get(cursor).frame()<=(int)frame) {
                var command=profile.controls().controls().get(cursor++);
                if(command.type()==17)rate=command.value();
            }
        }
        if(frame>=terminal)return terminal;
        float next=Math.min(terminal,SourceActionTiming.advanceFrame(frame,rate));
        return (float)(frame+(next-frame)*(updates-Math.floor(updates)));
    }
    private static Map<String,Profile> load() {
        try(var stream=dev.capsulearena.content.PrivateContentStreams.open(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/item_action_timing.json"))) {
            if(stream==null)throw new IllegalStateException("missing exact item action clock carrier");
            var root=JsonParser.parseString(new String(stream.readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject();
            if(root.get("schemaVersion").getAsInt()!=1||!dev.capsulearena.content.RuntimeTableIdentity.wellFormed(root.get("sourceExeSha256").getAsString()))throw new IllegalStateException("item clock identity drift");
            var values=new HashMap<String,Profile>();
            root.getAsJsonObject("profiles").entrySet().forEach(e->{
                var d=e.getValue().getAsJsonObject();var controls=new ArrayList<SourceActionTiming.Control>();
                for(var v:d.getAsJsonArray("controls")) {var c=v.getAsJsonArray();controls.add(new SourceActionTiming.Control(c.get(0).getAsInt(),c.get(1).getAsInt(),c.get(2).getAsInt(),c.get(3).getAsFloat()));}
                String model=d.get("model").getAsString(),action=d.get("action").getAsString(),animation=d.get("animation").getAsString();
                boolean nil=d.get("nullHandle").getAsBoolean();int frames=d.get("frames").getAsInt();float rate=d.get("initialRate").getAsFloat();
                if(rate!=1||nil!=(frames==0)||nil!=animation.isEmpty())throw new IllegalStateException("item clock invalid declared handle/domain");
                var control=new SourceActionTiming.Profile(model,action,animation,controls);
                if(!control.supportedClock())throw new IllegalStateException("unsupported item STOPDELAY");
                values.put(e.getKey(),new Profile(model,action,animation,frames,rate,nil,control));
            });
            if(values.size()!=root.get("unitCount").getAsInt())throw new IllegalStateException("item clock unit domain drift");
            return Map.copyOf(values);
        } catch(Exception error) {throw new IllegalStateException("item action source clock failed to load",error);}
    }
}
