package dev.capsulearena.hud;

import java.util.*;

/** Per-screen state. UI control state belongs to the screen, never a shared sprite resource. */
public final class SourceUiPanel implements AutoCloseable {
    public record Viewport(double scale, double x, double y, double width, double height) {
        public double sourceX(double screenX) { return (screenX - x) / scale; }
        public double sourceY(double screenY) { return (screenY - y) / scale; }
        public boolean contains(double screenX, double screenY) {
            return screenX >= x && screenY >= y && screenX < x + 1024 * scale && screenY < y + 768 * scale;
        }
    }
    public record Draw(String widget, int pack, int frame, String texture, float x, float y,
                       int width, int height, float u0, float v0, float u1, float v1, int argb) {}
    private static final class Clock { int frame; float elapsed; }
    private final SourceUiLibrary library;
    private final SourceUiLibrary.Dialog dialog;
    private final Map<String, Clock[]> clocks = new LinkedHashMap<>();
    private final Map<String, Boolean> visibility = new HashMap<>();
    private final Map<String, Boolean> enabled = new HashMap<>();
    private final Map<String, List<SourceUiLibrary.Pack>> bindings = new HashMap<>();
    private final Set<String> boundInteractions = new HashSet<>();
    private final Set<String> fittedSprites = new HashSet<>();
    private String hover = "", pressed = "";
    private boolean closed;

    public SourceUiPanel(SourceUiLibrary library, String dialogId) {
        this.library = Objects.requireNonNull(library); this.dialog = library.dialog(dialogId);
        if (dialog == null) throw new IllegalArgumentException("unknown source dialog " + dialogId);
        for (var w : widgets()) {
            Clock[] states = new Clock[w.packs().size()];
            Arrays.setAll(states, unused -> new Clock()); clocks.put(w.name(), states);
        }
    }
    public SourceUiLibrary.Dialog dialog() { return dialog; }
    public boolean isClosed() { return closed; }
    public String hovered() { return hover; }
    public String pressed() { return pressed; }
    public static Viewport fit(double guiWidth, double guiHeight) {
        if (!Double.isFinite(guiWidth) || !Double.isFinite(guiHeight) || guiWidth <= 0 || guiHeight <= 0)
            throw new IllegalArgumentException("source UI viewport");
        double scale = Math.min(guiWidth / 1024, guiHeight / 768);
        return new Viewport(scale, (guiWidth - 1024 * scale) / 2, (guiHeight - 768 * scale) / 2, guiWidth, guiHeight);
    }
    private List<SourceUiLibrary.Widget> widgets() {
        var all = new ArrayList<SourceUiLibrary.Widget>(); all.add(dialog.root()); all.addAll(dialog.children()); return all;
    }
    public void setVisible(String name, boolean value) { requireWidget(name); visibility.put(name, value); clearInvalidInput(); }
    public void setEnabled(String name, boolean value) { requireWidget(name); enabled.put(name, value); clearInvalidInput(); }
    /** Explicit controller binding, not an inference that all type1 controls are Buttons.
     * Rebinding resets that control's clock and cancels outstanding press/hover. */
    public void bindSprites(String name, List<SourceUiLibrary.Pack> packs) {
        requireWidget(name); var copy = List.copyOf(packs);
        for (var pack : copy) if (library.sprite(pack.path()) == null
                || !Float.isFinite(pack.offsetX()) || !Float.isFinite(pack.offsetY()))
            throw new IllegalArgumentException("unresolved dynamic UI pack " + pack.path());
        bindings.put(name,copy); fittedSprites.remove(name); Clock[] states = new Clock[copy.size()];
        Arrays.setAll(states, unused -> new Clock()); clocks.put(name,states);
        clearInput();
    }
    /** Explicit MC preview adaptation, never applied to literal source packs.
     * Fit a catalog card within a differently sized preview, retaining aspect,
     * UV, color and source pixels. Rebinding cancels the fitting policy too. */
    public void bindFittedSprite(String name,String path) {
        bindSprites(name,List.of(new SourceUiLibrary.Pack(path,0,0,false)));fittedSprites.add(name);
    }
    public void bindInteraction(String name, boolean value) {
        requireWidget(name);
        if (value) boundInteractions.add(name); else boundInteractions.remove(name);
        clearInvalidInput();
    }
    public void clearInput() { hover = pressed = ""; }
    private List<SourceUiLibrary.Pack> packs(SourceUiLibrary.Widget w) { return bindings.getOrDefault(w.name(),w.packs()); }
    private void requireWidget(String name) {
        if (closed || (!dialog.root().name().equals(name) && dialog.widget(name) == null)) throw new IllegalStateException("no live UI widget " + name);
    }
    private boolean visible(SourceUiLibrary.Widget w) { return visibility.getOrDefault(w.name(), w.visible()); }
    private boolean enabled(SourceUiLibrary.Widget w) { return enabled.getOrDefault(w.name(), w.enabled()); }
    private void clearInvalidInput() {
        if (!interactive(hover)) hover = "";
        if (!interactive(pressed)) pressed = "";
    }
    private boolean interactive(String name) {
        var w = dialog.widget(name);
        return !closed && visible(dialog.root()) && enabled(dialog.root()) && w != null
                && (w.typeRaw() == 4 || boundInteractions.contains(name)) && visible(w) && enabled(w);
    }
    public String hit(Viewport viewport, double x, double y) {
        if (closed || !viewport.contains(x, y) || !visible(dialog.root()) || !enabled(dialog.root())) return "";
        double sourceX = viewport.sourceX(x) - dialog.root().x(), sourceY = viewport.sourceY(y) - dialog.root().y();
        // Reverse child order matches the topmost drawn control, not file-name sorting.
        for (var w : dialog.children().reversed()) {
            if (interactive(w.name()) && w.contains(sourceX - w.x(), sourceY - w.y())) return w.name();
        }
        return "";
    }
    public void move(Viewport v, double x, double y) { hover = hit(v, x, y); }
    public boolean press(Viewport v, double x, double y) { move(v, x, y); pressed = hover; return !pressed.isEmpty(); }
    public String release(Viewport v, double x, double y) {
        move(v, x, y); String activated = !pressed.isEmpty() && pressed.equals(hover) && interactive(pressed) ? pressed : "";
        pressed = ""; return activated;
    }
    private int active(SourceUiLibrary.Widget w) {
        int count = packs(w).size(); int active = bindings.containsKey(w.name()) ? 0 : w.active();
        if (w.typeRaw() == 4) {
            active = !pressed.isEmpty() && pressed.equals(w.name()) && hover.equals(w.name()) && count > 2 ? 2
                    : hover.equals(w.name()) && count > 1 ? 1 : 0;
        }
        return active >= 0 && active < count ? active : -1;
    }
    /** CUIDialog.Update (100153C0) visits ALL children, even hidden/disabled ones.
     * Literal CSprite.Update: float32 add; at most one advance; reset (no remainder carry). */
    public void sourceUpdate() {
        if (closed) return;
        for (var w : widgets()) {
            int index = active(w); if (index < 0) continue;
            var pack = packs(w).get(index); var sprite = library.sprite(pack.path());
            if (sprite == null || !pack.autoPlay()) continue;
            var clock = clocks.get(w.name())[index]; clock.elapsed += sprite.rate();
            if (clock.elapsed >= sprite.frames().get(clock.frame).duration()) {
                clock.frame = (clock.frame + 1) % sprite.frames().size(); clock.elapsed = 0;
            }
        }
    }
    public List<Draw> draws() {
        if (closed || !visible(dialog.root())) return List.of();
        List<Draw> result = new ArrayList<>();
        for (var w : widgets()) {
            if (!visible(w) || ((w.typeRaw() == 4 || w.typeRaw() == 3) && !enabled(w))) continue;
            int index = active(w); if (index < 0) continue;
            var pack = packs(w).get(index); var sprite = library.sprite(pack.path()); if (sprite == null) continue;
            int frameIndex = clocks.get(w.name())[index].frame; var frame = sprite.frames().get(frameIndex);
            var texture = library.texture(frame.texturePath()); if (texture == null) continue;
            float rootX = w == dialog.root() ? 0 : dialog.root().x(), rootY = w == dialog.root() ? 0 : dialog.root().y();
            int width=frame.width(),height=frame.height();float x=rootX+w.x()-pack.offsetX(),y=rootY+w.y()-pack.offsetY();
            if(fittedSprites.contains(w.name())) {
                double scale=Math.min((double)w.width()/width,(double)w.height()/height);
                width=Math.max(1,(int)Math.floor(width*scale));height=Math.max(1,(int)Math.floor(height*scale));
                x+=(w.width()-width)/2f;y+=(w.height()-height)/2f;
            }
            result.add(new Draw(w.name(), index, frameIndex, texture.resource(), x,y,width,height,
                    frame.u0(), frame.v0(), frame.u1(), frame.v1(), frame.argb()));
        }
        return List.copyOf(result);
    }
    @Override public void close() { closed = true; hover = pressed = ""; visibility.clear(); enabled.clear(); clocks.clear(); bindings.clear(); boundInteractions.clear(); fittedSprites.clear(); }
}
