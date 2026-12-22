package dev.blockagentspaces.world;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SitePlannerTest {
    @Test void flatGroundPutsTheDeckDirectlyOnIt() {
        SitePlanner.Result result = SitePlanner.plan(surface((x, z) -> 63), 100, 200);
        assertTrue(result.isSuitable());
        assertEquals(64, result.site().floorY());
        assertEquals(0, result.site().drop());
        assertEquals(100 - 20, result.site().minX());
        assertEquals(200 - 15, result.site().minZ());
    }

    @Test void bumpyGroundAndTreesAreFineTheDeckRestsOnTheHighestPoint() {
        SitePlanner.Result result = SitePlanner.plan(surface((x, z) -> x == 105 && z == 203 ? 70 : 63 + (x % 3)), 100, 200);
        assertTrue(result.isSuitable(), result.problem());
        assertEquals(71, result.site().floorY(), "one above the tree top, so nothing is replaced");
        assertEquals(7, result.site().drop());
    }

    @Test void aSteepSlopeIsRefusedInWordsThatSayWhatToDo() {
        SitePlanner.Result result = SitePlanner.plan(surface((x, z) -> 60 + (x - 80)), 100, 200);
        assertFalse(result.isSuitable());
        assertTrue(result.problem().contains("too steep"));
        assertTrue(result.problem().contains("Nothing was changed"));
    }

    @Test void columnsOutsideTheOvalDeckDoNotCount() {
        // A cliff in the far corner of the bounding box is not under the deck.
        SitePlanner.Result result = SitePlanner.plan(surface((x, z) -> x == 80 && z == 185 ? 120 : 63), 100, 200);
        assertTrue(result.isSuitable());
        assertEquals(64, result.site().floorY());
    }

    @Test void theTopOfTheWorldIsRefused() {
        assertFalse(SitePlanner.plan(surface((x, z) -> 316), 0, 0).isSuitable());
    }

    private interface Height { int at(int x, int z); }
    private static SitePlanner.Surface surface(Height height) {
        return new SitePlanner.Surface() {
            @Override public int topY(int x, int z) { return height.at(x, z); }
            @Override public int buildLimit() { return 320; }
        };
    }
}
