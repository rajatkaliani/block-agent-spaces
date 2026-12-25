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
        SitePlanner.Result result = SitePlanner.plan(surface((x, z) -> x == 105 && z == 203 ? 68 : 63 + (x % 3)), 100, 200);
        assertTrue(result.isSuitable(), result.problem());
        assertFalse(result.site().moved(), "ground this even is used where the player stands");
        assertEquals(69, result.site().floorY(), "one above the tree top, so nothing is replaced");
        assertEquals(5, result.site().drop());
    }

    @Test void onAHillsideItMovesToGentlerGroundNearbyAndSaysWhere() {
        // Steep to the west of x = 100, level to the east of it.
        SitePlanner.Result result = SitePlanner.plan(surface((x, z) -> x < 100 ? 64 + (100 - x) : 64), 100, 200);
        assertTrue(result.isSuitable(), result.problem());
        assertTrue(result.site().moved());
        assertEquals(0, result.site().drop());
        assertEquals("24 blocks east", result.site().movedWords());
    }

    @Test void aSlopeWithNothingBetterNearbyIsStillBuiltOn() {
        SitePlanner.Result result = SitePlanner.plan(surface((x, z) -> 60 + (x - 50) / 2), 100, 200);
        assertTrue(result.isSuitable(), result.problem());
        assertEquals(20, result.site().drop());
    }

    @Test void onlyACliffIsRefusedInWordsThatSayWhatToDo() {
        SitePlanner.Result result = SitePlanner.plan(surface((x, z) -> 60 + (x - 20) * 2), 100, 200);
        assertFalse(result.isSuitable());
        assertTrue(result.problem().contains("too steep"));
        assertTrue(result.problem().contains("Nothing was changed"));
    }

    @Test void columnsOutsideTheOvalDeckDoNotCount() {
        // A cliff in the far corner of the bounding box is not under the deck.
        SitePlanner.Result result = SitePlanner.plan(surface((x, z) -> x == 80 && z == 185 ? 67 : 63), 100, 200);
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
