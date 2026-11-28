package dev.capsulearena.network;
import java.util.function.Consumer;
/** Dedicated-server-safe receiver; client classes never load on the server. */
public final class TagClientBridge {
    private static Consumer<TagSnapshotPayload> receiver=ignored->{};
    public static void install(Consumer<TagSnapshotPayload> value){receiver=java.util.Objects.requireNonNull(value);}
    public static void receive(TagSnapshotPayload value){receiver.accept(value);}
    private TagClientBridge(){}
}
