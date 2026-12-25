package dev.blockagentspaces.team;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import dev.blockagentspaces.model.Agent;
import dev.blockagentspaces.model.AgentState;
import dev.blockagentspaces.service.WorldState;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class IdentityTest {
    @Test void monogramsStandForTheName() {
        assertEquals("AD", Identity.monogram("Ada"));
        assertEquals("A12", Identity.monogram("Agent 12"));
        assertEquals("A7", Identity.monogram("agent-7"));
        assertEquals("MA", Identity.monogram("Mary Ann"));
        assertEquals("K", Identity.monogram("k"));
        assertEquals("?", Identity.monogram(" "));
    }

    @Test void noTwoAgentsShareAColourUntilAllTwelveAreTaken() {
        WorldState state = new WorldState();
        Set<Integer> seen = new HashSet<>();
        for (int i = 0; i < 12; i++) {
            state.putAgent(agent("agent-" + i));
            seen.add(state.identity("agent-" + i));
        }
        assertEquals(12, seen.size());
    }

    @Test void anAgentKeepsItsColourWhenOthersComeAndGo() {
        WorldState state = new WorldState();
        for (String id : List.of("ada", "bo", "kit")) state.putAgent(agent(id));
        int bo = state.identity("bo");
        state.removeAgent("ada");
        for (int i = 0; i < 6; i++) state.putAgent(agent("new-" + i));
        state.putAgent(agent("bo"));
        assertEquals(bo, state.identity("bo"));
    }

    @Test void coloursSurviveASaveAndRestore() {
        WorldState state = new WorldState();
        for (String id : List.of("zed", "ada", "bo", "kit", "rui")) state.putAgent(agent(id));
        WorldState restored = new WorldState();
        restored.restore(state.snapshotForPersistence());
        for (String id : List.of("zed", "ada", "bo", "kit", "rui")) assertEquals(state.identity(id), restored.identity(id), id);
        assertNotEquals(restored.identity("ada"), restored.identity("bo"));
    }

    private static Agent agent(String id) {
        return new Agent(id, id, AgentState.IDLE, "", "", "", "", "", "", "", List.of(), java.time.Instant.now());
    }
}
