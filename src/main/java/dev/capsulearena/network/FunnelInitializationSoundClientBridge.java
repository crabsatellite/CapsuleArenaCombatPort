package dev.capsulearena.network;

/** Dedicated-server-safe handoff to the installed client/source-thread sink. */
public final class FunnelInitializationSoundClientBridge {
    private static java.util.function.Consumer<FunnelInitializationSoundPayload> receiver=ignored->{};
    private FunnelInitializationSoundClientBridge(){}
    public static void install(java.util.function.Consumer<FunnelInitializationSoundPayload> value){receiver=value;}
    public static void receive(FunnelInitializationSoundPayload value){receiver.accept(value);}
}
