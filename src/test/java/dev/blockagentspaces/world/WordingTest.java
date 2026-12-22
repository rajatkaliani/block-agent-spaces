package dev.blockagentspaces.world;

import dev.blockagentspaces.model.AgentState;
import dev.blockagentspaces.model.Task;
import dev.blockagentspaces.team.TeamView;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WordingTest {
    @Test void aLivePlaqueSaysTheStateAndItsAge() {
        TeamView.Member member = member(TeamView.Known.LIVE, AgentState.WORKING, TeamView.Need.NONE, 125);
        assertTrue(Wording.plaque(member, 0x4C78C8).get(0).plain().endsWith("Ada"));
        assertTrue(Wording.plaque(member, 0x4C78C8).get(1).plain().endsWith(" WORKING 2m"), "the second line is the state: shape, word, age");
        assertEquals(0x4C78C8, Wording.plaque(member, 0x4C78C8).get(0).spans().getFirst().colour(), "the first line carries the agent's own colour");
        assertEquals("Fix the login test", Wording.caption(member).getFirst().plain());
    }

    @Test void aPlaqueNeverShowsABareStateWhenItIsOnlyTheLastOneKnown() {
        TeamView.Member member = member(TeamView.Known.LAST_KNOWN, AgentState.WORKING, TeamView.Need.NONE, 600);
        assertTrue(Wording.plaque(member, 0x4C78C8).get(1).plain().endsWith(" WAS WORKING"));
        assertEquals(Wording.STONE, Wording.plaque(member, 0x4C78C8).get(1).spans().getFirst().colour(), "and it loses the working colour");
        assertEquals("last known 10m ago", Wording.caption(member).getFirst().plain());
    }

    @Test void needingThePlayerIsSaidInWordsNotOnlyColour() {
        assertEquals("NEEDS YOUR ANSWER", Wording.caption(member(TeamView.Known.LIVE, AgentState.WORKING, TeamView.Need.ANSWER, 5)).getFirst().plain());
    }

    @Test void exampleAgentsSayTheyAreNotReal() {
        TeamView.Member member = member(TeamView.Known.EXAMPLE, AgentState.WORKING, TeamView.Need.NONE, 5);
        assertTrue(Wording.plaque(member, 0x4C78C8).get(1).plain().endsWith(" EXAMPLE"));
        assertEquals("not a real agent", Wording.caption(member).getFirst().plain());
    }

    @Test void everyLaneHasTheSameNumberOfLinesAndCountsWhatItCannotList() {
        List<Task> tasks = new java.util.ArrayList<>();
        for (int i = 0; i < 9; i++) tasks.add(new Task("t" + i, "Ticket " + i, "", "open", Instant.EPOCH));
        tasks.add(new Task("b", "Stuck", "", "blocked", Instant.EPOCH));
        TicketBoardPlanner.Board board = TicketBoardPlanner.plan(tasks);

        List<Wording.Line> ready = Wording.laneCards(board, TicketBoardPlanner.Lane.READY), done = Wording.laneCards(board, TicketBoardPlanner.Lane.ACCEPTED);

        assertEquals(Wording.LANE_LINES, ready.size());
        assertEquals(ready.size(), done.size());
        assertEquals("+3 more", ready.get(6).plain());
        assertEquals("nothing here", done.getFirst().plain());
        assertEquals("9", Wording.laneCount(board, TicketBoardPlanner.Lane.READY).getFirst().plain());
        assertTrue(Wording.laneCount(board, TicketBoardPlanner.Lane.BLOCKED).getFirst().plain().endsWith(" 1"), "a blocked ticket gets a shape as well as a colour");
    }

    @Test void theSetupPostSaysInWordsWhetherAgentsCanBeStarted() {
        TeamView.Source live = new TeamView.Source(TeamView.SourceKind.LIVE, 0, "LIVE");
        assertTrue(Wording.setupPost(live, 0, false).get(1).plain().endsWith("NOT CONNECTED"));
        assertTrue(Wording.setupPost(live, 2, true).get(1).plain().endsWith("2 THINGS MISSING"));
        assertTrue(Wording.setupPost(live, 0, true).get(1).plain().endsWith("READY"));
        assertTrue(Wording.setupPost(new TeamView.Source(TeamView.SourceKind.RUNNER_OFFLINE, 90, "x"), 0, true).get(1).plain().endsWith("OFFLINE"));
    }

    @Test void theBannerIsSilentWhenLiveAndPlainWhenNot() {
        assertTrue(Wording.banner(new TeamView.Source(TeamView.SourceKind.LIVE, 0, "LIVE")).isEmpty());
        List<Wording.Line> offline = Wording.banner(new TeamView.Source(TeamView.SourceKind.RUNNER_OFFLINE, 240, "RUNNER OFFLINE, last heard 4m ago"));
        assertTrue(offline.getFirst().plain().endsWith("RUNNER OFFLINE, last heard 4m ago"));
        assertEquals("States shown are the last ones known.", offline.get(1).plain());
    }

    private static TeamView.Member member(TeamView.Known known, AgentState state, TeamView.Need need, long age) {
        return new TeamView.Member("ada", "Ada", state, known, age, "T-1", "Fix the login test", need, "Which database?", "q1", "claude", "developer", "");
    }
}
