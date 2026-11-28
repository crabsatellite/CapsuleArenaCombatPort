package dev.capsulearena.combat;

import java.util.List;

/** Literal CSplitMissile model-action launch schedule from the active client. */
public record SourceSplitMissileDeployment(
        String modelPath,
        String action,
        String animationPath,
        int animationFrames,
        int sourceFramesPerSecond,
        int sourceUpdatesPerSecond,
        List<Launch> launches,
        int terminalFallbackLaunchCount,
        String claimStatus) {

    public static final SourceSplitMissileDeployment UNRESOLVED =
            new SourceSplitMissileDeployment(
                    "", "", "", 0, 30, 60, List.of(), 0,
                    "reverse-engineering-required");

    public SourceSplitMissileDeployment {
        modelPath = modelPath != null ? modelPath : "";
        action = action != null ? action : "";
        animationPath = animationPath != null ? animationPath : "";
        launches = launches != null ? List.copyOf(launches) : List.of();
        claimStatus = claimStatus != null
                ? claimStatus : "reverse-engineering-required";
    }

    public boolean isResolved() {
        return !modelPath.isBlank() && !action.isBlank() && !animationPath.isBlank()
                && animationFrames > 0 && sourceFramesPerSecond > 0
                && sourceUpdatesPerSecond > 0 && !launches.isEmpty();
    }

    public int terminalSourceUpdate() {
        return Math.round(animationFrames
                * (float) sourceUpdatesPerSecond / sourceFramesPerSecond);
    }

    public int launchSourceUpdate(int launchIndex) {
        Launch launch = launches.get(launchIndex);
        return Math.round(launch.frame()
                * (float) sourceUpdatesPerSecond / sourceFramesPerSecond);
    }

    public record Launch(int frame, String node, int sourceSlot) {
        public Launch {
            node = node != null ? node : "";
            if (frame < 0 || node.isBlank() || sourceSlot < 0) {
                throw new IllegalArgumentException("invalid split-missile launch");
            }
        }
    }
}
