package dev.capsulearena.client;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.battle.SourceGridView;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.*;
import org.lwjgl.glfw.GLFW;
import java.util.UUID;
/** 673D40 direct1..4 or mapped slots, lowest index wins. No Tab modal, no
 * weapon input while dead. Native Grid HUD/animation remains a separate gate. */
public final class ArenaGridClient {
    private static SourceGridView view;
    private static UUID pending;
    private static int mask,requests,replies,lastRejection;
    private ArenaGridClient(){}
    public static SourceGridView view(){return view;}
    public static int requests(){return requests;}
    public static int replies(){return replies;}
    public static int lastRejection(){return lastRejection;}
    private static boolean matches(SourceGridView v){
        var mc=Minecraft.getInstance();return v!=null && mc.player!=null && v.pilot().equals(mc.player.getUUID())
                && mc.player.getVehicle() instanceof UnitEntity g && v.entity().equals(g.getUUID());
    }
    public static void receive(GridSnapshotPayload payload){
        var next=payload.view();if(!matches(next))return;
        if(view!=null && view.authority().equals(next.authority()) && view.revision()>next.revision())return;
        if(view==null || !view.authority().equals(next.authority()) || view.revision()!=next.revision())mask=0;
        view=next;
        if(payload.request().equals(pending)){pending=null;replies++;lastRejection=payload.rejection();}
    }
    public static boolean key(int key,int scan,int action){
        var mc=Minecraft.getInstance();
        if(mc.screen!=null || !matches(view) || !view.running() || !view.destroyed())return false;
        for(int i=0;i<4;i++)if(key==GLFW.GLFW_KEY_1+i || mc.options.keyHotbarSlots[i].matches(key,scan)){
            if(action==GLFW.GLFW_PRESS)mask|=1<<i;
            return true;
        }
        return false;
    }
    public static void tick(){
        var mc=Minecraft.getInstance();if(!matches(view)){reset();return;}
        if(mc.screen!=null || !view.running() || !view.destroyed()){mask=0;return;}
        if(mask==0)return;int target=Integer.numberOfTrailingZeros(mask);mask=0;
        if(pending!=null || target>=view.banks().size())return;
        pending=UUID.randomUUID();requests++;
        PacketDistributor.sendToServer(new GridSelectPayload(pending,view.authority(),view.entity(),view.revision(),
                view.sequence(),view.active(),target));
    }
    public static void reset(){view=null;pending=null;mask=0;dev.capsulearena.client.hud.ArenaGridHudRenderer.clear();}
}
