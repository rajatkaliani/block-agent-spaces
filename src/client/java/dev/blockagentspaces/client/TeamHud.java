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

    private static final int TILE_W = 86, TILE_H = 23, GAP = 2, MARGIN = 4, MAX_ROWS = 2;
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
            int w = Math.min(width - 2 * MARGIN, font.width(line) + 8);
            boolean example = status.sourceKind().equals("EXAMPLE") || status.sourceKind().equals("EMPTY");
            g.fill(MARGIN, y, MARGIN + w, y + 12, example ? Ui.PANEL : 0xF03A1D14);
            g.fill(MARGIN, y, MARGIN + 2, y + 12, example ? Ui.STONE : Ui.ALERT);
            g.text(font, Ui.clip(font, line, w - 6), MARGIN + 5, y + 2, example ? Ui.DIM : 0xFFFFD0C0, false);
            y += 14;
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
            g.fill(MARGIN, y, MARGIN + 200, y + 13, Ui.PANEL);
            int x = Ui.key(g, font, key(BlockAgentSpacesClient.giveWork), "Start your first agent", MARGIN + 4, y + 3);
            y += 15;
        }
        if (!attention.isEmpty()) {
            TeamPayloads.Member first = attention.getFirst();
            String line = Ui.icon(first) + " " + Ui.needSentence(first);
            String hint = "[" + key(BlockAgentSpacesClient.needsMe) + "]";
            int w = Math.min(width - 2 * MARGIN, font.width(line) + font.width(hint) + 14);
            g.fill(MARGIN, y, MARGIN + w, y + 12, 0xF03A1D14);
            g.fill(MARGIN, y, MARGIN + 2, y + 12, Ui.colour(first));
            g.text(font, hint, MARGIN + 5, y + 2, Ui.BRASS, false);
            g.text(font, Ui.clip(font, line, w - font.width(hint) - 12), MARGIN + 8 + font.width(hint), y + 2, 0xFFFFE3D8, false);
            y += 14;
        }
        for (TeamPayloads.Notice notice : status.notices()) {
            String line = Looks.icon(notice.kind().equals("failed") ? "FAILED" : notice.kind().equals("done") ? "COMPLETE" : "IDLE") + " " + notice.text();
            int w = Math.min(width - 2 * MARGIN, font.width(line) + 8);
            g.fill(MARGIN, y, MARGIN + w, y + 12, Ui.PANEL);
            g.text(font, Ui.clip(font, line, w - 6), MARGIN + 4, y + 2, notice.kind().equals("failed") ? 0xFFFFB4A0 : Ui.DIM, false);
            y += 13;
        }

        String flash = ClientTeam.flash();
        if (!flash.isEmpty()) banner(g, font, flash, width, Math.max(y + 6, 44));
    }

    private static void tile(GuiGraphicsExtractor g, Font font, TeamPayloads.Member member, int x, int y, int extra) {
        int colour = Ui.colour(member);
        g.fill(x, y, x + TILE_W, y + TILE_H, member.needsYou() ? 0xF03A1D14 : Ui.PANEL);
        if (member.needsYou()) Ui.frame(g, x, y, TILE_W, TILE_H, colour);
        // Top line is who (the agent's own badge and name), bottom line is what (shape and words).
        int badge = Ui.badge(g, font, member.name(), member.cloak(), x + 3, y + 3);
        g.text(font, Ui.clip(font, member.name(), TILE_W - badge - 9), x + 6 + badge, y + 3, member.live() || member.needsYou() ? Ui.TEXT : Ui.DIM, false);
        g.text(font, Ui.icon(member), x + 4, y + 13, colour, false);
        g.text(font, Ui.clip(font, Ui.stateLine(member, extra), TILE_W - 18), x + 14, y + 13, member.needsYou() ? colour : Ui.DIM, false);
    }

    private static void more(GuiGraphicsExtractor g, Font font, List<TeamPayloads.Member> rest, int x, int y) {
        int working = 0, needing = 0;
        for (TeamPayloads.Member member : rest) { if (member.needsYou()) needing++; else if (member.state().equals("WORKING")) working++; }
        g.fill(x, y, x + TILE_W, y + TILE_H, Ui.PANEL);
        g.text(font, "+" + rest.size() + " more", x + 5, y + 3, Ui.TEXT, false);
        g.text(font, Ui.clip(font, needing > 0 ? needing + " need you" : working + " working", TILE_W - 8), x + 5, y + 13, needing > 0 ? Ui.ALERT : Ui.DIM, false);
    }

    private static void badge(GuiGraphicsExtractor g, Font font, int count, int y) {
        String line = Looks.icon("BLOCKED") + " " + count + (count == 1 ? " needs you " : " need you ") + "[" + key(BlockAgentSpacesClient.needsMe) + "]";
        g.fill(MARGIN, y, MARGIN + font.width(line) + 8, y + 12, 0xF03A1D14);
        g.text(font, line, MARGIN + 4, y + 2, Ui.ALERT, false);
    }

    /** A large line in the middle of the view for a few seconds, so news is seen even when you are busy building. */
    private static void banner(GuiGraphicsExtractor g, Font font, String text, int width, int y) {
        String hint = "[" + key(BlockAgentSpacesClient.needsMe) + "] open";
        int max = width - 40;
        String line = Ui.clip(font, text, max - font.width(hint) - 16);
        int w = font.width(line) + font.width(hint) + 24;
        int x = (width - w) / 2;
        g.fill(x - 1, y - 1, x + w + 1, y + 19, ClientTeam.flashColour());
        g.fill(x, y, x + w, y + 18, 0xF0141926);
        g.text(font, line, x + 8, y + 5, Ui.TEXT, false);
        g.text(font, hint, x + w - font.width(hint) - 8, y + 5, Ui.BRASS, false);
    }

    private static String key(net.minecraft.client.KeyMapping mapping) {
        return mapping == null ? "?" : mapping.getTranslatedKeyMessage().getString().toUpperCase();
    }
}
