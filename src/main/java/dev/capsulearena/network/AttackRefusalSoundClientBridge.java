package dev.capsulearena.network;

/** Dedicated-server-safe handoff to the installed client/source-thread sink. */
public final class AttackRefusalSoundClientBridge {
    private static java.util.function.Consumer<AttackRefusalSoundPayload> receiver = ignored -> {};
    private AttackRefusalSoundClientBridge() {}
    public static void install(java.util.function.Consumer<AttackRefusalSoundPayload> value) { receiver = value; }
    public static void receive(AttackRefusalSoundPayload value) { receiver.accept(value); }
}
