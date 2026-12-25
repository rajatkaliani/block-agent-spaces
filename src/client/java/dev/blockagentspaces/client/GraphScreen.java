package dev.blockagentspaces.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.blockagentspaces.graph.GraphAtlas;
import dev.blockagentspaces.graph.GraphIndex;
import dev.blockagentspaces.network.GraphPayloads;
import dev.blockagentspaces.team.Looks;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * The knowledge graph as something to ask questions of. Typing searches every node at once; the
 * left side lists areas of the project or the matches, and the right side answers, for whatever is
 * highlighted: which agents are near it, what uses it, and what it uses. Everything is a
 * list, so nothing overlaps or runs off the screen however large the graph is.
 */
final class GraphScreen extends UiScreen {
    private final LinkRow links = new LinkRow();
    private final StarChart chart = new StarChart();
    /** How much of the right side the drawn map takes: 1 is about half, 2 most of it, 0 none. Ctrl+M changes it. */
    private static int mapSize = 1;
    private final Ui.Glide leftGlide = new Ui.Glide(), rightGlide = new Ui.Glide();
    private static final int ROW = 13, TOP = 46, MARGIN = 8, MAX_RESULTS = 200, MAX_LINKS = 150;
    private static GraphScreen active;

    private enum Kind { HEADER, TEXT, NODE, AGENT }
    private record Row(Kind kind, String text, String note, int node, String agentId, int colour) {
        boolean selectable() { return kind == Kind.NODE || kind == Kind.AGENT; }
    }
    private record Chip(String type, String label, int x, int w) { }

    private final Screen parent;
    private GraphIndex index;
    private String status;
    private String pendingSelection;
    private EditBox search;
    private String typeFilter = "";
    private String cachedQuery;
    private List<Integer> results = List.of();
    private int matchCount, cursor, leftScroll;
    /** The node the right side is about, or -1 when it is about an area or nothing. */
    private int focus = -1;
    private boolean inDetail;
    private int detailCursor, detailScroll;
    private List<Row> rows = List.of();
    private final ArrayDeque<String> history = new ArrayDeque<>();
    private int refreshTicks;

    GraphScreen(GraphPayloads.Open graph, Screen parent) {
        super(Component.literal("Knowledge graph"));
        this.parent = parent;
        index = new GraphIndex(graph.atlas(), graph.workers());
        status = graph.status();
        pendingSelection = graph.selected();
    }

    @Override protected void init() {
        String typed = search == null ? "" : search.getValue();
        search = Ui.field(font, MARGIN, 22, width - MARGIN * 2, 18, "Type to search. Try a file name, a ticket, type:file or in:src/auth");
        search.setMaxLength(80);
        search.setValue(typed);
        search.setResponder(value -> { inDetail = false; refreshResults(true); });
        addRenderableWidget(search);
        setInitialFocus(search);
        if (cachedQuery == null) refreshResults(true);
        if (pendingSelection != null) {
            int node = index.indexOf(pendingSelection);
            pendingSelection = null;
            if (node >= 0) show(node, false);
        }
    }

    // ---- what is shown ----

    private String query() { return (typeFilter.isEmpty() ? "" : "type:" + typeFilter + " ") + (search == null ? "" : search.getValue()); }
    private boolean browsing() { return query().isBlank(); }
    private int leftSize() { return browsing() ? index.areas().size() : results.size(); }

    private void refreshResults(boolean reset) {
        cachedQuery = query();
        if (browsing()) { results = List.of(); matchCount = 0; }
        else {
            List<Integer> all = index.search(cachedQuery, Integer.MAX_VALUE);
            matchCount = all.size();
            results = all.size() > MAX_RESULTS ? all.subList(0, MAX_RESULTS) : all;
        }
        if (reset) { cursor = 0; leftScroll = 0; }
        cursor = Math.max(0, Math.min(cursor, leftSize() - 1));
        if (!inDetail) follow();
    }

    /** Makes the right side answer for whatever is highlighted on the left. */
    private void follow() {
        detailCursor = -1;
        detailScroll = 0;
        if (index.size() == 0) {
            focus = -1;
            rows = List.of(text("The graph is empty.", Ui.TEXT), text("It fills in when the runner maps your repo,", Ui.DIM), text("or when a tool posts nodes to the bridge.", Ui.DIM));
        } else if (leftSize() == 0) {
            focus = -1;
            rows = List.of(text("Nothing matches \"" + query().trim() + "\".", Ui.TEXT), text("Every word must be in the name or id.", Ui.DIM));
        } else if (browsing()) {
            focus = -1;
            rows = areaRows(index.areas().get(cursor));
        } else {
            focus = results.get(cursor);
            rows = nodeRows(focus);
        }
    }

    /** Moves the right side to a node reached through a link, remembering where we came from. */
    private void show(int node, boolean remember) {
        if (remember && focus >= 0) {
            history.push(index.node(focus).id());
            if (history.size() > 50) history.removeLast();
        }
        focus = node;
        rows = nodeRows(node);
        inDetail = true;
        detailScroll = 0;
        detailCursor = firstSelectable();
    }

    private int firstSelectable() {
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).selectable()) return i;
        return -1;
    }

    private static Row header(String words) { return new Row(Kind.HEADER, words, "", -1, "", Ui.BRASS); }
    private static Row text(String words, int colour) { return new Row(Kind.TEXT, words, "", -1, "", colour); }
    private Row nodeRow(int node, String note) { return new Row(Kind.NODE, index.node(node).label(), note, node, "", Ui.TEXT); }
    private static Row agentRow(GraphAtlas.Worker worker, String words) {
        String sure = worker.live() ? worker.state().toLowerCase() : "last known " + worker.state().toLowerCase();
        return new Row(Kind.AGENT, words, sure, -1, worker.id(), worker.live() ? Ui.stateColour(worker.state()) : Ui.STONE);
    }

    private List<Row> nodeRows(int node) {
        List<Row> out = new ArrayList<>();
        out.add(header("WHO IS NEAR"));
        List<GraphIndex.Near> near = index.near(node, 3);
        if (near.isEmpty()) out.add(text("No agent's work is within three links of this.", Ui.DIM));
        for (GraphIndex.Near one : near) out.add(agentRow(one.worker(), one.words()));
        List<GraphIndex.Link> needs = new ArrayList<>(), used = new ArrayList<>(), sits = new ArrayList<>();
        for (GraphIndex.Link link : index.usedBy(node)) (GraphIndex.isContainment(link.relationship()) ? sits : needs).add(link);
        for (GraphIndex.Link link : index.uses(node)) (GraphIndex.isContainment(link.relationship()) ? sits : used).add(link);
        out.add(header("WHAT USES THIS · " + reachWords(index.dependents(node))));
        if (needs.isEmpty()) out.add(text("No recorded link points here.", Ui.DIM));
        links(out, needs);
        out.add(header("WHAT THIS USES · " + reachWords(index.dependencies(node))));
        if (used.isEmpty()) out.add(text("No recorded link leaves here.", Ui.DIM));
        links(out, used);
        if (!sits.isEmpty()) { out.add(header("WHERE IT SITS")); links(out, sits); }
        return out;
    }

    private void links(List<Row> out, List<GraphIndex.Link> links) {
        for (int i = 0; i < Math.min(MAX_LINKS, links.size()); i++) out.add(nodeRow(links.get(i).node(), links.get(i).relationship().replace('_', ' ')));
        if (links.size() > MAX_LINKS) out.add(text("and " + (links.size() - MAX_LINKS) + " more. Search to narrow them down.", Ui.DIM));
    }

    private static String reachWords(GraphIndex.Reach reach) {
        if (reach.total() == 0) return "nothing";
        String words = reach.direct() + " directly";
        if (reach.total() > reach.direct()) words += ", " + reach.total() + (reach.capped() ? "+" : "") + " in all";
        return words;
    }

    private List<Row> areaRows(GraphIndex.Area area) {
        List<Row> out = new ArrayList<>();
        StringBuilder kinds = new StringBuilder();
        for (Map.Entry<String, Integer> entry : area.byType().entrySet()) kinds.append(kinds.isEmpty() ? "" : ", ").append(entry.getValue()).append(' ').append(entry.getKey());
        out.add(header(area.key().toUpperCase() + " · " + area.size() + (area.size() == 1 ? " NODE" : " NODES")));
        out.add(text(kinds.toString(), Ui.DIM));
        out.add(header("AGENTS HERE"));
        if (area.workers().isEmpty()) out.add(text("No agent's work is in this area.", Ui.DIM));
        for (GraphAtlas.Worker worker : area.workers()) out.add(agentRow(worker, worker.name() + (worker.live() ? " is here" : " was here")));
        out.add(header("MOST DEPENDED ON"));
        area.nodes().stream().sorted(Comparator.comparingInt((Integer node) -> -index.usedBy(node).size()).thenComparing(node -> index.node(node).label())).limit(12)
            .forEach(node -> out.add(nodeRow(node, index.usedBy(node).size() + " point here")));
        return out;
    }

    // ---- layout ----

    private int leftW() { return Math.max(140, Math.min(320, (width - MARGIN * 3) * 42 / 100)); }
    private int rightX() { return MARGIN * 2 + leftW(); }
    private int rightW() { return width - rightX() - MARGIN; }
    private int bottom() { return height - 20; }
    private int leftRows() { return Math.max(1, (bottom() - TOP - 16) / ROW); }
    private boolean mapShown() { return mapSize > 0 && index.size() > 0 && (focus >= 0 || browsing() && leftSize() > 0); }
    private int mapTop() { return TOP + (focus >= 0 ? 19 : 5); }
    private int mapHeight() {
        if (!mapShown()) return 0;
        int room = bottom() - mapTop() - 8;
        return Math.max(54, Math.min(mapSize == 2 ? room - 3 * ROW : 190, room * (mapSize == 2 ? 82 : 60) / 100));
    }
    private int detailTop() { return mapTop() + (mapShown() ? mapHeight() + 6 : focus >= 0 ? 4 : 0); }
    private int detailRows() { return Math.max(1, (bottom() - detailTop() - 4) / ROW); }

    private String counts() {
        GraphAtlas.Atlas atlas = index.atlas();
        return atlas.truncated() ? "showing " + atlas.nodes().size() + " of " + atlas.totalNodes() + " nodes, " + atlas.edges().size() + " of " + atlas.totalEdges() + " links"
            : atlas.nodes().size() + " nodes, " + atlas.edges().size() + " links";
    }
    private int chipsLeft() { return MARGIN + Ui.width(font, "KNOWLEDGE GRAPH") + 8 + Ui.width(font, counts()) + 12; }

    private List<Chip> chips() {
        List<Chip> chips = new ArrayList<>();
        int x = chipsLeft();
        String all = "all " + index.size();
        chips.add(new Chip("", all, x, Ui.width(font, all) + 8));
        x += Ui.width(font, all) + 12;
        for (Map.Entry<String, Integer> entry : index.typeCounts().entrySet()) {
            String label = entry.getKey() + " " + entry.getValue();
            int w = Ui.width(font, label) + 8;
            if (x + w > width - MARGIN - 40) break;
            chips.add(new Chip(entry.getKey(), label, x, w));
            x += w + 4;
        }
        return chips;
    }

    static int typeColour(String type) {
        return switch (type) {
            case "file" -> Ui.TEAL;
            case "ticket", "task" -> Ui.AMBER;
            case "class", "module" -> Ui.VIOLET;
            case "function", "method" -> Ui.GREEN;
            default -> Ui.DIM;
        };
    }

    // ---- drawing ----

    @Override protected int backdrop() { return Ui.NIGHT; }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        arrive(g);
        Ui.fieldBack(g, search);
        super.extractRenderState(g, mx, my, delta);
        GraphAtlas.Atlas atlas = index.atlas();
        Ui.text(g, font, "KNOWLEDGE GRAPH", MARGIN, 8, Ui.BRASS);
        String counts = counts();
        int afterTitle = MARGIN + Ui.width(font, "KNOWLEDGE GRAPH") + 8;
        Ui.text(g, font, counts, afterTitle, 8, atlas.truncated() ? Ui.ALERT : Ui.DIM);
        List<Chip> chips = chips();
        int afterChips = chips.isEmpty() ? chipsLeft() : chips.getLast().x() + chips.getLast().w() + 8;
        String state = Ui.clip(font, status, Math.max(20, width - afterChips - MARGIN));
        Ui.text(g, font, state, width - MARGIN - Ui.width(font, state), 8, Ui.DIM);

        for (Chip chip : chips) {
            boolean on = chip.type().equals(typeFilter);
            boolean over = mx >= chip.x() && mx < chip.x() + chip.w() && my >= 5 && my < 18;
            Ui.card(g, chip.x(), 5, chip.w(), 13, on ? 0x38FFFFFF : over ? 0x24FFFFFF : Ui.SURFACE);
            if (on) Ui.frame(g, chip.x(), 5, chip.w(), 13, Ui.BRASS);
            Ui.text(g, font, chip.label(), chip.x() + 6, 8, on ? Ui.TEXT : chip.type().isEmpty() ? Ui.DIM : typeColour(chip.type()));
        }
        drawLeft(g, mx, my);
        drawRight(g, mx, my);

        int x = MARGIN, y = height - 13;
        String[][] keys = {{"↑↓", "Move"}, {"Enter", inDetail ? "Go there" : browsing() ? "Look inside" : "Step in"}, {"Tab", "Switch side"}, {"Backspace", "Back"}, {"Ctrl+T", "Type"}, {"Ctrl+M", "Map size"}, {"Ctrl+O", "Open"}, {"Esc", "Close"}};
        for (String[] key : keys) {
            if (x + Ui.width(font, key[0]) + Ui.width(font, key[1]) + 17 > width - MARGIN) break;
            x = Ui.key(g, font, key[0], key[1], x, y);
        }
        settle(g);
    }

    private void drawLeft(GuiGraphicsExtractor g, int mx, int my) {
        int x = MARGIN, w = leftW();
        Ui.panel(g, x, TOP, w, bottom() - TOP);
        String title = browsing() ? "AREAS OF THE PROJECT" : matchCount + (matchCount == 1 ? " MATCH" : " MATCHES") + (matchCount > results.size() ? ", FIRST " + results.size() : "");
        Ui.text(g, font, title, x + 8, TOP + 5, inDetail ? Ui.BRASS_DIM : Ui.BRASS);
        int size = leftSize(), visible = leftRows();
        leftScroll = Math.max(0, Math.min(leftScroll, Math.max(0, size - visible)));
        int largest = browsing() && size > 0 ? index.areas().get(0).size() : 1;
        if (size > 0 && cursor >= leftScroll && cursor < leftScroll + visible) {
            // The side you are on has the bright highlight; the other keeps a quiet one so you can see where you were.
            float hy = leftGlide.to(TOP + 16 + (cursor - leftScroll) * ROW - 3);
            Ui.card(g, x + 3, hy, w - 6, ROW, inDetail ? Ui.SURFACE : Ui.PANEL_LIGHT);
            if (!inDetail) Ui.mark(g, x + 4, hy + 2, ROW - 4, Ui.BRASS);
        }
        for (int i = leftScroll; i < Math.min(size, leftScroll + visible); i++) {
            int y = TOP + 16 + (i - leftScroll) * ROW;
            boolean chosen = i == cursor;
            if (!chosen && mx >= x && mx < x + w && my >= y - 3 && my < y + ROW - 3) Ui.card(g, x + 3, y - 3, w - 6, ROW, Ui.SURFACE);
            if (browsing()) {
                GraphIndex.Area area = index.areas().get(i);
                String right = (area.workers().isEmpty() ? "" : Looks.icon("WORKING") + area.workers().size() + "  ") + area.size();
                int rightW = Ui.width(font, right);
                // How big the area is, as a faint bar behind its count: readable as a number, comparable as a length.
                int bar = Math.max(2, 28 * area.size() / Math.max(1, largest));
                g.fill(x + w - 62 - bar, y + 3, x + w - 62, y + 5, Ui.alpha(Ui.BRASS, 0.45f));
                Ui.text(g, font, Ui.clip(font, area.key(), w - 62 - 28 - 14), x + 11, y, Ui.TEXT);
                Ui.text(g, font, right, x + w - 9 - rightW, y, area.workers().isEmpty() ? Ui.DIM : Ui.AMBER);
            } else nodeLine(g, results.get(i), "", x + 11, y, w - 20);
        }
        if (size > leftScroll + visible) more(g, size - leftScroll - visible, x + w - 5, bottom() - 10);
    }

    /** One node on one line: its type in words, its name, where it lives, and anyone working on it. */
    private void nodeLine(GuiGraphicsExtractor g, int node, String note, int x, int y, int w) {
        GraphAtlas.Node item = index.node(node);
        String tag = item.type().isEmpty() ? "node" : item.type();
        Ui.text(g, font, tag, x, y, typeColour(item.type()));
        int at = x + Math.max(30, Ui.width(font, tag) + 5);
        List<GraphAtlas.Worker> here = index.workersAt(node);
        String right = here.isEmpty() ? note : Looks.icon(here.get(0).live() ? here.get(0).state() : "UNKNOWN") + " " + here.get(0).name() + (here.size() > 1 ? " +" + (here.size() - 1) : "");
        int rightW = right.isEmpty() ? 0 : Math.min(Ui.width(font, right), w / 3) + 6;
        if (!right.isEmpty()) {
            String clipped = Ui.clip(font, right, rightW - 6);
            Ui.text(g, font, clipped, x + w - Ui.width(font, clipped), y, here.isEmpty() ? Ui.FAINT : here.get(0).live() ? Ui.stateColour(here.get(0).state()) : Ui.STONE);
        }
        String label = item.label();
        int slash = label.lastIndexOf('/');
        String name = slash >= 0 && slash < label.length() - 1 ? label.substring(slash + 1) : label, folder = slash > 0 ? label.substring(0, slash) : "";
        int room = x + w - rightW - at;
        String shown = Ui.clip(font, name, room);
        Ui.text(g, font, shown, at, y, Ui.TEXT);
        int left = room - Ui.width(font, shown) - 6;
        if (!folder.isEmpty() && left > 24) Ui.text(g, font, Ui.clip(font, folder, left), at + Ui.width(font, shown) + 6, y, Ui.FAINT);
    }

    private void more(GuiGraphicsExtractor g, int count, int rightEdge, int y) {
        String words = "↓ " + count + " more";
        int w = Ui.width(font, words);
        Ui.card(g, rightEdge - w - 8, y - 3, w + 10, 13, 0xF01B2233);
        Ui.text(g, font, words, rightEdge - w - 3, y, Ui.BRASS);
    }

    private void drawRight(GuiGraphicsExtractor g, int mx, int my) {
        int x = rightX(), w = rightW();
        Ui.panel(g, x, TOP, w, bottom() - TOP);
        if (focus >= 0) {
            GraphAtlas.Node node = index.node(focus);
            String kind = (node.type().isEmpty() ? "node" : node.type()).toUpperCase();
            Ui.text(g, font, kind, x + 7, TOP + 6, typeColour(node.type()));
            String back = history.isEmpty() ? "" : "← " + history.size() + " back";
            Ui.text(g, font, back, x + w - 7 - Ui.width(font, back), TOP + 6, Ui.FAINT);
            // A file opens in the editor and a ticket's address in the browser, when there is something real to open.
            links.set(node.label() + "  " + node.id(), "");
            int nameX = x + 13 + Ui.width(font, kind), nameRoom = x + w - 14 - Ui.width(font, back) - nameX;
            if (links.onlyFile()) links.draw(g, font, nameX - 2, TOP + 3, nameRoom, mx, my);
            else {
                String name = Ui.clip(font, node.label(), nameRoom - (links.isEmpty() ? 0 : 90));
                Ui.text(g, font, name, nameX, TOP + 6, Ui.TEXT);
                links.draw(g, font, nameX + 6 + Ui.width(font, name), TOP + 3, nameRoom - 6 - Ui.width(font, name), mx, my);
            }
        }
        if (mapShown()) {
            int mapY = mapTop(), mapH = mapHeight();
            Ui.card(g, x + 4, mapY, w - 8, mapH, 0x30000000);
            // The row chosen in the list below and its star light up together.
            int marked = inDetail && detailCursor >= 0 && detailCursor < rows.size() && rows.get(detailCursor).kind() == Kind.NODE ? rows.get(detailCursor).node() : -1;
            g.enableScissor(x + 4, mapY, x + w - 4, mapY + mapH);
            if (focus >= 0) chart.drawAround(g, font, index, focus, marked, x + 4, mapY, w - 8, mapH, mx, my);
            else chart.drawProject(g, font, index, cursor, x + 4, mapY, w - 8, mapH, mx, my);
            g.disableScissor();
        }
        int top = detailTop(), visible = detailRows();
        detailScroll = Math.max(0, Math.min(detailScroll, Math.max(0, rows.size() - visible)));
        if (inDetail && detailCursor >= detailScroll && detailCursor < detailScroll + visible) {
            float hy = rightGlide.to(top + (detailCursor - detailScroll) * ROW - 3);
            Ui.card(g, x + 3, hy, w - 6, ROW, Ui.PANEL_LIGHT);
            Ui.mark(g, x + 4, hy + 2, ROW - 4, Ui.BRASS);
        } else rightGlide.jump();
        for (int i = detailScroll; i < Math.min(rows.size(), detailScroll + visible); i++) {
            Row row = rows.get(i);
            int y = top + (i - detailScroll) * ROW;
            boolean chosen = inDetail && i == detailCursor;
            if (!chosen && row.selectable() && mx >= x && mx < x + w && my >= y - 3 && my < y + ROW - 3) Ui.card(g, x + 3, y - 3, w - 6, ROW, Ui.SURFACE);
            switch (row.kind()) {
                case HEADER -> { Ui.text(g, font, Ui.clip(font, row.text(), w - 12), x + 6, y, Ui.BRASS); g.fill(x + 8 + Ui.width(font, Ui.clip(font, row.text(), w - 12)), y + 4, x + w - 6, y + 5, Ui.EDGE); }
                case TEXT -> Ui.text(g, font, Ui.clip(font, row.text(), w - 16), x + 10, y, row.colour());
                case NODE -> nodeLine(g, row.node(), row.note(), x + 10, y, w - 16);
                case AGENT -> {
                    GraphAtlas.Worker worker = index.workers().stream().filter(one -> one.id().equals(row.agentId())).findFirst().orElse(null);
                    String icon = Looks.icon(worker != null && worker.live() ? worker.state() : "UNKNOWN");
                    Ui.text(g, font, icon, x + 10, y, row.colour());
                    int noteW = Ui.width(font, row.note());
                    int textX = x + 22 + Ui.badge(g, font, row.agentId(), x + 22, y);
                    Ui.text(g, font, Ui.clip(font, row.text(), x + w - 12 - noteW - textX), textX, y, Ui.TEXT);
                    Ui.text(g, font, row.note(), x + w - 6 - noteW, y, row.colour());
                }
            }
        }
        if (rows.size() > detailScroll + visible) more(g, rows.size() - detailScroll - visible, x + w - 5, bottom() - 10);
    }

    // ---- input ----

    @Override public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (event.isUp()) { move(-1); return true; }
        if (event.isDown()) { move(1); return true; }
        if (key == InputConstants.KEY_PAGEUP) { move(-(inDetail ? detailRows() : leftRows())); return true; }
        if (key == InputConstants.KEY_PAGEDOWN) { move(inDetail ? detailRows() : leftRows()); return true; }
        if (key == InputConstants.KEY_TAB) {
            if (inDetail) inDetail = false;
            else if (firstSelectable() >= 0) { inDetail = true; if (detailCursor < 0) detailCursor = firstSelectable(); }
            return true;
        }
        if (key == InputConstants.KEY_T && event.hasControlDown()) { cycleType(); return true; }
        if (key == InputConstants.KEY_M && event.hasControlDown()) { mapSize = (mapSize + 1) % 3; return true; }
        if (key == InputConstants.KEY_O && event.hasControlDown() && focus >= 0 && links.openFirst(this)) { if (!links.said().isEmpty()) status = links.said(); return true; }
        if (event.isConfirmation()) { enter(); return true; }
        if (key == InputConstants.KEY_BACKSPACE && (inDetail || search.getValue().isEmpty())) {
            if (!history.isEmpty()) {
                int node = index.indexOf(history.pop());
                if (node >= 0) show(node, false);
            } else if (inDetail) { inDetail = false; follow(); }
            else if (!typeFilter.isEmpty()) { typeFilter = ""; refreshResults(true); }
            return true;
        }
        return super.keyPressed(event);
    }

    private void move(int by) {
        if (inDetail) {
            int at = detailCursor, step = by < 0 ? -1 : 1, left = Math.abs(by);
            for (int i = detailCursor + step; i >= 0 && i < rows.size() && left > 0; i += step) if (rows.get(i).selectable()) { at = i; left--; }
            detailCursor = at;
            int visible = detailRows();
            // Keep the heading above the first choice in view when moving up to it.
            if (detailCursor - 1 < detailScroll) detailScroll = Math.max(0, detailCursor - 1);
            if (detailCursor >= detailScroll + visible) detailScroll = detailCursor - visible + 1;
        } else if (leftSize() > 0) {
            cursor = Math.max(0, Math.min(leftSize() - 1, cursor + by));
            if (cursor < leftScroll) leftScroll = cursor;
            if (cursor >= leftScroll + leftRows()) leftScroll = cursor - leftRows() + 1;
            follow();
        }
    }

    private void enter() {
        if (inDetail) {
            if (detailCursor < 0 || detailCursor >= rows.size()) return;
            Row row = rows.get(detailCursor);
            if (row.kind() == Kind.AGENT) ClientPlayNetworking.send(new GraphPayloads.OpenAgent(row.agentId()));
            else if (row.kind() == Kind.NODE) show(row.node(), true);
        } else if (leftSize() == 0) {
            return;
        } else if (browsing()) {
            search.setValue("in:" + index.areas().get(cursor).key() + " ");
        } else if (firstSelectable() >= 0) {
            inDetail = true;
            detailCursor = firstSelectable();
        }
    }

    private void cycleType() {
        List<String> types = new ArrayList<>(index.typeCounts().keySet());
        int at = types.indexOf(typeFilter);
        typeFilter = at + 1 < types.size() ? types.get(at + 1) : "";
        inDetail = false;
        refreshResults(true);
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y();
        if (event.button() == 0 && mapShown() && mx >= rightX() && mx < rightX() + rightW() && my >= mapTop() && my < mapTop() + mapHeight()) {
            // A star is a way in: a node becomes the focus, an area becomes the selection (twice to look inside).
            int node = focus >= 0 ? chart.nodeAt(mx, my) : -1, area = focus < 0 ? chart.areaAt(mx, my) : -1;
            if (node >= 0) show(node, true);
            else if (area >= 0) { inDetail = false; cursor = area; if (cursor < leftScroll || cursor >= leftScroll + leftRows()) leftScroll = Math.max(0, cursor - leftRows() / 2); follow(); if (doubleClick) enter(); }
            return true;
        }
        if (event.button() == 0 && focus >= 0 && links.click(mx, my, this)) { if (!links.said().isEmpty()) status = links.said(); return true; }
        if (event.button() == 0 && my >= 5 && my < 18) for (Chip chip : chips()) if (mx >= chip.x() && mx < chip.x() + chip.w()) {
            typeFilter = chip.type();
            inDetail = false;
            refreshResults(true);
            return true;
        }
        if (event.button() == 0 && mx >= MARGIN && mx < MARGIN + leftW() && my >= TOP + 15 && my < bottom()) {
            int at = leftScroll + (int) ((my - TOP - 15) / ROW);
            if (at < leftSize() && at < leftScroll + leftRows()) {
                inDetail = false;
                cursor = at;
                follow();
                if (doubleClick) enter();
            }
            return true;
        }
        if (event.button() == 0 && mx >= rightX() && mx < rightX() + rightW() && my >= detailTop() - 1 && my < bottom()) {
            int at = detailScroll + (int) ((my - detailTop() + 1) / ROW);
            if (at < rows.size() && at < detailScroll + detailRows() && rows.get(at).selectable()) {
                inDetail = true;
                detailCursor = at;
                enter();
            }
            return true;
        }
        boolean handled = super.mouseClicked(event, doubleClick);
        setFocused(search);
        return handled;
    }

    @Override public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        int by = -(int) Math.signum(vertical) * 3;
        if (mx >= rightX()) detailScroll = Math.max(0, Math.min(Math.max(0, rows.size() - detailRows()), detailScroll + by));
        else leftScroll = Math.max(0, Math.min(Math.max(0, leftSize() - leftRows()), leftScroll + by));
        return true;
    }

    // ---- life ----

    @Override public boolean isPauseScreen() { return false; }
    @Override public void added() { super.added(); active = this; }
    @Override public void removed() { if (active == this) active = null; super.removed(); }
    @Override public void onClose() {
        if (parent != null) minecraft.setScreenAndShow(parent);
        else super.onClose();
    }

    @Override public void tick() {
        super.tick();
        if (++refreshTicks >= 40) {
            refreshTicks = 0;
            ClientPlayNetworking.send(new GraphPayloads.Refresh(index.atlas().signature()));
        }
    }

    static GraphScreen active() { return active; }

    /** Takes what is new. The graph itself only arrives when it changed, so most updates are tiny. */
    void update(GraphPayloads.Update next) {
        status = next.status();
        if (!next.graphChanged() && next.workers().equals(index.workers())) return;
        String keep = focus >= 0 ? index.node(focus).id() : "";
        boolean wasInDetail = inDetail;
        int keptCursor = detailCursor, keptScroll = detailScroll;
        index = new GraphIndex(next.graphChanged() ? next.atlas() : index.atlas(), next.workers());
        inDetail = false;
        refreshResults(false);
        int node = keep.isEmpty() ? -1 : index.indexOf(keep);
        if (wasInDetail && node >= 0) {
            focus = node;
            rows = nodeRows(node);
            inDetail = true;
            detailScroll = keptScroll;
            detailCursor = keptCursor >= 0 && keptCursor < rows.size() && rows.get(keptCursor).selectable() ? keptCursor : firstSelectable();
        } else if (wasInDetail && firstSelectable() >= 0) {
            inDetail = true;
            detailCursor = keptCursor >= 0 && keptCursor < rows.size() && rows.get(keptCursor).selectable() ? keptCursor : firstSelectable();
        }
    }
}
