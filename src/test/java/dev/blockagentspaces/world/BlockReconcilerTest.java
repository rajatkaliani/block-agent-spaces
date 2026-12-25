package dev.blockagentspaces.world;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class BlockReconcilerTest {
    private static final String DECK = "block_agent_spaces:deck", LAMP_A = "block_agent_spaces:lamp_idle", LAMP_B = "block_agent_spaces:lamp_working";

    @Test void aFirstBuildFillsEmptyCellsAndLeavesAnythingAlreadyThereAlone() {
        Map<String, String> world = new HashMap<>(Map.of("b", "minecraft:oak_log[axis=y]"));
        var result = BlockReconciler.plan(Map.of("a", DECK, "b", DECK), Map.of(), world::get, cell -> false, false);

        assertEquals(List.of(new BlockReconciler.Change<>("a", DECK)), result.changes());
        assertEquals(BlockReconciler.PLAYER, result.recorded().get("b"));
        assertEquals(1, result.newlyProtected());
    }

    @Test void onePlayerBlockDoesNotStopTheRestOfTheRoomUpdating() {
        Map<String, String> world = new HashMap<>(Map.of("lamp", LAMP_A, "floor", "minecraft:crafting_table"));
        var result = BlockReconciler.plan(Map.of("lamp", LAMP_B, "floor", DECK), Map.of("lamp", LAMP_A, "floor", DECK), world::get, cell -> false, false);

        assertEquals(List.of(new BlockReconciler.Change<>("lamp", LAMP_B)), result.changes(), "the lamp still follows the agent");
        assertEquals(BlockReconciler.PLAYER, result.recorded().get("floor"), "the crafting table is the player's");
    }

    @Test void aBlockThePlayerBrokeIsNotPutBack() {
        Map<String, String> world = new HashMap<>();
        var first = BlockReconciler.plan(Map.of("wall", DECK), Map.of("wall", DECK), world::get, cell -> false, false);
        var second = BlockReconciler.plan(Map.of("wall", DECK), first.recorded(), world::get, cell -> false, false);

        assertTrue(first.changes().isEmpty());
        assertTrue(second.changes().isEmpty(), "still not put back on later refreshes");
        assertEquals(0, second.newlyProtected(), "and only reported once");
    }

    @Test void askingForARebuildRestoresEmptiedCellsButNeverReplacesAPlayerBlock() {
        Map<String, String> world = new HashMap<>(Map.of("kept", "minecraft:chest[facing=north]"));
        Map<String, String> recorded = Map.of("gap", BlockReconciler.PLAYER, "kept", BlockReconciler.PLAYER);
        var result = BlockReconciler.plan(Map.of("gap", DECK, "kept", DECK), recorded, world::get, cell -> false, true);

        assertEquals(List.of(new BlockReconciler.Change<>("gap", DECK)), result.changes());
        assertEquals(BlockReconciler.PLAYER, result.recorded().get("kept"));
    }

    @Test void nothingChangesWhenTheWorldAlreadyMatches() {
        Map<String, String> world = new HashMap<>(Map.of("a", DECK));
        assertTrue(BlockReconciler.plan(Map.of("a", DECK), Map.of("a", DECK), world::get, cell -> false, false).changes().isEmpty());
    }

    @Test void theLampOfAnAgentWhoLeftIsRemovedOnlyIfItIsStillOurs() {
        Map<String, String> world = new HashMap<>(Map.of("lamp", LAMP_A, "post", "minecraft:torch", "stair", DECK));
        var result = BlockReconciler.plan(Map.of(), Map.of("lamp", LAMP_A, "post", DECK, "stair", DECK), world::get, "stair"::equals, false);

        assertEquals(List.of(new BlockReconciler.Change<>("lamp", "")), result.changes());
        assertEquals(DECK, result.recorded().get("stair"), "the stair outside the plan is kept");
        assertFalse(result.recorded().containsKey("lamp"));
    }
}
