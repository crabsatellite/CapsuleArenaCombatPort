package dev.combatcontent.runtime;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

/** One host-play invocation, including nested unowned calls and original future identity. */
public final class HostPlaybackAdmission {
    public interface Voice {void onHostPlaybackRejected(String reason);}
    private record Frame(Voice voice){}
    private static final ThreadLocal<Deque<Frame>> CONTEXT=new ThreadLocal<>();
    private HostPlaybackAdmission(){}
    public static Voice current(){var stack=CONTEXT.get();return stack==null||stack.isEmpty()?null:stack.peek().voice();}
    public static void play(Voice voice,Runnable original,BooleanSupplier hasChannel){
        var stack=CONTEXT.get();if(stack==null){stack=new ArrayDeque<>();CONTEXT.set(stack);}stack.push(new Frame(voice));
        try{original.run();}catch(RuntimeException|Error failure){if(voice!=null)voice.onHostPlaybackRejected("host-play-exception");throw failure;}
        finally{try{if(voice!=null&&!hasChannel.getAsBoolean())voice.onHostPlaybackRejected("host-no-channel");}finally{stack.pop();if(stack.isEmpty())CONTEXT.remove();}}
    }
    public static <T>CompletableFuture<T> observeBuffer(CompletableFuture<T> original){
        Voice voice=current();if(voice==null)return original;
        original.whenComplete((buffer,failure)->{if(failure!=null)voice.onHostPlaybackRejected("host-buffer-failed");});return original;
    }
}
