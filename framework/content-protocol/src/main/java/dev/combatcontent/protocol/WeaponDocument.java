package dev.combatcontent.protocol;

import com.google.gson.JsonObject;
import java.util.Objects;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** Common weapon resource/contact parameters. Delivery, action and reaction handlers are NOT inferred. */
public record WeaponDocument(ContentId id, float damage, float reachBlocks, int capacity,
                             double secondsPerStep, int cooldownSteps, int chainLength, Recovery recovery) {
    public enum RecoveryMode { NONE, PER_ROUND, EMPTY_MAGAZINE }
    public enum Overflow { DISCARD, CARRY }
    public enum Full { KEEP, CLEAR }
    public record Recovery(RecoveryMode mode, float threshold, int updatesPerStep, Overflow overflow, Full full) {
        public Recovery {
            Objects.requireNonNull(mode); Objects.requireNonNull(overflow); Objects.requireNonNull(full);
            if (!Float.isFinite(threshold) || threshold < 0 || updatesPerStep < 1 || updatesPerStep > 1024)
                throw bad("invalid weapon recovery domain");
            if (mode == RecoveryMode.NONE && (threshold != 0 || updatesPerStep != 1 || overflow != Overflow.DISCARD || full != Full.KEEP))
                throw bad("noncanonical disabled weapon recovery");
            if (overflow == Overflow.CARRY && (mode != RecoveryMode.PER_ROUND || threshold <= 0 || full != Full.CLEAR))
                throw bad("carry requires positive per-round threshold and clear-on-full");
        }
        public static Recovery none() { return new Recovery(RecoveryMode.NONE, 0, 1, Overflow.DISCARD, Full.KEEP); }
    }
    public WeaponDocument {
        Objects.requireNonNull(id); Objects.requireNonNull(recovery);
        if (!Float.isFinite(damage) || damage < 0 || !Float.isFinite(reachBlocks) || reachBlocks < 0
                || capacity < 0 || !Double.isFinite(secondsPerStep) || secondsPerStep <= 0
                || cooldownSteps < 0 || !Double.isFinite(secondsPerStep*cooldownSteps) || chainLength < 1 || chainLength > 1024)
            throw bad("invalid weapon parameters");
    }
    public static WeaponDocument decode(byte[] bytes) {
        var root = parse(bytes);
        fields(root,"format","version","id","damage","reachBlocks","capacity","secondsPerStep","cooldownSteps","chainLength","recovery");
        if (!string(root.get("format")).equals("combat-weapon") || integer(root.get("version")) != 1)
            throw bad("unsupported weapon format/version");
        var r = object(root.get("recovery")); fields(r,"mode","threshold","updatesPerStep","overflow","full");
        return new WeaponDocument(new ContentId(string(root.get("id"))),number(root.get("damage")),number(root.get("reachBlocks")),
                integer(root.get("capacity")),number64(root.get("secondsPerStep")),integer(root.get("cooldownSteps")),integer(root.get("chainLength")),
                new Recovery(RecoveryMode.valueOf(string(r.get("mode"))),number(r.get("threshold")),integer(r.get("updatesPerStep")),
                        Overflow.valueOf(string(r.get("overflow"))),Full.valueOf(string(r.get("full")))));
    }
    public byte[] encode() {
        var root = new JsonObject(); root.addProperty("format","combat-weapon"); root.addProperty("version",1); root.addProperty("id",id.value());
        root.addProperty("damage",damage); root.addProperty("reachBlocks",reachBlocks); root.addProperty("capacity",capacity);
        root.addProperty("secondsPerStep",secondsPerStep); root.addProperty("cooldownSteps",cooldownSteps); root.addProperty("chainLength",chainLength);
        var r = new JsonObject(); r.addProperty("mode",recovery.mode().name()); r.addProperty("threshold",recovery.threshold());
        r.addProperty("updatesPerStep",recovery.updatesPerStep()); r.addProperty("overflow",recovery.overflow().name()); r.addProperty("full",recovery.full().name());
        root.add("recovery",r); return ProtocolJson.encode(root);
    }
}
