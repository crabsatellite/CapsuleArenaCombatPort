package dev.capsulearena.network;
/** Dedicated-server-safe bridge: only client setup installs the persona HUD receiver. */
public final class UnitKillNoticeClientBridge {
    private static java.util.function.Consumer<UnitKillNoticePayload> receiver=ignored->{};
    private UnitKillNoticeClientBridge(){}
    public static void install(java.util.function.Consumer<UnitKillNoticePayload> value){receiver=java.util.Objects.requireNonNull(value);}
    public static void receive(UnitKillNoticePayload value){receiver.accept(value);}
}
