package dev.blockagentspaces.graph;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StarMapTest {
    @Test void aNodeSitsBetweenWhatUsesItAndWhatItUses() {
        List<GraphAtlas.Node> nodes = List.of(node("ticket", "T-1", "ticket"), node("a", "src/auth/redirect.py", "file"), node("b", "src/auth/session.py", "file"),
            node("c", "src/web/views.py", "file"), node("d", "src/auth/", "folder"));
        List<GraphAtlas.Edge> edges = List.of(new GraphAtlas.Edge(0, 1, "touches"), new GraphAtlas.Edge(1, 2, "uses"), new GraphAtlas.Edge(3, 1, "uses"), new GraphAtlas.Edge(1, 4, "in"));
        StarMap.Around around = StarMap.around(index(nodes, edges, List.of()), 1, 8);
        assertEquals(List.of(0, 3), sorted(around.usedBy().shown()), "the ticket and views point at redirect");
        assertEquals(List.of(2), around.uses().shown());
        assertEquals(List.of(4), around.sits().shown(), "the folder is where it sits, not something it depends on");
        assertEquals(0, around.usedBy().hidden());
    }

    @Test void aBusyNodeShowsAFewAndSaysHowManyAreLeftOutWithAgentsFirst() {
        List<GraphAtlas.Node> nodes = new ArrayList<>();
        List<GraphAtlas.Edge> edges = new ArrayList<>();
        nodes.add(node("hub", "src/core/hub.py", "file"));
        for (int i = 1; i <= 40; i++) { nodes.add(node("f" + i, "src/x/file" + i + ".py", "file")); edges.add(new GraphAtlas.Edge(i, 0, "imports")); }
        GraphAtlas.Worker ada = new GraphAtlas.Worker("ada", "Ada", "WORKING", "LIVE", "", List.of("f33"));
        StarMap.Around around = StarMap.around(index(nodes, edges, List.of(ada)), 0, 8);
        assertEquals(8, around.usedBy().shown().size());
        assertEquals(32, around.usedBy().hidden());
        assertEquals(40, around.usedBy().total());
        assertEquals(33, around.usedBy().shown().getFirst(), "the file Ada is on is never among the hidden ones");
        assertEquals(around.usedBy().shown(), StarMap.around(index(nodes, edges, List.of(ada)), 0, 8).usedBy().shown(), "the same graph draws the same picture");
    }

    @Test void twoNodesThatUseEachOtherAreDrawnOnce() {
        List<GraphAtlas.Node> nodes = List.of(node("a", "a.py", "file"), node("b", "b.py", "file"));
        List<GraphAtlas.Edge> edges = List.of(new GraphAtlas.Edge(0, 1, "uses"), new GraphAtlas.Edge(1, 0, "uses"));
        StarMap.Around around = StarMap.around(index(nodes, edges, List.of()), 0, 8);
        assertEquals(1, around.usedBy().total() + around.uses().total());
    }

    @Test void areasAreJoinedByTheLinksThatCrossBetweenThemStrongestFirst() {
        List<GraphAtlas.Node> nodes = List.of(node("a1", "src/auth/a1.py", "file"), node("a2", "src/auth/a2.py", "file"), node("w1", "src/web/w1.py", "file"),
            node("w2", "src/web/w2.py", "file"), node("d1", "docs/d1.md", "file"));
        List<GraphAtlas.Edge> edges = List.of(new GraphAtlas.Edge(2, 0, "uses"), new GraphAtlas.Edge(3, 1, "uses"), new GraphAtlas.Edge(0, 3, "uses"),
            new GraphAtlas.Edge(4, 0, "mentions"), new GraphAtlas.Edge(0, 1, "uses"));
        GraphIndex index = index(nodes, edges, List.of());
        List<StarMap.Bridge> bridges = StarMap.bridges(index, 10);
        assertEquals(2, bridges.size(), "the link inside src/auth joins nothing");
        List<GraphIndex.Area> areas = index.areas();
        assertEquals(3, bridges.getFirst().links(), "auth and web, in either direction");
        assertEquals(List.of("src/auth", "src/web"), List.of(areas.get(bridges.getFirst().from()).key(), areas.get(bridges.getFirst().to()).key()).stream().sorted().toList());
        assertEquals(1, StarMap.bridges(index, 1).size());
    }

    private static GraphAtlas.Node node(String id, String label, String type) { return new GraphAtlas.Node(id, label, type); }
    private static GraphIndex index(List<GraphAtlas.Node> nodes, List<GraphAtlas.Edge> edges, List<GraphAtlas.Worker> workers) {
        return new GraphIndex(new GraphAtlas.Atlas(nodes, edges, nodes.size(), edges.size(), 1), workers);
    }
    private static List<Integer> sorted(List<Integer> values) { return values.stream().sorted().toList(); }
}
