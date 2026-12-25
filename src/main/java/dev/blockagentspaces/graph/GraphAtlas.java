package dev.blockagentspaces.graph;

import dev.blockagentspaces.model.Agent;
import dev.blockagentspaces.model.GraphEdge;
import dev.blockagentspaces.model.GraphNode;
import dev.blockagentspaces.service.WorldState;
import dev.blockagentspaces.team.TeamView;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The whole knowledge graph in the compact form the player's screen is sent. It goes once, and
 * again only when it changes, so searching, filtering and focusing all happen on the player's own
 * computer and stay instant however large the graph is.
 */
public final class GraphAtlas {
    public static final int MAX_LABEL = 96, MAX_TYPE = 32, MAX_ID = 128, MAX_FOCUS = 8;

    private GraphAtlas() { }

    public record Node(String id, String label, String type) { }
    /** Ends are positions in the node list, which keeps a large graph small on the wire. */
    public record Edge(int source, int target, String relationship) { }
    public record Atlas(List<Node> nodes, List<Edge> edges, int totalNodes, int totalEdges, long signature) {
        public static final Atlas EMPTY = new Atlas(List.of(), List.of(), 0, 0, 0L);
        /** True when the world holds more than could be sent; the screen says so. */
        public boolean truncated() { return totalNodes > nodes.size() || totalEdges > edges.size(); }
    }
    /** An agent as the graph needs it: what it is on, and whether that is live or only last known. */
    public record Worker(String id, String name, String state, String known, String taskId, List<String> focus) {
        public boolean live() { return known.equals("LIVE"); }
    }

    public static Atlas of(WorldState state) {
        List<GraphNode> all = List.copyOf(state.nodes());
        List<Node> nodes = new ArrayList<>(all.size());
        Map<String, Integer> position = new HashMap<>();
        for (GraphNode node : all) {
            // Ids are identities: one too long to send is left out rather than cut into another node's id.
            if (node.id().length() > MAX_ID) continue;
            position.put(node.id(), nodes.size());
            String label = node.attributes().getOrDefault("path", node.label());
            nodes.add(new Node(node.id(), clip(label.isBlank() ? node.label() : label, MAX_LABEL), clip(node.type().toLowerCase(), MAX_TYPE)));
        }
        List<Edge> edges = new ArrayList<>();
        for (GraphEdge edge : state.edges()) {
            Integer source = position.get(edge.sourceId()), target = position.get(edge.targetId());
            if (source != null && target != null && !source.equals(target)) edges.add(new Edge(source, target, clip(edge.relationship().toLowerCase(), MAX_TYPE)));
        }
        return new Atlas(List.copyOf(nodes), List.copyOf(edges), all.size(), state.edges().size(), signature(nodes, edges));
    }

    /** Changes whenever anything the screen would draw changes. */
    public static long signature(List<Node> nodes, List<Edge> edges) {
        long hash = 1125899906842597L;
        for (Node node : nodes) hash = 31 * hash + node.hashCode();
        for (Edge edge : edges) hash = 31 * hash + edge.hashCode();
        return hash == 0 ? 1 : hash;
    }

    public static List<Worker> workers(WorldState state, Instant now) {
        Map<String, Agent> agents = new HashMap<>();
        for (Agent agent : state.agents()) agents.put(agent.id(), agent);
        List<Worker> workers = new ArrayList<>();
        for (TeamView.Member member : TeamView.of(state, now).members()) {
            Agent agent = agents.get(member.id());
            if (agent == null || member.id().length() > MAX_ID) continue;
            List<String> focus = new ArrayList<>();
            for (String id : agent.graphFocus()) if (focus.size() < MAX_FOCUS && id.length() <= MAX_ID) focus.add(id);
            String task = agent.taskId().isBlank() ? agent.ticketId() : agent.taskId();
            workers.add(new Worker(member.id(), clip(member.name(), 64), member.state().name(), member.known().name(), task.length() <= MAX_ID ? task : "", List.copyOf(focus)));
        }
        return workers;
    }

    private static String clip(String value, int max) { return value.length() <= max ? value : value.substring(0, max - 1) + "…"; }
}
