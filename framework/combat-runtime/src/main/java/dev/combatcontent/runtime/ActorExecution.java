package dev.combatcontent.runtime;

import dev.combatcontent.bridge.WeaponDocuments;
import dev.combatcontent.kernel.*;
import dev.combatcontent.protocol.*;
import java.util.*;
import java.util.function.Consumer;

/** One standard actor's mutable execution owner. Host owns HP/collision; views never advance gameplay. */
public final class ActorExecution {
    public record Input(float forward,float right,float yaw,boolean boost,boolean jumpEdge,boolean fire,int selected,boolean guard) {
        public Input{if(!Float.isFinite(forward)||!Float.isFinite(right)||Math.abs(forward)>1||Math.abs(right)>1||!Float.isFinite(yaw))throw new IllegalArgumentException("bounded finite actor input required");}
        public Input(float forward,float right,float yaw,boolean boost,boolean jumpEdge,boolean fire,int selected){this(forward,right,yaw,boost,jumpEdge,fire,selected,false);}
        public static Input idle(float yaw){return new Input(0,0,yaw,false,false,false,-1);}
    }
    public record Magazine(int ammo,float accumulator,int cooldown) {}
    public record Forms(String form,long epoch,String edge,SampledActionClock.State transition,Map<String,List<Magazine>> banks) {
        public Forms {
            Objects.requireNonNull(form);Objects.requireNonNull(edge);var copy=new TreeMap<String,List<Magazine>>();banks.forEach((name,pool)->copy.put(name,List.copyOf(pool)));banks=Collections.unmodifiableMap(copy);
            if(epoch<0||edge.isEmpty()!=(transition==null))throw new IllegalArgumentException("invalid latched form state");
        }
    }
    public record View(long step,int selected,long actionEpoch,int actionWeapon,SampledActionClock.State action,
                       int locomotion,long locomotionStart,float gauge,List<Magazine> magazines,Momentum.Vector velocity,boolean stopped,Forms forms,CombatState combat,Map<String,DeclaredModelPose.Snapshot> models,Map<String,ActorTrails.Control> trails) {
        public View(long step,int selected,long actionEpoch,int actionWeapon,SampledActionClock.State action,int locomotion,long locomotionStart,float gauge,List<Magazine> magazines,Momentum.Vector velocity,boolean stopped,Forms forms,CombatState combat,Map<String,DeclaredModelPose.Snapshot> models){this(step,selected,actionEpoch,actionWeapon,action,locomotion,locomotionStart,gauge,magazines,velocity,stopped,forms,combat,models,null);}
        public View(long step,int selected,long actionEpoch,int actionWeapon,SampledActionClock.State action,int locomotion,long locomotionStart,float gauge,List<Magazine> magazines,Momentum.Vector velocity,boolean stopped,Forms forms,CombatState combat){this(step,selected,actionEpoch,actionWeapon,action,locomotion,locomotionStart,gauge,magazines,velocity,stopped,forms,combat,null);}
        public View(long step,int selected,long actionEpoch,int actionWeapon,SampledActionClock.State action,int locomotion,long locomotionStart,float gauge,List<Magazine> magazines,Momentum.Vector velocity,boolean stopped,Forms forms){this(step,selected,actionEpoch,actionWeapon,action,locomotion,locomotionStart,gauge,magazines,velocity,stopped,forms,null);}
        public View(long step,int selected,long actionEpoch,int actionWeapon,SampledActionClock.State action,int locomotion,long locomotionStart,float gauge,List<Magazine> magazines,Momentum.Vector velocity,boolean stopped){this(step,selected,actionEpoch,actionWeapon,action,locomotion,locomotionStart,gauge,magazines,velocity,stopped,null);}
        public View{magazines=List.copyOf(magazines);if(models!=null){models.forEach((key,value)->{Objects.requireNonNull(key);Objects.requireNonNull(value);});models=Collections.unmodifiableMap(new TreeMap<>(models));}if(trails!=null){if(trails.size()>128)throw new IllegalArgumentException("ribbon snapshot budget");trails=Collections.unmodifiableMap(new TreeMap<>(trails));}}
    }
    public record Reaction(String assembly,String role,ReactionTimeline.State state){
        public Reaction{Objects.requireNonNull(assembly);Objects.requireNonNull(role);Objects.requireNonNull(state);}
    }
    public record RetainedStatus(String assembly,String role,long epoch,int since,ReactionTimeline.Stage phase,ReactionTimeline.StatusState clock){
        public RetainedStatus{Objects.requireNonNull(assembly);Objects.requireNonNull(role);Objects.requireNonNull(phase);Objects.requireNonNull(clock);if(epoch<1)throw new IllegalArgumentException("invalid status epoch");}
    }
    public record Clocks(Integer epochSeconds){public static Clocks absent(){return new Clocks(null);}}
    public record CombatState(int pressure,long epoch,Reaction reaction,RetainedStatus status,boolean guarding,float guardRemaining,float shieldRemaining){
        public CombatState(int pressure,long epoch,Reaction reaction){this(pressure,epoch,reaction,null,false,0,0);}
        public CombatState(int pressure,long epoch,Reaction reaction,RetainedStatus status){this(pressure,epoch,reaction,status,false,0,0);}
        public CombatState(int pressure,long epoch,Reaction reaction,RetainedStatus status,boolean guarding){this(pressure,epoch,reaction,status,guarding,0,0);}
        public CombatState(int pressure,long epoch,Reaction reaction,RetainedStatus status,boolean guarding,float guardRemaining){this(pressure,epoch,reaction,status,guarding,guardRemaining,0);}
        public CombatState{if(pressure<0||epoch<0||reaction!=null&&epoch==0||!Float.isFinite(guardRemaining)||guardRemaining<0||!Float.isFinite(shieldRemaining)||shieldRemaining<0)throw new IllegalArgumentException("invalid combat state");}
    }
    public enum DamageResult { REJECTED,APPLIED,TERMINAL }
    @FunctionalInterface public interface DamageGate {DamageResult commit();}
    @FunctionalInterface public interface DamageGateWithAmount {DamageResult commit(float healthAmount);}
    public record HitResult(boolean accepted,boolean reacted,boolean thresholdCrossed,int pressure,String reason){}
    private record ActiveReaction(ActorAssembly origin,String role,CombatProfile.Binding binding,ReactionTimeline.Clock<ActionDocument.Control> clock){}
    private static final class StatusOwner {
        final ActorAssembly origin;final String role;final CombatProfile.Binding binding;final long epoch;final int since;final ReactionTimeline.StatusClock clock;
        ReactionTimeline.Stage phase;
        StatusOwner(ActorAssembly origin,String role,long epoch,int since,ReactionTimeline.Stage phase,ReactionTimeline.StatusClock clock){this.origin=origin;this.role=role;binding=origin.reactionBinding(role);this.epoch=epoch;this.since=since;this.phase=phase;this.clock=clock;}
        RetainedStatus view(){return new RetainedStatus(origin.document().id().value(),role,epoch,since,phase,clock.state());}
    }
    public record Delivery(long epoch,int slot,int ordinal,float frame,AssemblyDocument.Weapon binding,WeaponDocument weapon,List<Float> muzzle,ContentId originAssembly) {
        public Delivery{muzzle=List.copyOf(muzzle);}
        /** Stable occurrence identity for the action epoch; equal ordinals at different frames remain distinct. */
        public long marker(){return ((long)Float.floatToRawIntBits(frame)<<32)|(ordinal&0xffffffffL);}
    }
    public record Step(Momentum.Vector displacement,List<Delivery> deliveries,View view){public Step{deliveries=List.copyOf(deliveries);}}
    private final ActorProgram program;
    private final boolean supportsCombat;
    private final boolean supportsRetained;
    private ActorAssembly assembly;
    private String form;
    private long formEpoch;
    private FormSetDocument.Edge transition;
    private SampledActionClock<ActionDocument.Control> formClock;
    private final Map<String,List<Magazine>> banks=new TreeMap<>();
    private long step,epoch,locoStart;
    private int selected,actionWeapon=-1,locomotion;
    private float gauge;
    private Momentum.Vector velocity=new Momentum.Vector(0,0,0);
    private List<Magazine> magazines;
    private SampledActionClock<ActionDocument.Control> action;
    private boolean stopped;
    private boolean guarding;
    private float guardRemaining;
    private float shieldRemaining;
    private boolean advancing,hitInProgress;
    private int pressure;
    private long reactionEpoch;
    private ActiveReaction reaction;
    private StatusOwner status;
    private ActorModelPoses modelPoses;
    private final ActorTrails trails;
    public ActorExecution(ActorAssembly assembly) {this(ActorProgram.single(assembly));}
    public ActorExecution(ActorProgram program) {
        this.program=Objects.requireNonNull(program);supportsCombat=program.supportsCombat();supportsRetained=program.supportsRetainedStatus();form=program.initialForm();assembly=program.initial();selected=assembly.initialWeapon();gauge=assembly.actor().motion().boostCapacity();
        program.forms().forEach((name,definition)->{var pool=new ArrayList<Magazine>();definition.weapons().forEach(w->pool.add(new Magazine(w.capacity(),0,0)));banks.put(name,pool);});magazines=banks.get(form);
        guardRemaining=guardCapacity(assembly);
        shieldRemaining=shieldCapacity(assembly);
        if(program.supportsModelPoses())modelPoses=new ActorModelPoses(program);
        trails=program.trailResources().isEmpty()?null:new ActorTrails(program);
    }
    public View view(){return new View(step,selected,epoch,actionWeapon,action==null?null:action.snapshot(),locomotion,locoStart,gauge,magazines,velocity,stopped,program.directed()?new Forms(form,formEpoch,transition==null?"":transition.id(),formClock==null?null:formClock.snapshot(),banks):null,supportsCombat?new CombatState(pressure,reactionEpoch,reaction==null?null:new Reaction(reaction.origin().document().id().value(),reaction.role(),reaction.clock().state()),status==null?null:status.view(),guarding,guardRemaining,shieldRemaining):null,modelPoses==null?null:modelPoses.snapshot(),trails==null?null:trails.snapshot());}
    public View checkpoint(){if(advancing||hitInProgress)throw new IllegalStateException("checkpoint requires an owner commit fence");return view();}
    private static void validatePool(ActorAssembly definition,List<Magazine> pool){
        if(pool.size()!=definition.weapons().size())throw new IllegalArgumentException("form pool shape differs");
        for(int i=0;i<pool.size();i++){var m=pool.get(i);if(m.ammo()<0||m.ammo()>definition.weapons().get(i).capacity()||!Float.isFinite(m.accumulator())||m.accumulator()<0||m.cooldown()<0)throw new IllegalArgumentException("invalid magazine snapshot");}
    }
    public void restore(View v){
        if(advancing||hitInProgress)throw new IllegalStateException("cannot restore an executing owner");
        if(supportsCombat!=(v.combat()!=null))throw new IllegalArgumentException("combat snapshot/definition differs");
        if(program.directed()!=(v.forms()!=null))throw new IllegalArgumentException("form snapshot/definition differs");
        ActorModelPoses restoredModels=null;if(program.supportsModelPoses()){restoredModels=new ActorModelPoses(program);restoredModels.restore(v.models(),v.step());}else if(v.models()!=null)throw new IllegalArgumentException("model checkpoint supplied for unbound actor");
        Map<String,ActorTrails.Control> restoredTrails=null;if(trails!=null)restoredTrails=trails.prepareRestore(v);else if(v.trails()!=null)throw new IllegalArgumentException("ribbon controls supplied for unbound actor");
        String restoredForm=v.forms()==null?program.initialForm():v.forms().form();var restoredAssembly=program.form(restoredForm);
        var restoredBanks=new TreeMap<String,List<Magazine>>();FormSetDocument.Edge restoredTransition=null;SampledActionClock<ActionDocument.Control> restoredFormClock=null;
        if(v.forms()!=null){
            if(!v.forms().banks().keySet().equals(program.forms().keySet()))throw new IllegalArgumentException("form banks absent");
            v.forms().banks().forEach((name,pool)->{validatePool(program.form(name),pool);restoredBanks.put(name,new ArrayList<>(pool));});
            if(!v.magazines().equals(v.forms().banks().get(restoredForm)))throw new IllegalArgumentException("active pool projection differs");
            if(!v.forms().edge().isEmpty()){
                restoredTransition=program.edge(v.forms().edge());
                if(restoredTransition==null||v.forms().epoch()==0||v.action()!=null||v.stopped()||!restoredForm.equals(restoredTransition.commit()==FormSetDocument.Commit.ENTRY?restoredTransition.to():restoredTransition.from()))throw new IllegalArgumentException("latched transform identity differs");
                restoredFormClock=new SampledActionClock<>(program.clock(restoredTransition.id()),v.forms().transition());
                if(restoredFormClock.terminal())throw new IllegalArgumentException("released transform retained");
            }
        }else restoredBanks.put(restoredForm,new ArrayList<>(v.magazines()));
        int slots=restoredAssembly.weapons().size();
        if(v.step()<0||v.actionEpoch()<0||v.magazines().size()!=slots||v.selected()<-1||v.selected()>=slots||v.actionWeapon()<-1||v.actionWeapon()>=slots||v.locomotion()<0||v.locomotion()>2||v.locomotionStart()<0||v.locomotionStart()>v.step()||!Float.isFinite(v.gauge())||v.gauge()<0||v.gauge()>restoredAssembly.actor().motion().boostCapacity()||((v.actionWeapon()<0)!=(v.action()==null)))throw new IllegalArgumentException("invalid actor snapshot");
        validatePool(restoredAssembly,v.magazines());
        for(double n:new double[]{v.velocity().x(),v.velocity().y(),v.velocity().z()})if(!Double.isFinite(n))throw new IllegalArgumentException("invalid actor velocity");
        var restored=v.action()==null?null:new SampledActionClock<>(restoredAssembly.clock(v.actionWeapon()),v.action());
        ActiveReaction restoredReaction=null;StatusOwner restoredStatus=null;
        if(v.combat()!=null&&v.combat().status()!=null){
            var s=v.combat().status();var origin=program.assembly(s.assembly());var b=origin.reactionBinding(s.role());
            if(!supportsRetained||b.retention()==null||v.stopped()||s.epoch()>v.combat().epoch()||s.phase()==ReactionTimeline.Stage.DONE)throw new IllegalArgumentException("invalid retained status identity");
            restoredStatus=new StatusOwner(origin,s.role(),s.epoch(),s.since(),s.phase(),new ReactionTimeline.StatusClock(origin.reactionClock(s.role()).tailSteps(),s.clock()));
        }
        if(v.combat()!=null&&v.combat().reaction()!=null){
            var r=v.combat().reaction();var origin=program.assembly(r.assembly());var binding=origin.reactionBinding(r.role());
            if(v.stopped()||r.state().stage()==ReactionTimeline.Stage.DONE||r.state().knockdown()!=binding.knockdown()||!binding.knockdown()&&!Set.of(ReactionTimeline.Stage.HURT,ReactionTimeline.Stage.DETACHED).contains(r.state().stage())||!origin.document().id().equals(restoredAssembly.document().id()))throw new IllegalArgumentException("invalid latched reaction identity");
            var restoredClock=restoredStatus==null?new ReactionTimeline.Clock<>(origin.reactionClock(r.role()),r.state()):new ReactionTimeline.Clock<>(origin.reactionClock(r.role()),r.state(),restoredStatus.clock);
            restoredReaction=new ActiveReaction(origin,r.role(),binding,restoredClock);
            String phase=r.state().stage().name().toLowerCase(Locale.ROOT);if(restoredTransition!=null||binding.attackLocks().contains(phase)&&restored!=null)throw new IllegalArgumentException("competing restored animation owners");
        }
        if(restoredStatus!=null){
            boolean attached=restoredReaction!=null&&restoredStatus.epoch==v.combat().epoch();
            if(attached&&restoredStatus.phase!=restoredReaction.clock().sample().stage()||!attached&&!Set.of(ReactionTimeline.Stage.DETACHED,ReactionTimeline.Stage.TAIL).contains(restoredStatus.phase))throw new IllegalArgumentException("retained status/model phase identity differs");
        }
        step=v.step();selected=v.selected();epoch=v.actionEpoch();actionWeapon=v.actionWeapon();action=restored;locomotion=v.locomotion();locoStart=v.locomotionStart();gauge=v.gauge();velocity=v.velocity();stopped=v.stopped();
        form=restoredForm;assembly=restoredAssembly;formEpoch=v.forms()==null?0:v.forms().epoch();transition=restoredTransition;formClock=restoredFormClock;banks.clear();banks.putAll(restoredBanks);magazines=banks.get(form);
        pressure=v.combat()==null?0:v.combat().pressure();reactionEpoch=v.combat()==null?0:v.combat().epoch();reaction=restoredReaction;status=restoredStatus;guardRemaining=v.combat()==null?guardCapacity(restoredAssembly):Math.min(v.combat().guardRemaining(),guardCapacity(restoredAssembly)==0?Float.POSITIVE_INFINITY:guardCapacity(restoredAssembly));shieldRemaining=v.combat()==null?shieldCapacity(restoredAssembly):Math.min(v.combat().shieldRemaining(),shieldCapacity(restoredAssembly));guarding=false;
        modelPoses=restoredModels;
        if(trails!=null)trails.adopt(restoredTrails);
    }
    private void commitForm(String target){form=target;assembly=program.form(form);magazines=banks.get(form);selected=assembly.initialWeapon();gauge=Math.min(gauge,assembly.actor().motion().boostCapacity());guardRemaining=guardCapacity(assembly);shieldRemaining=shieldCapacity(assembly);locomotion=0;locoStart=step;}
    public boolean requestForm(String trigger){
        return requestForm(trigger,null);
    }
    public boolean requestForm(String trigger,dev.combatcontent.bridge.FormAdmissions.Vitals vitals){
        if(stopped||hitInProgress||locked("form")||action!=null&&!action.terminal()||transition!=null)return false;var edge=program.requested(form,trigger);if(edge==null)return false;
        if(!dev.combatcontent.bridge.FormAdmissions.allows(edge.admission(),new dev.combatcontent.bridge.FormAdmissions.Facts(){
            public dev.combatcontent.bridge.FormAdmissions.Vitals vitals(){return vitals;}
            public dev.combatcontent.bridge.FormAdmissions.Magazine magazine(FormAdmission.MagazineRef resource){
                var declared=program.form(resource.form());var pool=banks.get(resource.form());
                for(int i=0;i<declared.document().weapons().size();i++)if(declared.document().weapons().get(i).role().equals(resource.weapon()))return new dev.combatcontent.bridge.FormAdmissions.Magazine(true,pool.get(i).ammo(),declared.weapons().get(i).capacity());
                throw new IllegalStateException("installed admission magazine absent");
            }
        }))return false;
        if(formEpoch==Long.MAX_VALUE)throw new IllegalStateException("form epoch exhausted");
        if(trails!=null)trails.stopAll();action=null;actionWeapon=-1;retireReaction();formEpoch++;transition=edge;formClock=new SampledActionClock<>(program.clock(edge.id()),edge.initialRate());
        if(edge.commit()==FormSetDocument.Commit.ENTRY)commitForm(edge.to());else{locomotion=0;locoStart=step;}return true;
    }
    /** Explicit commit-on-release, including interruption. Never infer rollback. */
    public void releaseForm(){if(transition==null)return;if(transition.commit()==FormSetDocument.Commit.RELEASE)commitForm(transition.to());formClock.cancel();transition=null;formClock=null;}
    public void stop(){releaseForm();if(trails!=null)trails.stopAll();stopped=true;guarding=false;guardRemaining=0;shieldRemaining=0;if(action!=null)action.cancel();action=null;actionWeapon=-1;reaction=null;status=null;velocity=new Momentum.Vector(0,0,0);locomotion=0;}
    public void collision(boolean x,boolean y,boolean z){velocity=new Momentum.Vector(x?0:velocity.x(),y?0:velocity.y(),z?0:velocity.z());}
    public boolean transforming(){return transition!=null;}
    private String reactionPhase(){return reaction==null?"":reaction.clock().sample().stage().name().toLowerCase(Locale.ROOT);}
    private static Set<String> locks(CombatProfile.Binding b,String kind){return switch(kind){case "movement"->b.movementLocks();case "attack"->b.attackLocks();case "form"->b.formLocks();default->throw new IllegalArgumentException("unknown lock");};}
    private boolean locked(String kind){return reaction!=null&&locks(reaction.binding(),kind).contains(reactionPhase())||status!=null&&locks(status.binding,kind).contains(status.phase.name().toLowerCase(Locale.ROOT));}
    public boolean movementLocked(){return locked("movement");}
    public boolean attackLocked(){return locked("attack");}
    public boolean acceptsSelection(){return !stopped&&!transforming()&&!attackLocked();}
    private static boolean immune(ActorAssembly origin,CombatProfile.Binding b,String phase,boolean attack){return b.damageImmunity().contains(phase)&&(attack||origin.document().combat().immunityScope().equals("all"));}
    public boolean damageAllowed(boolean attack){return !stopped&&!(reaction!=null&&reaction.binding().retention()==null&&immune(reaction.origin(),reaction.binding(),reactionPhase(),attack))&&!(status!=null&&immune(status.origin,status.binding,status.phase.name().toLowerCase(Locale.ROOT),attack));}
    private CombatProfile.Guard guardPolicy(){var profile=assembly.document().combat();return profile==null?null:profile.guard();}
    private CombatProfile.Shield shieldPolicy(){var profile=assembly.document().combat();return profile==null?null:profile.shield();}
    private float guardCapacity(ActorAssembly definition){var profile=definition.document().combat();var policy=profile==null?null:profile.guard();return policy==null?0:policy.capacity();}
    private float shieldCapacity(ActorAssembly definition){var profile=definition.document().combat();var policy=profile==null?null:profile.shield();return policy==null?0:policy.capacity();}
    public float guardRemaining(){return guardRemaining;}
    public float shieldRemaining(){return shieldRemaining;}
    private boolean guardEnabled(){var policy=guardPolicy();return policy!=null&&policy.rejectsAttributedAttacks()&&(policy.capacity()==0||guardRemaining>0);}
    private void retireReaction(){
        if(reaction==null)return;var exited=reaction.clock().exitMovementOwner();
        if(status!=null&&status.epoch==reactionEpoch){if(reaction.binding().interruption().equals("retain_status"))status.phase=exited.stage();else status=null;}
        reaction=null;
    }
    public boolean clearRetainedStatus(){
        if(status==null)return false;status.clock.acceptNormal();status=null;
        if(reaction!=null){reaction.clock().acceptNormalStatus();if(!reaction.clock().sample().movementLocked())reaction=null;}return true;
    }
    private int clockNow(StatusLifetime lifetime,Clocks clocks){return switch(lifetime.clock()){case "host_steps32"->(int)step;case "epoch_seconds32"->Objects.requireNonNull(clocks.epochSeconds(),"required external clock absent");case "explicit"->0;default->throw new IllegalArgumentException("unknown lifetime clock");};}
    private void expireStatus(Clocks clocks){if(status==null)return;var p=status.binding.retention();if(!p.clock().equals("explicit")&&Elapsed32.exceeds(status.since,clockNow(p,clocks),p.limit()))clearRetainedStatus();}
    private void enforceAttackLock(){if(attackLocked()&&action!=null){if(trails!=null)trails.stopAction(form,actionWeapon,epoch);action.cancel();action=null;actionWeapon=-1;}}
    private ActorAssembly incomingAssembly(){return transition!=null&&transition.commit()==FormSetDocument.Commit.RELEASE?program.form(transition.to()):assembly;}
    public CombatProfile incomingCombatProfile(){return incomingAssembly().document().combat();}
    public HitResult applyImpact(Impact impact,boolean attack,DamageGate gate){return applyImpact(impact,attack,0,Clocks.absent(),gate);}
    public HitResult applyImpact(Impact impact,boolean attack,Clocks clocks,DamageGate gate){return applyImpact(impact,attack,0,clocks,gate);}
    public HitResult applyImpact(Impact impact,boolean attack,float amount,DamageGate gate){return applyImpact(impact,attack,amount,true,Clocks.absent(),gate);}
    public HitResult applyImpact(Impact impact,boolean attack,float amount,Clocks clocks,DamageGate gate){return applyImpact(impact,attack,amount,true,clocks,gate);}
    public HitResult applyImpact(Impact impact,boolean attack,float amount,boolean guardFacing,Clocks clocks,DamageGate gate){
        Objects.requireNonNull(gate);return applyImpact(impact,attack,amount,guardFacing,clocks,healthAmount->gate.commit());
    }
    public HitResult applyImpact(Impact impact,boolean attack,float amount,boolean guardFacing,Clocks clocks,DamageGateWithAmount gate){
        Objects.requireNonNull(gate);if(guarding&&attack&&guardEnabled()&&guardFacing&&(impact==null||!impact.bypassGuard())){var policy=guardPolicy();if(policy.capacity()>0&&amount>0){guardRemaining=Math.max(0,guardRemaining-amount*policy.absorptionMultiplier());if(guardRemaining==0)guarding=false;}return new HitResult(false,false,false,pressure,guardRemaining==0&&policy.capacity()>0?"guard_break":"guard");}if(hitInProgress||!damageAllowed(attack))return new HitResult(false,false,false,pressure,"admission");
        float absorbedShield=0,healthAmount=amount;var shield=shieldPolicy();if(attack&&shield!=null&&amount>0&&shieldRemaining>0){absorbedShield=Math.min(shieldRemaining,amount*shield.absorptionRate());healthAmount=amount-absorbedShield;}
        var destination=incomingAssembly();var profile=destination.document().combat();
        ThresholdAccumulator.Result sum=null;String role="";
        if(impact!=null&&profile!=null){sum=ThresholdAccumulator.apply(pressure,impact.pressure(),profile.pressureThreshold());role=sum.crossed()?profile.thresholdReaction():impact.reaction();if(!role.isEmpty()&&!profile.reactions().containsKey(role))return new HitResult(false,false,false,pressure,"unsupported_target_role");if(!role.isEmpty()&&reactionEpoch==Long.MAX_VALUE)return new HitResult(false,false,false,pressure,"reaction_epoch_exhausted");}
        CombatProfile.Binding incomingBinding=role.isEmpty()?null:destination.reactionBinding(role);
        if(incomingBinding!=null&&incomingBinding.retention()!=null&&incomingBinding.retention().clock().equals("epoch_seconds32")&&clocks.epochSeconds()==null)return new HitResult(false,false,false,pressure,"clock_missing");
        DamageResult result;hitInProgress=true;try{result=Objects.requireNonNull(gate.commit(healthAmount));}finally{hitInProgress=false;}
        if(result==DamageResult.REJECTED)return new HitResult(false,false,false,pressure,"damage_rejected");
        if(absorbedShield>0)shieldRemaining=Math.max(0,shieldRemaining-absorbedShield);
        if(result==DamageResult.TERMINAL){stop();return new HitResult(true,false,false,pressure,"terminal");}
        if(stopped)return new HitResult(true,false,false,pressure,"owner_stopped");
        if(sum!=null)pressure=sum.next();
        if(!role.isEmpty()){
            releaseForm();retireReaction();var b=incomingBinding;reactionEpoch++;
            if(b.knockdown()&&b.retention()==null)status=null;
            var shared=status==null?new ReactionTimeline.StatusClock(destination.reactionClock(role).tailSteps()):status.clock;
            if(b.retention()!=null){shared.reset();status=new StatusOwner(destination,role,reactionEpoch,clockNow(b.retention(),clocks),b.knockdown()?ReactionTimeline.Stage.FALLING:ReactionTimeline.Stage.HURT,shared);}
            reaction=new ActiveReaction(destination,role,b,new ReactionTimeline.Clock<>(destination.reactionClock(role),b.knockdown(),shared));enforceAttackLock();if(movementLocked()){locomotion=0;locoStart=step;}
        }
        return new HitResult(true,!role.isEmpty(),sum!=null&&sum.crossed(),pressure,profile==null?"damage_only_target":"applied");
    }
    private void advanceReaction(Input input){
        if(supportsRetained&&(status!=null||reaction!=null&&reaction.binding().retention()!=null)){
            var current=reaction;var model=current==null?null:current.clock().advanceModelPhase();var clock=status!=null?status.clock:current==null?null:current.clock().statusClock();boolean active=status!=null;
            if(clock!=null)clock.beforeMove(active);
            if(current!=null){var b=current.binding();boolean recovery=b.recoveryInput().equals("direction_or_jump")&&(input.forward()!=0||input.right()!=0||input.jumpEdge());current.clock().advanceMoveDriver(model,recovery);}
            if(clock!=null)clock.afterMove(active);
            if(current!=null){current.clock().finishStatusPhase();if(status!=null&&status.epoch==reactionEpoch){var phase=current.clock().sample().stage();status.phase=phase==ReactionTimeline.Stage.DONE?(status.clock.tailUpdates()>=0?ReactionTimeline.Stage.TAIL:ReactionTimeline.Stage.DETACHED):phase;}}
            if(status!=null&&status.clock.normalRequested())clearRetainedStatus();
            if(reaction!=null&&(reaction.clock().sample().stage()==ReactionTimeline.Stage.DONE||!reaction.clock().sample().movementLocked()&&status==null))reaction=null;
            enforceAttackLock();return;
        }
        if(reaction==null)return;var b=reaction.binding();boolean recovery=b.recoveryInput().equals("direction_or_jump")&&(input.forward()!=0||input.right()!=0||input.jumpEdge());reaction.clock().advance(recovery,b.knockdown());
        if(reaction.clock().sample().stage()==ReactionTimeline.Stage.DONE)reaction=null;enforceAttackLock();
    }
    private Momentum.Vector reactiveMotion(Input input,boolean onGround,Consumer<Momentum.Vector> move){
        var body=assembly.actor().motion();var policy=assembly.document().locomotion();int count=policy.substeps();
        velocity=new Momentum.Vector(velocity.x(),(onGround?0:velocity.y())-policy.gravity(),velocity.z());double dx=0,dy=0,dz=0;
        for(int sub=0;sub<count&&!stopped;sub++){
            advanceReaction(input);boolean locked=movementLocked();if(sub==0&&onGround&&!locked&&input.jumpEdge())velocity=new Momentum.Vector(velocity.x(),velocity.y()+policy.jumpImpulse(),velocity.z());
            double length=locked?0:Math.hypot(input.forward(),input.right());boolean moving=length>0;float drain=(float)(body.boostDrainPerSecond()*body.secondsPerStep()/count);
            boolean boosted=moving&&input.boost()&&gauge>=drain+(locomotion==2?0:policy.boostEntryCost());
            if(boosted){if(locomotion!=2)gauge-=policy.boostEntryCost();gauge=Math.max(0,gauge-drain);}else gauge=Math.min(body.boostCapacity(),gauge+(float)(body.boostRegenerationPerSecond()*body.secondsPerStep()/count));
            int next=boosted?2:moving?1:0;if(next!=locomotion){locomotion=next;locoStart=step;}
            double magnitude=(boosted?body.boostBlocksPerStep():body.runBlocksPerStep())*(input.forward()<0?policy.backwardScale():1),yaw=Math.toRadians(input.yaw()),forward=moving?input.forward()/length:0,right=moving?input.right()/length:0;
            var horizontal=Momentum.scaleAndAddHorizontal(new Momentum.Vector(velocity.x(),0,velocity.z()),(-Math.sin(yaw)*forward-Math.cos(yaw)*right)*magnitude,(Math.cos(yaw)*forward-Math.sin(yaw)*right)*magnitude,moving?policy.retention():policy.coastingRetention());
            velocity=new Momentum.Vector(horizontal.x(),velocity.y(),horizontal.z());var delta=new Momentum.Vector(velocity.x()/count,velocity.y()/count,velocity.z()/count);dx+=delta.x();dy+=delta.y();dz+=delta.z();move.accept(delta);
        }
        return new Momentum.Vector(dx,dy,dz);
    }
    public Step advance(Input input,boolean onGround) {
        return advance(input,onGround,delta->{},delivery->{});
    }
    /** Host callbacks commit collision-resolved motion and each release in
     * order. They may admit a hit/stop this owner, never recursively step it. */
    public Step advance(Input input,boolean onGround,Consumer<Momentum.Vector> move,Consumer<Delivery> emit){
        return advance(input,onGround,Clocks.absent(),move,emit);
    }
    public Step advance(Input input,boolean onGround,Clocks clocks,Consumer<Momentum.Vector> move,Consumer<Delivery> emit){
        Objects.requireNonNull(move);Objects.requireNonNull(emit);Objects.requireNonNull(clocks);if(advancing||hitInProgress)throw new IllegalStateException("recursive actor step");if(status!=null)clockNow(status.binding.retention(),clocks);advancing=true;try{return advanceOwned(input,onGround,clocks,move,emit);}finally{advancing=false;}
    }
    private Step advanceOwned(Input input,boolean onGround,Clocks clocks,Consumer<Momentum.Vector> move,Consumer<Delivery> emit){
        if(stopped)return new Step(new Momentum.Vector(0,0,0),List.of(),view());if(step==Long.MAX_VALUE)throw new IllegalStateException("actor step exhausted");step++;var guardState=guardPolicy();if(guardState!=null&&guardState.capacity()>0&&!guarding&&guardState.recoveryPerStep()>0)guardRemaining=Math.min(guardState.capacity(),guardRemaining+guardState.recoveryPerStep());var shieldState=shieldPolicy();if(shieldState!=null&&shieldState.capacity()>0&&!guarding&&shieldState.recoveryPerStep()>0)shieldRemaining=Math.min(shieldState.capacity(),shieldRemaining+shieldState.recoveryPerStep());guarding=guardEnabled()&&input.guard()&&action==null&&!attackLocked()&&!transforming();
        expireStatus(clocks);
        for(var bank:banks.entrySet())for(int i=0;i<bank.getValue().size();i++){
            var m=bank.getValue().get(i);var w=program.form(bank.getKey()).weapons().get(i);var r=MagazineRecharge.advance(WeaponDocuments.recovery(w),m.ammo(),w.capacity(),m.accumulator(),1);
            bank.getValue().set(i,new Magazine(r.ammo(),r.accumulator(),Math.max(0,m.cooldown()-1)));
        }
        if(transition!=null){
            if(supportsRetained)for(int sub=0;sub<assembly.document().locomotion().substeps();sub++)advanceReaction(Input.idle(input.yaw()));
            var policy=assembly.document().locomotion();var horizontal=new Momentum.Vector(velocity.x(),0,velocity.z());double dx=0,dz=0;
            for(int i=0;i<policy.substeps();i++){horizontal=Momentum.scaleAndAddHorizontal(horizontal,0,0,transition.coastingRetention());dx+=horizontal.x()/policy.substeps();dz+=horizontal.z()/policy.substeps();}
            double vy=(onGround?0:velocity.y())-policy.gravity();velocity=new Momentum.Vector(horizontal.x(),vy,horizontal.z());
            var poseBase=modelPoses==null?null:view();for(int sub=0;sub<program.clockAdvances(transition.id())&&!formClock.terminal();sub++)formClock.advance();
            if(formClock.terminal())releaseForm();var displacement=new Momentum.Vector(dx,vy,dz);move.accept(displacement);if(modelPoses!=null&&!stopped)modelPoses.advance(poseBase,view());return new Step(displacement,List.of(),view());
        }
        if(action!=null&&action.terminal()){if(trails!=null)trails.stopAction(form,actionWeapon,epoch);action=null;actionWeapon=-1;}
        if(action==null&&!attackLocked()&&input.selected()>=0&&input.selected()<magazines.size())selected=input.selected();
        Momentum.Vector displacement;
        if(supportsCombat)displacement=reactiveMotion(input,onGround,move);else{
        double length=Math.hypot(input.forward(),input.right());boolean moving=length>0;var body=assembly.actor().motion();var policy=assembly.document().locomotion();
        float drain=(float)(body.boostDrainPerSecond()*body.secondsPerStep());
        boolean boosted=moving&&input.boost()&&gauge>=drain+(locomotion==2?0:policy.boostEntryCost());
        if(boosted){if(locomotion!=2)gauge-=policy.boostEntryCost();gauge=Math.max(0,gauge-drain);}else gauge=Math.min(body.boostCapacity(),gauge+(float)(body.boostRegenerationPerSecond()*body.secondsPerStep()));
        int next=boosted?2:moving?1:0;if(next!=locomotion){locomotion=next;locoStart=step;}
        double magnitude=(boosted?body.boostBlocksPerStep():body.runBlocksPerStep())*(input.forward()<0?policy.backwardScale():1);
        double yaw=Math.toRadians(input.yaw()),forward=moving?input.forward()/length:0,right=moving?input.right()/length:0;
        double ix=(-Math.sin(yaw)*forward-Math.cos(yaw)*right)*magnitude,iz=(Math.cos(yaw)*forward-Math.sin(yaw)*right)*magnitude;
        var horizontal=new Momentum.Vector(velocity.x(),0,velocity.z());double dx=0,dz=0;
        for(int n=0;n<policy.substeps();n++){
            horizontal=Momentum.scaleAndAddHorizontal(horizontal,moving?ix:0,moving?iz:0,moving?policy.retention():policy.coastingRetention());dx+=horizontal.x()/policy.substeps();dz+=horizontal.z()/policy.substeps();
        }
        double vy=(onGround?(input.jumpEdge()?policy.jumpImpulse():0):velocity.y())-policy.gravity();velocity=new Momentum.Vector(horizontal.x(),vy,horizontal.z());
        displacement=new Momentum.Vector(dx,vy,dz);move.accept(displacement);
        }
        if(!stopped&&transition==null&&!attackLocked()&&!guarding&&action==null&&input.fire()&&selected>=0){var m=magazines.get(selected);var w=assembly.weapons().get(selected);if(m.cooldown()==0&&(w.capacity()==0||m.ammo()>0)){
            if(epoch==Long.MAX_VALUE)throw new IllegalStateException("action epoch exhausted");epoch++;actionWeapon=selected;action=new SampledActionClock<>(assembly.clock(selected),1);magazines.set(selected,new Magazine(m.ammo(),m.accumulator(),w.cooldownSteps()));
        }}
        var deliveries=new ArrayList<Delivery>();
        var poseBase=modelPoses==null?null:view();
        if(!stopped&&!attackLocked()&&action!=null){var running=action;var runningEpoch=epoch;int slot=actionWeapon;var outcome=action.advance();var binding=assembly.document().weapons().get(slot);var w=assembly.weapons().get(slot);
            if(modelPoses!=null)modelPoses.advance(poseBase,view());
            for(var instruction:outcome.applied())if(instruction.payload() instanceof ActionDocument.Signal signal){
                if(stopped||action!=running||epoch!=runningEpoch||attackLocked())break;
                if(trails!=null)trails.signal(form,slot,epoch,signal.event());
                if(!signal.event().equals(binding.signal()))continue;
                var m=magazines.get(slot);if(w.capacity()!=0)magazines.set(slot,new Magazine(Math.max(0,m.ammo()-1),m.accumulator(),m.cooldown()));
                var appearance=modelPoses==null?assembly.appearance(view(),0):program.appearance(view(),0);var delivery=new Delivery(epoch,slot,signal.ordinal(),outcome.frame(),binding,w,appearance.sockets().get(binding.muzzle()),assembly.document().id());deliveries.add(delivery);emit.accept(delivery);
            }
        }else if(modelPoses!=null&&!stopped)modelPoses.advance(poseBase,view());
        return new Step(displacement,deliveries,view());
    }
}
