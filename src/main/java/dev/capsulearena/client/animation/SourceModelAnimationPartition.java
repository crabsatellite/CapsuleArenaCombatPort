package dev.capsulearena.client.animation;

import dev.capsulearena.content.ContentIdentity;

import java.util.List;

/** Literal BEF640/C177B0 node-vector mask. Leaves retain the default bit;
 * recursive collector records each non-leaf parent, not English body names. */
public final class SourceModelAnimationPartition {
    private SourceModelAnimationPartition() { }
    /** Active type-2 record facts. Raw FC1 is deliberately independent from
     * the generated three-token admission and the resolved model-node mask. */
    public record Definition(String unit,int sourceFlag,String sourceNames,String sourceTable,
                             String recordSha256,boolean enabled,List<String> roots,String additionalNode) {
        public Definition {
            java.util.Objects.requireNonNull(unit);java.util.Objects.requireNonNull(sourceNames);
            java.util.Objects.requireNonNull(sourceTable);java.util.Objects.requireNonNull(recordSha256);
            java.util.Objects.requireNonNull(additionalNode);roots=List.copyOf(roots);
            if(!unit.matches("[0-9]+")||sourceFlag<0||sourceFlag>255
                    ||!sourceTable.matches("[0-9]{4}")||!recordSha256.matches("[0-9a-f]{64}")
                    ||enabled!=(sourceFlag==1&&roots.size()==3))
                throw new IllegalArgumentException("literal type-2 partition record/provenance required");
        }
        /** 67EC60 / RUN read exactly FC1==1, not Mask.enabled(). */
        public boolean rawPartitionFlagIsOne(){return sourceFlag==1;}
    }
    private static final java.util.Map<String,Definition> DEFINITIONS=load();
    private static java.util.Map<String,Definition> load(){
        String path=("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/animation_partitions.json");
        try(var input=dev.capsulearena.content.PrivateContentStreams.open(path)){
            if(input==null)throw new IllegalStateException("missing source animation partition table");
            var root=com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(input,java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            if(root.get("schemaVersion").getAsInt()!=1)throw new IllegalStateException("partition schema differs");
            var result=new java.util.HashMap<String,Definition>();
            for(var e:root.getAsJsonObject("profiles").entrySet()){
                var p=e.getValue().getAsJsonObject();var names=new java.util.ArrayList<String>();for(var n:p.getAsJsonArray("roots"))names.add(n.getAsString());
                result.put(e.getKey(),new Definition(e.getKey(),p.get("sourceFlag").getAsInt(),
                        p.get("sourceNames").getAsString(),p.get("sourceTable").getAsString(),p.get("recordSha256").getAsString(),
                        p.get("enabled").getAsBoolean(),names,p.get("additionalNode").getAsString()));
            }
            if(result.size()!=dev.capsulearena.data.SourceUnitCount.declared())throw new IllegalStateException("source partition unit count differs");return java.util.Map.copyOf(result);
        }catch(Exception e){throw new IllegalStateException("cannot load literal source model partitions",e);}
    }
    /** Caller supplies the CURRENT active form id. Never cache this by the
     * original spawn/base id: 6798F0 swaps +9C4 with the alternate record. */
    public static Definition definitionForUnit(String unit){
        var d=DEFINITIONS.get(unit);if(d==null)throw new IllegalArgumentException("missing literal unit partition "+unit);
        return d;
    }
    public static Mask forUnit(String unit,List<Node> nodes){
        var d=definitionForUnit(unit);
        if(!d.enabled())return new Mask(false,-1,-1,-1,List.of());
        return resolve(nodes,d.roots().get(0),d.roots().get(1),d.roots().get(2),false,d.additionalNode());
    }
    public record Node(String name,int parent) { }
    public record Mask(boolean enabled,int core,int upper,int lower,List<Boolean> primaryNodes) {
        public boolean primary(int node){return enabled&&primaryNodes.get(node);}
    }
    public static Mask resolve(List<Node> nodes,String core,String upper,String lower,boolean inverse,String additional) {
        int[] roots={-1,-1,-1};String[] names={core,upper,lower};
        // Native initializer scans the entire name vector and retains the last match.
        for(int i=0;i<nodes.size();i++)for(int j=0;j<3;j++)if(nodes.get(i).name().equals(names[j]))roots[j]=i;
        if(roots[0]<0||roots[1]<0||roots[2]<0)return new Mask(false,roots[0],roots[1],roots[2],List.of());
        var flags=new boolean[nodes.size()];java.util.Arrays.fill(flags,inverse);
        collect(nodes,inverse?roots[2]:roots[1],!inverse,flags,new boolean[nodes.size()]);
        if(additional!=null&&!additional.isEmpty()){
            int root=-1;for(int i=0;i<nodes.size();i++)if(nodes.get(i).name().equals(additional))root=i;
            if(root>=0)collect(nodes,root,true,flags,new boolean[nodes.size()]);
        }
        var result=new java.util.ArrayList<Boolean>();for(boolean flag:flags)result.add(flag);
        return new Mask(true,roots[0],roots[1],roots[2],List.copyOf(result));
    }
    private static void collect(List<Node> nodes,int index,boolean value,boolean[] flags,boolean[] visiting){
        if(visiting[index])throw new IllegalArgumentException("cyclic source node child graph");visiting[index]=true;
        for(int child=0;child<nodes.size();child++)if(nodes.get(child).parent()==index){
            flags[index]=value;collect(nodes,child,value,flags,visiting);
        }
        visiting[index]=false;
    }
}
