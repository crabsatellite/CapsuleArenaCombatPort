package dev.combatcontent.protocol;

import com.google.gson.JsonObject;

/** Bounded strict JSON for external content producers; wire schemas still belong to their codecs. */
public final class ContentJson {
    private ContentJson(){}
    public static JsonObject object(byte[] bytes){return ProtocolJson.parse(bytes);}
}
