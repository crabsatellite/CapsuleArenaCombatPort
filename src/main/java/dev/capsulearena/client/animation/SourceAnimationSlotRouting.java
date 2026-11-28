package dev.capsulearena.client.animation;

/** Complete C571F0 wrapper routing, independent of CModel's two raw slots.
 * Types1/2/3/4 are wrapper commands, NOT anatomical names or additive layers.
 * Native1152-row POD execution is bound by <research>animation-slot-routing.json. */
public final class SourceAnimationSlotRouting {
    private SourceAnimationSlotRouting() { }
    public record Result(int wrapperSlot,int modelPart,boolean clearMovement,boolean clearOverlay,
                         boolean compareOverlayName) { }
    public static Result resolve(int commandType,boolean movementHandle,boolean overlayHandle,
                                 boolean forceFull,boolean sameOverlayName) {
        return switch(commandType){
            case 1 -> new Result(0,overlayHandle&&!forceFull?2:0,true,false,false);
            case 2 -> {
                boolean compare=overlayHandle&&!forceFull;
                boolean full=!overlayHandle||forceFull||sameOverlayName;
                yield new Result(1,full?0:2,false,full,compare);
            }
            case 3 -> new Result(2,movementHandle?1:0,false,false,false);
            case 4 -> new Result(2,3,false,false,false);
            default -> throw new IllegalArgumentException("source animation wrapper command must be1..4");
        };
    }
}
