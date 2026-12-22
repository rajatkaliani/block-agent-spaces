package dev.blockagentspaces.team;

import dev.blockagentspaces.model.Agent;

/** Gives every agent a figure and a cloak that stay the same for as long as its id does. */
public final class Looks {
    /** Head shapes, in the order the art generator writes them. The lead always wears the horns. */
    public static final String[] FIGURES = {"horns", "kiln", "lamp", "fin", "crate", "dome"};
    /** Cloak colours chosen to stay apart for common colour-blindness; mirrored in tools/art/palette.py. */
    public static final int[] CLOAKS = {0x4C78C8, 0xD9892B, 0x3FA98F, 0xB45AA0, 0x8C9C3A, 0xC8575A, 0x6E62C9, 0x8A8F9C};

    private Looks() { }

    public static int figure(Agent agent) { return figure(agent.id(), agent.isLead()); }
    public static int figure(String id, boolean lead) { return lead ? 0 : 1 + Math.floorMod(id.hashCode(), FIGURES.length - 1); }
    public static int cloak(String id) { return CLOAKS[Math.floorMod(id.hashCode() / 7, CLOAKS.length)]; }

    /** The figure's pose for a state; states with motion have two frames, "a" and "b". */
    public static String pose(String state, boolean known, boolean secondFrame) {
        if (!known) return "unknown";
        return switch (state) {
            case "WORKING" -> secondFrame ? "working_b" : "working_a";
            case "BLOCKED" -> secondFrame ? "blocked_b" : "blocked_a";
            case "REVIEWING" -> "reviewing";
            case "COMPLETE" -> "complete";
            default -> "idle";
        };
    }

    /** The private-use glyph for a state's shape, from the mod's icon font. */
    public static String icon(String state) {
        return switch (state) {
            case "WORKING" -> "\uE001";
            case "BLOCKED" -> "\uE002";
            case "REVIEWING" -> "\uE003";
            case "COMPLETE" -> "\uE004";
            case "UNKNOWN" -> "\uE005";
            case "QUESTION" -> "\uE006";
            case "FAILED" -> "\uE007";
            case "STAR" -> "\uE008";
            case "LINK" -> "\uE009";
            case "OFFLINE" -> "\uE00A";
            case "TICKET" -> "\uE00B";
            case "FILE" -> "\uE00C";
            case "REVIEW" -> "\uE00D";
            case "ARROW" -> "\uE00F";
            default -> "\uE000";
        };
    }
}
