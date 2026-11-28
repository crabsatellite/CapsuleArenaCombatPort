package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.camera.ArenaSpecialCameraController;

/** Observe production admission decisions; never inject action/VM state. */
public final class ArenaSpecialCameraAdmissionTrace {
    private static final java.util.Map<String,List<com.google.gson.JsonObject>> ARTIFACTS=new java.util.concurrent.ConcurrentHashMap<>();
    public static List<com.google.gson.JsonObject> artifacts(String id){return ARTIFACTS.getOrDefault(id,List.of());}
    private final String scenario;
    private final int requiredCompletions;
    private final List<ArenaSpecialCameraController.Admission> rows=new ArrayList<>();
    private final long failuresBefore=ArenaSpecialCameraController.runtimeFailureCount();
    private final long completedBefore=ArenaSpecialCameraController.completedNativeCallbacks();
    private int previousActor=-1;
    private long previousTime=-1;
    private long previousEpoch=-1;
    private boolean written;
    public ArenaSpecialCameraAdmissionTrace(String scenario){
        this(scenario,scenario.equals("runtime_input_specials")?3:1);
    }
    public ArenaSpecialCameraAdmissionTrace(String scenario,int requiredCompletions){
        this.scenario=scenario;this.requiredCompletions=requiredCompletions;
    }
    public void observe(){
        for(var row:ArenaSpecialCameraController.lastAdmissions()) {
            if(row.actorId()==previousActor&&row.clockEpoch()==previousEpoch
                    &&row.sourceTimeMillis()<=previousTime)continue;
            rows.add(row);previousActor=row.actorId();previousTime=row.sourceTimeMillis();
            previousEpoch=row.clockEpoch();
        }
    }
    public int finish(){
        if(written)return 0;
        written=true;
        long blocked=rows.stream().filter(r->r.callbackActiveBefore()&&!r.executed()).count();
        long resumed=rows.stream().filter(r->r.pcBefore()>=0&&r.pcBefore()!=r.pcAfter()).count();
        long completed=ArenaSpecialCameraController.completedNativeCallbacks()-completedBefore;
        long terminalRows=rows.stream().filter(r->r.clockEpoch()>0&&r.executed()
                &&r.callbackActiveBefore()&&!r.callbackActiveAfter()&&!r.cameraPcs().isEmpty()).count();
        boolean passed=blocked>=30&&resumed>=2
                &&completed>=requiredCompletions&&terminalRows==completed
                &&ArenaSpecialCameraController.runtimeFailureCount()==failuresBefore;
        try {
            Path root=Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,"."));
            Path path=root.resolve(("run/"+ContentIdentity.researchPrefix()+"tests/camera-admission-")+UUID.randomUUID()+".json");
            Files.createDirectories(path.getParent());
            Files.writeString(path,new GsonBuilder().setPrettyPrinting().create().toJson(
                    new Trace(2,scenario,passed,blocked,resumed,completed,terminalRows,List.copyOf(rows)))+"\n");
            var artifact=new com.google.gson.JsonObject();artifact.addProperty("path",root.relativize(path).toString().replace('\\','/'));
            artifact.addProperty("sha256",java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));
            ARTIFACTS.put(scenario,List.of(artifact));
            CapsuleArena.LOGGER.info("[Arena camera admission] scenario={} passed={} rows={} blocked={} resumed={} completed={} terminalRows={} artifact={}",
                    scenario,passed,rows.size(),blocked,resumed,completed,terminalRows,
                    root.relativize(path).toString().replace('\\','/'));
        }catch(Exception exception){passed=false;CapsuleArena.LOGGER.error("camera admission trace save failed",exception);}
        return passed?0:1;
    }
    private record Trace(int schemaVersion,String scenario,boolean passed,long blocked,long resumed,
                         long completedNativeCallbacks,long terminalRows,
                         List<ArenaSpecialCameraController.Admission> rows){}
}
