package dev.capsulearena.combat;

/** Identity of the exact renderer-sampled source node, not an inferred muzzle. */
public record SourceHardpointSnapshot(
        int entityId, String formId, int slot, int ammo,
        double x, double y, double z, boolean hasDirection, double dx, double dy, double dz,
        boolean hasSecondary, double ux, double uy, double uz) {
    public SourceHardpointSnapshot(int entityId,String formId,int slot,int ammo,double x,double y,double z,
                                   boolean hasDirection,double dx,double dy,double dz) {
        this(entityId,formId,slot,ammo,x,y,z,hasDirection,dx,dy,dz,false,0,0,0);
    }
    public SourceHardpointSnapshot(int entityId, String formId, int slot, int ammo, double x, double y, double z) {
        this(entityId,formId,slot,ammo,x,y,z,false,0,0,0);
    }
    /** Ordinary weapon nodes do not change when a round is consumed. */
    public static final int AMMO_INDEPENDENT = -1;

    public boolean matches(int expectedEntity, String expectedForm, int expectedSlot, int expectedAmmo) {
        return entityId == expectedEntity && formId != null && formId.equals(expectedForm)
                && slot >= 0 && slot < 4 && slot == expectedSlot && ammo == expectedAmmo
                && Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)
                && x * x + y * y + z * z <= 256.0
                && (!hasDirection || Double.isFinite(dx) && Double.isFinite(dy) && Double.isFinite(dz)
                    && (dx*dx+dy*dy+dz*dz==0 || dx*dx+dy*dy+dz*dz>=.99 && dx*dx+dy*dy+dz*dz<=1.01))
                && (!hasSecondary || hasDirection && Double.isFinite(ux) && Double.isFinite(uy) && Double.isFinite(uz)
                    && (ux*ux+uy*uy+uz*uz==0 || ux*ux+uy*uy+uz*uz>=.99 && ux*ux+uy*uy+uz*uz<=1.01));
    }

    public static boolean fresh(int now, int captured, int maximumAge) {
        long age = (long) now - captured;
        return age >= 0 && age <= maximumAge;
    }
}
