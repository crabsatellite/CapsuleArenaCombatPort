package dev.combatcontent.runtime;

import java.util.*;

/** Decision observations from actual producers/receivers, scoped to one actor life. */
public final class AiCombatReceipts {
    public record Contact(int target,UUID targetIdentity,long action,int combo,long atMs){}
    public record Incoming(int attacker,UUID attackerIdentity,DefensiveAiTactics.Vector point,
                           boolean melee,int hitType,boolean hitKnown,long atMs){}
    public record Snapshot(long generation,long shots,long shotAtMs,int rangedTarget,
                           Contact contact,List<Incoming> incoming){}
    private long generation=Long.MIN_VALUE,shots,shotAtMs;
    private int rangedTarget;
    private int accumulatedDamage;
    private boolean hurtPending;
    private Contact contact;
    private final LinkedHashSet<String> emissions=new LinkedHashSet<>();
    private final LinkedHashMap<UUID,Incoming> incoming=new LinkedHashMap<>();
    public void life(long selected){
        if(generation==selected)return;
        generation=selected;shots=shotAtMs=0;rangedTarget=0;contact=null;emissions.clear();incoming.clear();
        accumulatedDamage=0;hurtPending=false;
    }
    /** A primary factory dispatch, including legitimate factories with an empty return. */
    public void primary(String identity,long atMs,int target){
        if(identity==null||identity.isEmpty()||atMs<0)throw new IllegalArgumentException("AI primary receipt identity");
        if(!emissions.add(identity))return;
        if(emissions.size()>512)emissions.remove(emissions.iterator().next());
        shots++;shotAtMs=atMs;rangedTarget=target;
    }
    public void contact(Contact received){contact=Objects.requireNonNull(received);}
    public void incoming(Incoming received){
        Objects.requireNonNull(received);incoming.remove(received.attackerIdentity());incoming.put(received.attackerIdentity(),received);
        if(incoming.size()>8)incoming.remove(incoming.keySet().iterator().next());
    }
    /** Receive one admitted damage event. Keep the signed 32-bit accumulator independent of health. */
    public void damagePacket(int reportedDamage) {
        accumulatedDamage+=reportedDamage;
        hurtPending=true;
    }
    public boolean checkHurt(boolean specialHurt) {
        boolean hurt=hurtPending || specialHurt;
        hurtPending=false;
        return hurt;
    }
    public void resetAccumulatedDamage() { accumulatedDamage=0; }
    public boolean accumulatedDamageExceeds(int threshold) { return accumulatedDamage>threshold; }
    public Snapshot snapshot(long atMs){
        incoming.values().removeIf(hit->atMs-hit.atMs()>1000);
        return new Snapshot(generation,shots,shotAtMs,rangedTarget,contact,List.copyOf(incoming.values()));
    }
}
