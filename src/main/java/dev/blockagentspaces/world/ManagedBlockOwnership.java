package dev.blockagentspaces.world;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Pure ownership rules shared by first builds and later reconciliations.
 *
 * <p>Blocks are described the way Minecraft prints them, for example
 * {@code minecraft:spruce_stairs[facing=north,half=top]}, so the rules can be tested without a game.</p>
 */
public final class ManagedBlockOwnership {
    /**
     * Properties the game changes by itself when neighbours change (fences connecting, stairs turning
     * a corner, a lectern receiving its book). A difference in one of these is not a player edit.
     */
    static final Set<String> SELF_ADJUSTING = Set.of(
        "north", "south", "east", "west", "up", "down", "shape", "waterlogged", "lit", "powered", "has_book",
        "snowy", "distance", "persistent", "in_wall", "attached", "occupied", "triggered", "enabled", "bottom");

    private ManagedBlockOwnership() { }

    /** A known managed block may change only when it is still what was recorded; air is also a player edit. */
    public static boolean mayReplace(boolean wasManaged, boolean matchesRecordedState, boolean isAir) {
        return wasManaged ? matchesRecordedState : isAir;
    }

    /**
     * Whether the block now in the world is still the one this installation placed.
     *
     * <p>The block itself must be the same. Every property that was recorded must still have its
     * recorded value, except the self-adjusting ones. Installations saved before block states were
     * recorded only stored the block id; for those the id alone decides, which is what lets worlds
     * saved by older versions refresh again.</p>
     */
    public static boolean matchesRecorded(String recorded, String actual) {
        if (recorded == null || actual == null) return false;
        if (!blockId(recorded).equals(blockId(actual))) return false;
        Map<String, String> now = properties(actual);
        for (Map.Entry<String, String> expected : properties(recorded).entrySet()) {
            if (SELF_ADJUSTING.contains(expected.getKey())) continue;
            if (!expected.getValue().equals(now.get(expected.getKey()))) return false;
        }
        return true;
    }

    /**
     * Turns the game's own printout of a block state, {@code Block{minecraft:oak_fence}[east=true]},
     * into the form these rules use, {@code minecraft:oak_fence[east=true]}.
     */
    public static String describe(String printedState) {
        if (printedState == null) return "";
        String text = printedState.trim();
        if (!text.startsWith("Block{")) return text;
        int close = text.indexOf('}');
        return close < 0 ? text : text.substring("Block{".length(), close) + text.substring(close + 1);
    }

    public static String blockId(String description) {
        int bracket = description.indexOf('[');
        return (bracket < 0 ? description : description.substring(0, bracket)).trim();
    }

    public static Map<String, String> properties(String description) {
        Map<String, String> properties = new HashMap<>();
        int open = description.indexOf('[');
        int close = description.lastIndexOf(']');
        if (open < 0 || close <= open) return properties;
        for (String pair : description.substring(open + 1, close).split(",")) {
            int equals = pair.indexOf('=');
            if (equals > 0) properties.put(pair.substring(0, equals).trim(), pair.substring(equals + 1).trim());
        }
        return properties;
    }
}
