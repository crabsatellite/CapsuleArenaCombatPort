package dev.capsulearena.movement;

/** MC transport of an actual local predicted jump-control observation, not an
 * original original network packet. Raw Space remains a separate input field. */
public record SourceJumpGaugeFrame(long sample, String unit, int actionSequence, Phase phase) {
    public enum Phase { UNAVAILABLE, IDLE, GROUND_START, SECOND_START, HELD, RELEASED }
    public SourceJumpGaugeFrame {
        if(sample<0||unit==null||unit.length()>32||phase==null
                ||(phase!=Phase.UNAVAILABLE&&(sample==0||unit.isBlank()||actionSequence<0)))
            throw new IllegalArgumentException("invalid source jump-gauge observation");
    }
    public static SourceJumpGaugeFrame unavailable(long sample){return new SourceJumpGaugeFrame(sample,"",-1,Phase.UNAVAILABLE);}
    public boolean available(){return phase!=Phase.UNAVAILABLE;}
    public boolean consumerActive(){return phase==Phase.GROUND_START||phase==Phase.SECOND_START||phase==Phase.HELD;}
    public boolean sameCommand(SourceJumpGaugeFrame other){return other!=null&&unit.equals(other.unit)
            &&actionSequence==other.actionSequence&&phase==other.phase;}
}
