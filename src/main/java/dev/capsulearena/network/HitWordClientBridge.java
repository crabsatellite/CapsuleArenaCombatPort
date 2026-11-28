package dev.capsulearena.network;
/** Dedicated-server-safe bridge: only client setup installs a renderer receiver. */
public final class HitWordClientBridge {
    private static java.util.function.Consumer<HitWordPayload> receiver=ignored->{};
    private HitWordClientBridge(){}
    public static void install(java.util.function.Consumer<HitWordPayload> value){receiver=java.util.Objects.requireNonNull(value);}
    public static void receive(HitWordPayload value){receiver.accept(value);}
}
