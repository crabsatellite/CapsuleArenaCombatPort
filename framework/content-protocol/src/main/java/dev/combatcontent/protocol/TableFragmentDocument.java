package dev.combatcontent.protocol;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.util.*;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** Rows a pack contributes to named host tables. A table is built from exactly one skeleton (its
 * fields, with every contributed collection present and empty) plus rows placed into those
 * collections in ascending position, so packs never depend on load order and an exported table
 * merges back exactly. Identical rows from several packs collapse; differing ones are refused.
 * A skeleton value {@code {"derivedCount": [path...]}} becomes the size of the collection at that path
 * from the table root once every row is in, so packs that append rows keep counts consistent. */
public record TableFragmentDocument(ContentId id,List<Row> rows) {
    public static final int MAX_ROWS=200_000;
    /** {@code key} names an object member; {@code null} appends to an array. An empty {@code path}
     * with no key is the table skeleton. */
    public record Row(String table,List<String> path,String key,long position,JsonElement value) {
        public Row {
            if(table==null||table.length()>256||!ProtocolPatterns.TABLE_NAME.matcher(table).matches()
                    ||Arrays.stream(table.split("/")).anyMatch(part->part.equals(".")||part.equals("..")))throw bad("portable table name required");
            path=List.copyOf(path);if(path.size()>16)throw bad("table row path depth");
            for(String part:path)if(part.isEmpty()||part.length()>256)throw bad("table row path member");
            if(key!=null&&key.length()>256)throw bad("table row key length");
            if(position<0)throw bad("table row position");
            Objects.requireNonNull(value);value=value.deepCopy();
            if(path.isEmpty()&&key==null&&(!value.isJsonObject()||position!=0))throw bad("table skeleton must be an object at position 0");
            if(path.isEmpty()&&key!=null)throw bad("table rows below the root need a collection path");
        }
        public boolean skeleton(){return path.isEmpty()&&key==null;}
        @Override public JsonElement value(){return value.deepCopy();}
    }
    public TableFragmentDocument {
        Objects.requireNonNull(id);rows=List.copyOf(rows);
        if(rows.isEmpty()||rows.size()>MAX_ROWS)throw bad("table fragment row bounds");
    }
    public static TableFragmentDocument decode(byte[] bytes) {
        var r=parse(bytes);fields(r,"format","version","id","rows");
        if(!string(r.get("format")).equals("combat-table-fragment")||integer(r.get("version"))!=1)throw bad("unsupported table fragment format/version");
        var rows=new ArrayList<Row>();
        for(var element:array(r.get("rows"))){
            var row=object(element);fields(row,"table","path","key","position","value");
            var path=new ArrayList<String>();for(var part:array(row.get("path")))path.add(string(part));
            long position;try{position=new java.math.BigDecimal(row.get("position").getAsString()).longValueExact();}
            catch(RuntimeException error){throw bad("exact table row position required");}
            rows.add(new Row(string(row.get("table")),path,row.get("key").isJsonNull()?null:string(row.get("key")),position,row.get("value")));
        }
        return new TableFragmentDocument(new ContentId(string(r.get("id"))),rows);
    }
    public byte[] encode() {
        var r=new JsonObject();r.addProperty("format","combat-table-fragment");r.addProperty("version",1);r.addProperty("id",id.value());
        var array=new JsonArray();
        for(var row:rows){
            var o=new JsonObject();o.addProperty("table",row.table());var path=new JsonArray();row.path().forEach(path::add);o.add("path",path);
            if(row.key()==null)o.add("key",JsonNull.INSTANCE);else o.addProperty("key",row.key());
            o.addProperty("position",row.position());o.add("value",row.value());array.add(o);
        }
        r.add("rows",array);return ProtocolJson.encode(r);
    }

    /** Builds every table the fragments contribute to. */
    public static Map<String,JsonObject> merge(Collection<TableFragmentDocument> fragments) {
        var skeletons=new TreeMap<String,JsonObject>();
        var collections=new TreeMap<String,Map<List<String>,List<Row>>>();
        for(var fragment:fragments)for(var row:fragment.rows()){
            if(row.skeleton()){
                var previous=skeletons.putIfAbsent(row.table(),row.value().getAsJsonObject());
                if(previous!=null&&!previous.equals(row.value()))throw bad("conflicting table skeletons: "+row.table());
            }else collections.computeIfAbsent(row.table(),t->new LinkedHashMap<>()).computeIfAbsent(row.path(),p->new ArrayList<>()).add(row);
        }
        for(String table:collections.keySet())if(!skeletons.containsKey(table))throw bad("table rows without a skeleton: "+table);
        var result=new TreeMap<String,JsonObject>();
        for(var entry:skeletons.entrySet()){
            var table=entry.getValue().deepCopy();
            for(var collection:collections.getOrDefault(entry.getKey(),Map.of()).entrySet()){
                JsonElement target=table;
                for(String part:collection.getKey()){
                    if(!target.isJsonObject()||!target.getAsJsonObject().has(part))throw bad("table collection absent from skeleton: "+entry.getKey()+" "+collection.getKey());
                    target=target.getAsJsonObject().get(part);
                }
                var rows=new ArrayList<>(collection.getValue());rows.sort(Comparator.comparingLong(Row::position));
                if(target.isJsonObject()){
                    var object=target.getAsJsonObject();if(!object.isEmpty())throw bad("skeleton collection must be empty: "+entry.getKey()+" "+collection.getKey());
                    for(var row:rows){
                        if(row.key()==null)throw bad("object collection rows need keys: "+entry.getKey());
                        var previous=object.get(row.key());
                        if(previous==null)object.add(row.key(),row.value());
                        else if(!previous.equals(row.value()))throw bad("conflicting table rows: "+entry.getKey()+" "+row.key());
                    }
                }else if(target.isJsonArray()){
                    var array=target.getAsJsonArray();if(!array.isEmpty())throw bad("skeleton collection must be empty: "+entry.getKey()+" "+collection.getKey());
                    Row previous=null;
                    for(var row:rows){
                        if(row.key()!=null)throw bad("array collection rows have no keys: "+entry.getKey());
                        if(previous!=null&&previous.position()==row.position()){
                            if(!previous.value().equals(row.value()))throw bad("conflicting table rows at one position: "+entry.getKey());
                            continue;
                        }
                        array.add(row.value());previous=row;
                    }
                }else throw bad("table collection must be an object or array: "+entry.getKey());
            }
            resolveCounts(entry.getKey(),table,table);
            result.put(entry.getKey(),table);
        }
        return Collections.unmodifiableMap(result);
    }

    /** Replaces every derived-count marker below {@code value} with the size of its collection. */
    private static void resolveCounts(String tableName,JsonObject table,JsonElement value){
        if(value.isJsonArray()){var array=value.getAsJsonArray();for(int i=0;i<array.size();i++){var item=array.get(i);if(marker(item))array.set(i,count(tableName,table,item));else resolveCounts(tableName,table,item);}}
        else if(value.isJsonObject())for(var field:value.getAsJsonObject().entrySet()){if(marker(field.getValue()))field.setValue(count(tableName,table,field.getValue()));else resolveCounts(tableName,table,field.getValue());}
    }
    private static boolean marker(JsonElement value){return value.isJsonObject()&&value.getAsJsonObject().size()==1&&value.getAsJsonObject().has("derivedCount");}
    private static JsonElement count(String tableName,JsonObject table,JsonElement marker){
        var path=marker.getAsJsonObject().get("derivedCount");if(!path.isJsonArray()||path.getAsJsonArray().isEmpty())throw bad("derived count needs a collection path: "+tableName);
        JsonElement target=table;for(var part:path.getAsJsonArray()){if(!part.isJsonPrimitive()||!part.getAsJsonPrimitive().isString()||!target.isJsonObject()||!target.getAsJsonObject().has(part.getAsString()))throw bad("derived count path absent: "+tableName+" "+path);target=target.getAsJsonObject().get(part.getAsString());}
        if(target.isJsonArray())return new JsonPrimitive(target.getAsJsonArray().size());
        if(target.isJsonObject())return new JsonPrimitive(target.getAsJsonObject().size());
        throw bad("derived count must name an object or array: "+tableName+" "+path);
    }
}
