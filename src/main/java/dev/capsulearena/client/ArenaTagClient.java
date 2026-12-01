package dev.capsulearena.client;

import dev.capsulearena.content.ContentIdentity;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.ModSounds;
import dev.capsulearena.battle.*;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.*;
import org.lwjgl.glfw.GLFW;
import java.util.*;

/** Native modal keys with source deck art. Timer/placement are explicit MC
 * adapters; tag visual choreography/original differential are separate gates. */
public final class ArenaTagClient {
    private static final SourceTagInputState INPUT=new SourceTagInputState();
    private static SourceTagView view;
    private static UUID pending;
    private static int rejectedSounds,requests,readySounds;
    private static final List<SimpleSoundInstance> CUES=new ArrayList<>();
    private ArenaTagClient(){}
    public static SourceTagView view(){return view;}
    public static boolean modal(){return INPUT.modal();}
    public static int requests(){return requests;}
    public static int rejectedSounds(){return rejectedSounds;}
    public static int readySounds(){return readySounds;}
    private static UnitEntity owner(){
        var mc=Minecraft.getInstance();
        return mc.player!=null && mc.player.getVehicle() instanceof UnitEntity g ? g:null;
    }
    private static boolean matches(SourceTagView v){
        var g=owner();return v!=null && g!=null && v.entity().equals(g.getUUID())
                && v.pilot().equals(Minecraft.getInstance().player.getUUID());
    }
    public static void receive(TagSnapshotPayload payload){
        var next=payload.view();if(!matches(next))return;
        if(view!=null && view.authority().equals(next.authority()) && view.revision()>next.revision())return;
        if(view==null || !view.authority().equals(next.authority()) || view.revision()!=next.revision()
                || view.active()!=next.active() || !next.running())INPUT.clear();
        boolean becameReady = view != null && view.entity().equals(next.entity())
                && !view.ready() && next.ready() && next.running();
        view=next;
        if (becameReady) {
            readySounds++;
            var unit = owner();
            if (unit != null && unit.getUUID().equals(next.entity())) {
                dev.capsulearena.client.audio.SourceAcquiredSoundInstance.playCue(
                        unit.getId(), "source-tag-ready-2D", "0081");
            } else {
                var s = ModSounds.SOURCE_SOUNDS.get(ContentIdentity.root() + ".sfx.0081");
                if (s != null) {
                    var cue = SimpleSoundInstance.forUI(s.get(), 1.0f, 1.0f);
                    CUES.add(cue);
                    Minecraft.getInstance().getSoundManager().play(cue);
                }
            }
        }
        if(payload.request().equals(pending)){
            pending=null;if(!payload.accepted())reject();
        }
    }
    public static boolean key(int key,int scan,int action){
        var mc=Minecraft.getInstance();if(mc.screen!=null || !matches(view) || !view.running())return false;
        if(ClientSetup.TAG_KEY.matches(key,scan)){
            INPUT.toggleKey(action==GLFW.GLFW_PRESS,action==GLFW.GLFW_RELEASE,pending==null);
            return true; // never expose the vanilla player-list action while Tag owns Tab
        }
        if(!INPUT.modal())return false;
        for(int i=0;i<4;i++)if(key==GLFW.GLFW_KEY_1+i || mc.options.keyHotbarSlots[i].matches(key,scan)){
            if(action==GLFW.GLFW_PRESS)INPUT.slot(i);
            return true; // a unit-slot choice must not also send a weapon/hotbar change
        }
        if((key==GLFW.GLFW_KEY_5 || mc.options.keyHotbarSlots[4].matches(key,scan)) && action==GLFW.GLFW_PRESS)INPUT.slot(4);
        return false; // physical5 / action12 is NOT another unit
    }
    public static void tick(){
        var mc=Minecraft.getInstance();
        if(!matches(view)){reset();return;}
        if(mc.screen!=null || !view.running()){INPUT.clear();return;}
        int target=INPUT.consumeSelection();if(target<0)return;
        if(target==4)return; // item-selection path also exits the native modal
        if(pending!=null || !view.selectable(target)){reject();return;}
        pending=UUID.randomUUID();requests++;
        PacketDistributor.sendToServer(new TagSelectPayload(pending,view.authority(),view.entity(),view.revision(),view.active(),target));
    }
    private static void reject(){
        CUES.removeIf(cue->!Minecraft.getInstance().getSoundManager().isActive(cue));
        rejectedSounds++;var sound=ModSounds.SOURCE_SOUNDS.get((ContentIdentity.root()+".ui.0812"));
        if(sound!=null){var cue=SimpleSoundInstance.forUI(sound.get(),1.0f,1.0f);CUES.add(cue);Minecraft.getInstance().getSoundManager().play(cue);}
    }
    public static void reset(){
        INPUT.clear();view=null;pending=null;
        dev.capsulearena.client.hud.ArenaTagHudRenderer.clear();
        CUES.forEach(Minecraft.getInstance().getSoundManager()::stop);CUES.clear();
    }
}
