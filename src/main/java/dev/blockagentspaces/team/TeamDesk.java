package dev.blockagentspaces.team;

import dev.blockagentspaces.model.Agent;
import dev.blockagentspaces.model.Command;
import dev.blockagentspaces.model.Run;
import dev.blockagentspaces.service.WorldState;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Everything the player can ask for from inside the game. Each request becomes a queued command
 * for the runner; nothing here runs an agent, touches a repository, merges or pushes.
 */
public final class TeamDesk {
    public static final List<String> PROVIDERS = List.of("claude", "codex");
    private static final Duration NOTICE_AGE = Duration.ofSeconds(90);
    private static final Duration SLOW_QUEUE = Duration.ofSeconds(8);

    private final WorldState state;

    public TeamDesk(WorldState state) { this.state = state; }

    public record Outcome(boolean ok, String message) {
        static Outcome ok(String message) { return new Outcome(true, message); }
        static Outcome refused(String message) { return new Outcome(false, message); }
    }

    /** A line for the player about work they queued: still waiting, done, or failed and why. */
    public record Notice(String id, String kind, String text) { }

    /** Queues work for an existing agent, or for a new one when agentId is empty. */
    public Outcome giveWork(String agentId, String newName, String provider, String title) {
        String work = clean(title, 400);
        if (work.isEmpty()) return Outcome.refused("Say what should be done first.");
        if (agentId == null || agentId.isBlank()) {
            String chosen = clean(provider, 64).toLowerCase(Locale.ROOT);
            if (!PROVIDERS.contains(chosen)) return Outcome.refused("Pick Claude or Codex for the new agent.");
            String name = clean(newName, 64);
            if (state.agents().size() >= WorldState.MAX_AGENTS) return Outcome.refused("The team is full (" + WorldState.MAX_AGENTS + " agents). Remove one first.");
            state.enqueue(Command.CREATE_AGENT, "", Map.of("name", name, "provider", chosen, "title", work));
            return Outcome.ok("Queued: a new " + chosen + " agent" + (name.isEmpty() ? "" : " called " + name) + " for \"" + shorten(work) + "\"");
        }
        Optional<Agent> agent = state.agents().stream().filter(candidate -> candidate.id().equals(agentId)).findFirst();
        if (agent.isEmpty()) return Outcome.refused("That agent is no longer on the team.");
        state.enqueue(Command.ASSIGN, agentId, Map.of("title", work));
        return Outcome.ok("Queued for " + agent.get().displayName() + ": \"" + shorten(work) + "\"");
    }

    public Outcome answer(String requestId, String text) {
        String answer = clean(text, 400);
        if (answer.isEmpty()) return Outcome.refused("The answer is empty.");
        return state.answerRequest(requestId, answer).map(request -> Outcome.ok("Answer sent.")).orElse(Outcome.refused("That question was already answered or withdrawn."));
    }

    /** Accept marks a run as reviewed and tells the runner; it never merges. Send back and retry queue more work. */
    public Outcome decide(String runId, String decision, String note) {
        Optional<Run> run = state.run(runId);
        if (run.isEmpty()) return Outcome.refused("That run is no longer listed.");
        if (!run.get().finished()) return Outcome.refused("That run is still going.");
        Map<String, String> args = Map.of("runId", runId, "taskId", run.get().taskId(), "branch", run.get().branch(), "note", clean(note, 400));
        switch (decision == null ? "" : decision) {
            case "accept" -> { state.decideRun(runId, Run.Decision.ACCEPTED); state.enqueue(Command.ACCEPT_RUN, run.get().agentId(), args); return Outcome.ok("Marked as accepted. Nothing was merged; the branch is yours to merge."); }
            case "send_back" -> { state.decideRun(runId, Run.Decision.SENT_BACK); state.enqueue(Command.SEND_BACK, run.get().agentId(), args); return Outcome.ok("Sent back with your note."); }
            case "retry" -> { state.decideRun(runId, Run.Decision.SENT_BACK); state.enqueue(Command.RETRY_RUN, run.get().agentId(), args); return Outcome.ok("Retry queued."); }
            default -> { return Outcome.refused("Unknown decision."); }
        }
    }

    public Outcome agentAction(String agentId, String action) {
        if (state.agents().stream().noneMatch(agent -> agent.id().equals(agentId))) return Outcome.refused("That agent is no longer on the team.");
        switch (action == null ? "" : action) {
            case "stop" -> { state.enqueue(Command.STOP, agentId, Map.of()); return Outcome.ok("Stop queued."); }
            case "remove" -> { state.enqueue(Command.REMOVE_AGENT, agentId, Map.of()); return Outcome.ok("Removal queued."); }
            default -> { return Outcome.refused("Unknown action."); }
        }
    }

    public void checkSetup() { state.enqueue(Command.CHECK_SETUP, "", Map.of()); }

    /** Recent news about queued work, newest first: failures, and anything waiting too long for a runner. */
    public List<Notice> notices(Instant now) {
        List<Notice> notices = new ArrayList<>();
        List<Command> commands = new ArrayList<>(state.commands());
        java.util.Collections.reverse(commands);
        for (Command command : commands) {
            long age = Duration.between(command.updatedAt(), now).getSeconds();
            String what = describe(command);
            if (command.status() == Command.Status.FAILED && age <= NOTICE_AGE.getSeconds())
                notices.add(new Notice(command.id(), "failed", what + " failed: " + (command.detail().isBlank() ? "the runner gave no reason" : command.detail())));
            else if (command.status() == Command.Status.QUEUED && age >= SLOW_QUEUE.getSeconds())
                notices.add(new Notice(command.id(), "waiting", what + " is waiting " + Freshness.age(age) + " for a runner to pick it up"));
            else if (command.status() == Command.Status.DONE && age <= 20 && !command.detail().isBlank())
                notices.add(new Notice(command.id(), "done", what + ": " + command.detail()));
        }
        return notices;
    }

    private String describe(Command command) {
        String who = state.agents().stream().filter(agent -> agent.id().equals(command.agentId())).map(Agent::displayName).findFirst().orElse(command.agentId());
        String title = shorten(command.args().getOrDefault("title", ""));
        return switch (command.type()) {
            case Command.CREATE_AGENT -> "New " + command.args().getOrDefault("provider", "") + " agent" + (title.isEmpty() ? "" : " for \"" + title + "\"");
            case Command.ASSIGN -> "\"" + title + "\" for " + who;
            case Command.STOP -> "Stopping " + who;
            case Command.REMOVE_AGENT -> "Removing " + who;
            case Command.RETRY_RUN -> "Retry for " + who;
            case Command.SEND_BACK -> "Sending work back to " + who;
            case Command.ACCEPT_RUN -> "Accepting " + who + "'s run";
            case Command.CHECK_SETUP -> "Setup check";
            default -> command.type();
        };
    }

    private static String shorten(String text) { return text.length() <= 48 ? text : text.substring(0, 47) + "…"; }
    private static String clean(String text, int max) {
        if (text == null) return "";
        String trimmed = text.replaceAll("\\p{Cntrl}", " ").trim();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
    }
}
