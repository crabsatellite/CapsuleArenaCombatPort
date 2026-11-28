package dev.capsulearena.client.render;

/** One live model's original +388/+38C/+390/+394 fields. C56080 and the
 * unchanged C599A4..C59A98 arithmetic block are pinned and numerically
 * observed in <research>map/<research>model-fade.json. No elapsed*delta approximation. */
public final class SourceModelFadeState {
    private float current=1, target=1, delta=1;
    private boolean active;
    private long commands,updates;
    private String unitProducerKey="";
    private boolean unitProducerActive;
    private int itemReactionSequence;
    private boolean itemReactionRevealing;
    public record Snapshot(float current,float target,float delta,boolean active,long commands,long updates) { }
    public Snapshot snapshot(){return new Snapshot(current,target,delta,active,commands,updates);}
    public float current(){return current;}
    public void program(float start,float end,float perUpdate){
        if(start!=-1.0f)current=start;
        target=end;delta=perUpdate;active=true;commands++;
    }
    public void advance(long count){
        if(count<=0)return;updates+=count;
        for(long n=0;n<count&&active;n++){
            int previous=Float.floatToRawIntBits(current);
            current+=delta;
            if(delta>0){if(current<0)current=0;else if(target<current)current=target;}
            else {if(current<target)current=target;else if(current>1)current=1;}
            if(current==target)active=false;
            // Fixed point (including a zero-delta nonterminal controller).
            // Repeating the same native arithmetic cannot change the fields.
            if(Float.floatToRawIntBits(current)==previous)break;
        }
    }
    /** Existing unit stealth inputs write this SAME opacity channel on their
     * semantic producer transition. Neutral/no producer is not a per-render
     * instruction to cancel an attack's source OBS FADE. Full native caller
     * interleaving remains a separately declared original-client differential. */
    public void consumeUnitProducer(boolean fading,String key,float end,float magnitude){
        if(key.equals(unitProducerKey)&&fading==unitProducerActive)return;
        boolean previousActive=unitProducerActive;unitProducerKey=key;unitProducerActive=fading;
        // 6D7630/6D77F0 issue a signed command, not "approach target".
        // A negative fade from below its target clamps UP on the next source
        // update. Picking the sign from current incorrectly adds a new ramp.
        if(fading||previousActive)program(-1,end,fading?-magnitude:magnitude);
    }
    /** Separate C56080 writer: 6DBD90/6DC0E0 reveal an enemy with active
     * Feature0x13/0x15 to .1 at +.02; 6D7E70/6D7F40 exit to0 at -.02.
     * Observe refused edges too: enabling an item/changing audience later is
     * not another HurtInit. HELD is the same KD owner, GETUP has exited it.
     * Call only for this model's reaction owner, not the replacement form.
     * Coalesced MC metadata is a draw adapter, not native packet/call timing. */
    public void consumeItemReaction(int sequence,boolean revealing,boolean admitted){
        if(sequence<=0)return;
        if(sequence<itemReactionSequence)return; // stale replicated owner, not a new command
        boolean changed=sequence!=itemReactionSequence||revealing!=itemReactionRevealing;
        itemReactionSequence=sequence;itemReactionRevealing=revealing;
        if(changed&&admitted)program(-1,revealing?.1f:0,revealing?.02f:-.02f);
    }
}
