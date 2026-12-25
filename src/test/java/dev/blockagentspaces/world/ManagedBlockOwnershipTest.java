package dev.blockagentspaces.world;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ManagedBlockOwnershipTest {
    @Test void onlyBuildsIntoAirForANewFootprint() {
        assertTrue(ManagedBlockOwnership.mayReplace(false, false, true));
        assertFalse(ManagedBlockOwnership.mayReplace(false, false, false));
    }

    @Test void protectsAnyManagedBlockChangeIncludingAir() {
        assertTrue(ManagedBlockOwnership.mayReplace(true, true, false));
        assertFalse(ManagedBlockOwnership.mayReplace(true, false, false));
        assertFalse(ManagedBlockOwnership.mayReplace(true, false, true));
    }

    @Test void aBlockPlacedWithANonDefaultStateIsStillOurs() {
        // The old store kept only the block id, so a south-facing sign never matched again.
        assertTrue(ManagedBlockOwnership.matchesRecorded("minecraft:oak_wall_sign", "minecraft:oak_wall_sign[facing=south,waterlogged=false]"));
        assertTrue(ManagedBlockOwnership.matchesRecorded("minecraft:oak_fence", "minecraft:oak_fence[east=true,north=false,south=false,waterlogged=false,west=true]"));
    }

    @Test void neighbourDrivenStateChangesAreNotPlayerEdits() {
        assertTrue(ManagedBlockOwnership.matchesRecorded(
            "minecraft:spruce_fence[east=false,north=false,south=false,waterlogged=false,west=false]",
            "minecraft:spruce_fence[east=true,north=false,south=false,waterlogged=false,west=true]"));
        assertTrue(ManagedBlockOwnership.matchesRecorded(
            "minecraft:spruce_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]",
            "minecraft:spruce_stairs[facing=north,half=bottom,shape=inner_left,waterlogged=false]"));
        assertTrue(ManagedBlockOwnership.matchesRecorded(
            "minecraft:lectern[facing=south,has_book=false,powered=false]",
            "minecraft:lectern[facing=south,has_book=true,powered=false]"));
    }

    @Test void aRealPlayerChangeIsNeverTreatedAsOurs() {
        assertFalse(ManagedBlockOwnership.matchesRecorded("minecraft:oak_planks", "minecraft:air"));
        assertFalse(ManagedBlockOwnership.matchesRecorded("minecraft:air", "minecraft:torch"));
        assertFalse(ManagedBlockOwnership.matchesRecorded("minecraft:oak_planks", "minecraft:spruce_planks"));
        assertFalse(ManagedBlockOwnership.matchesRecorded(
            "minecraft:spruce_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]",
            "minecraft:spruce_stairs[facing=east,half=bottom,shape=straight,waterlogged=false]"));
        assertFalse(ManagedBlockOwnership.matchesRecorded(
            "minecraft:spruce_trapdoor[facing=north,half=top,open=false,powered=false,waterlogged=false]",
            "minecraft:spruce_trapdoor[facing=north,half=top,open=true,powered=false,waterlogged=false]"));
        assertFalse(ManagedBlockOwnership.matchesRecorded(null, "minecraft:air"));
    }

    @Test
    void describesStatesTheWayTheGamePrintsThem() {
        assertEquals("minecraft:oak_fence[east=true,west=false]", ManagedBlockOwnership.describe("Block{minecraft:oak_fence}[east=true,west=false]"));
        assertEquals("minecraft:stone", ManagedBlockOwnership.describe("Block{minecraft:stone}"));
        assertEquals("minecraft:stone", ManagedBlockOwnership.describe("minecraft:stone"));
        assertEquals("", ManagedBlockOwnership.describe(null));
    }
}
