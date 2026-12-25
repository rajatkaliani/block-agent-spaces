package dev.blockagentspaces.world;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class StationRosterTest {
    @Test void nobodyMovesWhenSomeoneJoinsOrLeaves() {
        Map<String, Integer> first = StationRoster.assign(Map.of(), List.of("ada", "bo", "cy"), 12);
        Map<String, Integer> afterLeave = StationRoster.assign(first, List.of("ada", "cy"), 12);
        Map<String, Integer> afterJoin = StationRoster.assign(afterLeave, List.of("ada", "cy", "di"), 12);

        assertEquals(Map.of("ada", 0, "bo", 1, "cy", 2), first);
        assertEquals(2, afterLeave.get("cy"), "cy stays put when bo leaves");
        assertEquals(1, afterJoin.get("di"), "the newcomer takes the freed station");
        assertEquals(0, afterJoin.get("ada"));
    }

    @Test void agentsBeyondTheStationsGetNoneAndNothingBreaks() {
        Map<String, Integer> roster = StationRoster.assign(Map.of(), List.of("a", "b", "c"), 2);
        assertEquals(2, roster.size());
        assertFalse(roster.containsKey("c"));
    }

    @Test void aSavedStationOutsideTheLayoutIsReassigned() {
        assertEquals(0, StationRoster.assign(Map.of("a", 40), List.of("a"), 12).get("a"));
    }
}
