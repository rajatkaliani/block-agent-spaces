package dev.blockagentspaces.world;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The block-by-block design of the observatory: an open oval deck under the sky, the lead at its
 * centre, agents in two wings to the east and west facing it, the ticket board across the north
 * end where nobody stands in front of it, and the knowledge graph overhead. Every agent stands on
 * a lamp that shows its state, so the lamp can never be mistaken for a neighbour's.
 *
 * <p>No Minecraft types are used, so the layout can be tested without a game. Blocks are named by
 * the mod's own block names (see {@link ObservatoryBlockNames}); everything that carries words or
 * moves (figures, plaques, the board's text, the graph) is drawn with display entities on top.
 * Coordinates are offsets from the north-west bottom corner; y 0 is the floor layer, north is -z
 * and the entrance is in the middle of the south side.</p>
 */
public final class ObservatoryPlan {
    public static final int WIDTH = 41, DEPTH = 31, HEIGHT = 8;
    public static final int CENTER_X = 20, CENTER_Z = 15;
    public static final int MAX_STATIONS = 12;

    /** The ticket board: a dark panel across the north end, lifted clear of the rim. */
    public static final int BOARD_Z = 2, BOARD_MIN_X = 10, BOARD_MAX_X = 30, BOARD_MIN_Y = 2, BOARD_MAX_Y = 6;
    public static final int ENTRANCE_Z = DEPTH - 1, ENTRANCE_MIN_X = 18, ENTRANCE_MAX_X = 22;
    /** Where the player is put after building: just inside the entrance, looking north at the team. */
    public static final Cell ARRIVAL = new Cell(CENTER_X, 1, DEPTH - 4);
    public static final Cell REVIEW_DESK = new Cell(26, 1, 26);
    public static final Cell SETUP_POST = new Cell(14, 1, 26);

    public record Cell(int x, int y, int z) {
        public Cell up(int by) { return new Cell(x, y + by, z); }
    }

    /** Where one agent stands: a floor marker, the lamp on it, and the direction the figure faces (towards the centre). */
    public record Station(int index, Cell marker, float yawDegrees) {
        public Cell lamp() { return marker.up(1); }
        /** The cell the figure stands in, on top of its lamp. */
        public Cell stand() { return marker.up(2); }
    }

    public static final Station LEAD = new Station(-1, new Cell(CENTER_X, 0, CENTER_Z), 0f);
    /** The east wing from the board end to the entrance end, placed by hand so figures never crowd; the west wing mirrors it. */
    private static final int[][] EAST_WING = {{31, 8}, {33, 11}, {35, 14}, {35, 18}, {33, 21}, {30, 23}};
    private static final List<Station> STATIONS = buildStations();

    private ObservatoryPlan() { }

    public static List<Station> stations() { return STATIONS; }

    private static List<Station> buildStations() {
        List<Station> list = new ArrayList<>();
        // The wings fill from the north end, nearest the board, alternating east and west, so a small
        // team is in view together from the entrance.
        for (int i = 0; i < MAX_STATIONS; i++) {
            int[] spot = EAST_WING[i / 2];
            int x = i % 2 == 0 ? spot[0] : WIDTH - 1 - spot[0], z = spot[1];
            // Yaw 0 looks south (+z) in the game and grows clockwise seen from above.
            float yaw = (float) Math.toDegrees(Math.atan2(-(CENTER_X - x), CENTER_Z - z));
            list.add(new Station(i, new Cell(x, 0, z), yaw));
        }
        return Collections.unmodifiableList(list);
    }

    /** Whether a cell lies inside the box the plan builds in; the stair outside it is the only thing that does not. */
    public static boolean inEnvelope(int x, int y, int z) { return x >= 0 && x < WIDTH && z >= 0 && z < DEPTH && y >= 0 && y <= HEIGHT; }

    public static boolean onDeck(int x, int z) {
        double dx = (x - CENTER_X) / 20.5, dz = (z - CENTER_Z) / 15.5;
        return x >= 0 && x < WIDTH && z >= 0 && z < DEPTH && dx * dx + dz * dz <= 1.0;
    }

    private static boolean rim(int x, int z) {
        return onDeck(x, z) && !(onDeck(x - 1, z) && onDeck(x + 1, z) && onDeck(x, z - 1) && onDeck(x, z + 1));
    }

    /**
     * Every block of the observatory for the given station lamps. {@code lamps} holds one lamp block
     * name per occupied station, in station order; {@code leadLamp} is null when there is no lead.
     */
    public static Map<Cell, String> blocks(List<String> lamps, String leadLamp) {
        Map<Integer, String> byStation = new LinkedHashMap<>();
        for (int i = 0; i < Math.min(lamps.size(), MAX_STATIONS); i++) byStation.put(i, lamps.get(i));
        return blocks(byStation, leadLamp);
    }

    /** The same, for a team whose occupied stations are not the first ones: station index to lamp block name. */
    public static Map<Cell, String> blocks(Map<Integer, String> lampsByStation, String leadLamp) {
        Map<Cell, String> blocks = new LinkedHashMap<>();
        for (int x = 0; x < WIDTH; x++) for (int z = 0; z < DEPTH; z++) {
            if (!onDeck(x, z)) continue;
            double distance = Math.hypot(x - CENTER_X, z - CENTER_Z);
            boolean path = x == CENTER_X && z > CENTER_Z + 5 && z < DEPTH;
            blocks.put(new Cell(x, 0, z), distance >= 4.5 && distance < 5.5 || path ? ObservatoryBlockNames.DECK_INLAY : ObservatoryBlockNames.DECK);
            boolean entrance = z >= ENTRANCE_Z - 1 && x >= ENTRANCE_MIN_X && x <= ENTRANCE_MAX_X;
            if (rim(x, z) && !entrance) {
                blocks.put(new Cell(x, 1, z), ObservatoryBlockNames.WALL);
                if ((x + z) % 4 == 0) blocks.put(new Cell(x, 2, z), ObservatoryBlockNames.BRASS);
            }
        }
        for (int x : new int[] {ENTRANCE_MIN_X - 1, ENTRANCE_MAX_X + 1}) for (int y = 1; y <= 3; y++) blocks.put(new Cell(x, y, ENTRANCE_Z), ObservatoryBlockNames.BRASS);
        for (int x = BOARD_MIN_X; x <= BOARD_MAX_X; x++) {
            blocks.put(new Cell(x, 1, BOARD_Z), ObservatoryBlockNames.WALL);
            for (int y = BOARD_MIN_Y; y <= BOARD_MAX_Y; y++) blocks.put(new Cell(x, y, BOARD_Z), ObservatoryBlockNames.BOARD);
            blocks.put(new Cell(x, BOARD_MAX_Y + 1, BOARD_Z), ObservatoryBlockNames.BRASS);
        }
        for (int dx = -1; dx <= 1; dx++) blocks.put(new Cell(REVIEW_DESK.x() + dx, 1, REVIEW_DESK.z()), dx == 0 ? ObservatoryBlockNames.BRASS : ObservatoryBlockNames.BOARD);
        blocks.put(SETUP_POST, ObservatoryBlockNames.WALL);
        blocks.put(SETUP_POST.up(1), ObservatoryBlockNames.BRASS);

        blocks.put(LEAD.marker(), ObservatoryBlockNames.BRASS);
        if (leadLamp != null) blocks.put(LEAD.lamp(), leadLamp);
        lampsByStation.forEach((index, lamp) -> {
            if (index < 0 || index >= MAX_STATIONS) return;
            Station station = STATIONS.get(index);
            blocks.put(station.marker(), ObservatoryBlockNames.PLINTH);
            blocks.put(station.lamp(), lamp);
        });
        return blocks;
    }

    public static String lampFor(String state, boolean known) {
        if (!known) return ObservatoryBlockNames.LAMP_UNKNOWN;
        return switch (state) {
            case "WORKING" -> ObservatoryBlockNames.LAMP_WORKING;
            case "BLOCKED" -> ObservatoryBlockNames.LAMP_BLOCKED;
            case "REVIEWING" -> ObservatoryBlockNames.LAMP_REVIEWING;
            case "COMPLETE" -> ObservatoryBlockNames.LAMP_COMPLETE;
            default -> ObservatoryBlockNames.LAMP_IDLE;
        };
    }
}
