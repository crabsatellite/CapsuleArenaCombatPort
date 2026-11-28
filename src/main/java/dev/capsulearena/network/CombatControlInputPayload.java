package dev.capsulearena.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.combat.SourceWeaponMemberSnapshot;
import dev.capsulearena.combat.SourceHardpointSnapshot;
import java.util.List;
import java.util.ArrayList;

/** Held controls plus reliable press edge, hardpoint and renderer-camera ray. */
public record CombatControlInputPayload(
        boolean guardHeld,
        boolean sniperHeld,
        boolean primaryAttackHeld,
        boolean primaryAttackPressed,
        int primaryAttackSlot,
        boolean hasMuzzleOffset,
        int muzzleEntityId,
        String muzzleFormId,
        int muzzleAmmo,
        float muzzleOffsetX,
        float muzzleOffsetY,
        float muzzleOffsetZ,
        boolean hasCameraRay,
        double cameraX, double cameraY, double cameraZ,
        float cameraDirectionX, float cameraDirectionY, float cameraDirectionZ,
        float cameraFar, boolean hasMuzzleDirection, float muzzleDirectionX, float muzzleDirectionY, float muzzleDirectionZ,
        boolean hasMuzzleSecondary,float muzzleSecondaryX,float muzzleSecondaryY,float muzzleSecondaryZ,
        List<SourceWeaponMemberSnapshot> muzzleMembers,
        boolean hasCameraBasis,float cameraRightX,float cameraRightY,float cameraRightZ,
        float cameraUpX,float cameraUpY,float cameraUpZ,boolean hasMuzzleSamples)
        implements CustomPacketPayload {
    public CombatControlInputPayload {
        muzzleMembers = List.copyOf(muzzleMembers);
        if (muzzleMembers.size() > SourceWeaponMemberSnapshot.MAX_MEMBERS) throw new IllegalArgumentException("too many source members");
    }
    public CombatControlInputPayload(boolean guardHeld,boolean sniperHeld,boolean primaryAttackHeld,
            boolean primaryAttackPressed,int primaryAttackSlot,boolean hasMuzzleOffset,int muzzleEntityId,
            String muzzleFormId,int muzzleAmmo,float muzzleOffsetX,float muzzleOffsetY,float muzzleOffsetZ,
            boolean hasCameraRay,double cameraX,double cameraY,double cameraZ,
            float cameraDirectionX,float cameraDirectionY,float cameraDirectionZ,float cameraFar,
            boolean hasMuzzleDirection,float muzzleDirectionX,float muzzleDirectionY,float muzzleDirectionZ,
            boolean hasMuzzleSecondary,float muzzleSecondaryX,float muzzleSecondaryY,float muzzleSecondaryZ,
            List<SourceWeaponMemberSnapshot> muzzleMembers) {
        this(guardHeld,sniperHeld,primaryAttackHeld,primaryAttackPressed,primaryAttackSlot,hasMuzzleOffset,muzzleEntityId,muzzleFormId,muzzleAmmo,
                muzzleOffsetX,muzzleOffsetY,muzzleOffsetZ,hasCameraRay,cameraX,cameraY,cameraZ,cameraDirectionX,cameraDirectionY,
                cameraDirectionZ,cameraFar,hasMuzzleDirection,muzzleDirectionX,muzzleDirectionY,muzzleDirectionZ,
                hasMuzzleSecondary,muzzleSecondaryX,muzzleSecondaryY,muzzleSecondaryZ,muzzleMembers,false,0,0,0,0,0,0,true);
    }
    /** Compatibility fixture constructor; current clients send all members. */
    public CombatControlInputPayload(boolean guardHeld,boolean sniperHeld,boolean primaryAttackHeld,
            boolean primaryAttackPressed,int primaryAttackSlot,boolean hasMuzzleOffset,int muzzleEntityId,
            String muzzleFormId,int muzzleAmmo,float muzzleOffsetX,float muzzleOffsetY,float muzzleOffsetZ,
            boolean hasCameraRay,double cameraX,double cameraY,double cameraZ,
            float cameraDirectionX,float cameraDirectionY,float cameraDirectionZ,float cameraFar,
            boolean hasMuzzleDirection,float muzzleDirectionX,float muzzleDirectionY,float muzzleDirectionZ,
            boolean hasMuzzleSecondary,float muzzleSecondaryX,float muzzleSecondaryY,float muzzleSecondaryZ) {
        this(guardHeld,sniperHeld,primaryAttackHeld,primaryAttackPressed,primaryAttackSlot,hasMuzzleOffset,muzzleEntityId,muzzleFormId,muzzleAmmo,
                muzzleOffsetX,muzzleOffsetY,muzzleOffsetZ,hasCameraRay,cameraX,cameraY,cameraZ,cameraDirectionX,cameraDirectionY,
                cameraDirectionZ,cameraFar,hasMuzzleDirection,muzzleDirectionX,muzzleDirectionY,muzzleDirectionZ,
                hasMuzzleSecondary,muzzleSecondaryX,muzzleSecondaryY,muzzleSecondaryZ,List.of());
    }
    public static final Type<CombatControlInputPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(CapsuleArena.MODID, "combat_control_input"));
    public CombatControlInputPayload(boolean guardHeld,boolean sniperHeld,boolean primaryAttackHeld,
            boolean primaryAttackPressed,int primaryAttackSlot,boolean hasMuzzleOffset,int muzzleEntityId,
            String muzzleFormId,int muzzleAmmo,float muzzleOffsetX,float muzzleOffsetY,float muzzleOffsetZ,
            boolean hasCameraRay,double cameraX,double cameraY,double cameraZ,
            float cameraDirectionX,float cameraDirectionY,float cameraDirectionZ,float cameraFar,
            boolean hasMuzzleDirection,float muzzleDirectionX,float muzzleDirectionY,float muzzleDirectionZ) {
        this(guardHeld,sniperHeld,primaryAttackHeld,primaryAttackPressed,primaryAttackSlot,hasMuzzleOffset,
                muzzleEntityId,muzzleFormId,muzzleAmmo,muzzleOffsetX,muzzleOffsetY,muzzleOffsetZ,
                hasCameraRay,cameraX,cameraY,cameraZ,cameraDirectionX,cameraDirectionY,
                cameraDirectionZ,cameraFar,hasMuzzleDirection,muzzleDirectionX,muzzleDirectionY,muzzleDirectionZ,
                false,0,0,0);
    }
    public static final StreamCodec<RegistryFriendlyByteBuf, CombatControlInputPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public CombatControlInputPayload decode(RegistryFriendlyByteBuf buffer) {
                    var base = new CombatControlInputPayload(
                            buffer.readBoolean(), buffer.readBoolean(), buffer.readBoolean(),
                            buffer.readBoolean(),
                            buffer.readVarInt(), buffer.readBoolean(),
                            buffer.readVarInt(), buffer.readUtf(32), buffer.readVarInt(),
                            buffer.readFloat(), buffer.readFloat(), buffer.readFloat(),
                            buffer.readBoolean(),
                            buffer.readDouble(), buffer.readDouble(), buffer.readDouble(),
                            buffer.readFloat(), buffer.readFloat(), buffer.readFloat(),
                            buffer.readFloat(),buffer.readBoolean(),buffer.readFloat(),buffer.readFloat(),buffer.readFloat(),
                            buffer.readBoolean(),buffer.readFloat(),buffer.readFloat(),buffer.readFloat());
                    int count = buffer.readVarInt();
                    if (count < 0 || count > SourceWeaponMemberSnapshot.MAX_MEMBERS) throw new IllegalArgumentException("source member transport size");
                    var members = new ArrayList<SourceWeaponMemberSnapshot>();
                    for (int i = 0; i < count; i++) {
                        int index = buffer.readVarInt();String name = buffer.readUtf(128);
                        var pose = new SourceHardpointSnapshot(buffer.readVarInt(),buffer.readUtf(32),buffer.readVarInt(),buffer.readVarInt(),
                                buffer.readDouble(),buffer.readDouble(),buffer.readDouble(),buffer.readBoolean(),buffer.readDouble(),buffer.readDouble(),buffer.readDouble(),
                                buffer.readBoolean(),buffer.readDouble(),buffer.readDouble(),buffer.readDouble());
                        members.add(new SourceWeaponMemberSnapshot(index,name,pose));
                    }
                    return new CombatControlInputPayload(base.guardHeld(),base.sniperHeld(),base.primaryAttackHeld(),base.primaryAttackPressed(),base.primaryAttackSlot(),
                            base.hasMuzzleOffset(),base.muzzleEntityId(),base.muzzleFormId(),base.muzzleAmmo(),base.muzzleOffsetX(),base.muzzleOffsetY(),base.muzzleOffsetZ(),
                            base.hasCameraRay(),base.cameraX(),base.cameraY(),base.cameraZ(),base.cameraDirectionX(),base.cameraDirectionY(),base.cameraDirectionZ(),
                            base.cameraFar(),base.hasMuzzleDirection(),base.muzzleDirectionX(),base.muzzleDirectionY(),base.muzzleDirectionZ(),base.hasMuzzleSecondary(),
                            base.muzzleSecondaryX(),base.muzzleSecondaryY(),base.muzzleSecondaryZ(),members,
                            buffer.readBoolean(),buffer.readFloat(),buffer.readFloat(),buffer.readFloat(),
                            buffer.readFloat(),buffer.readFloat(),buffer.readFloat(),buffer.readBoolean());
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buffer,
                                   CombatControlInputPayload payload) {
                    buffer.writeBoolean(payload.guardHeld());
                    buffer.writeBoolean(payload.sniperHeld());
                    buffer.writeBoolean(payload.primaryAttackHeld());
                    buffer.writeBoolean(payload.primaryAttackPressed());
                    buffer.writeVarInt(payload.primaryAttackSlot());
                    buffer.writeBoolean(payload.hasMuzzleOffset());
                    buffer.writeVarInt(payload.muzzleEntityId());
                    buffer.writeUtf(payload.muzzleFormId(), 32);
                    buffer.writeVarInt(payload.muzzleAmmo());
                    buffer.writeFloat(payload.muzzleOffsetX());
                    buffer.writeFloat(payload.muzzleOffsetY());
                    buffer.writeFloat(payload.muzzleOffsetZ());
                    buffer.writeBoolean(payload.hasCameraRay());
                    buffer.writeDouble(payload.cameraX());
                    buffer.writeDouble(payload.cameraY());
                    buffer.writeDouble(payload.cameraZ());
                    buffer.writeFloat(payload.cameraDirectionX());
                    buffer.writeFloat(payload.cameraDirectionY());
                    buffer.writeFloat(payload.cameraDirectionZ());
                    buffer.writeFloat(payload.cameraFar());
                    buffer.writeBoolean(payload.hasMuzzleDirection());
                    buffer.writeFloat(payload.muzzleDirectionX());
                    buffer.writeFloat(payload.muzzleDirectionY());
                    buffer.writeFloat(payload.muzzleDirectionZ());
                    buffer.writeBoolean(payload.hasMuzzleSecondary());
                    buffer.writeFloat(payload.muzzleSecondaryX());
                    buffer.writeFloat(payload.muzzleSecondaryY());
                    buffer.writeFloat(payload.muzzleSecondaryZ());
                    buffer.writeVarInt(payload.muzzleMembers().size());
                    for (var member : payload.muzzleMembers()) {
                        var pose = member.pose();buffer.writeVarInt(member.memberIndex());buffer.writeUtf(member.nodeName(),128);
                        buffer.writeVarInt(pose.entityId());buffer.writeUtf(pose.formId(),32);buffer.writeVarInt(pose.slot());buffer.writeVarInt(pose.ammo());
                        buffer.writeDouble(pose.x());buffer.writeDouble(pose.y());buffer.writeDouble(pose.z());buffer.writeBoolean(pose.hasDirection());
                        buffer.writeDouble(pose.dx());buffer.writeDouble(pose.dy());buffer.writeDouble(pose.dz());buffer.writeBoolean(pose.hasSecondary());
                        buffer.writeDouble(pose.ux());buffer.writeDouble(pose.uy());buffer.writeDouble(pose.uz());
                    }
                    buffer.writeBoolean(payload.hasCameraBasis());
                    buffer.writeFloat(payload.cameraRightX());buffer.writeFloat(payload.cameraRightY());buffer.writeFloat(payload.cameraRightZ());
                    buffer.writeFloat(payload.cameraUpX());buffer.writeFloat(payload.cameraUpY());buffer.writeFloat(payload.cameraUpZ());
                    buffer.writeBoolean(payload.hasMuzzleSamples());
                }
            };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
