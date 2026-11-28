package dev.capsulearena.test;

import net.minecraft.network.syncher.EntityDataAccessor;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import dev.capsulearena.combat.SourceSwordLightSlots;
import dev.capsulearena.entity.UnitEntity;
import java.util.*;

/** Read-only post-server-tick observer. No packets, controls, poses or clocks
 * are supplied by this recorder. Retain the actual owner AND published wire. */
public final class ArenaSwordLightServerEvidence {
    public record Observation(long epoch,UUID actor,int generation,int entityTick,long worldTick,
                              SourceSwordLightSlots.View owner,SourceSwordLightSlots.View wire) {}
    private static final List<Observation> SAMPLES=new ArrayList<>();
    private static int generation=-1;
    private static int recordedGeneration=-1;
    private static long epoch,recordedEpoch;
    private static String failure="";
    private static boolean registered;
    private ArenaSwordLightServerEvidence(){}
    public static synchronized void begin(int requestedGeneration){
        if(requestedGeneration<=0)throw new IllegalArgumentException("fixture generation required");
        end();SAMPLES.clear();failure="";
        if(!registered){NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post event)->observe(event));registered=true;}
        generation=recordedGeneration=requestedGeneration;recordedEpoch=++epoch;
    }
    public static synchronized void end(){generation=-1;epoch++;}
    public static synchronized List<Observation> samples(){return List.copyOf(SAMPLES);}
    public static synchronized String failure(){return failure;}
    public static synchronized Observation matching(UUID actor,int expectedGeneration,SourceSwordLightSlots.View view){
        if(expectedGeneration!=recordedGeneration)return null;
        return SAMPLES.stream().filter(row->row.epoch()==recordedEpoch&&row.generation()==expectedGeneration
                &&row.actor().equals(actor)&&row.owner().equals(view)&&row.wire().equals(view)).findFirst().orElse(null);
    }
    @SuppressWarnings("unchecked")
    private static synchronized void observe(ServerTickEvent.Post event){
        int selected=generation;long selectedEpoch=epoch;if(selected<0||!failure.isEmpty())return;
        try{
            for(var player:event.getServer().getPlayerList().getPlayers()){
                if(!(player.getVehicle() instanceof UnitEntity unit)||unit.getTestFixtureGeneration()!=selected)continue;
                var field=UnitEntity.class.getDeclaredField("SOURCE_SWORD_LIGHT_CONTROLS");field.setAccessible(true);
                var key=(EntityDataAccessor<String>)field.get(null);
                var observation=new Observation(selectedEpoch,unit.getUUID(),selected,unit.tickCount,unit.level().getGameTime(),
                        unit.getSourceSwordLightControls(),SourceSwordLightSlots.View.decode(unit.getEntityData().get(key)));
                if(selectedEpoch!=epoch||selected!=generation)return;
                if(SAMPLES.isEmpty()||!SAMPLES.getLast().equals(observation)){
                    if(SAMPLES.size()>=512)throw new IllegalStateException("bounded server control observer exhausted");
                    SAMPLES.add(observation);
                }
            }
        }catch(Throwable error){if(selectedEpoch==epoch&&selected==generation)failure=error.toString();} // evidence failure, never alter the server update
    }
}
