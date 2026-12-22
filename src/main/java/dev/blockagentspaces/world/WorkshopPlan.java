package dev.blockagentspaces.world;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The block-by-block design of the installation: an open timber workshop arranged around a dark
 * round stage on which the knowledge graph floats.
 *
 * <p>The plan has no Minecraft dependencies and does not depend on the published state, so it can be
 * tested and previewed without a game, and a bridge update never has to move a block. Everything
 * that changes with state (agents, tickets, the graph) is drawn with display entities on top of
 * it. Blocks are written the way Minecraft prints them, e.g. {@code minecraft:lantern[hanging=true]}.
 * Coordinates are offsets from the north-west bottom corner; y 0 is the floor layer, north is -z and
 * the entrance is on the south side.</p>
 */
public final class WorkshopPlan {
    public static final int WIDTH = FlatPatchPlanner.WIDTH;
    public static final int DEPTH = FlatPatchPlanner.DEPTH;
    public static final int HEIGHT = FlatPatchPlanner.CLEARANCE_HEIGHT;

    /** Centre of the round graph stage. */
    public static final int GRAPH_X = 20;
    public static final int GRAPH_Z = 15;
    /** Radius in blocks of the dark disc; graph nodes stay inside {@link #GRAPH_NODE_RADIUS}. */
    public static final double GRAPH_FLOOR_RADIUS = 7.5;
    public static final double GRAPH_NODE_RADIUS = 6.6;

    /** The ticket board is a recessed dark panel in the north wall, facing the entrance. */
    public static final int BOARD_Z = 1;
    public static final int BOARD_MIN_X = 12;
    public static final int BOARD_MAX_X = 28;
    public static final int BOARD_MIN_Y = 2;
    public static final int BOARD_MAX_Y = 6;
    public static final int BOARD_LANE_WIDTH = 3;
    public static final int BOARD_FIRST_LANE_X = 13;

    /** Goat stands on the low stage in front of the board, at the far end of the brick path. */
    public static final Spot GOAT = new Spot(20, 1, 4, Facing.SOUTH);
    public static final Cell TEAM_LOG_LECTERN = new Cell(14, 1, 6);
    /** Two lecterns where the path meets the graph stage. */
    public static final Cell FULL_GRAPH_CONTROL = new Cell(18, 1, 24);
    public static final Cell RESET_GRAPH_CONTROL = new Cell(22, 1, 24);
    public static final int GATE_Z = 29;

    private static final String PLANKS = "minecraft:oak_planks";
    private static final String GALLERY_FLOOR = "minecraft:spruce_planks";
    private static final String WALL = "minecraft:mud_bricks";
    private static final String POST = "minecraft:stripped_spruce_log[axis=y]";
    private static final String BEAM_X = "minecraft:stripped_spruce_log[axis=x]";
    private static final String BEAM_Z = "minecraft:stripped_spruce_log[axis=z]";
    private static final String PATH = "minecraft:bricks";
    private static final String DARK = "minecraft:polished_blackstone";
    private static final String DARK_RING = "minecraft:polished_blackstone_bricks";
    private static final String HANGING_LANTERN = "minecraft:lantern[hanging=true,waterlogged=false]";
    private static final String STANDING_LANTERN = "minecraft:lantern[hanging=false,waterlogged=false]";
    private static final String DESK_TOP = "minecraft:spruce_slab[type=top,waterlogged=false]";
    private static final String STAGE = "minecraft:spruce_slab[type=bottom,waterlogged=false]";
    private static final String STAGE_PATH = "minecraft:brick_slab[type=bottom,waterlogged=false]";
    private static final String HEDGE = "minecraft:oak_leaves[distance=7,persistent=true,waterlogged=false]";

    private static final int[] BAY_CENTRES = {9, 15, 21};
    private static final int[] BAY_POSTS = {6, 12, 18, 24};
    private static final String[] WORKSHOP_TABLES = {
        "minecraft:fletching_table", "minecraft:cartography_table", "minecraft:smithing_table",
        "minecraft:loom[facing=east]", "minecraft:crafting_table", "minecraft:bookshelf"};
    private static final String[] DESK_PROPS = {
        "minecraft:potted_fern", "minecraft:candle[candles=3,lit=true,waterlogged=false]", "minecraft:potted_bamboo",
        "minecraft:potted_azure_bluet", "minecraft:candle[candles=2,lit=true,waterlogged=false]", "minecraft:potted_dandelion"};
    private static final String[] RUGS = {
        "minecraft:orange_carpet", "minecraft:cyan_carpet", "minecraft:lime_carpet",
        "minecraft:yellow_carpet", "minecraft:light_blue_carpet", "minecraft:pink_carpet"};

    private static final List<Desk> DESKS = desks();
    private static final Map<Cell, String> BLOCKS = Collections.unmodifiableMap(build());

    private WorkshopPlan() { }

    /** Every block this installation places. Cells of the envelope that are not listed stay air. */
    public static Map<Cell, String> blocks() { return BLOCKS; }

    /** Desk bays in the order agents fill them: alternating west and east, nearest Goat first. */
    public static List<Desk> desks() {
        if (DESKS != null) return DESKS;
        Desk[] desks = new Desk[BAY_CENTRES.length * 2];
        for (int bay = 0; bay < BAY_CENTRES.length; bay++) {
            int z = BAY_CENTRES[bay];
            desks[bay * 2] = new Desk(new Spot(4, 1, z, Facing.EAST), new Cell(5, 1, z));
            desks[bay * 2 + 1] = new Desk(new Spot(WIDTH - 5, 1, z, Facing.WEST), new Cell(WIDTH - 6, 1, z));
        }
        return List.of(desks);
    }

    public static boolean isBoard(int x, int y, int z) {
        return z >= BOARD_Z && z <= BOARD_Z + 1 && x >= BOARD_MIN_X && x <= BOARD_MAX_X && y >= BOARD_MIN_Y && y <= BOARD_MAX_Y;
    }

    /** The dark disc under the graph; clicking it clears the graph focus. */
    public static boolean isGraphFloor(int x, int y, int z) {
        return y == 0 && distanceFromGraph(x, z) <= GRAPH_FLOOR_RADIUS;
    }

    public static boolean isInside(int x, int y, int z) {
        return x >= 0 && x < WIDTH && y >= 0 && y < HEIGHT && z >= 0 && z < DEPTH;
    }

    private static double distanceFromGraph(int x, int z) { return Math.hypot(x - GRAPH_X, z - GRAPH_Z); }

    private static Map<Cell, String> build() {
        Map<Cell, String> plan = new LinkedHashMap<>();
        floor(plan);
        northWall(plan);
        stage(plan);
        gallery(plan, false);
        gallery(plan, true);
        entrance(plan);
        controls(plan);
        return plan;
    }

    private static void floor(Map<Cell, String> plan) {
        for (int x = 0; x < WIDTH; x++) for (int z = 0; z < DEPTH; z++) {
            double distance = distanceFromGraph(x, z);
            boolean edge = x == 0 || x == WIDTH - 1 || z == 0 || z == DEPTH - 1;
            boolean centreLine = Math.abs(x - GRAPH_X) <= 1;
            String block;
            if (edge) block = (x == 0 || x == WIDTH - 1) ? BEAM_Z : BEAM_X;
            else if (distance <= 0.5) block = "minecraft:lodestone";
            else if (distance <= GRAPH_FLOOR_RADIUS) block = distance > 3.5 && distance <= 4.5 ? DARK_RING : DARK;
            else if (distance <= 9.5) block = PATH;
            else if (centreLine && z >= 2) block = PATH;
            else if (Math.abs(x - GRAPH_X) == 2 && z >= 25) block = BEAM_Z;
            else if (x <= 7 || x >= WIDTH - 8) block = GALLERY_FLOOR;
            else block = PLANKS;
            plan.put(new Cell(x, 0, z), block);
        }
    }

    private static void northWall(Map<Cell, String> plan) {
        for (int x = 3; x <= WIDTH - 4; x++) {
            boolean board = x >= BOARD_MIN_X - 1 && x <= BOARD_MAX_X + 1;
            for (int y = 1; y <= (board ? BOARD_MAX_Y : 4); y++) {
                boolean panel = x >= BOARD_MIN_X && x <= BOARD_MAX_X && y >= BOARD_MIN_Y;
                plan.put(new Cell(x, y, 1), panel ? DARK : WALL);
            }
            if (!board) plan.put(new Cell(x, 5, 1), "minecraft:spruce_slab[type=bottom,waterlogged=false]");
        }
        // A timber frame stands one block proud of the wall so the board sits in a shadowed recess.
        for (int x : new int[] {BOARD_MIN_X - 2, BOARD_MAX_X + 2}) {
            for (int y = 1; y <= 6; y++) { plan.put(new Cell(x, y, 2), POST); plan.put(new Cell(x, y, 1), POST); }
        }
        for (int x = BOARD_MIN_X - 2; x <= BOARD_MAX_X + 2; x++) { plan.put(new Cell(x, 7, 2), BEAM_X); plan.put(new Cell(x, 7, 1), BEAM_X); }
        plan.put(new Cell(BOARD_MIN_X - 1, 6, 2), HANGING_LANTERN);
        plan.put(new Cell(BOARD_MAX_X + 1, 6, 2), HANGING_LANTERN);
        for (int x : new int[] {3, WIDTH - 4}) for (int y = 1; y <= 5; y++) plan.put(new Cell(x, y, 1), POST);
        // Shelving against the side wings.
        String[] shelf = {"minecraft:bookshelf", "minecraft:barrel[facing=up,open=false]", "minecraft:bookshelf", "minecraft:bookshelf"};
        for (int i = 0; i < shelf.length; i++) {
            plan.put(new Cell(5 + i, 1, 2), shelf[i]);
            plan.put(new Cell(WIDTH - 6 - i, 1, 2), shelf[i]);
        }
        plan.put(new Cell(5, 2, 2), "minecraft:bookshelf");
        plan.put(new Cell(7, 2, 2), STANDING_LANTERN);
        plan.put(new Cell(8, 2, 2), "minecraft:potted_fern");
        plan.put(new Cell(WIDTH - 6, 2, 2), "minecraft:bookshelf");
        plan.put(new Cell(WIDTH - 8, 2, 2), STANDING_LANTERN);
        plan.put(new Cell(WIDTH - 9, 2, 2), "minecraft:potted_fern");
    }

    private static void stage(Map<Cell, String> plan) {
        for (int x = 15; x <= 25; x++) for (int z = 2; z <= 5; z++)
            plan.put(new Cell(x, 1, z), Math.abs(x - GRAPH_X) <= 1 ? STAGE_PATH : STAGE);
        plan.put(TEAM_LOG_LECTERN, "minecraft:lectern[facing=south,has_book=false,powered=false]");
    }

    /** A pergola of three desk bays along one side; {@code east} mirrors it. */
    private static void gallery(Map<Cell, String> plan, boolean east) {
        for (int z = 5; z <= 25; z++) {
            put(plan, east, 1, 1, z, WALL);
            put(plan, east, 1, 2, z, z % 6 == 3 ? "minecraft:spruce_trapdoor[facing=" + (east ? "west" : "east") + ",half=bottom,open=true,powered=false,waterlogged=false]" : WALL);
            put(plan, east, 1, 5, z, BEAM_Z);
        }
        for (int z : new int[] {5, 25}) for (int y = 1; y <= 4; y++) put(plan, east, 1, y, z, POST);
        for (int z : BAY_POSTS) {
            for (int y = 1; y <= 4; y++) { put(plan, east, 1, y, z, POST); put(plan, east, 7, y, z, POST); }
            for (int x = 2; x <= 7; x++) put(plan, east, x, 5, z, BEAM_X);
            put(plan, east, 4, 4, z, HANGING_LANTERN);
        }
        for (int z = BAY_POSTS[0]; z <= BAY_POSTS[BAY_POSTS.length - 1]; z++) if (plan.get(mirror(east, 7, 5, z)) == null) put(plan, east, 7, 5, z, BEAM_Z);
        for (int bay = 0; bay < BAY_CENTRES.length; bay++) {
            int z = BAY_CENTRES[bay];
            int index = bay * 2 + (east ? 1 : 0);
            put(plan, east, 5, 1, z - 1, DESK_TOP);
            put(plan, east, 5, 1, z, DESK_TOP);
            put(plan, east, 5, 1, z + 1, "minecraft:barrel[facing=up,open=false]");
            put(plan, east, 5, 2, z + 1, DESK_PROPS[index]);
            put(plan, east, 2, 1, z - 2, WORKSHOP_TABLES[index]);
            put(plan, east, 2, 1, z + 2, "minecraft:bookshelf");
            put(plan, east, 2, 2, z + 2, index % 2 == 0 ? STANDING_LANTERN : "minecraft:potted_fern");
            for (int dz = -1; dz <= 1; dz++) for (int x = 3; x <= 4; x++) put(plan, east, x, 1, z + dz, RUGS[index]);
        }
    }

    private static void entrance(Map<Cell, String> plan) {
        for (int x = 3; x <= WIDTH - 4; x++) {
            if (Math.abs(x - GRAPH_X) <= 3) continue;
            plan.put(new Cell(x, 1, GATE_Z), HEDGE);
        }
        for (int x : new int[] {GRAPH_X - 3, GRAPH_X + 3}) {
            for (int y = 1; y <= 4; y++) plan.put(new Cell(x, y, GATE_Z), POST);
        }
        for (int x = GRAPH_X - 4; x <= GRAPH_X + 4; x++) plan.put(new Cell(x, 5, GATE_Z), BEAM_X);
        plan.put(new Cell(GRAPH_X - 2, 4, GATE_Z), HANGING_LANTERN);
        plan.put(new Cell(GRAPH_X + 2, 4, GATE_Z), HANGING_LANTERN);
        for (int x : new int[] {3, WIDTH - 4}) {
            plan.put(new Cell(x, 1, GATE_Z), POST);
            plan.put(new Cell(x, 2, GATE_Z), STANDING_LANTERN);
        }
    }

    private static void controls(Map<Cell, String> plan) {
        plan.put(FULL_GRAPH_CONTROL, "minecraft:lectern[facing=south,has_book=false,powered=false]");
        plan.put(RESET_GRAPH_CONTROL, "minecraft:lectern[facing=south,has_book=false,powered=false]");
    }

    private static void put(Map<Cell, String> plan, boolean east, int x, int y, int z, String block) {
        plan.put(mirror(east, x, y, z), block);
    }

    private static Cell mirror(boolean east, int x, int y, int z) { return new Cell(east ? WIDTH - 1 - x : x, y, z); }

    public enum Facing {
        NORTH(180), EAST(270), SOUTH(0), WEST(90);
        private final float yaw;
        Facing(float yaw) { this.yaw = yaw; }
        /** Minecraft yaw in degrees for something looking this way. */
        public float yaw() { return yaw; }
    }

    public record Cell(int x, int y, int z) { }
    /** Where a figure stands (on top of the block below {@code y}) and which way it looks. */
    public record Spot(int x, int y, int z, Facing facing) { }
    /** An agent's place and the desk cell its terminal sits on. */
    public record Desk(Spot seat, Cell terminal) { }
}
