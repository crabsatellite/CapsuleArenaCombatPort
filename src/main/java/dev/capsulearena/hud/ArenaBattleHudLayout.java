package dev.capsulearena.hud;

import dev.capsulearena.content.SourceEngineResources;
import java.util.List;

/**
 * Source-coordinate battle-HUD scaffold.
 *
 * <p>The source renderer operates in a 1024x768 coordinate space. Atlas and
 * crop identities below are confirmed from the live battle-interface resource
 * constructors and their final component draw consumers. The former mode-panel
 * candidates are source-classified as non-render anchor/profile carriers and
 * therefore are deliberately absent from the render plan.
 */
public final class ArenaBattleHudLayout {
    public static final int SOURCE_WIDTH = 1024;
    public static final int SOURCE_HEIGHT = 768;
    /** Largest atlas side: every source rectangle lies inside it. */
    public static final int ATLAS_SIZE = 1024;
    /** Engine resource roles of the battle HUD atlases ({@code runtime/engine_resources.json}). */
    public static final String ATLAS_PLAYER_INFO = "playerInfoAtlas";
    public static final String ATLAS_RADAR = "radarAtlas";
    public static final String ATLAS_MINI_MAP = "miniMapAtlas";
    public static final String ATLAS_MINI_MAP_OVERLAY = "miniMapOverlay";
    public static final String ATLAS_EXPANDED_MINI_MAP = "expandedMiniMapAtlas";
    public static final String ATLAS_SUNDRY_INFO = "sundryInfoAtlas";
    public static final String ATLAS_WEAPON_SLOT = "weaponSlotAtlas";

    private ArenaBattleHudLayout() {}

    /** The resource id of an atlas role, from the engine resources. */
    public static String atlasId(String atlasRole) {
        return SourceEngineResources.get().textureId(atlasRole);
    }

    /** The pixel size of an atlas role, from the engine resources. */
    public static SourceEngineResources.Size atlasSize(String atlasRole) {
        return SourceEngineResources.get().textureSize(atlasRole);
    }

    public enum Evidence { SOURCE_CONFIRMED }

    public record Rect(int x, int y, int width, int height) {
        public Rect {
            if (x < 0 || y < 0 || width <= 0 || height <= 0
                    || x + width > ATLAS_SIZE || y + height > ATLAS_SIZE) {
                throw new IllegalArgumentException("invalid atlas rect: "
                        + x + "," + y + "," + width + "," + height);
            }
        }
    }

    public record Destination(int x, int y, int width, int height) {
        public Destination {
            if (x < 0 || y < 0 || width <= 0 || height <= 0
                    || x + width > SOURCE_WIDTH || y + height > SOURCE_HEIGHT) {
                throw new IllegalArgumentException("invalid source-screen destination");
            }
        }
    }

    public record Element(String id, String atlasRole, Rect source,
                          Destination destination, Evidence evidence,
                          String provenance) {
        public String atlasId() { return ArenaBattleHudLayout.atlasId(atlasRole); }
    }

    public static final int PLAYER_INFO_HP_WIDTH = 193;
    public static final int PLAYER_INFO_SHIELD_WIDTH = 171;
    public static final int PLAYER_INFO_SP_WIDTH = 150;
    public static final int SUNDRY_BOOST_WIDTH = 314;
    public static final int WEAPON_AVAILABLE_ARGB = 0x7FFFFFFF;
    public static final int WEAPON_UNAVAILABLE_INACTIVE_ARGB = 0xFFFF0000;
    public static final int WEAPON_UNAVAILABLE_ACTIVE_ARGB = 0xFFFF2020;

    /** FUN_00AAE060 EDI tint carrier selected from availability and slot focus. */
    public static int weaponTintArgb(boolean available, boolean active) {
        return weaponTintArgb(available, active, active);
    }

    public static int weaponTintArgb(boolean available, boolean active, boolean focused) {
        if (available) return focused ? 0xFFFFFFFF : WEAPON_AVAILABLE_ARGB;
        return active ? WEAPON_UNAVAILABLE_ACTIVE_ARGB
                : WEAPON_UNAVAILABLE_INACTIVE_ARGB;
    }

    /** Default 4:3 CPlayerInfo panel rendered by vtable +0x38. */
    public static final Element PLAYER_INFO_PANEL = new Element(
            "player-info-panel", ATLAS_PLAYER_INFO, new Rect(10, 9, 323, 137),
            new Destination(6, 2, 323, 137), Evidence.SOURCE_CONFIRMED,
            "CPlayerInfo FUN_0052FD70 selects 9291; FUN_0052D5C0 profile "
                    + "0x1BC..0x1CC; FUN_0052ED80 origin; FUN_0052F4C0 draw");
    public static final Element PLAYER_INFO_AUXILIARY = new Element(
            "player-info-auxiliary", ATLAS_PLAYER_INFO, new Rect(195, 166, 199, 46),
            new Destination(57, 69, 199, 46), Evidence.SOURCE_CONFIRMED,
            "CPlayerInfo FUN_0052D5C0 fields 0x220..0x230; "
                    + "FUN_0052ED80 fields 0x9C..0xA4; FUN_0052F960 draw");
    public static final Element PLAYER_INFO_PARTS = new Element(
            "player-info-parts", ATLAS_PLAYER_INFO, new Rect(353, 68, 201, 48),
            new Destination(56, 68, 201, 48), Evidence.SOURCE_CONFIRMED,
            "CPlayerInfo FUN_0052D5C0 fields 0x20C..0x21C; "
                    + "FUN_0052ED80 fields 0x90..0x98; FUN_0052F4C0 draw");

    /** Independent first-CS CUnit+2F7C carrier, never the nominal unit role. */
    public static Element playerInfoUnitType(int sourceAffinityTypeRaw) {
        int sourceIndex = switch (sourceAffinityTypeRaw) {
            case 2 -> 1;
            case 3 -> 0;
            case 4 -> 2;
            default -> 3;
        };
        String typeId = switch (sourceAffinityTypeRaw) {
            case 2 -> "rock";
            case 3 -> "paper";
            case 4 -> "scissors";
            default -> "unknown";
        };
        return new Element(
                "player-info-unit-type-" + typeId, ATLAS_PLAYER_INFO,
                new Rect(37 + sourceIndex * 30, 292, 15, 15),
                new Destination(33, 13, 15, 15),
                Evidence.SOURCE_CONFIRMED,
                "CPlayerInfo FUN_0052F4C0 Unit+0x2F7C switch; "
                        + "FUN_0052D5C0 atlas x=37+index*30,y=292,w=15,h=15; "
                        + "FUN_0052ED80 source-screen destination 33,13");
    }

    /** Compatibility name for the actual default player status panel. */
    public static final Element STATUS_PANEL = PLAYER_INFO_PANEL;
    public static final Element RADAR = new Element(
            "radar-panel", ATLAS_RADAR, new Rect(9, 10, 323, 218),
            new Destination(701, 0, 323, 218), Evidence.SOURCE_CONFIRMED,
            "CRadar FUN_00539A70 selects 9294; FUN_005362B0 0x128..0x138; "
                    + "FUN_00537010 origin; FUN_005388F0 vtable +0x38 draw");
    public static final Element MINI_MAP_PANEL = new Element(
            "mini-map-panel", ATLAS_MINI_MAP, new Rect(9, 245, 323, 294),
            new Destination(701, 5, 323, 294), Evidence.SOURCE_CONFIRMED,
            "CMiniMap FUN_00518E50 selects 9294; FUN_00514540 +0x27C "
                    + "descriptor; FUN_00515700 1024x768 origin; "
                    + "FUN_00517E80 vtable +0x38 draw");
    public static final Element MINI_MAP_OVERLAY = new Element(
            "mini-map-overlay", ATLAS_MINI_MAP_OVERLAY, new Rect(0, 0, 256, 256),
            new Destination(ArenaMiniMapTerrainPlan.DESTINATION_X,
                    ArenaMiniMapTerrainPlan.DESTINATION_Y, 256, 256),
            Evidence.SOURCE_CONFIRMED,
            "CMiniMap FUN_00518E50 fixed overlay atlas carrier; "
                    + "FUN_00515700 +43,+31 normal-mode anchor; "
                    + "FUN_00517E80 draw before the map texture");
    public static final Element EXPANDED_MINI_MAP_PANEL = new Element(
            "expanded-mini-map-panel", ATLAS_EXPANDED_MINI_MAP, new Rect(19, 10, 441, 306),
            new Destination(297, 271, 441, 306), Evidence.SOURCE_CONFIRMED,
            "CMiniMap FUN_00518E50 default expanded atlas 9297; "
                    + "FUN_00514540 +0x3E4 descriptor; FUN_00515700 "
                    + "expanded position; FUN_00517E80 CMiniMap+0x154 branch");
    public static final Element EXPANDED_MINI_MAP_OVERLAY = new Element(
            "expanded-mini-map-overlay", ATLAS_MINI_MAP_OVERLAY, new Rect(0, 0, 256, 256),
            new Destination(384, 276, 256, 256), Evidence.SOURCE_CONFIRMED,
            "CMiniMap FUN_00515700 expanded +0xC0 anchor and "
                    + "FUN_00517E80 source overlay draw");
    public static final Element SHIELD = new Element(
            "player-info-shield-maximum", ATLAS_PLAYER_INFO, new Rect(349, 38, 171, 14),
            new Destination(91, 42, 171, 14), Evidence.SOURCE_CONFIRMED,
            "CPlayerInfo FUN_0052D5C0 0x1F8..0x208, FUN_0052ED80 "
                    + "0x84..0x8C, FUN_0052F4C0 CUnit+0x2B70/+0x2B74 Shield consumer");

    /** Exact default 1024x768 CSundryInfo Boost frame from the sundry-info atlas. */
    public static final Element SUNDRY_BOOST_FRAME = new Element(
            "sundry-boost-frame", ATLAS_SUNDRY_INFO, new Rect(19, 276, 371, 12),
            new Destination(297, 608, 371, 12), Evidence.SOURCE_CONFIRMED,
            "CSundryInfo RTTI/vtable 0x00E68610; FUN_00624A20 profile; "
                    + "FUN_00624BB0 source x=296.5,y=608; Minecraft integer-raster "
                    + "adapter rounds x to 297; FUN_00625790 draw");

    public enum SundryBoostFill {
        DEFAULT(299, "default-cyan"),
        DRAIN_PENALTY(321, "negative-drain-red"),
        DRAIN_DISCOUNT(343, "positive-drain-green");

        private final int sourceY;
        private final String id;

        SundryBoostFill(int sourceY, String id) {
            this.sourceY = sourceY;
            this.id = id;
        }

        public int sourceY() { return sourceY; }
        public String id() { return id; }
    }

    public static Element sundryBoostFill(
            SundryBoostFill fill, int pixelWidth) {
        int width = Math.clamp(pixelWidth, 1, SUNDRY_BOOST_WIDTH);
        return new Element(
                "sundry-boost-fill-" + fill.id(), ATLAS_SUNDRY_INFO,
                new Rect(75, fill.sourceY(), width, 12),
                new Destination(353, 608, width, 12),
                Evidence.SOURCE_CONFIRMED,
                "CSundryInfo FUN_00624A20 default/negative/positive descriptors; "
                        + "FUN_00625790 trunc((CUnit Boost current/max)*314), "
                        + "source x=352.5 rounded to the Minecraft integer raster");
    }
    public static Element weaponSlot(int slot, boolean active) {
        return weaponSlot(slot, active ? slot : -1);
    }

    /** FUN_00AAE060 advances by selected width-1 (172), otherwise width-5 (132). */
    public static int weaponSlotX(int slot, int selectedSlot) {
        if (slot < 0 || slot > 4) throw new IllegalArgumentException("slot=" + slot);
        // 0xAA7F70 places the item after the first three slots and the special.
        if (slot == 4) return selectedSlot == 4 ? 688 : 728;
        return 160 + slot * 132 + (selectedSlot >= 0 && selectedSlot < slot ? 40 : 0);
    }

    public static Element weaponSlot(int slot, int selectedSlot) {
        return weaponSlot(slot, selectedSlot, false);
    }

    public static Element weaponSlot(int slot, int selectedSlot, boolean unavailableSelected) {
        boolean active = slot == selectedSlot;
        return new Element(
                "weapon-" + (slot + 1) + (active ? "-active" : "-inactive"),
                ATLAS_WEAPON_SLOT, active ? new Rect(10 + slot * 180,
                        unavailableSelected ? 95 : 196, 173, 82)
                        : new Rect(11 + slot * 149, 10, 137, 57),
                new Destination(weaponSlotX(slot, selectedSlot),
                        active ? 670 : 708, active ? 173 : 137, active ? 82 : 57),
                Evidence.SOURCE_CONFIRMED,
                "FUN_00A9DB50 normal +0x11E8/selected +0x1260; FUN_00AAAC20 "
                        + "+0x19FC=normalY-38; FUN_00AAE060 selected stride +0x19F8");
    }

    public static Element playerInfoSmoothedHealthFill(int pixelWidth) {
        return playerInfoFill(
                "player-info-smoothed-health-fill", 406, 162,
                PLAYER_INFO_HP_WIDTH, 20, 91, 20, pixelWidth,
                "FUN_0052F4C0 CPlayerInfo+0x198 / Unit+0x3C; "
                        + "producer FUN_00A9CD70 uses trunc(0.05*current+0.95*previous)");
    }

    public static Element playerInfoHealthFill(int pixelWidth) {
        return playerInfoFill(
                "player-info-health-fill", 349, 6,
                PLAYER_INFO_HP_WIDTH, 20, 91, 20, pixelWidth,
                "FUN_0052F4C0 Unit+0x38 / Unit+0x3C live HP consumer");
    }

    public static Element playerInfoShieldFill(int pixelWidth) {
        return playerInfoFill(
                "player-info-shield-fill", 349, 38,
                PLAYER_INFO_SHIELD_WIDTH, 14, 91, 42, pixelWidth,
                "FUN_0052F4C0 Unit+0x2B70 / Unit+0x2B74 Shield consumer");
    }

    public static Element playerInfoSpecialFill(int pixelWidth) {
        return playerInfoFill(
                "player-info-special-fill", 195, 222,
                PLAYER_INFO_SP_WIDTH, 3, 56, 119, pixelWidth,
                "FUN_0052F4C0 CPlayerInfo+0x19C / literal 30000 SP consumer");
    }

    public static Element radarContact(
            ArenaRadarProjection.ContactType type, int destinationX, int destinationY) {
        Rect source = switch (type) {
            case ALLY -> new Rect(344, 58, 15, 17);
            case ENEMY -> new Rect(344, 79, 15, 17);
            case OUTSIDE_ALLY -> new Rect(364, 58, 18, 16);
            case OUTSIDE_ENEMY -> new Rect(364, 79, 18, 16);
            case ENEMY_ALTERNATE -> new Rect(908, 264, 14, 15);
            case LOCKED_DEFAULT -> new Rect(805, 409, 15, 17);
            case LOCKED_ALTERNATE -> new Rect(849, 410, 14, 15);
        };
        return new Element(
                "radar-contact-" + type.name().toLowerCase(), ATLAS_RADAR, source,
                new Destination(destinationX, destinationY,
                        source.width(), source.height()),
                Evidence.SOURCE_CONFIRMED,
                "CRadar FUN_005362B0 marker descriptor for source type "
                        + type.sourceType() + "; FUN_0053A7C0 producer and "
                        + "FUN_00537D10 rotated draw consumer");
    }

    private static Element playerInfoFill(
            String id, int sourceX, int sourceY, int maximumWidth, int height,
            int destinationX, int destinationY, int pixelWidth, String provenance) {
        int width = Math.clamp(pixelWidth, 1, maximumWidth);
        return new Element(
                id, ATLAS_PLAYER_INFO, new Rect(sourceX, sourceY, width, height),
                new Destination(destinationX, destinationY, width, height),
                Evidence.SOURCE_CONFIRMED, provenance);
    }

    /** Exact source fill inside each 9292 four-by-three weapon frame. */
    public static Element weaponFill(int slot, int pixelWidth) {
        return weaponFill(slot, -1, pixelWidth);
    }

    public static Element weaponFill(int slot, int selectedSlot, int pixelWidth) {
        return weaponFill(slot, selectedSlot, pixelWidth, false);
    }

    public static Element weaponFill(
            int slot, int selectedSlot, int pixelWidth, boolean unavailableSelected) {
        boolean active = slot == selectedSlot;
        int width = Math.clamp(pixelWidth, 1, active ? 153 : 127);
        return new Element(
                "weapon-" + (slot + 1) + "-source-fill",
                ATLAS_WEAPON_SLOT, new Rect(active ? (unavailableSelected ? 147 : 310) : 10,
                        292, width, active ? 59 : 39),
                new Destination(weaponSlotX(slot, selectedSlot) + (active ? 10 : 5),
                        active ? 686 : 724, width, active ? 59 : 39),
                Evidence.SOURCE_CONFIRMED,
                "FUN_00A9DB50 normal +0x124C/selected +0x12C4; FUN_00AAE060 "
                        + "dynamic width and offsets normal +5,+16 / selected +10,+16");
    }

    /** Only source-signed elements may reach the physical renderer. */
    public static List<Element> sourceConfirmedStaticElements() {
        return List.of(PLAYER_INFO_AUXILIARY,
                PLAYER_INFO_PANEL, PLAYER_INFO_PARTS);
    }

    public enum Anchor {
        TOP_LEFT(0.0f, 0.0f),
        TOP_RIGHT(1.0f, 0.0f),
        CENTER(0.5f, 0.5f),
        BOTTOM_CENTER(0.5f, 1.0f),
        WEAPON_STRIP(0.5f, 1.0f),
        BOOST_GAUGE(0.5f, 1.0f);

        private final float horizontal;
        private final float vertical;

        Anchor(float horizontal, float vertical) {
            this.horizontal = horizontal;
            this.vertical = vertical;
        }
    }

    /**
     * Runtime anchor assigned to each source HUD family. Source coordinates
     * remain literal within a family, but families attach to the corresponding
     * edge of the live Minecraft GUI instead of a fixed 1024x768 rectangle.
     */
    public static Anchor anchorFor(Element element) {
        String id = element.id();
        if (id.startsWith("radar-") || id.startsWith("mini-map-")) {
            return Anchor.TOP_RIGHT;
        }
        if (id.startsWith("expanded-mini-map-")) return Anchor.CENTER;
        if (id.startsWith("weapon-")) return Anchor.WEAPON_STRIP;
        if (id.startsWith("sundry-boost-")) return Anchor.BOOST_GAUGE;
        return Anchor.TOP_LEFT;
    }

    /**
     * Aspect-preserving transform from the original 1024x768 design space.
     * The scale is recomputed from every live GUI extent. Any width or height
     * beyond the 4:3 reference is distributed by {@link Anchor}, so independent
     * HUD families reach physical screen edges without stretching their pixels.
     */
    public static Viewport fit(float guiWidth, float guiHeight) {
        return fit(guiWidth, guiHeight, 0);
    }

    public static Viewport fit(float guiWidth, float guiHeight, int selectedSlot) {
        if (guiWidth <= 0 || guiHeight <= 0) {
            throw new IllegalArgumentException("GUI dimensions must be positive");
        }
        float scale = Math.min(guiWidth / (float) SOURCE_WIDTH,
                guiHeight / (float) SOURCE_HEIGHT);
        float offsetX = (guiWidth - SOURCE_WIDTH * scale) * 0.5f;
        float offsetY = (guiHeight - SOURCE_HEIGHT * scale) * 0.5f;
        float weaponCenter = (160 + weaponSlotX(3, selectedSlot)
                + (selectedSlot == 3 ? 173 : 137)) * 0.5f;
        return new Viewport(scale, offsetX, offsetY, weaponCenter);
    }

    public record Viewport(float scale, float offsetX, float offsetY, float weaponCenter) {
        /** Compatibility mapping for source elements centered as one 4:3 canvas. */
        public ScaledDestination map(Destination source) {
            return map(source, Anchor.CENTER);
        }

        public ScaledDestination map(Destination source, Anchor anchor) {
            return new ScaledDestination(
                    anchorOffsetX(anchor) + source.x() * scale,
                    anchorOffsetY(anchor) + source.y() * scale,
                    source.width() * scale,
                    source.height() * scale);
        }

        public ScaledDestination map(Element element) {
            return map(element.destination(), anchorFor(element));
        }

        /** Pixel-space origin for a source-coordinate family. */
        public float anchorOffsetX(Anchor anchor) {
            // Minecraft presentation adapter: center the actual component,
            // not the 1024-wide historical canvas. Keep literal source
            // destinations above unchanged for provenance and comparison.
            float componentShift = switch (anchor) {
                case WEAPON_STRIP -> SOURCE_WIDTH * 0.5f - weaponCenter;
                case BOOST_GAUGE -> SOURCE_WIDTH * 0.5f - (297 + 668) * 0.5f;
                default -> 0.0f;
            };
            return offsetX * 2.0f * anchor.horizontal + componentShift * scale;
        }

        /** Pixel-space origin for a source-coordinate family. */
        public float anchorOffsetY(Anchor anchor) {
            // 16 source-pixel bottom inset; boost frame sits 15 pixels above
            // the weapon family. Both are proportional to the live viewport.
            float componentShift = switch (anchor) {
                case WEAPON_STRIP -> -13.0f;
                case BOOST_GAUGE -> 22.0f;
                default -> 0.0f;
            };
            return offsetY * 2.0f * anchor.vertical + componentShift * scale;
        }

        public float safeWidth() { return SOURCE_WIDTH * scale; }
        public float safeHeight() { return SOURCE_HEIGHT * scale; }
    }

    public record ScaledDestination(float x, float y, float width, float height) {
        public float right() { return x + width; }
        public float bottom() { return y + height; }
    }
}
