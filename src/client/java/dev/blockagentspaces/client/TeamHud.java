package dev.blockagentspaces.client;

import dev.blockagentspaces.network.TeamPayloads;
import dev.blockagentspaces.team.Looks;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.List;

/**
 * The strip along the top of the screen: one tile per agent with a shape, a name and a word,
 * who needs you first. It is the three-second answer to "what is everyone doing", wherever you stand.
 */
final class TeamHud {
    private TeamHud() { }

    private static final int TILE_W = 90, TILE_H = 25, GAP = 3, MARGIN = 5, MAX_ROWS = 2;
    static boolean collapsed;

    static void extract(GuiGraphicsExtractor g, DeltaTracker delta) {
        TeamPayloads.Status status = ClientTeam.status();
        if (status == null) return;
        Minecraft minecraft = Minecraft.getInstance();
        Font font = minecraft.font;
        int width = g.guiWidth();
        int extra = ClientTeam.staleSeconds();
        List<TeamPayloads.Member> attention = ClientTeam.attention();
        int y = MARGIN;

        // The source line: quiet when live, loud when what follows is only what we last heard.
        boolean live = status.sourceKind().equals("LIVE") && !ClientTeam.serverSilent();
        String source = ClientTeam.serverSilent() ? "GAME SERVER NOT RESPONDING" : status.sourceLine();
        if (!live) {
            String line = Looks.icon(status.sourceKind().equals("EXAMPLE") || status.sourceKind().equals("EMPTY") ? "IDLE" : "OFFLINE") + " " + source;
            int w = Math.min(width - 2 * MARGIN, Ui.width(font, line) + 14);
            boolean example = status.sourceKind().equals("EXAMPLE") || status.sourceKind().equals("EMPTY");
            Ui.card(g, MARGIN, y, w, 13, example ? Ui.HUD : Ui.WARM);
            if (!example) Ui.frame(g, MARGIN, y, w, 13, Ui.alpha(Ui.ALERT, 0.7f));
            Ui.text(g, font, Ui.clip(font, line, w - 12), MARGIN + 6, y + 3, example ? Ui.DIM : 0xFFFFD0C0);
            y += 16;
        }
        if (collapsed) {
            if (!attention.isEmpty()) badge(g, font, attention.size(), y);
            return;
        }

        // Tiles: whoever needs you comes first, everyone else keeps their place.
        List<TeamPayloads.Member> ordered = new ArrayList<>(attention);
        for (TeamPayloads.Member member : status.members()) if (!member.needsYou()) ordered.add(member);
        int perRow = Math.max(1, (width - 2 * MARGIN + GAP) / (TILE_W + GAP));
        int capacity = perRow * MAX_ROWS;
        int shown = ordered.size() <= capacity ? ordered.size() : capacity - 1;
        for (int i = 0; i < shown; i++) tile(g, font, ordered.get(i), MARGIN + (i % perRow) * (TILE_W + GAP), y + (i / perRow) * (TILE_H + GAP), extra);
        if (shown < ordered.size()) more(g, font, ordered.subList(shown, ordered.size()), MARGIN + (shown % perRow) * (TILE_W + GAP), y + (shown / perRow) * (TILE_H + GAP));
        int rows = ordered.isEmpty() ? 0 : (Math.min(ordered.size(), capacity) - 1) / perRow + 1;
        y += rows * (TILE_H + GAP);

        if (ordered.isEmpty()) {
            String label = status.ready() ? "Start your first agent" : "Set up to start agents";
            Ui.card(g, MARGIN, y, Ui.width(font, key(BlockAgentSpacesClient.giveWork)) + Ui.width(font, label) + 26, 16, Ui.HUD);
            Ui.key(g, font, key(BlockAgentSpacesClient.giveWork), label, MARGIN + 5, y + 4);
            y += 19;
        }
        if (!attention.isEmpty()) {
            TeamPayloads.Member first = attention.getFirst();
            String line = Ui.icon(first) + " " + Ui.needSentence(first);
            String hint = key(BlockAgentSpacesClient.needsMe);
            int cap = Math.max(11, Ui.width(font, hint) + 8);
            int w = Math.min(width - 2 * MARGIN, Ui.width(font, line) + cap + 18);
            Ui.card(g, MARGIN, y, w, 16, Ui.WARM);
            Ui.frame(g, MARGIN, y, w, 16, Ui.alpha(Ui.colour(first), 0.75f));
            Ui.keyCap(g, font, hint, MARGIN + 4, y + 4);
            Ui.text(g, font, Ui.clip(font, line, w - cap - 16), MARGIN + 9 + cap, y + 4, 0xFFFFE3D8);
            y += 19;
        }
        for (TeamPayloads.Notice notice : status.notices()) {
            String line = Looks.icon(notice.kind().equals("failed") ? "FAILED" : notice.kind().equals("done") ? "COMPLETE" : "IDLE") + " " + notice.text();
            int w = Math.min(width - 2 * MARGIN, Ui.width(font, line) + 12);
            Ui.card(g, MARGIN, y, w, 13, Ui.HUD);
            Ui.text(g, font, Ui.clip(font, line, w - 10), MARGIN + 6, y + 3, notice.kind().equals("failed") ? 0xFFFFB4A0 : Ui.DIM);
            y += 15;
        }

        String flash = ClientTeam.flash();
        if (!flash.isEmpty()) banner(g, font, flash, width, Math.max(y + 6, 44));
    }

    private static void tile(GuiGraphicsExtractor g, Font font, TeamPayloads.Member member, int x, int y, int extra) {
        int colour = Ui.colour(member);
        Ui.card(g, x, y, TILE_W, TILE_H, member.needsYou() ? Ui.WARM : Ui.HUD);
        if (member.needsYou()) Ui.frame(g, x, y, TILE_W, TILE_H, colour);
        // Top line is who (the agent's own badge and name), bottom line is what (shape and words).
        int badge = Ui.badge(g, font, member.name(), member.cloak(), x + 4, y + 4);
        Ui.text(g, font, Ui.clip(font, member.name(), TILE_W - badge - 12), x + 8 + badge, y + 4, member.live() || member.needsYou() ? Ui.TEXT : Ui.DIM);
        Ui.text(g, font, Ui.icon(member), x + 5, y + 14, colour);
        Ui.text(g, font, Ui.clip(font, Ui.stateLine(member, extra), TILE_W - 20), x + 16, y + 14, member.needsYou() ? colour : Ui.DIM);
    }

    private static void more(GuiGraphicsExtractor g, Font font, List<TeamPayloads.Member> rest, int x, int y) {
        int working = 0, needing = 0;
        for (TeamPayloads.Member member : rest) { if (member.needsYou()) needing++; else if (member.state().equals("WORKING")) working++; }
        Ui.card(g, x, y, TILE_W, TILE_H, Ui.HUD);
        Ui.text(g, font, "+" + rest.size() + " more", x + 6, y + 4, Ui.TEXT);
        Ui.text(g, font, Ui.clip(font, needing > 0 ? needing + " need you" : working + " working", TILE_W - 10), x + 6, y + 14, needing > 0 ? Ui.ALERT : Ui.DIM);
    }

    private static void badge(GuiGraphicsExtractor g, Font font, int count, int y) {
        String line = Looks.icon("BLOCKED") + " " + count + (count == 1 ? " needs you" : " need you");
        int w = Ui.width(font, line);
        Ui.card(g, MARGIN, y, w + Ui.width(font, key(BlockAgentSpacesClient.needsMe)) + 26, 16, Ui.WARM);
        Ui.text(g, font, line, MARGIN + 6, y + 4, Ui.ALERT);
        Ui.keyCap(g, font, key(BlockAgentSpacesClient.needsMe), MARGIN + 11 + w, y + 4);
    }

    /**
     * A large line in the middle of the view for a few seconds, so news is seen even when you are busy building.
     * It drops in from above and lifts away again, so the eye catches it arriving without it ever blinking.
     */
    private static void banner(GuiGraphicsExtractor g, Font font, String text, int width, int y) {
        String hint = key(BlockAgentSpacesClient.needsMe);
        int cap = Math.max(11, Ui.width(font, hint) + 8), open = Ui.width(font, "open");
        int max = width - 40;
        String line = Ui.clip(font, text, max - cap - open - 34);
        int w = Ui.width(font, line) + cap + open + 34;
        int x = (width - w) / 2;
        float in = Math.min(1f, ClientTeam.flashAge() / 220f), out = Math.min(1f, ClientTeam.flashLeft() / 300f);
        float shown = (1f - (1f - in) * (1f - in) * (1f - in)) * Math.max(0f, out);
        g.pose().pushMatrix();
        g.pose().translate(0f, (shown - 1f) * (y + 30));
        Ui.panel(g, x, y, w, 22);
        Ui.mark(g, x + 6, y + 5, 12, ClientTeam.flashColour());
        Ui.text(g, font, line, x + 14, y + 7, Ui.TEXT);
        Ui.keyCap(g, font, hint, x + w - cap - open - 12, y + 7);
        Ui.text(g, font, "open", x + w - open - 8, y + 7, Ui.DIM);
        g.pose().popMatrix();
    }

    private static String key(net.minecraft.client.KeyMapping mapping) {
        return mapping == null ? "?" : mapping.getTranslatedKeyMessage().getString().toUpperCase();
    }
}
