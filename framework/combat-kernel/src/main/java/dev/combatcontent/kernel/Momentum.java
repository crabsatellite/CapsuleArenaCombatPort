package dev.combatcontent.kernel;

/** Explicit vector arithmetic only; no implicit cadence, units, input interpretation or state owner. */
public final class Momentum {
    private Momentum() {}
    public record Vector(double x,double y,double z) {}
    public static Vector scaleAndAdd(Vector old,Vector input,double retention) {
        return new Vector(old.x()*retention+input.x(),old.y()*retention+input.y(),old.z()*retention+input.z());
    }
    /** No Y addition: preserves the distinct signed-zero behavior of a horizontal-only write. */
    public static Vector scaleAndAddHorizontal(Vector old,double inputX,double inputZ,double retention) {
        return new Vector(old.x()*retention+inputX,old.y()*retention,old.z()*retention+inputZ);
    }
}
