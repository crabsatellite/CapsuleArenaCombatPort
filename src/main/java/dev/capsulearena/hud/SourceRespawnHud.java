package dev.capsulearena.hud;

import java.util.List;

/** 004FAA80 scales GageIcon0 by elapsed/total, not remaining/total or ammo.
 * The respawn panel (engine resource role {@code respawnPanel}) and its sprites provide every pixel/position. Map/spawn-selection
 * and localized StaticText are separate producers, not fabricated here. */
public final class SourceRespawnHud {
    private SourceRespawnHud() { }
    public static float progress(int totalTicks, int remainingTicks) {
        return totalTicks > 0 ? Math.clamp((totalTicks - remainingTicks) / (float)totalTicks, 0, 1) : 1;
    }
    public static List<SourceUiPanel.Draw> draws(boolean respawning, int totalTicks, int remainingTicks) {
        if (!respawning) return List.of();
        float fraction = progress(totalTicks, remainingTicks);
        try (var panel = new SourceUiPanel(SourceUiLibrary.bundled(), dev.capsulearena.content.SourceEngineResources.get().panelId("respawnPanel"))) {
            panel.setVisible("Dlg", true);
            panel.setVisible("RespawnBgIcon", false); // requires source-mode profile/portrait producer
            panel.setVisible("RespawnGageBgIcon", true);
            panel.setVisible("RespawnGageIcon0", fraction > 0);
            panel.setVisible("RespawnGageIcon1", fraction >= 1);
            return panel.draws().stream().map(draw -> !draw.widget().equals("RespawnGageIcon0") ? draw
                    : new SourceUiPanel.Draw(draw.widget(), draw.pack(), draw.frame(), draw.texture(),
                    draw.x(), draw.y(), Math.max(1,(int)(draw.width()*fraction)),draw.height(),
                    draw.u0(),draw.v0(),draw.u1(),draw.v1(),draw.argb())).toList();
        }
    }
}
