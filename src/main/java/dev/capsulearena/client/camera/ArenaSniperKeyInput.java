package dev.capsulearena.client.camera;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.SniperScopePressPayload;
import org.lwjgl.glfw.GLFW;
/** GLFW edges -> source action B; repeated press/OS repeat cannot toggle twice. */
public final class ArenaSniperKeyInput {
    private static boolean down;
    private static UnitEntity pendingOwner;
    private static net.minecraft.client.player.LocalPlayer pendingPlayer, edgePlayer;
    private static int pending;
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
                || !g.isSourceCameraInputEnabled())return;
        var state=g.getSyncedAttackFsmState();
        if(state==AttackState.SNIPER_ATTACK){ignoredShotEdges++;return;}
        if(state!=AttackState.IDLE && state!=AttackState.SNIPING)return;
        if(pendingOwner!=g || pendingPlayer!=mc.player){pendingOwner=g;pendingPlayer=mc.player;pending=0;}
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
        // Player replacement is a new input session; a same-player mech change
        // is not a fabricated release/press of a physically held scope key.
        if(edgePlayer!=player){edgePlayer=player;down=false;}
    }
    public static long acceptedEdges(){return acceptedEdges;}
    public static long ignoredShotEdges(){return ignoredShotEdges;}
}
