package dev.capsulearena.client.camera;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.SniperScopePressPayload;
import org.lwjgl.glfw.GLFW;
import javax.annotation.Nullable;
/** GLFW edges -> source action B; repeated press/OS repeat cannot toggle twice. */
public final class ArenaSniperKeyInput {
    private static boolean down;
    private static UnitEntity pendingOwner;
    private static net.minecraft.client.player.LocalPlayer pendingPlayer, edgePlayer;
    private static int pending;
    // Confirmation or cancellation remains authoritative. The timeout protects
    // presentation against an input rejected without a scope-state update.
    private static final int SCOPE_RESPONSE_LIMIT_TICKS = 40;
    private record ScopePreview(UnitEntity owner, net.minecraft.client.player.LocalPlayer player,
                                String form, int slot, int scopeSequence, int tick,
                                AttackState authority, boolean scoped) {}
    @Nullable private static ScopePreview scopePreview;
    private static long acceptedEdges,ignoredShotEdges;
    private ArenaSniperKeyInput() {}
    public static void key(int key,int scan,int action) {
        if(!ClientSetup.SNIPER_SCOPE_KEY.matches(key,scan))return;
        var mc=Minecraft.getInstance();
        if(edgePlayer!=mc.player){down=false;clearPending();edgePlayer=mc.player;}
        if(action==GLFW.GLFW_RELEASE){down=false;return;}
        if(action!=GLFW.GLFW_PRESS || down)return;
        down=true;
        if(mc.player==null || mc.screen!=null || !(mc.player.getVehicle() instanceof UnitEntity g)
                || !g.isPilotCameraInputEnabled())return;
        var state=g.getSyncedAttackFsmState();
        if(state==AttackState.SNIPER_ATTACK){ignoredShotEdges++;return;}
        if(state!=AttackState.IDLE && state!=AttackState.SNIPING)return;
        if(pendingOwner!=g || pendingPlayer!=mc.player){pendingOwner=g;pendingPlayer=mc.player;pending=0;}
        if (localScope(g) == null && !mc.options.keyAttack.isDown() && !g.isOriginalPrimaryAttackInputHeld()
                && g.getLocalMeleeStart() == null && (state == AttackState.SNIPING || g.canPreviewSourceSniperEntry())
                && g.isAlive() && g.isSourceMatchCombatActive() && !g.isSourceRespawning()
                && !g.isSourceReactionMovementLocked() && g.getTransformAnimationAction().isBlank()
                && !g.isSourceCombatItemActionActive())
            scopePreview=new ScopePreview(g,mc.player,g.getUnitId(),g.getWeaponSlot(),g.getSourceCameraScopeSequence(),
                    g.tickCount,state,state==AttackState.IDLE);
        pending++;acceptedEdges++;
    }
    /** Send after the same client tick's fire/guard snapshot, preserving source priority. */
    public static void flush(UnitEntity g) {
        if(!ClientSetup.SNIPER_SCOPE_KEY.isDown())down=false;
        if(pendingOwner==g && pendingPlayer==Minecraft.getInstance().player)
            while(pending>0){PacketDistributor.sendToServer(new SniperScopePressPayload());pending--;}
        else pending=0;
        pendingOwner=null;pendingPlayer=null;
        while(ClientSetup.SNIPER_SCOPE_KEY.consumeClick()) {}
    }
    public static void clearPending() {pending=0;pendingOwner=null;pendingPlayer=null;}
    public static void retainPendingFor(net.minecraft.client.player.LocalPlayer player,UnitEntity owner) {
        if(pendingOwner!=owner || pendingPlayer!=player)clearPending();
        if(scopePreview!=null&&(scopePreview.owner()!=owner||scopePreview.player()!=player))scopePreview=null;
        // Player replacement is a new input session; a same-player mech change
        // is not a fabricated release/press of a physically held scope key.
        if(edgePlayer!=player){edgePlayer=player;down=false;}
    }

    /** The pilot's immediate input/view state. Weapon actions still use the server phase. */
    @Nullable public static Boolean localScope(UnitEntity unit) {
        var preview = scopePreview;
        if (preview == null || preview.owner() != unit) return null;
        var mc = Minecraft.getInstance();
        if (preview.player() != mc.player || mc.screen != null || preview.player().getVehicle() != unit
                || !unit.isControlledByLocalInstance() || !preview.form().equals(unit.getUnitId())
                || preview.slot() != unit.getWeaponSlot() || preview.scopeSequence() != unit.getSourceCameraScopeSequence()
                || preview.authority() != unit.getSyncedAttackFsmState() || !unit.isPilotCameraInputEnabled()
                || !unit.isAlive() || !unit.isSourceMatchCombatActive() || unit.isSourceRespawning()
                || unit.isSourceReactionMovementLocked() || !unit.getTransformAnimationAction().isBlank()
                || unit.isSourceCombatItemActionActive() || unit.tickCount - preview.tick() > SCOPE_RESPONSE_LIMIT_TICKS) {
            scopePreview = null;
            return null;
        }
        return preview.scoped();
    }

    public static boolean cameraScoped(UnitEntity unit) {
        var preview = localScope(unit);
        return preview != null ? preview : unit.isSourceCameraScoped();
    }
    public static long acceptedEdges(){return acceptedEdges;}
    public static long ignoredShotEdges(){return ignoredShotEdges;}
}
