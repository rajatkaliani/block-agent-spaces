package dev.blockagentspaces.team;

import dev.blockagentspaces.model.Agent;
import dev.blockagentspaces.model.AgentState;
import dev.blockagentspaces.model.HumanRequest;
import dev.blockagentspaces.model.Run;
import dev.blockagentspaces.model.RunnerStatus;
import dev.blockagentspaces.service.WorldState;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TeamViewTest {
    private static final Instant NOW = Instant.parse("2026-12-22T12:00:00Z");

    @Test void exampleDataIsNeverPresentedAsLive() {
        WorldState state = new WorldState();
        state.setBridgeAvailable(true);
        state.seedExample();

        TeamView.View view = TeamView.of(state, Instant.now());

        assertEquals(TeamView.SourceKind.EXAMPLE, view.source().kind());
        assertTrue(view.members().stream().allMatch(member -> member.known() == TeamView.Known.EXAMPLE));
        assertTrue(view.members().getFirst().stateLabel().startsWith("EXAMPLE: "));
        assertEquals("Goat", view.members().getFirst().name(), "the lead keeps the first place");
    }

    @Test void theFirstRealUpdateRemovesTheExampleTeam() {
        WorldState state = new WorldState();
        state.setBridgeAvailable(true);
        state.seedExample();

        state.putAgent(agent("ada", AgentState.WORKING, NOW));
        state.markExternalUpdate();

        assertEquals(List.of("ada"), state.agents().stream().map(Agent::id).toList());
        assertTrue(state.nodes().isEmpty());
        assertFalse(state.showingDemoData());
    }

    @Test void aSilentRunnerTurnsEveryStateIntoLastKnown() {
        WorldState state = new WorldState();
        state.setBridgeAvailable(true);
        state.putAgent(agent("ada", AgentState.WORKING, NOW.minusSeconds(400)));
        state.heardFromRunner(new RunnerStatus("runner", "repo", Map.of(), NOW.minusSeconds(300)));

        TeamView.View view = TeamView.of(state, NOW);

        assertEquals(TeamView.SourceKind.RUNNER_OFFLINE, view.source().kind());
        assertEquals("RUNNER OFFLINE, last heard 5m ago", view.source().line());
        assertEquals("LAST KNOWN: WORKING", view.members().getFirst().stateLabel());
        assertEquals(400, view.members().getFirst().ageSeconds());
    }

    @Test void aRunnerHeardRecentlyIsLive() {
        WorldState state = new WorldState();
        state.setBridgeAvailable(true);
        state.putAgent(agent("ada", AgentState.WORKING, NOW.minusSeconds(40)));
        state.heardFromRunner(new RunnerStatus("runner", "repo", Map.of(), NOW.minusSeconds(3)));

        TeamView.View view = TeamView.of(state, NOW);

        assertTrue(view.source().live());
        assertEquals("WORKING", view.members().getFirst().stateLabel());
    }

    @Test void attentionPutsQuestionsFirstThenBlockedThenFailedThenReview() {
        WorldState state = new WorldState();
        state.setBridgeAvailable(true);
        state.heardFromRunner(new RunnerStatus("runner", "repo", Map.of(), NOW));
        state.putAgent(agent("review", AgentState.COMPLETE, NOW));
        state.putAgent(agent("failed", AgentState.IDLE, NOW));
        state.putAgent(agent("blocked", AgentState.BLOCKED, NOW));
        state.putAgent(agent("asking", AgentState.WORKING, NOW));
        state.putAgent(agent("fine", AgentState.WORKING, NOW));
        state.putRequest(new HumanRequest("q1", "asking", "approval", "Run npm install?", List.of("Allow", "Deny"), false, "", NOW, null));
        state.putRun(run("r1", "review", Run.Status.SUCCEEDED));
        state.putRun(run("r2", "failed", Run.Status.FAILED));

        TeamView.View view = TeamView.of(state, NOW);

        assertEquals(List.of("asking", "blocked", "failed", "review"), view.attention().stream().map(TeamView.Member::id).toList());
        assertEquals("Run npm install?", view.attention().getFirst().needText());
        assertEquals("q1", view.attention().getFirst().needId());
    }

    @Test void anAnsweredQuestionAndADecidedRunStopAskingForAttention() {
        WorldState state = new WorldState();
        state.setBridgeAvailable(true);
        state.heardFromRunner(new RunnerStatus("runner", "repo", Map.of(), NOW));
        state.putAgent(agent("ada", AgentState.WORKING, NOW));
        state.putRequest(new HumanRequest("q1", "ada", "question", "Which database?", List.of(), false, "", NOW, null));
        state.putRun(run("r1", "ada", Run.Status.SUCCEEDED));

        state.answerRequest("q1", "Postgres");
        assertEquals(TeamView.Need.REVIEW, TeamView.of(state, NOW).members().getFirst().need());
        state.decideRun("r1", Run.Decision.ACCEPTED);
        // A runner repeating the same finished run must not reopen a decision the player made.
        state.putRun(run("r1", "ada", Run.Status.SUCCEEDED));

        assertTrue(TeamView.of(state, NOW).attention().isEmpty());
        assertEquals("Postgres", state.requests().getFirst().answer());
    }

    @Test void agesReadShort() {
        assertEquals("now", Freshness.age(2));
        assertEquals("42s", Freshness.age(42));
        assertEquals("5m", Freshness.age(301));
        assertEquals("3h", Freshness.age(3 * 3600 + 5));
        assertEquals("2d", Freshness.age(2 * 86_400));
    }

    private static Agent agent(String id, AgentState state, Instant updated) {
        return new Agent(id, id, state, "", "", "", "", "", "", "detail of " + id, List.of(), updated);
    }
    private static Run run(String id, String agentId, Run.Status status) {
        return new Run(id, agentId, "t1", status, "summary", "branch", "", List.of("a.txt"), Run.Tests.PASSED, "3 passed", "", Run.Decision.PENDING, NOW, NOW);
    }
}
