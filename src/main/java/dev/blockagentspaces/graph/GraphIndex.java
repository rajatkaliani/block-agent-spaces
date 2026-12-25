package dev.blockagentspaces.graph;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Answers the questions the knowledge graph is for, over a graph of any size: find a thing by a few
 * typed letters, see what it uses and what depends on it, see who is working near it, and see the
 * project as a handful of areas instead of hundreds of dots. Built once per graph; every answer is
 * then a lookup or a short walk, so the screen stays quick with thousands of nodes.
 */
public final class GraphIndex {
    /** Links that say where something sits, not what needs it. They are never counted as dependence. */
    private static final Set<String> CONTAINMENT = Set.of("in", "contains", "parent", "child_of");
    private static final int WALK_LIMIT = 2000;

    public record Link(int node, String relationship) { }
    /** An area of the project: a folder two levels deep, or all the tickets, or all nodes of one other type. */
    public record Area(String key, List<Integer> nodes, Map<String, Integer> byType, List<GraphAtlas.Worker> workers) {
        public int size() { return nodes.size(); }
    }
    /** An agent and how far its work is from a node: 0 is the node itself. {@code via} names the node in between. */
    public record Near(GraphAtlas.Worker worker, int steps, String via) {
        public String words() {
            String verb = worker.live() ? "is" : "was";
            return switch (steps) {
                // "On this" and not "working on this": the agent may be blocked or finished, and its state is said beside it.
                case 0 -> worker.name() + " " + verb + " on this";
                case 1 -> worker.name() + " " + verb + " one step away";
                default -> worker.name() + " " + verb + " " + steps + " steps away" + (via.isEmpty() ? "" : " via " + via);
            };
        }
    }
    public record Reach(int direct, int total, boolean capped) { }

    private final GraphAtlas.Atlas atlas;
    private final List<GraphAtlas.Worker> workers;
    private final List<List<Link>> outgoing = new ArrayList<>(), incoming = new ArrayList<>();
    private final Map<String, Integer> position = new HashMap<>();
    private final String[] lowered, area;
    private final Map<String, Area> areas = new LinkedHashMap<>();
    private final Map<Integer, List<GraphAtlas.Worker>> workersAt = new HashMap<>();
    private final Map<String, Integer> typeCounts = new TreeMap<>();

    public GraphIndex(GraphAtlas.Atlas atlas, List<GraphAtlas.Worker> workers) {
        this.atlas = atlas;
        this.workers = List.copyOf(workers);
        int count = atlas.nodes().size();
        lowered = new String[count];
        area = new String[count];
        for (int i = 0; i < count; i++) {
            GraphAtlas.Node node = atlas.nodes().get(i);
            position.put(node.id(), i);
            lowered[i] = (node.label() + " " + node.id()).toLowerCase(Locale.ROOT);
            area[i] = areaOf(node);
            outgoing.add(new ArrayList<>());
            incoming.add(new ArrayList<>());
            typeCounts.merge(node.type(), 1, Integer::sum);
        }
        for (GraphAtlas.Edge edge : atlas.edges()) {
            if (edge.source() < 0 || edge.source() >= count || edge.target() < 0 || edge.target() >= count) continue;
            outgoing.get(edge.source()).add(new Link(edge.target(), edge.relationship()));
            incoming.get(edge.target()).add(new Link(edge.source(), edge.relationship()));
        }
        Comparator<Link> order = Comparator.comparing(Link::relationship).thenComparing(link -> atlas.nodes().get(link.node()).label());
        outgoing.forEach(links -> links.sort(order));
        incoming.forEach(links -> links.sort(order));
        for (GraphAtlas.Worker worker : workers) {
            List<String> on = new ArrayList<>(worker.focus());
            if (!worker.taskId().isBlank()) on.add(worker.taskId());
            for (String id : on) {
                Integer at = position.get(id);
                if (at != null && !workersAt.computeIfAbsent(at, ignored -> new ArrayList<>()).contains(worker)) workersAt.get(at).add(worker);
            }
        }
        Map<String, List<Integer>> members = new TreeMap<>();
        for (int i = 0; i < count; i++) members.computeIfAbsent(area[i], ignored -> new ArrayList<>()).add(i);
        members.entrySet().stream().sorted(Comparator.<Map.Entry<String, List<Integer>>>comparingInt(entry -> -entry.getValue().size()).thenComparing(Map.Entry::getKey)).forEach(entry -> {
            Map<String, Integer> byType = new TreeMap<>();
            List<GraphAtlas.Worker> here = new ArrayList<>();
            for (int node : entry.getValue()) {
                byType.merge(atlas.nodes().get(node).type(), 1, Integer::sum);
                for (GraphAtlas.Worker worker : workersAt.getOrDefault(node, List.of())) if (!here.contains(worker)) here.add(worker);
            }
            areas.put(entry.getKey(), new Area(entry.getKey(), List.copyOf(entry.getValue()), byType, List.copyOf(here)));
        });
    }

    /** Files and folders belong to their folder, two levels deep; tickets together; anything else by its type. */
    static String areaOf(GraphAtlas.Node node) {
        String type = node.type();
        if (type.equals("ticket") || type.equals("task")) return "tickets";
        String path = node.label().replace('\\', '/');
        boolean pathLike = type.equals("file") || type.equals("folder") || path.contains("/");
        if (!pathLike) return type + "s";
        String[] parts = path.replaceAll("/+$", "").split("/");
        int folders = type.equals("folder") ? parts.length : parts.length - 1;
        if (folders <= 0) return "(top level)";
        return folders == 1 ? parts[0] : parts[0] + "/" + parts[1];
    }

    /** True for a link that says where something sits (a file in a folder), which is not dependence. */
    public static boolean isContainment(String relationship) { return CONTAINMENT.contains(relationship); }
    public GraphAtlas.Atlas atlas() { return atlas; }
    public int size() { return atlas.nodes().size(); }
    public GraphAtlas.Node node(int index) { return atlas.nodes().get(index); }
    public int indexOf(String id) { return position.getOrDefault(id, -1); }
    public List<Link> uses(int node) { return outgoing.get(node); }
    public List<Link> usedBy(int node) { return incoming.get(node); }
    public String areaOf(int node) { return area[node]; }
    public List<Area> areas() { return List.copyOf(areas.values()); }
    public Map<String, Integer> typeCounts() { return typeCounts; }
    public List<GraphAtlas.Worker> workers() { return workers; }
    public List<GraphAtlas.Worker> workersAt(int node) { return workersAt.getOrDefault(node, List.of()); }

    /**
     * Finds nodes by typed words. Every word must appear in the label or id. {@code type:file} keeps
     * one type and {@code in:src/auth} one area. The best matches come first: a name that is the
     * query, then one that starts with it, then one where a path part starts with it.
     */
    public List<Integer> search(String query, int limit) {
        List<String> words = new ArrayList<>();
        String type = null, within = null;
        for (String word : query.toLowerCase(Locale.ROOT).trim().split("\\s+")) {
            if (word.isEmpty()) continue;
            if (word.startsWith("type:")) type = word.substring(5);
            else if (word.startsWith("in:")) within = word.substring(3);
            else words.add(word);
        }
        record Hit(int node, int rank, int length) { }
        List<Hit> hits = new ArrayList<>();
        for (int i = 0; i < lowered.length; i++) {
            if (type != null && !type.isEmpty() && !node(i).type().startsWith(type)) continue;
            if (within != null && !within.isEmpty() && !area[i].toLowerCase(Locale.ROOT).startsWith(within)) continue;
            int rank = 0;
            boolean all = true;
            String label = node(i).label().toLowerCase(Locale.ROOT);
            String name = label.substring(label.lastIndexOf('/') + 1);
            for (String word : words) {
                if (!lowered[i].contains(word)) { all = false; break; }
                rank += name.equals(word) || name.startsWith(word + ".") ? 0 : name.startsWith(word) ? 1 : startsAPart(label, word) ? 2 : name.contains(word) ? 3 : 4;
            }
            if (all) hits.add(new Hit(i, rank - Math.min(2, workersAt(i).size()), label.length()));
        }
        hits.sort(Comparator.comparingInt(Hit::rank).thenComparingInt(Hit::length).thenComparing(hit -> node(hit.node()).label()));
        return hits.stream().limit(limit).map(Hit::node).toList();
    }

    public int matches(String query) { return search(query, Integer.MAX_VALUE).size(); }

    private static boolean startsAPart(String label, String word) {
        int at = label.indexOf(word);
        while (at >= 0) {
            if (at == 0 || "/._- ".indexOf(label.charAt(at - 1)) >= 0) return true;
            at = label.indexOf(word, at + 1);
        }
        return false;
    }

    /** How much depends on a node: directly, and in total through chains of dependence. Containment does not count. */
    public Reach dependents(int node) { return reach(node, incoming); }

    /** How much a node depends on, directly and in total. */
    public Reach dependencies(int node) { return reach(node, outgoing); }

    private Reach reach(int start, List<List<Link>> links) {
        int direct = (int) links.get(start).stream().filter(link -> !CONTAINMENT.contains(link.relationship())).map(Link::node).distinct().count();
        boolean[] seen = new boolean[size()];
        seen[start] = true;
        ArrayDeque<Integer> queue = new ArrayDeque<>(List.of(start));
        int total = 0;
        while (!queue.isEmpty()) {
            if (total >= WALK_LIMIT) return new Reach(direct, total, true);
            for (Link link : links.get(queue.removeFirst())) {
                if (CONTAINMENT.contains(link.relationship()) || seen[link.node()]) continue;
                seen[link.node()] = true;
                total++;
                queue.addLast(link.node());
            }
        }
        return new Reach(direct, total, false);
    }

    /** A path's last part, which is what fits on one line. */
    public static String shortName(String label) {
        String trimmed = label.replaceAll("/+$", "");
        return trimmed.substring(trimmed.lastIndexOf('/') + 1);
    }

    /** Agents whose work is on this node or within {@code maxSteps} links of it, nearest first. */
    public List<Near> near(int start, int maxSteps) {
        Map<String, Near> found = new LinkedHashMap<>();
        int[] steps = new int[size()], via = new int[size()];
        java.util.Arrays.fill(steps, -1);
        steps[start] = 0;
        via[start] = -1;
        ArrayDeque<Integer> queue = new ArrayDeque<>(List.of(start));
        int walked = 0;
        while (!queue.isEmpty() && walked++ < WALK_LIMIT) {
            int at = queue.removeFirst();
            for (GraphAtlas.Worker worker : workersAt(at))
                found.putIfAbsent(worker.id(), new Near(worker, steps[at], steps[at] >= 2 && via[at] >= 0 ? shortName(node(via[at]).label()) : ""));
            if (steps[at] >= maxSteps) continue;
            for (List<Link> links : List.of(outgoing.get(at), incoming.get(at))) for (Link link : links) {
                if (steps[link.node()] >= 0) continue;
                steps[link.node()] = steps[at] + 1;
                via[link.node()] = at == start ? -1 : at;
                queue.addLast(link.node());
            }
        }
        return found.values().stream().sorted(Comparator.comparingInt(Near::steps).thenComparing(near -> near.worker().name())).toList();
    }
}
