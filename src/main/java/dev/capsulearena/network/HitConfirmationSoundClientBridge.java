package dev.capsulearena.network;

/** Keeps dedicated-server payload registration free of client classes. */
public final class HitConfirmationSoundClientBridge {
    private static java.util.function.Consumer<HitConfirmationSoundPayload> receiver = ignored -> { };
    private HitConfirmationSoundClientBridge() { }
    public static void install(java.util.function.Consumer<HitConfirmationSoundPayload> value) { receiver = value; }
    public static void receive(HitConfirmationSoundPayload value) {
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaActorPacketClientTrace.receivedConfirmation(value);
        receiver.accept(value);
    }
}
