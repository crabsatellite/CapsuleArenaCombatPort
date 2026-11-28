package dev.capsulearena.client.animation;

import java.util.concurrent.atomic.AtomicLong;
import dev.capsulearena.client.camera.SourceInputClock;

/** One Minecraft GAME-TIME HOST ADAPTER per live world service. The timer
 * kernel/order is source-derived, but raw elapsed is not original QPC/timeGetTime
 * and this class does not schedule CUnit/CModel/CEffect or advance any consumer. */
public final class SourceWorldLogicalClock {
    private static final AtomicLong NEXT_SCOPE=new AtomicLong();
    public enum Status { ADMITTED,NOT_ADMITTED,SKIPPED_PAUSED }
    public enum Adapter { MINECRAFT_GAME_TIME_HOST_ADAPTER }
    public record Frame(long scope,long hostFrame,Adapter adapter,int rawElapsedBits,Status status,
            Integer logicalBits,Integer renderPublicationBits,SourceInputClock.State before,
            SourceInputClock.State afterKernel,SourceInputClock.State afterRenderPublication){
        public Frame {
            if(scope<=0||hostFrame<=0||adapter!=Adapter.MINECRAFT_GAME_TIME_HOST_ADAPTER||status==null
                    ||before==null||afterKernel==null||afterRenderPublication==null
                    ||(status==Status.ADMITTED)!=(logicalBits!=null)
                    ||status==Status.SKIPPED_PAUSED&&renderPublicationBits!=null)
                throw new IllegalArgumentException("complete admitted-only host timer frame required");
        }
        /** Same immutable receipt may be read repeatedly by multiple consumers,
         * including both event-local type6 Update calls. Not a consume-once token. */
        public float logicalSeconds(){
            if(logicalBits==null)throw new IllegalStateException("no logical admission in this host frame");
            return Float.intBitsToFloat(logicalBits);
        }
    }
    private final Object world;
    private final long scope=NEXT_SCOPE.incrementAndGet();
    private SourceInputClock.State state=SourceInputClock.State.initial();
    private Frame current;
    public SourceWorldLogicalClock(Object world){this.world=java.util.Objects.requireNonNull(world);}
    public Frame current(){return current;}
    public SourceInputClock.State state(){return state;}
    public Frame begin(Object actualWorld,long frame,float gameDeltaTicks,boolean paused){
        if(actualWorld!=world||frame<=0||current!=null&&frame<=current.hostFrame())
            throw new IllegalStateException("logical producer belongs to one world and ordered host frame");
        if(!Float.isFinite(gameDeltaTicks)||gameDeltaTicks<0)throw new IllegalArgumentException("finite nonnegative MC game delta required");
        float elapsed=gameDeltaTicks/20f;var before=state;
        if(paused)return current=new Frame(scope,frame,Adapter.MINECRAFT_GAME_TIME_HOST_ADAPTER,Float.floatToRawIntBits(elapsed),
                Status.SKIPPED_PAUSED,null,null,before,before,before);
        var update=SourceInputClock.advance(before,elapsed);var kernel=update.state();
        Integer logical=update.accepted()?Float.floatToRawIntBits(kernel.stepSeconds()):null;
        Integer render=null;state=kernel;
        // C4D1F0 publishes +1C into +20 only when deadline+0C<=0. These two
        // fields are named totalElapsed/reserved by the shared input-only kernel.
        // This publication is separate from the actual MC render queue adapter.
        if(kernel.deadline()<=0){
            render=Float.floatToRawIntBits(kernel.totalElapsed());
            state=new SourceInputClock.State(kernel.frequency(),kernel.statisticsElapsed(),kernel.statisticsCount(),
                    kernel.deadline(),kernel.carry(),kernel.stepSeconds(),kernel.interval(),0,kernel.totalElapsed());
        }
        return current=new Frame(scope,frame,Adapter.MINECRAFT_GAME_TIME_HOST_ADAPTER,Float.floatToRawIntBits(elapsed),
                update.accepted()?Status.ADMITTED:Status.NOT_ADMITTED,logical,render,before,kernel,state);
    }
    /** Exact currently published receipt, not a forged/retired world frame. */
    public boolean ownsCurrent(Frame frame){return frame!=null&&current==frame;}
}
