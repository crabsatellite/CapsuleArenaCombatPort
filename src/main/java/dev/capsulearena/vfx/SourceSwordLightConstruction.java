package dev.capsulearena.vfx;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** original client 00666200 / BE3C50 / BEFAB0: width gate, literal tokens, model-node attachment. */
public final class SourceSwordLightConstruction {
    public static final int CONTROLLER_SLOT_COUNT = 10; // E08..E2C, inclusive.
    private SourceSwordLightConstruction() {}

    public static boolean enabled(int unsignedWidth) {
        if (unsignedWidth < 0 || unsignedWidth > 0xffff) throw new IllegalArgumentException("not a uint16 width");
        return (short) unsignedWidth > 0;
    }

    public static boolean enabled(float widthRaw) {
        return Float.isFinite(widthRaw) && widthRaw > 0.0f;
    }

    public static List<String> parseNodes(int unsignedWidth, String primaryNodes) {
        if (!enabled(unsignedWidth)) return List.of();
        return parseNodesUnchecked(primaryNodes);
    }

    public static List<String> parseNodes(float widthRaw, String primaryNodes) {
        if (!enabled(widthRaw)) return List.of();
        return parseNodesUnchecked(primaryNodes);
    }

    private static List<String> parseNodesUnchecked(String primaryNodes) {
        if (primaryNodes == null) throw new IllegalArgumentException("missing source node string");
        List<String> nodes = new ArrayList<>();
        // BE3C50 uses find_first_not_of/find_first_of with the literal L"\t;".
        // Spaces, case, source order and repeated occurrences must survive.
        for (String node : primaryNodes.split("[\t;]+")) if (!node.isEmpty()) nodes.add(node);
        return List.copyOf(nodes);
    }

    public static List<Candidate> resolve(int unsignedWidth, List<String> nodes,
                                           Predicate<String> modelHasExactNode) {
        if (!enabled(unsignedWidth)) return List.of();
        return resolveEnabled(nodes, modelHasExactNode);
    }

    public static List<Candidate> resolve(float widthRaw, List<String> nodes,
                                           Predicate<String> modelHasExactNode) {
        if (!enabled(widthRaw)) return List.of();
        return resolveEnabled(nodes, modelHasExactNode);
    }

    private static List<Candidate> resolveEnabled(List<String> nodes,
                                                  Predicate<String> modelHasExactNode) {
        if (nodes.size() > CONTROLLER_SLOT_COUNT) {
            throw new IllegalArgumentException("source sword-light list exceeds ten controller slots; needs reverse review");
        }
        List<Candidate> plan = new ArrayList<>();
        for (int i = 0; i < nodes.size(); i++) {
            String node = nodes.get(i);
            plan.add(new Candidate(i, node, modelHasExactNode.test(node)));
        }
        return List.copyOf(plan);
    }

    public record Candidate(int sourceSlot, String nodeName, boolean attachedToModel) {
        public String identity() { return sourceSlot + ":" + nodeName; }
    }
}
