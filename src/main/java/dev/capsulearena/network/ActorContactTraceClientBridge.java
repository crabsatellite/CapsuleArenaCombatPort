package dev.capsulearena.network;
public final class ActorContactTraceClientBridge {
    private static java.util.function.Consumer<ActorContactTracePayload> receiver=ignored->{};
    private ActorContactTraceClientBridge(){}
    public static void install(java.util.function.Consumer<ActorContactTracePayload> value){receiver=java.util.Objects.requireNonNull(value);}
    public static void receive(ActorContactTracePayload value){receiver.accept(value);}
}
