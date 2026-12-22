package dev.blockagentspaces.client;

import dev.blockagentspaces.graph.GraphAtlas;
import dev.blockagentspaces.graph.GraphIndex;
import dev.blockagentspaces.graph.StarMap;
import dev.blockagentspaces.network.TeamPayloads;
import dev.blockagentspaces.team.Identity;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The graph drawn as a star chart.
 *
 * Around one node, the picture reads left to right the way a dependency does: what uses it, the node itself,
 * what it uses. An agent's badge sits on the star it is working on, so "who is near this" is a glance.
 * With nothing chosen, it shows the whole project instead: one star per area, joined where code crosses between them.
 *
 * A type is a shape as well as a colour (round for files, a diamond for tickets, a ring for the rest), and every
 * star has its name beside it. Stars drift to their new places when the focus moves, so you can follow where you went.
 */
final class StarChart {
    /** Something on the chart that can be pointed at: a node (kind 0) or an area (kind 1). */
    private record Spot(int kind, int what, float left, float top, float right, float bottom, String says) {
        boolean holds(double mx, double my) { return mx >= left && mx < right && my >= top && my < bottom; }
    }

    private final List<Spot> spots = new ArrayList<>();
    private final Map<Integer, float[]> places = new HashMap<>();
    private long lastFrame;
    private long bridgesFor = Long.MIN_VALUE;
    private List<StarMap.Bridge> bridges = List.of();
    private int aroundFocus = -1, aroundLimit;
    private long aroundFor = Long.MIN_VALUE;
    private StarMap.Around around;

    /** The node under the pointer, or -1. */
    int nodeAt(double mx, double my) { return at(0, mx, my); }
    /** The area under the pointer, or -1. */
    int areaAt(double mx, double my) { return at(1, mx, my); }

    private int at(int kind, double mx, double my) {
        for (Spot spot : spots) if (spot.kind() == kind && spot.holds(mx, my)) return spot.what();
        return -1;
    }

    // ------------------------------------------------------------------ one node and what surrounds it

    void drawAround(GuiGraphicsExtractor g, Font font, GraphIndex index, int focus, int marked, int x, int y, int w, int h, int mx, int my) {
        spots.clear();
        float step = step();
        int usable = Math.max(10, h - 30);
        int perSide = Math.max(2, Math.min(9, usable / 11 + 1));
        if (around == null || aroundFocus != focus || aroundLimit != perSide || aroundFor != index.atlas().signature()) {
            around = StarMap.around(index, focus, perSide);
            aroundFocus = focus; aroundLimit = perSide; aroundFor = index.atlas().signature();
        }
        // The node sits in the middle when it has both sides, and moves over when one side is empty, so the room goes
        // to the side that has something to show.
        boolean hasLeft = !around.usedBy().shown().isEmpty(), hasRight = !around.uses().shown().isEmpty();
        float cy = y + 16 + usable / 2f, cx, leftX, rightX;
        if (hasLeft && !hasRight) { cx = x + w - 48f; leftX = x + (w - 48f) * 0.6f; rightX = cx; }
        else if (hasRight && !hasLeft) { cx = x + 48f; rightX = x + w - (w - 48f) * 0.6f; leftX = cx; }
        else { cx = x + w / 2f; leftX = Math.min(cx - 30f, x + 100f); rightX = Math.max(cx + 30f, x + w - 100f); }
        int roomLeft = (int) (leftX - x - 14), roomRight = (int) (x + w - rightX - 14);
        float reach = Math.max(cx - leftX, rightX - cx);

        caption(g, font, around.usedBy().total() == 0 ? "nothing uses this" : around.usedBy().total() + " use this", x + 6, y + 3, false, w);
        caption(g, font, around.uses().total() == 0 ? "it uses nothing" : "it uses " + around.uses().total(), x + w - 6, y + 3, true, w);

        // Threads first, so stars and names sit on top of them.
        List<float[]> left = column(around.usedBy(), leftX, cy, h, 1f), right = column(around.uses(), rightX, cy, h, -1f);
        float[] centre = settle(focus, cx, cy, cx, cy, step);
        List<float[]> leftNow = new ArrayList<>(), rightNow = new ArrayList<>();
        for (int i = 0; i < left.size(); i++) leftNow.add(settle(around.usedBy().shown().get(i), left.get(i)[0], left.get(i)[1], cx, cy, step));
        for (int i = 0; i < right.size(); i++) rightNow.add(settle(around.uses().shown().get(i), right.get(i)[0], right.get(i)[1], cx, cy, step));
        int hovered = hover(around, leftNow, rightNow, mx, my);
        for (int i = 0; i < leftNow.size(); i++) thread(g, leftNow.get(i), centre, lit(around.usedBy().shown().get(i), marked, hovered));
        for (int i = 0; i < rightNow.size(); i++) thread(g, centre, rightNow.get(i), lit(around.uses().shown().get(i), marked, hovered));
        // Where it sits: one quiet star above, joined by a fainter thread, because sitting in a folder is not depending on it.
        if (!around.sits().shown().isEmpty() && h > 80) {
            int parent = around.sits().shown().getFirst();
            float[] at = settle(parent, cx, y + 17, cx, cy, step);
            Ui.thread(g, centre[0], centre[1], at[0], at[1], 1f, 0x38FFFFFF);
            star(g, font, index, parent, at[0], at[1], 2.6f, false, hovered == parent, 0);
            String name = Ui.clip(font, "in " + GraphIndex.shortName(index.node(parent).label()), (int) Math.max(30, Math.min(reach, x + w - at[0] - 12)));
            Ui.text(g, font, name, (int) (at[0] + 7), (int) at[1] - 4, Ui.FAINT);
            spots.add(new Spot(0, parent, at[0] - 7, at[1] - 6, at[0] + 90, at[1] + 6, index.node(parent).label()));
        }
        for (int i = 0; i < leftNow.size(); i++) labelled(g, font, index, around.usedBy().shown().get(i), leftNow.get(i), roomLeft, true, marked, hovered);
        for (int i = 0; i < rightNow.size(); i++) labelled(g, font, index, around.uses().shown().get(i), rightNow.get(i), roomRight, false, marked, hovered);
        more(g, font, around.usedBy().hidden(), leftX, y + h - 10, false);
        more(g, font, around.uses().hidden(), rightX, y + h - 10, true);

        // The node itself, largest and brightest, with whoever is on it.
        Ui.spot(g, Ui.GLOW, centre[0], centre[1], 17f, Ui.alpha(0xFFFFE9B0, 0.75f));
        star(g, font, index, focus, centre[0], centre[1], 5.2f, true, false, 0);
        List<GraphAtlas.Worker> here = index.workersAt(focus);
        int bx = (int) centre[0] - (here.size() > 1 ? 14 : 6);
        for (int i = 0; i < Math.min(2, here.size()); i++) bx += badge(g, font, here.get(i), bx, (int) centre[1] + 9) + 2;
        if (here.size() > 2) Ui.text(g, font, "+" + (here.size() - 2), bx, (int) centre[1] + 9, Ui.DIM);
        tooltip(g, mx, my);
    }

    private List<float[]> column(StarMap.Side side, float x, float cy, int h, float bow) {
        List<float[]> out = new ArrayList<>();
        int n = side.shown().size();
        float span = Math.min((h - 30) / 2f, Math.max(0, n - 1) * 5.5f);
        for (int i = 0; i < n; i++) {
            float t = n == 1 ? 0f : -1f + 2f * i / (n - 1);
            // A shallow arc bowed towards the middle, like a constellation rather than a column of dots.
            out.add(new float[] {x + bow * t * t * 8f, cy + t * span});
        }
        return out;
    }

    private int hover(StarMap.Around around, List<float[]> left, List<float[]> right, int mx, int my) {
        for (int i = 0; i < left.size(); i++) if (Math.abs(left.get(i)[1] - my) < 6 && mx <= left.get(i)[0] + 7 && mx >= left.get(i)[0] - 130) return around.usedBy().shown().get(i);
        for (int i = 0; i < right.size(); i++) if (Math.abs(right.get(i)[1] - my) < 6 && mx >= right.get(i)[0] - 7 && mx <= right.get(i)[0] + 130) return around.uses().shown().get(i);
        return -1;
    }

    private static boolean lit(int node, int marked, int hovered) { return node == marked || node == hovered; }

    private static void thread(GuiGraphicsExtractor g, float[] from, float[] to, boolean lit) {
        Ui.thread(g, from[0], from[1], to[0], to[1], lit ? 1.6f : 1.1f, lit ? 0xE6E8C46A : 0x66C9A24A);
        // A small head at the far end: the thread points from the thing that depends to the thing depended on.
        float dx = to[0] - from[0], dy = to[1] - from[1], length = (float) Math.sqrt(dx * dx + dy * dy);
        if (length < 20) return;
        float ux = dx / length, uy = dy / length, tx = to[0] - ux * 7, ty = to[1] - uy * 7;
        int colour = lit ? 0xE6E8C46A : 0x88C9A24A;
        Ui.thread(g, tx, ty, tx - ux * 4 - uy * 2.6f, ty - uy * 4 + ux * 2.6f, 1.1f, colour);
        Ui.thread(g, tx, ty, tx - ux * 4 + uy * 2.6f, ty - uy * 4 - ux * 2.6f, 1.1f, colour);
    }

    private void labelled(GuiGraphicsExtractor g, Font font, GraphIndex index, int node, float[] at, int room, boolean leftSide, int marked, int hovered) {
        boolean lit = lit(node, marked, hovered);
        List<GraphAtlas.Worker> here = index.workersAt(node);
        boolean working = !here.isEmpty() && here.getFirst().live() && here.getFirst().state().equals("WORKING");
        star(g, font, index, node, at[0], at[1], lit ? 3.9f : 3.2f, false, lit, working ? 1 : 0);
        int badgeW = here.isEmpty() ? 0 : Math.max(11, Ui.width(font, Identity.monogram(here.getFirst().name())) + 6) + 3;
        String name = Ui.clip(font, GraphIndex.shortName(index.node(node).label()), Math.max(16, room - badgeW));
        int nameW = Ui.width(font, name), ty = (int) at[1] - 4;
        if (leftSide) {
            int edge = (int) at[0] - 7;
            if (!here.isEmpty()) { badge(g, font, here.getFirst(), edge - badgeW + 3, ty); edge -= badgeW; }
            Ui.text(g, font, name, edge - nameW, ty, lit ? 0xFFFFFFFF : Ui.TEXT);
        } else {
            int edge = (int) at[0] + 7;
            if (!here.isEmpty()) { badge(g, font, here.getFirst(), edge, ty); edge += badgeW; }
            Ui.text(g, font, name, edge, ty, lit ? 0xFFFFFFFF : Ui.TEXT);
        }
        // Hovering says more only when there is more to say: a name that was cut short, or who is on it.
        boolean cut = !name.equals(GraphIndex.shortName(index.node(node).label()));
        String says = !cut && here.isEmpty() ? "" : index.node(node).label() + (here.isEmpty() ? "" : "  ·  " + here.getFirst().name() + (here.getFirst().live() ? " is on this" : " was on this") + (here.size() > 1 ? " +" + (here.size() - 1) : ""));
        spots.add(new Spot(0, node, leftSide ? at[0] - 12 - nameW - badgeW : at[0] - 7, at[1] - 6, leftSide ? at[0] + 7 : at[0] + 12 + nameW + badgeW, at[1] + 6, says));
    }

    /** A star in the shape of its type; `pulse` makes it breathe, which is kept for a star someone is working on right now. */
    private void star(GuiGraphicsExtractor g, Font font, GraphIndex index, int node, float x, float y, float radius, boolean focus, boolean lit, int pulse) {
        String type = index.node(node).type();
        int colour = focus ? 0xFFFFF3D0 : GraphScreen.typeColour(type) == Ui.DIM ? 0xFFC7D0E0 : GraphScreen.typeColour(type);
        if (pulse > 0) {
            float beat = 0.5f + 0.5f * (float) Math.sin(System.nanoTime() / 1e9 * 3.2);
            Ui.spot(g, Ui.GLOW, x, y, radius * 3.2f + beat * 2.5f, Ui.alpha(Ui.AMBER, 0.55f + 0.35f * beat));
        } else if (lit) Ui.spot(g, Ui.GLOW, x, y, radius * 3f, 0x90FFFFFF);
        switch (type) {
            case "file" -> Ui.spot(g, Ui.STAR, x, y, radius, colour);
            case "ticket", "task" -> Ui.spot(g, Ui.DIAMOND, x, y, radius * 1.25f, colour);
            default -> Ui.spot(g, Ui.RING, x, y, radius * 1.15f, colour);
        }
    }

    private static int badge(GuiGraphicsExtractor g, Font font, GraphAtlas.Worker worker, int x, int y) {
        TeamPayloads.Member member = ClientTeam.member(worker.id());
        // An agent the strip does not know keeps a neutral badge; its letters still say who it is.
        return Ui.badge(g, font, worker.name(), member == null ? 0x8E9BB5 : member.cloak(), x, y);
    }

    private static void caption(GuiGraphicsExtractor g, Font font, String words, int x, int y, boolean rightAligned, int w) {
        String shown = Ui.clip(font, words.toUpperCase(), w / 2 - 12);
        Ui.text(g, font, shown, rightAligned ? x - Ui.width(font, shown) : x, y, Ui.FAINT);
    }

    private static void more(GuiGraphicsExtractor g, Font font, int hidden, float x, int y, boolean rightSide) {
        if (hidden <= 0) return;
        String words = "+" + hidden + " more below";
        Ui.text(g, font, words, (int) (rightSide ? x - 4 : x - Ui.width(font, words) + 4), y, Ui.FAINT);
    }

    // ------------------------------------------------------------------ the whole project

    void drawProject(GuiGraphicsExtractor g, Font font, GraphIndex index, int chosen, int x, int y, int w, int h, int mx, int my) {
        spots.clear();
        float step = step();
        List<GraphIndex.Area> areas = index.areas();
        int n = Math.min(areas.size(), 14);
        if (n == 0) return;
        if (bridgesFor != index.atlas().signature()) { bridges = StarMap.bridges(index, 40); bridgesFor = index.atlas().signature(); }
        float cx = x + w / 2f, cy = y + h / 2f, rx = Math.max(30f, w / 2f - 74f), ry = Math.max(14f, h / 2f - 16f);
        int largest = 1, strongest = 1;
        for (int i = 0; i < n; i++) largest = Math.max(largest, areas.get(i).size());
        for (StarMap.Bridge bridge : bridges) strongest = Math.max(strongest, bridge.links());
        float[][] at = new float[n][];
        for (int i = 0; i < n; i++) {
            // Half a step off the top, so no star sits where its name would have nowhere to go.
            double angle = -Math.PI / 2 + 2 * Math.PI * (i + 0.5) / n;
            at[i] = settle(-1 - i, cx + rx * (float) Math.cos(angle), cy + ry * (float) Math.sin(angle), cx, cy, step);
        }
        int hovered = -1;
        for (int i = 0; i < n; i++) if (Math.hypot(at[i][0] - mx, at[i][1] - my) < 12) hovered = i;
        int lit = hovered >= 0 ? hovered : chosen;
        for (StarMap.Bridge bridge : bridges) {
            if (bridge.from() >= n || bridge.to() >= n) continue;
            boolean mine = bridge.from() == lit || bridge.to() == lit;
            float weight = (float) Math.sqrt(bridge.links() / (float) strongest);
            Ui.thread(g, at[bridge.from()][0], at[bridge.from()][1], at[bridge.to()][0], at[bridge.to()][1], 0.8f + 1.8f * weight, mine ? Ui.alpha(0xFFE8C46A, 0.55f + 0.4f * weight) : Ui.alpha(0xFFC9A24A, 0.10f + 0.16f * weight));
        }
        for (int i = 0; i < n; i++) {
            GraphIndex.Area area = areas.get(i);
            float radius = 2.6f + 5.2f * (float) Math.sqrt(area.size() / (float) largest);
            boolean live = area.workers().stream().anyMatch(worker -> worker.live() && worker.state().equals("WORKING"));
            if (i == lit) Ui.spot(g, Ui.GLOW, at[i][0], at[i][1], radius * 3f, 0xA0FFFFFF);
            else if (live) Ui.spot(g, Ui.GLOW, at[i][0], at[i][1], radius * 2.6f + (float) Math.sin(System.nanoTime() / 1e9 * 3.2) * 1.5f, Ui.alpha(Ui.AMBER, 0.6f));
            Ui.spot(g, Ui.STAR, at[i][0], at[i][1], radius, i == lit ? 0xFFFFF3D0 : 0xFFD9C48A);
            if (i == chosen) Ui.spot(g, Ui.RING, at[i][0], at[i][1], radius + 4f, Ui.BRASS);
            // Names go on the outer side of the ring of stars so they never cross the threads.
            boolean rightHalf = at[i][0] >= cx - 1;
            String name = Ui.clip(font, area.key(), 50), count = " " + area.size();
            int nameW = Ui.width(font, name) + Ui.width(font, count), ty = (int) at[i][1] - 4;
            int tx = (int) (rightHalf ? at[i][0] + radius + 8 : at[i][0] - radius - 8 - nameW);
            Ui.text(g, font, name, tx, ty, i == lit ? 0xFFFFFFFF : Ui.DIM);
            Ui.text(g, font, count, tx + nameW - Ui.width(font, count), ty, Ui.FAINT);
            // Who is in this area: a small moon per agent in that agent's own colour; their names are in the list and on hover.
            int moons = Math.min(6, area.workers().size());
            for (int k = 0; k < moons; k++) {
                double around = -Math.PI / 2 + 2 * Math.PI * k / Math.max(moons, 5) + (rightHalf ? 0.4 : -0.4);
                TeamPayloads.Member member = ClientTeam.member(area.workers().get(k).id());
                float ox = at[i][0] + (radius + 4.2f) * (float) Math.cos(around), oy = at[i][1] + (radius + 4.2f) * (float) Math.sin(around);
                Ui.spot(g, Ui.STAR, ox, oy, 2.1f, 0xFF10131C);
                Ui.spot(g, Ui.STAR, ox, oy, 1.7f, 0xFF000000 | (member == null ? 0x8E9BB5 : member.cloak()));
            }
            spots.add(new Spot(1, i, at[i][0] - 12, at[i][1] - 12, at[i][0] + 12, at[i][1] + 12, area.key() + "  ·  " + area.size() + (area.size() == 1 ? " node" : " nodes") + (area.workers().isEmpty() ? "" : "  ·  " + names(area.workers()))));
        }
        if (areas.size() > n) Ui.text(g, font, "+" + (areas.size() - n) + " smaller areas in the list", x + 6, y + h - 10, Ui.FAINT);
        tooltip(g, mx, my);
    }

    private static String names(List<GraphAtlas.Worker> workers) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < Math.min(4, workers.size()); i++) out.append(i == 0 ? "" : ", ").append(workers.get(i).name());
        return workers.size() > 4 ? out + " +" + (workers.size() - 4) : out.toString();
    }

    // ------------------------------------------------------------------ shared

    private void tooltip(GuiGraphicsExtractor g, int mx, int my) {
        for (Spot spot : spots) if (spot.holds(mx, my)) { if (!spot.says().isEmpty()) g.setTooltipForNextFrame(Ui.styled(spot.says()), mx, my); return; }
    }

    private float step() {
        long now = System.nanoTime();
        float dt = lastFrame == 0 ? 1f : Math.min(0.1f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        return 1f - (float) Math.exp(-dt * 11f);
    }

    /** Moves a star a little further towards where it belongs; a star seen for the first time grows out from the middle. */
    private float[] settle(int key, float x, float y, float fromX, float fromY, float step) {
        float[] at = places.get(key);
        if (at == null) {
            if (places.size() > 4000) places.clear();
            at = new float[] {fromX, fromY};
            places.put(key, at);
        }
        at[0] += (x - at[0]) * step;
        at[1] += (y - at[1]) * step;
        return at;
    }
}
