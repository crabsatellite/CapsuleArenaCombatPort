package dev.capsulearena.client.render;

import dev.capsulearena.format.ZoaMaterial;
import java.util.ArrayList;
import java.util.List;

/** Per model INSTANCE original/draw tables; never mutate shared baked materials.
 * Event setters: original zoa_obs ThisEvent 100095D0. Current-client draw update:
 * original client C569D0 (not the older DLL's offsets/two-factor alpha).
 * These are material fields, not a claim about D3D lighting or original pixels.
 */
public final class SourceModelMaterialState {
    public record Colour(float r, float g, float b, float a) {
        public static final Colour ZERO = new Colour(0, 0, 0, 0);
        public static Colour rgba(float[] v) { return new Colour(v[0],v[1],v[2],v[3]); }
        Colour rgb(float rScale,float gScale,float bScale) { return new Colour(r*rScale,g*gScale,b*bScale,a); }
        Colour alpha(float ec,float hurt,float stealth) { return new Colour(r,g,b,a*ec*hurt*stealth); }
        Colour withAlpha(float alpha) { return new Colour(r,g,b,alpha); }
    }
    public record Material(Colour diffuse, Colour ambient, Colour specular, Colour emissive, float power) {
        public static Material from(ZoaMaterial m) {
            return new Material(Colour.rgba(m.diffuse()),Colour.rgba(m.ambient()),
                    Colour.rgba(m.specular()),Colour.rgba(m.emissive()),m.specularPower());
        }
        public float[] values() {
            return new float[]{diffuse.r,diffuse.g,diffuse.b,diffuse.a,ambient.r,ambient.g,ambient.b,ambient.a,
                    specular.r,specular.g,specular.b,specular.a,emissive.r,emissive.g,emissive.b,emissive.a,power};
        }
    }
    private final List<Material> original;
    private final List<Material> draw;
    private final List<Material> baseline;
    private long writes;
    public SourceModelMaterialState(List<Material> initial) {
        this(initial,initial);
    }
    /** Independent POD tables for native differential tests. Runtime RestoreMaterial seeds both identically. */
    SourceModelMaterialState(List<Material> initialOriginal,List<Material> initialDraw) {
        this(initialOriginal,initialDraw,initialOriginal);
    }
    /** Three independent source POD tables for the BEC180 restore differential. */
    SourceModelMaterialState(List<Material> initialOriginal,List<Material> initialDraw,List<Material> initialBaseline) {
        if(initialOriginal.size()!=initialDraw.size())throw new IllegalArgumentException("material table sizes differ");
        if(initialOriginal.size()!=initialBaseline.size())throw new IllegalArgumentException("material baseline size differs");
        original=new ArrayList<>(initialOriginal);draw=new ArrayList<>(initialDraw);
        baseline=List.copyOf(initialBaseline);
    }
    public int size() { return original.size(); }
    public Material original(int index) { return original.get(index); }
    public Material draw(int index) { return draw.get(index); }
    public long writes() { return writes; }
    public Material baseline(int index) { return baseline.get(index); }

    /** Native6E7800 edits ONLY original-table emissiveRGBA. In particular this
     * is not an OBS MATERIAL write and must not reset power or other channels. */
    public boolean writeSkillEmission(int index,Colour colour) {
        if(index<0||index>=original.size())return false;
        Material m=original.get(index);
        original.set(index,new Material(m.diffuse,m.ambient,m.specular,colour,m.power));writes++;return true;
    }
    /** BEC180/C24E50 copies the loaded-resource baseline into BOTH tables. */
    public boolean restoreSkillMaterial(int index) {
        if(index<0||index>=original.size())return false;
        original.set(index,baseline.get(index));draw.set(index,baseline.get(index));writes++;return true;
    }

    /** Diffuse uses the Minecraft scene light adapter; emissive is a separate
     * unlit RGB term (current C24F70 payload + D3D9 emissive lighting contract).
     * Never replace diffuse with emissive or test an arbitrary dark threshold.
     * Native ambient/specular, scene-light/programmable branches and pixels remain open.
     */
    public record MinecraftProjection(int color,Colour emissive) {}
    public static MinecraftProjection projectForMinecraftLighting(Material m) {
        return new MinecraftProjection(SourceModelMaterialAlpha.pack(m.diffuse.r,m.diffuse.g,m.diffuse.b,m.diffuse.a),m.emissive);
    }

    /** The index is paramY, channel paramZ; ARGB conversion happens in the dispatcher.
     * Unknown channels change only power. Reject invalid indexes instead of remapping.
     */
    public boolean write(int index,int channel,Colour rgba,float power) {
        if(index<0||index>=original.size())return false;
        Material m=original.get(index);
        original.set(index,new Material(channel==1?rgba:m.diffuse,channel==0?rgba:m.ambient,
                m.specular,channel==2?rgba:m.emissive,power));
        writes++;return true;
    }

    /** Full current CModel CheckLOD material portion. Emissive alpha and power are
     * NOT copied; retain their previous draw-table values, even after an OBS write.
     */
    public void synchronizeDraw(float ec,float hurt,float stealth,float r,float g,float b) {
        if(!(ec>0.01f&&hurt>0.01f))return;
        for(int i=0;i<original.size();i++) {
            Material m=original.get(i),old=draw.get(i);
            draw.set(i,new Material(m.diffuse.rgb(r,g,b).alpha(ec,hurt,stealth),
                    m.ambient.rgb(r,g,b).alpha(ec,hurt,stealth),m.specular.alpha(ec,hurt,stealth),
                    m.emissive.withAlpha(old.emissive.a),old.power));
        }
    }
}
