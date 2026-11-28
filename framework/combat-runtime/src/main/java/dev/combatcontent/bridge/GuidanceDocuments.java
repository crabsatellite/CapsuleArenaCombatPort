package dev.combatcontent.bridge;

import dev.combatcontent.protocol.Guidance;
import dev.combatcontent.kernel.AngularSteering;

/** Data projection only; ALL angular integration stays in the shared kernel. */
public final class GuidanceDocuments {
    private GuidanceDocuments(){}
    public static AngularSteering.Angles angles(Guidance input){var a=input.angles();return new AngularSteering.Angles(a.incrementRadians(),a.maximumRadians(),a.releaseBelowRadians(),a.deadbandRadians());}
    public static AngularSteering.Geometry geometry(Guidance input){var g=input.geometry();return new AngularSteering.Geometry(g.meaningfulSquared(),g.normalizationFloor(),g.verticalReference());}
}
