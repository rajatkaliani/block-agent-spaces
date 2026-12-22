package dev.blockagentspaces.graph;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Chooses what a drawn map of the graph shows, so that it stays readable however large the graph is.
 *
 * Around one node: the things that use it on one side and the things it uses on the other, a handful each,
 * the ones with an agent on them first, with an honest count of what is left out.
 * Of the whole project: one star per area and the links that cross between areas.
 */
public final class StarMap {
    private StarMap() { }

    /** One side of a node's surroundings: the stars shown, and how many more there are. */
    public record Side(List<Integer> shown, int hidden) {
        public int total() { return shown.size() + hidden; }
    }

    /** A node with what uses it, what it uses, and what it sits inside. */
    public record Around(int focus, Side usedBy, Side uses, Side sits) { }

    /** Links between two areas, counted in both directions. */
    public record Bridge(int from, int to, int links) { }

    public static Around around(GraphIndex index, int focus, int perSide) {
        Set<Integer> usedBy = new LinkedHashSet<>(), uses = new LinkedHashSet<>(), sits = new LinkedHashSet<>();
        for (GraphIndex.Link link : index.usedBy(focus)) if (link.node() != focus) (GraphIndex.isContainment(link.relationship()) ? sits : usedBy).add(link.node());
        for (GraphIndex.Link link : index.uses(focus)) if (link.node() != focus) (GraphIndex.isContainment(link.relationship()) ? sits : uses).add(link.node());
        // A node that both uses this and is used by it is drawn once, on the side that depends on it.
        uses.removeAll(usedBy);
        sits.removeAll(usedBy);
        sits.removeAll(uses);
        return new Around(focus, side(index, usedBy, perSide), side(index, uses, perSide), side(index, sits, Math.min(perSide, 3)));
    }

    /** Agents first (that is who you are looking for), then the most connected, then by name so the picture is stable. */
    private static Side side(GraphIndex index, Set<Integer> nodes, int limit) {
        List<Integer> ordered = new ArrayList<>(nodes);
        ordered.sort(Comparator.comparingInt((Integer node) -> index.workersAt(node).isEmpty() ? 1 : 0)
            .thenComparingInt(node -> -(index.usedBy(node).size() + index.uses(node).size()))
            .thenComparing(node -> index.node(node).label()));
        int shown = Math.max(0, Math.min(limit, ordered.size()));
        return new Side(List.copyOf(ordered.subList(0, shown)), ordered.size() - shown);
    }

    /** The links that cross between areas, strongest first, at most the given number. Areas are numbered as in index.areas(). */
    public static List<Bridge> bridges(GraphIndex index, int limit) {
        List<GraphIndex.Area> areas = index.areas();
        Map<String, Integer> number = new HashMap<>();
        for (int i = 0; i < areas.size(); i++) number.put(areas.get(i).key(), i);
        Map<Long, Integer> counts = new HashMap<>();
        for (GraphAtlas.Edge edge : index.atlas().edges()) {
            if (GraphIndex.isContainment(edge.relationship())) continue;
            Integer a = number.get(index.areaOf(edge.source())), b = number.get(index.areaOf(edge.target()));
            if (a == null || b == null || a.equals(b)) continue;
            counts.merge(((long) Math.min(a, b) << 32) | Math.max(a, b), 1, Integer::sum);
        }
        List<Bridge> bridges = new ArrayList<>();
        counts.forEach((key, links) -> bridges.add(new Bridge((int) (key >> 32), (int) (long) key, links)));
        bridges.sort(Comparator.comparingInt((Bridge bridge) -> -bridge.links()).thenComparingInt(Bridge::from).thenComparingInt(Bridge::to));
        return bridges.size() > limit ? List.copyOf(bridges.subList(0, limit)) : bridges;
    }
}
