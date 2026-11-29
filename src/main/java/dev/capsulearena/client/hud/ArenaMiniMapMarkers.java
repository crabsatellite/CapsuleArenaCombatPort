package dev.capsulearena.client.hud;

import dev.capsulearena.hud.ArenaBattleHudRenderPlan.MiniMapTerrainCommand;
import dev.capsulearena.hud.ArenaMiniMapTerrainPlan;
import net.minecraft.client.gui.GuiGraphics;

/** Contact markers on the pilot-facing terrain carrier. */
final class ArenaMiniMapMarkers {
    private static final int PILOT_FILL = 0xFFF4FFFA;
    private static final int PILOT_OUTLINE = 0xFF18362E;

    private ArenaMiniMapMarkers() {}

    static void drawPilot(GuiGraphics graphics, MiniMapTerrainCommand terrain, double worldX, double worldZ) {
        var projection = ArenaMiniMapTerrainPlan.projection(
                terrain.centerBlockX(), terrain.centerBlockZ(), terrain.pilotYawDegrees());
        var position = projection.markerPixel(worldX, worldZ);
        int x = terrain.destinationX() + Math.round(position.x());
        int y = terrain.destinationY() + Math.round(position.y());
        graphics.fill(x - 3, y - 8, x + 4, y + 3, PILOT_OUTLINE);
        graphics.fill(x - 7, y - 3, x + 8, y + 5, PILOT_OUTLINE);
        graphics.fill(x - 1, y - 6, x + 2, y + 3, PILOT_FILL);
        graphics.fill(x - 5, y - 1, x + 6, y + 3, PILOT_FILL);
    }
}
