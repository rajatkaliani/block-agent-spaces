package dev.blockagentspaces.team;

import dev.blockagentspaces.model.Agent;

/** Gives every agent a figure that stays the same for as long as its id does; its colour comes from {@link Identity}. */
public final class Looks {
    /** Head shapes, in the order the art generator writes them. The lead always wears the horns. */
    public static final String[] FIGURES = {"horns", "kiln", "lamp", "fin", "crate", "dome"};

    private Looks() { }

    public static int figure(Agent agent) { return figure(agent.id(), agent.isLead()); }
    public static int figure(String id, boolean lead) { return lead ? 0 : 1 + Math.floorMod(id.hashCode(), FIGURES.length - 1); }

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
