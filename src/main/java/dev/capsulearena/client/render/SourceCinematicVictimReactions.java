package dev.capsulearena.client.render;

import java.util.*;
import net.minecraft.client.Minecraft;
import dev.capsulearena.combat.*;
import dev.capsulearena.entity.UnitEntity;
import net.minecraft.world.entity.LivingEntity;
import dev.capsulearena.data.UnitDefinition;

/** Client-local zero-HP event0C pose owner. Authoritative HP, source unit
 * status4, world anchors and input suppression remain server-owned. MC's
 * SPECIAL_HURT is their composite control representation, not a new damage
 * request. Original cross-FSM wall-clock/pixels remain separate evidence. */
public final class SourceCinematicVictimReactions {
    private SourceCinematicVictimReactions(){}
    /** tick is raw packet-synchronized MC world time and can rewind. entityTick
     * counts this client's actual victim updates; never synthesize monotonic
     * world time or use server time correction as an animation failure. */
    public record Draw(long renderer,long playbackEpoch,long obsEpoch,long tick,int entityTick,
                       double sourceUpdates,float previousFrame,float frame,float rate,
                       String model,String animation,String obsAction,int meshGroups){}
    public static final class ContactReceipt {
        public final SourceCinematicVictimContact.Key key;
        public final int targetId,captorId,unitStatus,movementStateRaw;
        public final String unit,model,action,animation,disposition;
        public final SourceCinematicVictimContact.Decision decision;
        public final SourceCinematicVictimContact.Input input;
        public final String inputScope="MC alive/respawn and active-casting-FSM adapter; not raw native memory";
        public final float hpBefore,hpAfter;
        public final int reactionSequenceBefore,reactionSequenceAfter;
        public final long generation;
        public final List<Draw> draws=new ArrayList<>();
        private ContactReceipt(SourceCinematicVictimContact.Key key,int targetId,int captor,int status,int move,
                String unit,SourceReactionTimeline.Profile profile,String disposition,
                SourceCinematicVictimContact.Decision decision,SourceCinematicVictimContact.Input input,
                float before,float after,int sequenceBefore,int sequenceAfter,long generation){
            this.key=key;this.targetId=targetId;captorId=captor;unitStatus=status;movementStateRaw=move;
            this.unit=unit;model=profile==null?"":profile.model();action=profile==null?"":profile.action();
            animation=profile==null?"":profile.animation();this.disposition=disposition;this.decision=decision;
            this.input=input;
            hpBefore=before;hpAfter=after;reactionSequenceBefore=sequenceBefore;reactionSequenceAfter=sequenceAfter;this.generation=generation;
        }
    }
    public static final class Entry {
        public final UnitEntity caster,victim;
        public final SourceReactionTimeline.Profile profile;
        public final SourceCinematicVictimContact.Cursor cursor;
        public final ContactReceipt receipt;
        private Entry(UnitEntity caster,UnitEntity victim,SourceReactionTimeline.Profile profile,
                SourceCinematicVictimContact.Cursor cursor,ContactReceipt receipt){
            this.caster=caster;this.victim=victim;this.profile=profile;this.cursor=cursor;this.receipt=receipt;
        }
        public SourceCinematicVictimContact.Sample sample(float partialTick){
            var clock=caster.getSourceCinematicClock();
            if(clock==null||clock.epoch()!=receipt.key.epoch())throw new IllegalStateException("captured0C owner epoch ended");
            return cursor.sample(clock.sourceUpdate(),partialTick);
        }
    }
    private static final Map<UUID,Entry> ACTIVE=new HashMap<>();
    private static final Map<UUID,SourceCinematicVictimContact.Cursor> CURSORS=new HashMap<>();
    private static Object level;
    public static void beginWorldFrame(){
        var mc=Minecraft.getInstance();if(level!=mc.level){clear();level=mc.level;}
        ACTIVE.values().removeIf(e->!current(e));
        if(mc.level==null){CURSORS.clear();return;}
        if(!CURSORS.isEmpty()){
            var live=new HashSet<UUID>();
            for(var entity:mc.level.entitiesForRendering())if(entity instanceof UnitEntity)live.add(entity.getUUID());
            CURSORS.keySet().retainAll(live);
        }
    }
    private static boolean current(Entry e){
        var clock=e.caster.getSourceCinematicClock();
        int move=e.victim.getVisualMovementFsmState().getStateId();
        return !e.caster.isRemoved()&&!e.victim.isRemoved()&&e.victim.isAlive()
                &&move!=12&&move!=13
                &&e.caster.level()==e.victim.level()&&e.victim.level()==Minecraft.getInstance().level
                &&clock!=null&&clock.epoch()==e.receipt.key.epoch()
                &&e.caster.getSpecialAttackPhase()==SpecialAttackPhase.CINEMATIC
                &&e.victim.getCurrentSourceUnitStatus()==SourceUnitHurtState.SPECIAL_HURT
                &&e.victim.getSourceSpecialHurtOwnerId()==e.caster.getId()
                &&e.victim.getUnitId().equals(e.receipt.unit);
    }
    public static Entry active(UnitEntity victim){
        var value=ACTIVE.get(victim.getUUID());
        if(value!=null&&!current(value)){ACTIVE.remove(victim.getUUID());return null;}
        return value;
    }
    public static ContactReceipt contact(UnitEntity caster,LivingEntity victim,int objectId,long epoch,int sourceUpdate){
        var key=new SourceCinematicVictimContact.Key(caster.getUUID(),epoch,objectId,victim.getUUID(),sourceUpdate);
        float hp=victim.getHealth();
        if(!(victim instanceof UnitEntity g))
            return new ContactReceipt(key,victim.getId(),-1,-1,-1,"",null,
                    "explicit-MC-living-target-extension-no-CUnit-FSM",null,null,hp,victim.getHealth(),0,0,0);
        int sequenceBefore=g.getHitReactionSequence();
        int status=g.getCurrentSourceUnitStatus().getSourceRaw();
        int move=g.getVisualMovementFsmState().getStateId();
        // The replicated captor identifies the admitted source status4 branch.
        // Native9B0's active-special protection is represented here by the
        // actual MC casting FSM, not invulnerabilityTime or a guessed timer.
        boolean protects=AttackFSM.isSpecialState(g.getSyncedAttackFsmState());
        var input=new SourceCinematicVictimContact.Input(
                g.isAlive()&&!g.isSourceRespawning()?2:0,protects,status,
                g.getSourceSpecialHurtOwnerId(),caster.getId(),move);
        var decision=SourceCinematicVictimContact.decide(input);
        var profile=decision.enterMovementHurt()?SourceReactionTimeline.get(g.getUnitId(),decision.action()):null;
        String disposition=decision.disposition();
        if(decision.enterMovementHurt()&&(profile==null||!profile.supportedClock()))
            disposition="source-captured0C-exact-action-clock-open";
        var cursor=CURSORS.computeIfAbsent(g.getUUID(),id->new SourceCinematicVictimContact.Cursor());
        if(profile!=null&&profile.supportedClock()){
            var plan=SourceActionTiming.resolveSampled(profile.sourceControls(),profile.frames(),1);
            if(plan==null)throw new IllegalStateException("captured0C exact action plan missing");
            if(!cursor.admit(key,plan))disposition="duplicate-or-stale-captured0C-contact";
        }
        var receipt=new ContactReceipt(key,g.getId(),g.getSourceSpecialHurtOwnerId(),status,move,g.getUnitId(),
                profile,disposition,decision,input,hp,g.getHealth(),sequenceBefore,g.getHitReactionSequence(),cursor.generation());
        if(disposition.equals("native-captured0C-HurtInit-control0"))
            ACTIVE.put(g.getUUID(),new Entry(caster,g,profile,cursor,receipt));
        else if(decision.queueAttackReady())ACTIVE.remove(g.getUUID());
        return receipt;
    }
    public static void verifyCarrier(Entry entry,UnitDefinition definition){
        if(!entry.receipt.unit.equals(definition.getUnitId())||!entry.profile.model().equals(definition.getModelId()))
            throw new IllegalStateException("captured0C actual model/action carrier differs");
    }
    public static void draw(Entry entry,Draw draw){
        if(!Boolean.getBoolean("capsulearena.tests.enabled"))return;
        if(entry.receipt.draws.size()>=512)throw new IllegalStateException("bounded captured0C draw trace exceeded");
        entry.receipt.draws.add(draw);
    }
    public static int ownedCount(){return ACTIVE.size();}
    public static void clear(){ACTIVE.clear();CURSORS.clear();level=null;}
}
