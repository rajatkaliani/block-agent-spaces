package dev.blockagentspaces.client;

import dev.blockagentspaces.network.TeamPayloads;
import dev.blockagentspaces.team.Freshness;
import dev.blockagentspaces.team.Looks;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/** Colours, shapes and small drawing helpers shared by the strip and every screen, so they look like one thing. */
final class Ui {
    private Ui() { }

    static final int NIGHT = 0xF0111624, PANEL = 0xF01A2133, PANEL_LIGHT = 0xFF263049, EDGE = 0xFF0B0E17;
    static final int BRASS = 0xFFC9A24A, BRASS_DIM = 0xFF8A6A2A;
    static final int TEXT = 0xFFE9EEF8, DIM = 0xFF9AA6BD, FAINT = 0xFF6B7690;
    static final int AMBER = 0xFFFFB63A, ALERT = 0xFFF25C3B, VIOLET = 0xFFA88BF5, GREEN = 0xFF6FD68A, STONE = 0xFF8C909A, TEAL = 0xFF5FD0C5;

    static int stateColour(String state) {
        return switch (state) {
            case "WORKING" -> AMBER;
            case "BLOCKED" -> ALERT;
            case "REVIEWING" -> VIOLET;
            case "COMPLETE" -> GREEN;
            default -> STONE;
        };
    }

    /** The shape for what a member is doing; when they need the player, the need's shape wins. */
    static String icon(TeamPayloads.Member member) {
        return switch (member.need()) {
            case "ANSWER" -> Looks.icon("QUESTION");
            case "BLOCKED" -> Looks.icon("BLOCKED");
            case "FAILED" -> Looks.icon("FAILED");
            case "REVIEW" -> Looks.icon("REVIEW");
            default -> member.live() ? Looks.icon(member.state()) : Looks.icon("UNKNOWN");
        };
    }

    static int colour(TeamPayloads.Member member) {
        if (member.needsYou()) return member.need().equals("REVIEW") ? GREEN : ALERT;
        return member.live() ? stateColour(member.state()) : STONE;
    }

    /** One short line saying what a member is doing and how sure we are of it. */
    static String stateLine(TeamPayloads.Member member, int extraSeconds) {
        String age = Freshness.age(member.ageSeconds() + (long) extraSeconds);
        if (member.needsYou()) return needWord(member.need());
        return switch (member.known()) {
            case "LIVE" -> member.state().toLowerCase() + " " + age;
            case "EXAMPLE" -> "example";
            // How old the news is stands on the strip's first line; here the words must fit the tile.
            default -> "was " + member.state().toLowerCase();
        };
    }

    static String needWord(String need) {
        return switch (need) {
            case "ANSWER" -> "asks you";
            case "BLOCKED" -> "blocked";
            case "FAILED" -> "run failed";
            case "REVIEW" -> "review it";
            default -> "";
        };
    }

    static String needSentence(TeamPayloads.Member member) {
        return switch (member.need()) {
            case "ANSWER" -> member.name() + " asks: " + member.needText();
            case "BLOCKED" -> member.name() + " is blocked: " + member.needText();
            case "FAILED" -> member.name() + "'s run failed" + (member.needText().isBlank() ? "" : ": " + member.needText());
            case "REVIEW" -> member.name() + " finished. Review it" + (member.needText().isBlank() ? "" : ": " + member.needText());
            default -> member.name();
        };
    }

    static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, EDGE);
        g.fill(x, y, x + w, y + h, PANEL);
        g.fill(x, y, x + w, y + 1, BRASS_DIM);
    }

    static void frame(GuiGraphicsExtractor g, int x, int y, int w, int h, int colour) {
        g.fill(x, y, x + w, y + 1, colour); g.fill(x, y + h - 1, x + w, y + h, colour);
        g.fill(x, y, x + 1, y + h, colour); g.fill(x + w - 1, y, x + w, y + h, colour);
    }

    static String clip(Font font, String text, int width) {
        if (text == null) return "";
        String plain = text.replace('\n', ' ');
        if (font.width(plain) <= width) return plain;
        return font.plainSubstrByWidth(plain, Math.max(1, width - font.width("…"))) + "…";
    }

    /** Draws wrapped text and returns the y just below it; never more than maxLines. */
    static int wrapped(GuiGraphicsExtractor g, Font font, String text, int x, int y, int width, int colour, int maxLines) {
        List<FormattedCharSequence> lines = font.split(Component.literal(text == null ? "" : text), Math.max(20, width));
        for (int i = 0; i < Math.min(maxLines, lines.size()); i++) {
            g.text(font, lines.get(i), x, y, colour, false);
            y += 10;
        }
        if (lines.size() > maxLines) g.text(font, "…", x, y - 10 + 0, colour, false);
        return y;
    }

    /**
     * An agent's badge: its own colour behind its monogram. It is the same wherever the agent appears,
     * never changes with state, and the letters say who it is without the colour. Returns its width.
     */
    static int badge(GuiGraphicsExtractor g, Font font, String name, int colour, int x, int y) {
        String mark = dev.blockagentspaces.team.Identity.monogram(name);
        int w = font.width(mark) + 4;
        g.fill(x, y - 1, x + w, y + 9, 0xFF000000 | colour);
        g.fill(x, y + 8, x + w, y + 9, EDGE);
        g.text(font, mark, x + 2, y, 0xFF10131C, false);
        return w;
    }

    /** The badge of the agent with this id, if the team is known; returns the width used, 0 when it is not. */
    static int badge(GuiGraphicsExtractor g, Font font, String agentId, int x, int y) {
        TeamPayloads.Member member = agentId == null || agentId.isEmpty() ? null : ClientTeam.member(agentId);
        return member == null ? 0 : badge(g, font, member.name(), member.cloak(), x, y) + 3;
    }

    /** A key cap followed by what it does, e.g. [G] Give work. Returns the x after it. */
    static int key(GuiGraphicsExtractor g, Font font, String key, String label, int x, int y) {
        int w = font.width(key) + 6;
        g.fill(x, y - 2, x + w, y + 10, PANEL_LIGHT);
        g.fill(x, y + 9, x + w, y + 10, BRASS_DIM);
        g.text(font, key, x + 3, y, BRASS, false);
        g.text(font, label, x + w + 3, y, DIM, false);
        return x + w + 3 + font.width(label) + 8;
    }
}
