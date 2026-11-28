package dev.capsulearena.test;

import com.google.gson.JsonObject;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;

/** Observe a real release before physics steers it. Never changes its direction,
 * target, damage or pose. Renderer/C2S/node-direction join, not original pixels. */
public final class ArenaLaunchDirectionClientChecks {
    private static volatile int ownerId=-1, weaponId=-1, slot=-1;
    private static volatile JsonObject birth;
    private ArenaLaunchDirectionClientChecks() {}
    public static void begin(UnitEntity owner, int slotIndex) {
        birth=null; slot=slotIndex;
        weaponId=owner.getSyncedWeaponHudSourceWeaponId(slotIndex); ownerId=owner.getId();
    }
    public static void observe(UnitEntity owner, ArenaProjectileEntity actor) {
        if(ownerId!=owner.getId() || weaponId!=actor.getSourceWeaponId())return;
        var sample=owner.getSourceMuzzleSnapshot(slot,8);
        var row=new JsonObject();
        row.addProperty("scope","actual-renderer-hardpoint/C2S/server-birth-before-steering; not original plane/pixels");
        row.addProperty("actorId",actor.getId());row.addProperty("ownerId",owner.getId());row.addProperty("weaponId",weaponId);
        row.addProperty("targetId",actor.getSourceFunnelTargetId());row.addProperty("hasDirection",sample!=null&&sample.hasDirection());
        Vec3 expected=sample!=null?new Vec3(sample.dx(),sample.dy(),sample.dz()):Vec3.ZERO;
        Vec3 actual=actor.getDeltaMovement().normalize();
        row.addProperty("expectedX",expected.x);row.addProperty("expectedY",expected.y);row.addProperty("expectedZ",expected.z);
        row.addProperty("actualX",actual.x);row.addProperty("actualY",actual.y);row.addProperty("actualZ",actual.z);
        row.addProperty("error",actual.distanceTo(expected));
        row.addProperty("passed",sample!=null&&sample.hasDirection()&&expected.lengthSqr()>.99
                &&actual.distanceTo(expected)<1e-6);
        Vec3 expectedSecondary=sample!=null?new Vec3(sample.ux(),sample.uy(),sample.uz()):Vec3.ZERO;
        Vec3 actualSecondary=actor.getSourceModelSecondary();
        row.addProperty("secondaryX",actualSecondary.x);row.addProperty("secondaryY",actualSecondary.y);row.addProperty("secondaryZ",actualSecondary.z);
        row.addProperty("secondaryError",actualSecondary.distanceTo(expectedSecondary));
        row.addProperty("passed",row.get("passed").getAsBoolean()&&sample.hasSecondary()
                &&actor.hasSourceOrdinaryModelBasis()&&actualSecondary.distanceTo(expectedSecondary)<1e-6);
        birth=row;
    }
    public static boolean passed() {var value=birth;return value!=null&&value.get("passed").getAsBoolean();}
    public static JsonObject result() {var value=birth;return value==null?new JsonObject():value.deepCopy();}
    public static void end() {ownerId=weaponId=slot=-1;}
}
