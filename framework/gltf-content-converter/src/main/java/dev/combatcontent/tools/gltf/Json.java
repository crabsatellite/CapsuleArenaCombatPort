package dev.combatcontent.tools.gltf;

import com.google.gson.*;
import java.util.*;

final class Json {
    private Json(){}
    static IllegalArgumentException bad(String text){return new IllegalArgumentException(text);}
    static JsonObject obj(JsonElement e){if(e==null||!e.isJsonObject())throw bad("JSON object required");return e.getAsJsonObject();}
    static JsonArray arr(JsonElement e){if(e==null||!e.isJsonArray())throw bad("JSON array required");return e.getAsJsonArray();}
    static JsonArray array(JsonObject o,String name){return o.has(name)?arr(o.get(name)):new JsonArray();}
    static String str(JsonElement e){if(e==null||!e.isJsonPrimitive()||!e.getAsJsonPrimitive().isString())throw bad("JSON string required");return e.getAsString();}
    static String str(JsonObject o,String name,String fallback){return o.has(name)?str(o.get(name)):fallback;}
    static int integer(JsonElement e){try{if(e==null||!e.isJsonPrimitive()||!e.getAsJsonPrimitive().isNumber())throw bad("integer required");return e.getAsBigDecimal().intValueExact();}catch(ArithmeticException ex){throw bad("exact bounded integer required");}}
    static int integer(JsonObject o,String name,int fallback){return o.has(name)?integer(o.get(name)):fallback;}
    static boolean bool(JsonObject o,String name,boolean fallback){if(!o.has(name))return fallback;var e=o.get(name);if(!e.isJsonPrimitive()||!e.getAsJsonPrimitive().isBoolean())throw bad("boolean required");return e.getAsBoolean();}
    static float number(JsonElement e){if(e==null||!e.isJsonPrimitive()||!e.getAsJsonPrimitive().isNumber())throw bad("number required");float f=e.getAsFloat();if(!Float.isFinite(f))throw bad("finite binary32 required");return f;}
    static List<Float> vector(JsonElement e,int width){var a=arr(e);if(a.size()!=width)throw bad("vector width differs");var result=new ArrayList<Float>();for(var v:a)result.add(number(v));return List.copyOf(result);}
    static List<Float> vector(JsonObject o,String name,List<Float> fallback){return o.has(name)?vector(o.get(name),fallback.size()):fallback;}
    static JsonObject at(JsonArray a,int index){if(index<0||index>=a.size())throw bad("source index outside table: "+index);return obj(a.get(index));}
    static void fields(JsonObject o,String... names){if(!o.keySet().equals(Set.of(names)))throw bad("exact fields required: "+o.keySet());}
    static void localName(String name){if(!name.matches("[a-z0-9_.-]{1,128}"))throw bad("portable protocol local name required");}
    static void noExtensions(JsonObject o){if(o.has("extensions")&&!obj(o.get("extensions")).isEmpty())throw bad("unsupported selected extension: "+obj(o.get("extensions")).keySet());}
}
