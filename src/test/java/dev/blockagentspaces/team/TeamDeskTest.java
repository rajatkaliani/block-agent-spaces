package dev.blockagentspaces.team;

import dev.blockagentspaces.model.Agent;
import dev.blockagentspaces.model.AgentState;
import dev.blockagentspaces.model.Command;
import dev.blockagentspaces.model.Run;
import dev.blockagentspaces.service.WorldState;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TeamDeskTest {
    private final WorldState state = new WorldState();
    private final TeamDesk desk = new TeamDesk(state);

    @Test void givingWorkQueuesACommandAndStartsNothingItself() {
        state.putAgent(agent("ada"));

        TeamDesk.Outcome outcome = desk.giveWork("ada", "", "", "  Fix the login bug  ");

        assertTrue(outcome.ok());
        Command command = state.commands().getFirst();
        assertEquals(Command.ASSIGN, command.type());
        assertEquals("Fix the login bug", command.args().get("title"));
        assertEquals(Command.Status.QUEUED, command.status());
        assertTrue(state.tasks().isEmpty(), "the ticket appears when the runner reports it, not before");
    }

    @Test void aNewAgentNeedsAKnownProviderAndSomeWork() {
        assertFalse(desk.giveWork("", "Ada", "claude", "   ").ok());
        assertFalse(desk.giveWork("", "Ada", "gpt", "Do it").ok());
        assertTrue(desk.giveWork("", "Ada", "Claude", "Do it").ok());
        assertEquals("claude", state.commands().getFirst().args().get("provider"));
    }

    @Test void workForAnAgentThatLeftIsRefused() {
        assertFalse(desk.giveWork("ghost", "", "", "Do it").ok());
        assertTrue(state.commands().isEmpty());
    }

    @Test void acceptingARunOnlyMarksItAndSaysNothingWasMerged() {
        state.putRun(new Run("r1", "ada", "T-1", Run.Status.SUCCEEDED, "", "agent/ada/T-1", "", List.of(), Run.Tests.PASSED, "", "", Run.Decision.PENDING, Instant.now(), null));

        TeamDesk.Outcome outcome = desk.decide("r1", "accept", "");

        assertTrue(outcome.message().contains("Nothing was merged"));
        assertEquals(Run.Decision.ACCEPTED, state.run("r1").orElseThrow().decision());
        assertEquals(Command.ACCEPT_RUN, state.commands().getFirst().type());
        assertTrue(state.commands().stream().noneMatch(command -> command.type().contains("merge") || command.type().contains("push")));
    }

    @Test void aRunStillGoingCannotBeDecided() {
        state.putRun(new Run("r1", "ada", "T-1", Run.Status.RUNNING, "", "", "", List.of(), Run.Tests.UNKNOWN, "", "", Run.Decision.PENDING, Instant.now(), null));
        assertFalse(desk.decide("r1", "accept", "").ok());
    }

    @Test void failuresAndSlowQueuesBecomeNoticesInPlainWords() {
        state.putAgent(agent("ada"));
        desk.giveWork("ada", "", "", "Fix the login bug");
        Command command = state.commands().getFirst();

        List<TeamDesk.Notice> waiting = desk.notices(Instant.now().plusSeconds(30));
        state.finishCommand(command.id(), false, "repository has uncommitted changes");
        List<TeamDesk.Notice> failed = desk.notices(Instant.now());

        assertEquals("waiting", waiting.getFirst().kind());
        assertTrue(waiting.getFirst().text().contains("waiting 30s for a runner"));
        assertEquals("failed", failed.getFirst().kind());
        assertTrue(failed.getFirst().text().endsWith("failed: repository has uncommitted changes"));
    }

    private static Agent agent(String id) { return new Agent(id, "Ada", AgentState.IDLE, "", "", "", "", "", "", "", List.of(), Instant.now()); }
}
