package dev.blockagentspaces.world;

import java.util.LinkedHashMap;
import java.util.Map;

/** The names of the mod's own blocks and how much light each gives off. No Minecraft types, so plans can use it in tests. */
public final class ObservatoryBlockNames {
    public static final String NAMESPACE = "block_agent_spaces";
    public static final String DECK = "deck", DECK_INLAY = "deck_inlay", WALL = "wall", BRASS = "brass", BOARD = "board", PLINTH = "plinth";
    /** One lamp per state; each shows the state's shape and gives off a different amount of light. */
    public static final String LAMP_IDLE = "lamp_idle", LAMP_WORKING = "lamp_working", LAMP_BLOCKED = "lamp_blocked",
        LAMP_REVIEWING = "lamp_reviewing", LAMP_COMPLETE = "lamp_complete", LAMP_UNKNOWN = "lamp_unknown";

    public static final Map<String, Integer> LIGHT = new LinkedHashMap<>();
    static {
        for (String name : new String[] {DECK, WALL, BOARD, PLINTH}) LIGHT.put(name, 0);
        // The inlaid ring and path glow faintly so the deck can be found and crossed at night.
        LIGHT.put(DECK_INLAY, 7);
        LIGHT.put(BRASS, 4);
        LIGHT.put(LAMP_IDLE, 4); LIGHT.put(LAMP_WORKING, 13); LIGHT.put(LAMP_BLOCKED, 15);
        LIGHT.put(LAMP_REVIEWING, 11); LIGHT.put(LAMP_COMPLETE, 9); LIGHT.put(LAMP_UNKNOWN, 0);
    }

    private ObservatoryBlockNames() { }

    /** The block as the game prints it, e.g. block_agent_spaces:deck. */
    public static String id(String name) { return NAMESPACE + ":" + name; }
}
