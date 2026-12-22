package dev.blockagentspaces.graph;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GraphIndexTest {
    private static final List<GraphAtlas.Node> NODES = List.of(
        new GraphAtlas.Node("T-1", "Fix the login redirect", "ticket"),          // 0
        new GraphAtlas.Node("f:redirect", "src/auth/redirect.py", "file"),      // 1
        new GraphAtlas.Node("f:session", "src/auth/session.py", "file"),        // 2
        new GraphAtlas.Node("f:views", "src/web/views.py", "file"),             // 3
        new GraphAtlas.Node("f:app", "src/web/app.py", "file"),                 // 4
        new GraphAtlas.Node("d:auth", "src/auth/", "folder"),                   // 5
        new GraphAtlas.Node("f:readme", "README.md", "file"));                  // 6
    private static final List<GraphAtlas.Edge> EDGES = List.of(
        new GraphAtlas.Edge(0, 1, "touches"),
        new GraphAtlas.Edge(1, 2, "uses"),      // redirect uses session
        new GraphAtlas.Edge(3, 1, "uses"),      // views uses redirect
        new GraphAtlas.Edge(4, 3, "uses"),      // app uses views
        new GraphAtlas.Edge(1, 5, "in"),
        new GraphAtlas.Edge(2, 5, "in"));
    private static final GraphAtlas.Worker ADA = new GraphAtlas.Worker("ada", "Ada", "WORKING", "LIVE", "T-1", List.of());
    private static final GraphAtlas.Worker BO = new GraphAtlas.Worker("bo", "Bo", "WORKING", "LAST_KNOWN", "", List.of("f:app"));

    private static GraphIndex index() { return new GraphIndex(new GraphAtlas.Atlas(NODES, EDGES, NODES.size(), EDGES.size(), 1), List.of(ADA, BO)); }

    @Test void aFewLettersFindAFileAndTheBestMatchComesFirst() {
        GraphIndex index = index();
        assertEquals("src/auth/redirect.py", index.node(index.search("redir", 5).getFirst()).label());
        assertEquals(List.of("src/auth/session.py"), labels(index, index.search("auth sess", 5)), "every word must match");
        assertTrue(index.search("zzz", 5).isEmpty());
    }

    @Test void searchCanBeNarrowedToATypeOrAnArea() {
        GraphIndex index = index();
        assertEquals(List.of("Fix the login redirect"), labels(index, index.search("type:ticket", 5)));
        assertEquals(2, index.search("in:src/web", 5).size());
        assertEquals(List.of("src/auth/redirect.py"), labels(index, index.search("redirect type:file", 5)), "the ticket with the same word is filtered out");
    }

    @Test void whatATicketTouchesIsOneLookup() {
        GraphIndex index = index();
        assertEquals(List.of("src/auth/redirect.py"), labels(index, index.uses(0).stream().map(GraphIndex.Link::node).toList()));
    }

    @Test void whatDependsOnAFileCountsChainsButNotTheFolderItSitsIn() {
        GraphIndex index = index();
        GraphIndex.Reach session = index.dependents(2);
        assertEquals(1, session.direct(), "redirect uses session");
        assertEquals(4, session.total(), "and through it views, app and the ticket that touches redirect");
        assertEquals(0, index.dependents(5).total(), "sitting in a folder is not depending on it");
        assertEquals(1, index.dependencies(1).total(), "redirect depends only on session");
    }

    @Test void whoIsWorkingNearAFileIsSaidWithHowNearAndHowSure() {
        GraphIndex index = index();
        List<GraphIndex.Near> near = index.near(1, 2);
        assertEquals("Ada is one step away", near.get(0).words(), "her ticket touches this file");
        assertEquals("Bo was 2 steps away via src/web/views.py", near.get(1).words(), "last-known work is said in the past");
        assertEquals("Ada is working on this", index.near(0, 2).getFirst().words());
        assertTrue(index.near(6, 2).isEmpty(), "nobody is near the README");
    }

    @Test void theProjectIsSummarisedAsAFewAreasWithWhoIsInEach() {
        GraphIndex index = index();
        List<GraphIndex.Area> areas = index.areas();
        assertEquals("src/auth", areas.getFirst().key(), "largest first");
        assertEquals(3, areas.getFirst().size());
        assertEquals(List.of("(top level)", "src/auth", "src/web", "tickets"), areas.stream().map(GraphIndex.Area::key).sorted().toList());
        assertEquals(List.of(BO), areas.stream().filter(area -> area.key().equals("src/web")).findFirst().orElseThrow().workers());
    }

    @Test void twoThousandNodesAreIndexedAndSearchedQuickly() {
        List<GraphAtlas.Node> nodes = new ArrayList<>();
        List<GraphAtlas.Edge> edges = new ArrayList<>();
        for (int i = 0; i < 2000; i++) nodes.add(new GraphAtlas.Node("n" + i, "src/module" + i % 40 + "/Component" + i + ".java", "file"));
        for (int i = 1; i < 2000; i++) { edges.add(new GraphAtlas.Edge(i, i / 2, "uses")); edges.add(new GraphAtlas.Edge(i, (i * 7) % 2000, "uses")); }
        long start = System.nanoTime();
        GraphIndex index = new GraphIndex(new GraphAtlas.Atlas(nodes, edges, 2000, edges.size(), 1), List.of());
        for (int i = 0; i < 50; i++) { index.search("component1" + i, 30); index.dependents(i); index.near(i, 2); }
        long millis = (System.nanoTime() - start) / 1_000_000;
        assertEquals(40, index.areas().size());
        assertTrue(millis < 1500, "indexing and 150 questions took " + millis + " ms");
    }

    private static List<String> labels(GraphIndex index, List<Integer> nodes) { return nodes.stream().map(node -> index.node(node).label()).toList(); }
}
