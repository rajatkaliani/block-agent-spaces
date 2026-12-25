package dev.blockagentspaces.client;

import dev.blockagentspaces.network.TeamPayloads;
import dev.blockagentspaces.team.Freshness;
import dev.blockagentspaces.team.Looks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/** Colours, shapes and small drawing helpers shared by the strip and every screen, so they look like one thing. */
final class Ui {
    private Ui() { }

    /** Glass: dark, see-through surfaces with soft white layers on top, so depth comes from light, not from lines. */
    static final int NIGHT = 0xB80B0F18, PANEL = 0xE4141926, PANEL_LIGHT = 0x26FFFFFF, EDGE = 0x1EFFFFFF;
    static final int SURFACE = 0x12FFFFFF, HUD = 0xCC121724, WARM = 0xD63A1D14, DIMMER = 0x66070A11;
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

    // ------------------------------------------------------------------ type

    /** The interface's own typeface: smooth letters and smooth icons, with the game's font behind it for anything rare. */
    static final Style TYPE = Style.EMPTY.withFont(new FontDescription.Resource(Identifier.fromNamespaceAndPath("block_agent_spaces", "ui")));

    static MutableComponent styled(String text) { return Component.literal(text == null ? "" : text).withStyle(TYPE); }

    static void text(GuiGraphicsExtractor g, Font font, String text, int x, int y, int colour) {
        if (text == null || text.isEmpty()) return;
        g.text(font, styled(text), x, y, colour, false);
    }

    static void text(GuiGraphicsExtractor g, Font font, FormattedCharSequence text, int x, int y, int colour) {
        g.text(font, text, x, y, colour, false);
    }

    static int width(Font font, String text) { return text == null || text.isEmpty() ? 0 : font.width(styled(text)); }

    static List<FormattedCharSequence> split(Font font, String text, int width) { return font.split(styled(text), Math.max(20, width)); }

    static String clip(Font font, String text, int width) {
        if (text == null) return "";
        String plain = text.replace('\n', ' ');
        if (width(font, plain) <= width) return plain;
        return font.substrByWidth(styled(plain), Math.max(1, width - width(font, "…"))).getString() + "…";
    }

    /** Draws wrapped text and returns the y just below it; never more than maxLines. */
    static int wrapped(GuiGraphicsExtractor g, Font font, String text, int x, int y, int width, int colour, int maxLines) {
        List<FormattedCharSequence> lines = split(font, text == null ? "" : text, width);
        for (int i = 0; i < Math.min(maxLines, lines.size()); i++) {
            g.text(font, lines.get(i), x, y, colour, false);
            y += 10;
        }
        if (lines.size() > maxLines) text(g, font, "…", x + width - 6, y - 10, colour);
        return y;
    }

    // ------------------------------------------------------------------ shapes

    private static final Identifier[][] SHAPES = new Identifier[5][5];
    private static final String[] SHAPE_NAMES = {"panel", "panel_ring", "chip", "chip_ring", "shadow"};
    static final int PANEL_SHAPE = 0, PANEL_RING = 1, CHIP = 2, CHIP_RING = 3, SHADOW = 4;
    static {
        for (int shape = 0; shape < SHAPE_NAMES.length; shape++) for (int scale = 1; scale <= 4; scale++)
            SHAPES[shape][scale] = Identifier.fromNamespaceAndPath("block_agent_spaces", "ui/" + SHAPE_NAMES[shape] + "_" + scale);
    }

    /**
     * A rounded shape, tinted. The art is drawn once per interface size and placed at the screen's own pixels,
     * so a corner is as smooth at the largest interface as at the smallest.
     */
    static void shape(GuiGraphicsExtractor g, int shape, float x, float y, float w, float h, int colour) {
        int s = Math.max(1, Math.min(4, Minecraft.getInstance().getWindow().getGuiScale()));
        g.pose().pushMatrix();
        g.pose().scale(1f / s, 1f / s);
        g.blitSprite(RenderPipelines.GUI_TEXTURED, SHAPES[shape][s], Math.round(x * s), Math.round(y * s), Math.round(w * s), Math.round(h * s), colour);
        g.pose().popMatrix();
    }

    /** A floating sheet: soft shadow, glass, a hairline of light around it. */
    static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        shape(g, SHADOW, x - 12, y - 12, w + 24, h + 24, 0xFFFFFFFF);
        shape(g, PANEL_SHAPE, x, y, w, h, PANEL);
        shape(g, PANEL_RING, x, y, w, h, EDGE);
    }

    /** A small rounded surface: a row, a tile, a pill, a field. */
    static void card(GuiGraphicsExtractor g, float x, float y, float w, float h, int colour) { shape(g, CHIP, x, y, w, h, colour); }

    static void frame(GuiGraphicsExtractor g, float x, float y, float w, float h, int colour) { shape(g, CHIP_RING, x, y, w, h, colour); }

    /** A larger inset area inside a sheet. */
    static void well(GuiGraphicsExtractor g, int x, int y, int w, int h) { shape(g, PANEL_SHAPE, x, y, w, h, SURFACE); }

    /** A short round-ended mark beside something: the colour of a state or a need. */
    static void mark(GuiGraphicsExtractor g, float x, float y, float h, int colour) { card(g, x, y, 3, h, colour); }

    /**
     * An agent's badge: its own colour behind its monogram. It is the same wherever the agent appears,
     * never changes with state, and the letters say who it is without the colour. Returns its width.
     */
    static int badge(GuiGraphicsExtractor g, Font font, String name, int colour, int x, int y) {
        String mark = dev.blockagentspaces.team.Identity.monogram(name);
        int w = Math.max(11, width(font, mark) + 6);
        card(g, x, y - 1.5f, w, 11, 0xFF000000 | colour);
        text(g, font, mark, x + (w - width(font, mark)) / 2, y, 0xFF10131C);
        return w;
    }

    /** The badge of the agent with this id, if the team is known; returns the width used, 0 when it is not. */
    static int badge(GuiGraphicsExtractor g, Font font, String agentId, int x, int y) {
        TeamPayloads.Member member = agentId == null || agentId.isEmpty() ? null : ClientTeam.member(agentId);
        return member == null ? 0 : badge(g, font, member.name(), member.cloak(), x, y) + 4;
    }

    /** A key cap followed by what it does, e.g. [G] Give work. Returns the x after it. */
    static int key(GuiGraphicsExtractor g, Font font, String key, String label, int x, int y) {
        int w = keyCap(g, font, key, x, y);
        text(g, font, label, x + w + 4, y, DIM);
        return x + w + 4 + width(font, label) + 10;
    }

    /** Just the key cap; returns its width. */
    static int keyCap(GuiGraphicsExtractor g, Font font, String key, int x, int y) {
        int w = Math.max(11, width(font, key) + 8);
        card(g, x, y - 2, w, 12, PANEL_LIGHT);
        frame(g, x, y - 2, w, 12, EDGE);
        text(g, font, key, x + (w - width(font, key)) / 2, y, BRASS);
        return w;
    }

    // ------------------------------------------------------------------ marks for the drawn graph

    static final Identifier STAR = Identifier.fromNamespaceAndPath("block_agent_spaces", "ui/star"), GLOW = Identifier.fromNamespaceAndPath("block_agent_spaces", "ui/glow"),
        RING = Identifier.fromNamespaceAndPath("block_agent_spaces", "ui/ring"), DIAMOND = Identifier.fromNamespaceAndPath("block_agent_spaces", "ui/diamond"),
        THREAD = Identifier.fromNamespaceAndPath("block_agent_spaces", "ui/thread");

    /** A soft-edged mark (star, glow, ring, diamond) centred on a point, at any size. */
    static void spot(GuiGraphicsExtractor g, Identifier sprite, float cx, float cy, float radius, int colour) {
        g.pose().pushMatrix();
        g.pose().translate(cx - radius, cy - radius);
        g.pose().scale(radius / 24f, radius / 24f);
        g.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, 0, 0, 48, 48, colour);
        g.pose().popMatrix();
    }

    /** A smooth line between two points at any angle. */
    static void thread(GuiGraphicsExtractor g, float x1, float y1, float x2, float y2, float thickness, int colour) {
        float dx = x2 - x1, dy = y2 - y1, length = (float) Math.sqrt(dx * dx + dy * dy);
        if (length < 0.5f) return;
        g.pose().pushMatrix();
        g.pose().translate(x1, y1);
        g.pose().rotate((float) Math.atan2(dy, dx));
        g.pose().translate(0f, -thickness / 2f);
        g.pose().scale(length / 16f, thickness / 16f);
        g.blitSprite(RenderPipelines.GUI_TEXTURED, THREAD, 0, 0, 16, 16, colour);
        g.pose().popMatrix();
    }

    // ------------------------------------------------------------------ fields

    /** A text field without the game's box around it; draw {@link #fieldBack} behind it. Bounds are the whole field's. */
    private static final java.util.Map<EditBox, String> HINTS = new java.util.WeakHashMap<>();

    static EditBox field(Font font, int x, int y, int w, int h, String hint) {
        EditBox box = new EditBox(font, x + 8, y + (h - 8) / 2, w - 16, 10, Component.literal(hint));
        box.setBordered(false);
        box.setTextColor(TEXT);
        box.setTextShadow(false);
        box.setHint(styled(hint).withStyle(style -> style.withColor(FAINT & 0xFFFFFF)));
        box.addFormatter((text, offset) -> FormattedCharSequence.forward(text, TYPE));
        HINTS.put(box, hint);
        return box;
    }

    static void fieldBack(GuiGraphicsExtractor g, EditBox box) {
        if (box == null || !box.visible) return;
        int x = box.getX() - 8, h = 18, y = box.getY() - (h - 8) / 2, w = box.getWidth() + 16;
        card(g, x, y, w, h, 0x50000000);
        frame(g, x, y, w, h, box.isFocused() ? 0x80C9A24A : EDGE);
        // The game hides a field's hint once it has focus; ours start focused, so keep the example in view until typing starts.
        String hint = HINTS.get(box);
        if (hint != null && box.isFocused() && box.getValue().isEmpty())
            text(g, Minecraft.getInstance().font, clip(Minecraft.getInstance().font, hint, box.getWidth() - 8), box.getX() + 7, box.getY(), FAINT);
    }

    // ------------------------------------------------------------------ motion

    /** A value that glides to where it is sent instead of jumping; used for the highlight that follows a selection. */
    static final class Glide {
        private float value = Float.NaN;
        private long last;

        float to(float target) {
            long now = System.nanoTime();
            if (Float.isNaN(value) || Math.abs(target - value) > 400) value = target;
            else {
                float dt = Math.min(0.1f, (now - last) / 1e9f);
                value += (target - value) * (1f - (float) Math.exp(-dt * 24f));
                if (Math.abs(target - value) < 0.2f) value = target;
            }
            last = now;
            return value;
        }

        void jump() { value = Float.NaN; }
    }

    /** 0 to 1 over the given time since a moment, easing out: fast first, settling gently. */
    static float ease(long sinceNanos, float millis) {
        float t = Math.max(0f, Math.min(1f, (System.nanoTime() - sinceNanos) / (millis * 1_000_000f)));
        float inverse = 1f - t;
        return 1f - inverse * inverse * inverse;
    }

    static int alpha(int colour, float amount) {
        int a = Math.round((colour >>> 24) * Math.max(0f, Math.min(1f, amount)));
        return a << 24 | colour & 0xFFFFFF;
    }
}
