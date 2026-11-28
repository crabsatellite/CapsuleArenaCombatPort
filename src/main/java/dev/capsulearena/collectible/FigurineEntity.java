package dev.capsulearena.collectible;

import dev.capsulearena.content.CollectiblePacks;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.*;
import net.minecraft.world.*;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.*;

/** Persistent, stationary display entity: can share a metre cell with a desk. */
public final class FigurineEntity extends Entity {
    private static final EntityDataAccessor<Integer> UNIT=SynchedEntityData.defineId(FigurineEntity.class,EntityDataSerializers.INT);
    private final CollectiblePacks.FigureGroup group;
    public FigurineEntity(EntityType<? extends FigurineEntity> type, Level level, CollectiblePacks.FigureGroup group) {
        super(type, level);
        this.group = group;
        setNoGravity(true);
        noPhysics = true;
    }
    public CollectiblePacks.Figure figure() {
        var figure = group.get(unit());
        if (figure == null) throw new IllegalStateException("Missing figure unit " + unit());
        return figure;
    }
    @Override protected void defineSynchedData(SynchedEntityData.Builder builder){builder.define(UNIT,0);}
    public int unit(){int value = entityData.get(UNIT); return value == 0 ? group.defaultUnit() : value;}
    public void setUnit(int unit){if (group.get(unit) == null) throw new IllegalArgumentException("Unknown figure unit " + unit);entityData.set(UNIT,unit);updateBounds();}
    private double boundsX=Double.NaN,boundsY,boundsZ;private float boundsYaw;private int boundsUnit;private AABB cachedBounds;
    public void updateBounds(){if(cachedBounds==getBoundingBox()&&boundsX==getX()&&boundsY==getY()&&boundsZ==getZ()&&boundsYaw==getYRot()&&boundsUnit==unit())return;var b=figure().fullBounds();double r=Math.toRadians(getYRot()),c=Math.cos(r),s=Math.sin(r),x=Math.max(Math.abs(b.minX),Math.abs(b.maxX)),z=Math.max(Math.abs(b.minZ),Math.abs(b.maxZ));double w=Math.abs(c)*x+Math.abs(s)*z,d=Math.abs(s)*x+Math.abs(c)*z;cachedBounds=new AABB(getX()-w,getY(),getZ()-d,getX()+w,getY()+b.maxY,getZ()+d);setBoundingBox(cachedBounds);boundsX=getX();boundsY=getY();boundsZ=getZ();boundsYaw=getYRot();boundsUnit=unit();}
    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key){super.onSyncedDataUpdated(key);if(key.equals(UNIT))updateBounds();}
    @Override public void tick(){super.tick();setDeltaMovement(Vec3.ZERO);updateBounds();}
    @Override public boolean isPickable(){return true;}
    @Override public boolean isPushable(){return false;}
    @Override public boolean canBeCollidedWith(){return false;}
    @Override public ItemStack getPickResult(){return new ItemStack(BuiltInRegistries.ITEM.get(figure().item()));}
    @Override protected void addAdditionalSaveData(CompoundTag tag){tag.putInt("Unit",unit());}
    @Override protected void readAdditionalSaveData(CompoundTag tag){int value=tag.getInt("Unit");if (group.get(value) != null) setUnit(value);
        else throw new IllegalStateException("Missing saved figure unit " + value);}
    @Override public InteractionResult interact(Player player,InteractionHand hand){
        if(!player.getAbilities().mayBuild)return InteractionResult.PASS;
        if(!level().isClientSide){if(player.isShiftKeyDown()){var stack=getPickResult();if(!player.getInventory().add(stack))spawnAtLocation(stack);discard();}else{setYRot(getYRot()+15);updateBounds();}}
        return InteractionResult.sidedSuccess(level().isClientSide);
    }
    @Override public boolean hurt(DamageSource source,float amount){
        if(!(source.getEntity() instanceof Player p)||!p.getAbilities().mayBuild||isRemoved())return false;
        if(!level().isClientSide){if(!p.isCreative())spawnAtLocation(getPickResult());discard();}return true;
    }
}
