package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import net.minecraft.world.phys.Vec3;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPOutputStream;

/** Explicit plain-JVM characterization of actual old/new MC-typed APIs.
 * Not an original game, copied oracle, Minecraft runtime or JUnit per input. */
public final class SourceHomingApiProbe {
    private static void vector(DataOutputStream out,Vec3 v)throws IOException{out.writeBoolean(v!=null);if(v!=null){out.writeLong(Double.doubleToRawLongBits(v.x));out.writeLong(Double.doubleToRawLongBits(v.y));out.writeLong(Double.doubleToRawLongBits(v.z));}}
    private static String key(SourceHomingSteering.Profile p){return Double.toHexString(p.addAngleRadians())+"/"+Double.toHexString(p.maxAngleRadians())+"/"+Double.toHexString(p.missAngleRadians())+"/"+Double.toHexString(p.homingStartAngleRadians());}
    public static void main(String[] args)throws Exception{
        Path root=Path.of(args[0]).toRealPath(),job=root.resolve("build/framework-p04j");String phase=args[1];if(!Set.of("before","after").contains(phase))throw new IllegalArgumentException("explicit probe phase required");Files.createDirectories(job);
        var profiles=new TreeMap<String,SourceHomingSteering.Profile>();var defaults=SourceHomingSteering.fromInitializerParameters(Map.of());profiles.put(key(defaults),defaults);var refs=new JsonArray();int unitFiles=0,nonHomingNamed=0;
        Path units=root.resolve(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units"));try(var files=Files.list(units)){
            for(Path path:files.filter(p->p.toString().endsWith(".json")).sorted().toList()){
                unitFiles++;var unit=JsonParser.parseString(Files.readString(path)).getAsJsonObject();if(!unit.has("combat")||!unit.getAsJsonObject("combat").has("weaponSlots"))continue;
                for(var slot:unit.getAsJsonObject("combat").getAsJsonObject("weaponSlots").entrySet()){
                    var row=slot.getValue().getAsJsonObject();String kind=row.has("sourceDeliveryKind")?row.get("sourceDeliveryKind").getAsString():"";boolean named=kind.equals("boomerang_homing")||kind.equals("chain_arm");
                    if(!kind.equals("homing_missile")&&!named)continue;var fields=row.getAsJsonObject("sourceRuntimeFields");if(fields==null)throw new IllegalStateException("declared homing runtime fields absent "+path+"/"+slot.getKey());
                    if(named&&fields.get("projectileInitRaw").getAsInt()!=2){nonHomingNamed++;continue;}
                    var parameters=new HashMap<String,Double>();var declared=fields.getAsJsonObject("projectileInitializerParameters");
                    for(String name:List.of("SetAddAngle","SetMaxAngle","SetMissAngle","SetHomingStartAngle"))if(declared!=null&&declared.has(name))parameters.put(name,declared.get(name).getAsDouble());
                    var profile=SourceHomingSteering.fromInitializerParameters(parameters);profiles.put(key(profile),profile);var ref=new JsonObject();ref.addProperty("unit",path.getFileName().toString());ref.addProperty("slot",slot.getKey());ref.addProperty("weapon",row.get("sourceWeaponId").getAsInt());ref.addProperty("kind",kind);ref.addProperty("profile",key(profile));refs.add(ref);
                }
            }
        }
        int sourceProfiles=profiles.size();for(var p:List.of(new SourceHomingSteering.Profile(0,0,0,0),new SourceHomingSteering.Profile(.1,.05,0,0),new SourceHomingSteering.Profile(.01,.2,Math.PI,0),new SourceHomingSteering.Profile(.5,0,1,2)))profiles.put(key(p),p);
        var directions=Arrays.asList(null,Vec3.ZERO,new Vec3(-0d,0,-0d),new Vec3(0,0,1),new Vec3(0,0,-1),new Vec3(1,0,0),new Vec3(0,1,0),new Vec3(0,-1,0),new Vec3(1,2,3),new Vec3(1e-7,0,0),new Vec3(1e-5,0,0),new Vec3(Math.nextDown(1e-4),0,0),new Vec3(1e-4,0,0),new Vec3(Math.nextUp(1e-4),0,0));long cases=0;
        Path output=job.resolve(phase+"-homing-apis.gz");
        try(var stream=Files.newOutputStream(output,StandardOpenOption.CREATE_NEW);var zip=new GZIPOutputStream(stream);var out=new DataOutputStream(zip)){
            out.writeUTF("actual-homing-step-apis-v1");out.writeInt(profiles.size());out.writeInt(Float.floatToRawIntBits(SourceHomingSteering.minecraftMissArmDistance()));
            for(var entry:profiles.entrySet()){
                var profile=entry.getValue();out.writeUTF(entry.getKey());var targets=new ArrayList<>(directions);for(double angle:new double[]{profile.homingStartAngleRadians(),profile.missAngleRadians(),Math.PI/2,Math.PI})targets.add(new Vec3(Math.sin(angle),0,Math.cos(angle)));
                for(var direction:directions)for(var delta:targets)for(double turn:new double[]{0,-.1,profile.maxAngleRadians(),Math.nextDown(profile.maxAngleRadians()),profile.maxAngleRadians()+.1,-100})for(boolean armed:new boolean[]{false,true}){
                    vector(out,direction);vector(out,delta);out.writeLong(Double.doubleToRawLongBits(turn));out.writeBoolean(armed);var result=SourceHomingSteering.step(direction,delta,turn,profile,armed);vector(out,result.direction());out.writeLong(Double.doubleToRawLongBits(result.turnRadians()));out.writeLong(Double.doubleToRawLongBits(result.targetAngleRadians()));out.writeBoolean(result.detachHoming());vector(out,result.secondaryAxis());cases++;
                }
            }
        }
        String digest;try(var input=Files.newInputStream(output)){var hash=java.security.MessageDigest.getInstance("SHA-256");input.transferTo(new java.security.DigestOutputStream(OutputStream.nullOutputStream(),hash));digest=HexFormat.of().formatHex(hash.digest());}
        var inventory=new JsonObject();inventory.addProperty("unitFiles",unitFiles);inventory.addProperty("relevantSlotRecords",refs.size());inventory.addProperty("namedNonHomingRetainedOutsideAngularFamily",nonHomingNamed);inventory.addProperty("sourceProfilesIncludingConstructorDefault",sourceProfiles);inventory.addProperty("probeProfilesIncludingSyntheticBoundaries",profiles.size());inventory.addProperty("actualApiCases",cases);inventory.addProperty("sha256",digest);inventory.add("sourceReferences",refs);Files.writeString(job.resolve(phase+"-homing-inventory.json"),new GsonBuilder().setPrettyPrinting().create().toJson(inventory),StandardOpenOption.CREATE_NEW);System.out.println("ACTUAL_HOMING_API phase="+phase+" profiles="+profiles.size()+" sourceProfiles="+sourceProfiles+" slots="+refs.size()+" cases="+cases+" sha256="+digest);
    }
}
