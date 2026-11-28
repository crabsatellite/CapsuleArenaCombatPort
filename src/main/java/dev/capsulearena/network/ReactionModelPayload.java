package dev.capsulearena.network;

import java.util.Objects;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.combat.SourceReactionWireEnvelope;
import dev.capsulearena.combat.SourceReactionWorldRoute;

/** Complete MODEL data, not a SOUND command. Local ingress proof is never
 * encoded and is replaced per actual delivery, including memory connections. */
public record ReactionModelPayload(SourceReactionWireEnvelope envelope,SourceReactionWorldRoute.Proof ingress) implements CustomPacketPayload {
    public ReactionModelPayload {Objects.requireNonNull(envelope);}
    public ReactionModelPayload(SourceReactionWireEnvelope envelope){this(envelope,null);}
    public ReactionModelPayload delivered(SourceReactionWorldRoute.Proof proof){return new ReactionModelPayload(envelope,Objects.requireNonNull(proof));}
    public static final Type<ReactionModelPayload> TYPE=new Type<>(ResourceLocation.parse("capsulearena:reaction_model_windows"));
    public static final StreamCodec<RegistryFriendlyByteBuf,ReactionModelPayload> STREAM_CODEC=StreamCodec.of(
            (buffer,payload)->SourceReactionWireCodec.write(buffer,payload.envelope()),
            buffer->new ReactionModelPayload(SourceReactionWireCodec.read(buffer)));
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
