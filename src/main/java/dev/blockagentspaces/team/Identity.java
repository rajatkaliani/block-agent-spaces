package dev.blockagentspaces.team;

import java.util.Collection;
import java.util.Locale;

/**
 * Who an agent is, as distinct from what it is doing. Every agent gets one colour and a short
 * monogram, and both appear wherever the agent does: its cloak, its sign, its tile on the strip and
 * every list. The colour never changes with state, and the monogram says the same thing without colour.
 */
public final class Identity {
    /** Twelve colours chosen to stay apart from each other, including for common colour-blindness, and from the state colours' meanings. */
    public static final int[] COLOURS = {
        0x4C78C8, 0xE08A2B, 0x2FA39A, 0xC25AA8, 0x9BB23A, 0xF1E3B5,
        0x7A68D8, 0x4FB6E0, 0xE2C23E, 0x9A6B45, 0xEE8FB0, 0x8E9BB5,
    };
    // No red: red is kept for "needs you", the one signal that must never be mistaken for a person.
    public static final String[] NAMES = {"blue", "orange", "teal", "magenta", "lime", "cream", "violet", "sky", "yellow", "brown", "pink", "slate"};

    private Identity() { }

    /** The slot an id would like, before anyone else is considered. */
    public static int preferred(String id) { return Math.floorMod(id.hashCode() / 7, COLOURS.length); }

    /** The preferred slot if nobody has it, else the next free one, so no two agents share a colour until all twelve are taken. */
    public static int assign(String id, Collection<Integer> taken) {
        int preferred = preferred(id);
        for (int i = 0; i < COLOURS.length; i++) {
            int slot = (preferred + i) % COLOURS.length;
            if (!taken.contains(slot)) return slot;
        }
        return preferred;
    }

    public static int colour(int slot) { return COLOURS[Math.floorMod(slot, COLOURS.length)]; }
    public static String colourName(int slot) { return NAMES[Math.floorMod(slot, NAMES.length)]; }

    /**
     * Two or three characters that stand for a name: "Ada" is AD, "Agent 12" is A12, "Mary Ann" is MA.
     * A trailing number is kept because numbered agents differ only by it.
     */
    public static String monogram(String name) {
        String clean = name == null ? "" : name.trim();
        if (clean.isEmpty()) return "?";
        String[] words = clean.split("[\\s_\\-]+");
        String first = words[0].substring(0, 1).toUpperCase(Locale.ROOT);
        int end = clean.length(), start = end;
        while (start > 0 && Character.isDigit(clean.charAt(start - 1))) start--;
        if (start < end && start > 0) return first + clean.substring(Math.max(start, end - 2), end);
        if (words.length > 1 && !words[1].isEmpty()) return first + words[1].substring(0, 1).toUpperCase(Locale.ROOT);
        return words[0].length() > 1 ? first + words[0].substring(1, 2).toUpperCase(Locale.ROOT) : first;
    }
}
