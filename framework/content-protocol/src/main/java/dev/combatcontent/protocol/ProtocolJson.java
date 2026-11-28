package dev.combatcontent.protocol;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.*;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;

/** Bounded, strict interchange JSON. Duplicate keys and unknown fields are errors. */
final class ProtocolJson {
    static final int MAX_DOCUMENT_BYTES = 16 * 1024 * 1024;
    private ProtocolJson() { }

    static JsonObject parse(byte[] bytes) {
        if (bytes.length > MAX_DOCUMENT_BYTES) throw bad("document size limit");
        try {
            String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            validateLexicalStrings(text);
            var reader = new JsonReader(new StringReader(text));
            reader.setLenient(false);
            JsonElement result = read(reader, 0, new int[]{0});
            if (reader.peek() != JsonToken.END_DOCUMENT || !result.isJsonObject()) throw bad("one JSON object required");
            return result.getAsJsonObject();
        } catch (IOException | NumberFormatException | IllegalStateException error) {
            throw new IllegalArgumentException("invalid protocol JSON", error);
        }
    }

    /** Gson 2.10's non-lenient reader still admits some legacy string escapes
     * and unescaped controls. Reject those before it tokenizes. This keeps the
     * contract strict without forcing a host application's Gson upgrade. */
    private static void validateLexicalStrings(String text) {
        boolean quoted=false;
        for(int i=0;i<text.length();i++){
            char c=text.charAt(i);
            if(!quoted){
                if(c=='"')quoted=true;
                else if(c<0x20&&c!='\t'&&c!='\r'&&c!='\n')throw bad("non-JSON whitespace");
                continue;
            }
            if(c=='"'){quoted=false;continue;}
            if(c<0x20)throw bad("unescaped string control");
            if(c=='\\'){
                if(++i>=text.length())throw bad("unterminated escape");
                char escaped=text.charAt(i);
                if(escaped=='u'){
                    if(i+4>=text.length())throw bad("short unicode escape");
                    for(int n=0;n<4;n++){char digit=text.charAt(++i);if(!((digit>='0'&&digit<='9')||(digit>='a'&&digit<='f')||(digit>='A'&&digit<='F')))throw bad("invalid unicode escape");}
                }else if("\"\\/bfnrt".indexOf(escaped)<0)throw bad("non-JSON string escape");
            }
        }
        if(quoted)throw bad("unterminated JSON string");
    }

    private static JsonElement read(JsonReader reader, int depth, int[] count) throws IOException {
        if (depth > 48 || ++count[0] > 1_000_000) throw bad("JSON complexity limit");
        return switch (reader.peek()) {
            case BEGIN_OBJECT -> {
                var object = new JsonObject(); reader.beginObject();
                while (reader.hasNext()) {
                    String name = reader.nextName();
                    if (object.has(name)) throw bad("duplicate key: " + name);
                    object.add(name, read(reader, depth + 1, count));
                }
                reader.endObject(); yield object;
            }
            case BEGIN_ARRAY -> {
                var array = new JsonArray(); reader.beginArray();
                while (reader.hasNext()) array.add(read(reader, depth + 1, count));
                reader.endArray(); yield array;
            }
            case STRING -> new JsonPrimitive(reader.nextString());
            case NUMBER -> new JsonPrimitive(new LexicalNumber(reader.nextString()));
            case BOOLEAN -> new JsonPrimitive(reader.nextBoolean());
            case NULL -> { reader.nextNull(); yield JsonNull.INSTANCE; }
            default -> throw bad("unexpected JSON token");
        };
    }

    /** Preserve signed zero and decimal-to-float rounding without a double hop. */
    private static final class LexicalNumber extends Number {
        private final String text;
        private LexicalNumber(String text) { this.text = text; }
        @Override public int intValue() { return new BigDecimal(text).intValue(); }
        @Override public long longValue() { return new BigDecimal(text).longValue(); }
        @Override public float floatValue() { return Float.parseFloat(text); }
        @Override public double doubleValue() { return Double.parseDouble(text); }
        @Override public String toString() { return text; }
    }

    static void fields(JsonObject object, String... names) {
        Set<String> expected = Set.of(names);
        if (!object.keySet().equals(expected)) throw bad("fields must be " + expected + "; got " + object.keySet());
    }
    static JsonObject object(JsonElement value) {
        if (value == null || !value.isJsonObject()) throw bad("object required");
        return value.getAsJsonObject();
    }
    static JsonArray array(JsonElement value) {
        if (value == null || !value.isJsonArray()) throw bad("array required");
        return value.getAsJsonArray();
    }
    static String string(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) throw bad("string required");
        return value.getAsString();
    }
    static boolean bool(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) throw bad("boolean required");
        return value.getAsBoolean();
    }
    static float number(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) throw bad("number required");
        float result = value.getAsFloat();
        if (!Float.isFinite(result)) throw bad("finite float32 required");
        return result;
    }
    static int integer(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) throw bad("integer required");
        try { return new BigDecimal(value.getAsString()).intValueExact(); }
        catch (ArithmeticException error) { throw bad("exact int32 required"); }
    }
    static double number64(JsonElement value){
        if(value==null||!value.isJsonPrimitive()||!value.getAsJsonPrimitive().isNumber())throw bad("number required");
        double result=value.getAsDouble();if(!Double.isFinite(result))throw bad("finite float64 required");return result;
    }
    static List<Float> vector(JsonElement value, int length) {
        var array = array(value);
        if (array.size() != length) throw bad("expected " + length + " components");
        var result = new ArrayList<Float>(length);
        for (var item : array) result.add(number(item));
        return List.copyOf(result);
    }
    static byte[] encode(JsonObject object) {
        return (new GsonBuilder().serializeNulls().setPrettyPrinting().create().toJson(object) + "\n").getBytes(StandardCharsets.UTF_8);
    }
    static IllegalArgumentException bad(String reason) { return new IllegalArgumentException(reason); }
}
