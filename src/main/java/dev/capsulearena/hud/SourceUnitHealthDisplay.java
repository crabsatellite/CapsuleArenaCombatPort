package dev.capsulearena.hud;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.movement.ArenaMovementSpatialAdapter;
import java.util.List;

/** CUnit 6783F0..678A44: E60 frame and E64 live HP crop on the unit health atlas
 * (constructed at 0x0067D3E6/0x0067D4BB). A world billboard, not a vanilla nameplate or a
 * fixed-size GUI rectangle. */
public final class SourceUnitHealthDisplay {
    /** Engine resource role of the health atlas ({@code runtime/engine_resources.json}). */
    public static final String ATLAS_ROLE = "unitHealthAtlas";
    private static final float UNITS = ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
    private static final float SOURCE_FOV = 0.7853982f;

    private SourceUnitHealthDisplay() {}

    /** The health atlas's resource location. */
    public static String texture() {
        return ContentIdentity.namespace() + ":textures/" + ContentIdentity.root() + "/hud/"
                + dev.capsulearena.content.SourceEngineResources.get().textureId(ATLAS_ROLE) + ".png";
    }

    public record Point(double x, double y, double z) {
        public Point add(Point p) { return new Point(x+p.x,y+p.y,z+p.z); }
        public Point times(double n) { return new Point(x*n,y*n,z*n); }
    }
    public record Quad(String part, List<Point> corners,
                       float u0, float v0, float u1, float v1, int argb) {}
    public record State(int statusRaw, boolean modelVisible, boolean friendly,
                        boolean observer, boolean itemHidden, boolean customHidden,
                        boolean feature35, float stealthAlpha, boolean attackNode,
                        boolean disappeared) {}
    public record View(Point origin, Point right, Point up, Point forward,
                       Point commonMaximum, float unitScaleRaw, float depthRaw,
                       float fovRadians, float modelAlpha) {}

    /** The source team0 observer is foreign to every actor, even a team mate. */
    public static boolean visible(State s) {
        if (!s.modelVisible || s.statusRaw==3 || s.statusRaw==4) return false;
        if (!s.friendly || s.observer) {
            if (s.itemHidden || s.customHidden || s.disappeared) return false;
            if (s.feature35 && (!(s.stealthAlpha>0.1f) || s.attackNode)) return false;
        }
        return true;
    }

    /** CModel+F0 is projected camera depth, not Euclidean camera distance. */
    public static float displayScale(float depthRaw, float fovRadians) {
        if (!Float.isFinite(depthRaw) || !Float.isFinite(fovRadians)
                || fovRadians<=0 || fovRadians>=Math.PI)
            throw new IllegalArgumentException("finite depth and radian camera FOV required");
        return Math.clamp((depthRaw/1500f+1f)/(SOURCE_FOV/fovRadians),1f,4f)/1.8f;
    }

    private static Point anchor(View view) {
        Point maximum=view.commonMaximum;
        return view.origin.add(new Point(0,maximum.y*view.unitScaleRaw/UNITS,0))
                .add(view.right.times(maximum.x*.6*view.unitScaleRaw/UNITS))
                .add(view.forward.times(maximum.z*view.unitScaleRaw/UNITS));
    }

    /** E60 camera update computes F0 AFTER the display is moved to its anchor.
     * This differs from the model-origin F0 used by displayScale/opacity. */
    public static float frameDepth(View view) {
        Point p=anchor(view),f=view.forward;
        return (float)((p.x*f.x+p.y*f.y+p.z*f.z)*UNITS);
    }

    public static List<Quad> compile(State state, float hp, float maxHp, View view) {
        if (!visible(state) || !Float.isFinite(hp) || !Float.isFinite(maxHp) || maxHp<=0
                || !Float.isFinite(view.unitScaleRaw) || view.unitScaleRaw<=0
                || !Float.isFinite(view.modelAlpha) || view.modelAlpha<=0
                || view.depthRaw<=0) return List.of();
        float scale=displayScale(view.depthRaw,view.fovRadians);
        // BEC750 returns serialized common+68. Its +C/+10/+14 are MAX X/Y/Z,
        // not max-min, animated mesh extents, collision height or a head bone.
        Point anchor=anchor(view);
        boolean green=state.friendly && !state.observer;
        int color=((int)(Math.min(1f,view.modelAlpha)*255)<<24)|0xffffff;
        // 687379 passes the ZERO [ebp-80] vector to the frame.
        // (-15,-8,0) at [ebp-8C] belongs only to the initial fill object.
        // Update 678671: fill pivot (-44,-4,0), HP/maxHP * 89; crop the U edge
        // as well as the quad width. C07840 local vertices share object scale.
        float width=Math.clamp(hp/maxHp,0f,1f)*89f;
        Quad frame=quad("frame",anchor,view,scale,136,32,0,0,
                11,green?804:763,147,green?836:795,color);
        Quad fill=quad("fill",anchor,view,scale,width,15,-44,-4,
                11,green?882:852,11+width,green?897:867,color);
        return List.of(frame,fill);
    }

    private static Quad quad(String part, Point anchor, View v, float scale,
                             float width, float height, float pivotX, float pivotY,
                             float x0, float y0, float x1, float y1, int argb) {
        double unit=scale/UNITS;
        Point leftTop=anchor.add(v.right.times(-pivotX*unit)).add(v.up.times(pivotY*unit));
        Point right=v.right.times(width*unit),down=v.up.times(-height*unit);
        return new Quad(part,List.of(leftTop,leftTop.add(down),leftTop.add(right).add(down),leftTop.add(right)),
                x0/1024f,y0/1024f,x1/1024f,y1/1024f,argb);
    }
}
