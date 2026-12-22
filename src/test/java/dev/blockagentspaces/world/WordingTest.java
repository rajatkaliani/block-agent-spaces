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
        assertTrue(Wording.plaque(member).get(0).plain().endsWith("Ada"));
        assertEquals("WORKING 2m", Wording.plaque(member).get(1).plain());
        assertEquals("Fix the login test", Wording.caption(member).getFirst().plain());
    }

    @Test void aPlaqueNeverShowsABareStateWhenItIsOnlyTheLastOneKnown() {
        TeamView.Member member = member(TeamView.Known.LAST_KNOWN, AgentState.WORKING, TeamView.Need.NONE, 600);
        assertEquals("WAS WORKING", Wording.plaque(member).get(1).plain());
        assertEquals(Wording.STONE, Wording.plaque(member).get(1).spans().getFirst().colour(), "and it loses the working colour");
        assertEquals("last known 10m ago", Wording.caption(member).getFirst().plain());
    }

    @Test void needingThePlayerIsSaidInWordsNotOnlyColour() {
        assertEquals("NEEDS YOUR ANSWER", Wording.caption(member(TeamView.Known.LIVE, AgentState.WORKING, TeamView.Need.ANSWER, 5)).getFirst().plain());
    }

    @Test void exampleAgentsSayTheyAreNotReal() {
        TeamView.Member member = member(TeamView.Known.EXAMPLE, AgentState.WORKING, TeamView.Need.NONE, 5);
        assertEquals("EXAMPLE", Wording.plaque(member).get(1).plain());
        assertEquals("not a real agent", Wording.caption(member).getFirst().plain());
    }

    @Test void everyLaneHasTheSameNumberOfLinesAndCountsWhatItCannotList() {
        List<Task> tasks = new java.util.ArrayList<>();
        for (int i = 0; i < 9; i++) tasks.add(new Task("t" + i, "Ticket " + i, "", "open", Instant.EPOCH));
        TicketBoardPlanner.Board board = TicketBoardPlanner.plan(tasks);

        List<Wording.Line> ready = Wording.lane(board, TicketBoardPlanner.Lane.READY), done = Wording.lane(board, TicketBoardPlanner.Lane.ACCEPTED);

        assertEquals(ready.size(), done.size());
        assertEquals("READY  9", ready.getFirst().plain());
        assertEquals("+3 more", ready.get(7).plain());
        assertEquals("nothing here", done.get(1).plain());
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
