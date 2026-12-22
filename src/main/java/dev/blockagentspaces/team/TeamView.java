package dev.blockagentspaces.team;

import dev.blockagentspaces.model.Agent;
import dev.blockagentspaces.model.AgentState;
import dev.blockagentspaces.model.HumanRequest;
import dev.blockagentspaces.model.Run;
import dev.blockagentspaces.model.RunnerStatus;
import dev.blockagentspaces.model.Task;
import dev.blockagentspaces.service.WorldState;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The one place that decides what the game is allowed to claim about the team.
 * Every sign, figure and screen reads this, so "working" can never be shown without
 * also saying whether that is live, the last thing we heard, or only an example.
 */
public final class TeamView {
    /** A runner that says hello every few seconds is treated as gone after this long. */
    public static final Duration RUNNER_SILENCE = Duration.ofSeconds(20);
    /** Adapters without a heartbeat only post on change, so they get more patience. */
    public static final Duration ADAPTER_SILENCE = Duration.ofMinutes(2);

    private TeamView() { }

    public enum Known { LIVE, LAST_KNOWN, EXAMPLE }
    public enum Need { ANSWER, BLOCKED, FAILED, REVIEW, NONE }
    public enum SourceKind { LIVE, QUIET, RUNNER_OFFLINE, BRIDGE_OFFLINE, SAVED, EXAMPLE, EMPTY }

    public record Source(SourceKind kind, long quietSeconds, String line) {
        public boolean live() { return kind == SourceKind.LIVE; }
    }

    public record Member(String id, String name, AgentState state, Known known, long ageSeconds, String taskId, String taskTitle,
                         Need need, String needText, String needId, String provider, String role, String detail) {
        /** The state in words, never bare when we are not sure of it. */
        public String stateLabel() {
            return switch (known) {
                case LIVE -> state.name();
                case LAST_KNOWN -> "LAST KNOWN: " + state.name();
                case EXAMPLE -> "EXAMPLE: " + state.name();
            };
        }
        public String needLabel() {
            return switch (need) {
                case ANSWER -> "NEEDS YOUR ANSWER";
                case BLOCKED -> "BLOCKED";
                case FAILED -> "RUN FAILED";
                case REVIEW -> "READY FOR REVIEW";
                case NONE -> "";
            };
        }
        public boolean needsYou() { return need != Need.NONE; }
    }

    public record View(List<Member> members, List<Member> attention, Source source) {
        public Optional<Member> member(String id) { return members.stream().filter(member -> member.id().equals(id)).findFirst(); }
    }

    public static View of(WorldState state, Instant now) {
        Source source = source(state, now);
        Map<String, Task> tasks = state.tasks().stream().collect(Collectors.toMap(Task::id, task -> task, (first, second) -> first));
        List<HumanRequest> open = state.openRequests();
        List<Member> members = new ArrayList<>();
        for (Agent agent : state.agents()) {
            Known known = state.isDemo(agent) ? Known.EXAMPLE : source.live() ? Known.LIVE : Known.LAST_KNOWN;
            Optional<HumanRequest> request = open.stream().filter(candidate -> candidate.agentId().equals(agent.id())).findFirst();
            Optional<Run> run = state.latestRunFor(agent.id());
            Need need; String needText; String needId;
            if (request.isPresent()) { need = Need.ANSWER; needText = request.get().prompt(); needId = request.get().id(); }
            else if (agent.state() == AgentState.BLOCKED) { need = Need.BLOCKED; needText = agent.detail(); needId = ""; }
            else if (run.filter(Run::failedUnseen).isPresent()) { need = Need.FAILED; needText = run.get().summary(); needId = run.get().id(); }
            else if (run.filter(Run::awaitingReview).isPresent()) { need = Need.REVIEW; needText = run.get().summary(); needId = run.get().id(); }
            else { need = Need.NONE; needText = ""; needId = ""; }
            String taskId = agent.ticketId().isBlank() ? agent.taskId() : agent.ticketId();
            Task task = tasks.get(taskId);
            members.add(new Member(agent.id(), agent.displayName(), agent.state(), known, Math.max(0, Duration.between(agent.updatedAt(), now).getSeconds()),
                taskId, task == null ? "" : task.title(), need, needText, needId, agent.provider(), agent.isLead() ? "lead" : agent.role(), agent.detail()));
        }
        // Positions must not shuffle while you watch: the lead first, then by name.
        members.sort(Comparator.comparing((Member member) -> !member.role().equals("lead")).thenComparing(member -> member.name().toLowerCase()).thenComparing(Member::id));
        List<Member> attention = members.stream().filter(Member::needsYou)
            .sorted(Comparator.comparing(Member::need).thenComparing(Comparator.comparingLong(Member::ageSeconds).reversed())).toList();
        return new View(List.copyOf(members), attention, source);
    }

    static Source source(WorldState state, Instant now) {
        if (!state.bridgeAvailable()) return new Source(SourceKind.BRIDGE_OFFLINE, quiet(state, now), "BRIDGE OFFLINE" + heard(state, now));
        Optional<RunnerStatus> runner = state.runner();
        if (runner.isPresent()) {
            long quiet = Math.max(0, Duration.between(runner.get().lastHeardAt(), now).getSeconds());
            if (quiet > RUNNER_SILENCE.getSeconds()) return new Source(SourceKind.RUNNER_OFFLINE, quiet, "RUNNER OFFLINE, last heard " + Freshness.ago(quiet));
            return new Source(SourceKind.LIVE, quiet, "LIVE");
        }
        if (state.lastHeardAt().isPresent()) {
            long quiet = quiet(state, now);
            if (quiet > ADAPTER_SILENCE.getSeconds()) return new Source(SourceKind.QUIET, quiet, "NO UPDATES, last heard " + Freshness.ago(quiet));
            return new Source(SourceKind.LIVE, quiet, "LIVE");
        }
        if (state.showingDemoData()) return new Source(SourceKind.EXAMPLE, 0, "EXAMPLE DATA, not your agents");
        if (state.hasRestoredExternalData()) return new Source(SourceKind.SAVED, 0, "SAVED FROM LAST SESSION, nothing connected yet");
        return new Source(SourceKind.EMPTY, 0, "NO AGENTS YET");
    }

    private static long quiet(WorldState state, Instant now) {
        return state.lastHeardAt().map(heard -> Math.max(0, Duration.between(heard, now).getSeconds())).orElse(0L);
    }
    private static String heard(WorldState state, Instant now) {
        return state.lastHeardAt().map(ignored -> ", last heard " + Freshness.ago(quiet(state, now))).orElse("");
    }
}
