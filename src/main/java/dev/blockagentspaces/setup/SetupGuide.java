package dev.blockagentspaces.setup;

import dev.blockagentspaces.model.RunnerStatus;
import dev.blockagentspaces.team.Freshness;
import dev.blockagentspaces.team.TeamView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What stands between a fresh install and agents working on the player's own repo, as a short list
 * of steps that each say whether they are done and, when they are not, exactly what to do. It only
 * reports what the game has itself seen: a check from a runner that has gone quiet is "last known".
 */
public final class SetupGuide {
    private SetupGuide() { }

    public enum Mark {
        DONE("done"), TODO("to do"), PROBLEM("problem"), WAS("last known");
        private final String words;
        Mark(String words) { this.words = words; }
        public String words() { return words; }
    }

    /** Whether agents can be worked with yet, and if not, the one thing that stands in the way. */
    public enum Readiness {
        READY("Ready."),
        PRACTICE("Ready in practice mode: no model is called."),
        NO_RUNNER("The runner is not started."),
        RUNNER_QUIET("The runner stopped answering."),
        NOT_A_REPO("The runner is not pointed at a git repository."),
        NO_AGENT_TOOL("Neither Claude nor Codex is signed in.");
        private final String words;
        Readiness(String words) { this.words = words; }
        public String words() { return words; }
        public boolean ready() { return this == READY || this == PRACTICE; }
    }

    /**
     * Agents can be worked with once a runner is connected to a git repository and has an agent tool it can use:
     * Claude or Codex signed in on this computer, or practice mode, which is ready by itself because it calls no model.
     */
    public static Readiness readiness(Optional<RunnerStatus> runner, TeamView.Source source) {
        if (runner.isEmpty()) return Readiness.NO_RUNNER;
        if (source.kind() == TeamView.SourceKind.RUNNER_OFFLINE) return Readiness.RUNNER_QUIET;
        Map<String, String> checks = runner.get().checks();
        for (String needed : new String[] {"git", "repo"}) if (checks.getOrDefault(needed, "ok").startsWith("missing")) return Readiness.NOT_A_REPO;
        if (checks.getOrDefault("mode", "").contains("practice")) return Readiness.PRACTICE;
        return RunnerStatus.ok(checks.get("claude")) || RunnerStatus.ok(checks.get("codex")) ? Readiness.READY : Readiness.NO_AGENT_TOOL;
    }

    /** The command that starts the runner, with the place it was written on this computer filled in. */
    public static String startCommand(String runnerPath, String repo, boolean practice) {
        // With no folder named, the runner works on the folder it is started in, so the command is complete as it stands
        // and never carries a placeholder that would have to be edited before it runs.
        String folder = repo == null || repo.isBlank() ? "" : " --repo \"" + repo.trim().replace("\"", "") + "\"";
        return "python3 \"" + (runnerPath == null || runnerPath.isEmpty() ? "runner/block_agents_runner.py" : runnerPath) + "\"" + folder + (practice ? " --practice" : "");
    }

    /** {@code copy} is the exact text worth copying for this step (a command), or empty. */
    public record Step(Mark mark, String title, String help, String copy) {
        public Step(Mark mark, String title, String help) { this(mark, title, help, ""); }
        public String line() { return "[" + mark.words() + "] " + title + (help.isEmpty() ? "" : " " + help); }
    }

    /** {@code runnerPath} is where the runner script was put on this computer, or empty if it could not be written. */
    public static List<Step> steps(boolean bridgeRunning, int port, Optional<RunnerStatus> runner, TeamView.Source source, int agents, String runnerPath) {
        List<Step> steps = new ArrayList<>();
        if (!bridgeRunning) {
            steps.add(new Step(Mark.PROBLEM, "The game is not listening for agents.", "Port " + port + " may be in use by another program. Close it and restart the game."));
            return steps;
        }
        steps.add(new Step(Mark.DONE, "The game is listening for agents on this computer, port " + port + ".", ""));
        String start = startCommand(runnerPath, "", false);
        if (runner.isEmpty()) {
            steps.add(new Step(Mark.TODO, "Start the runner. It is the small program that starts agents on your repo.", "In a terminal, from inside your repo folder: " + start, start));
            steps.add(new Step(Mark.TODO, "Not ready to spend tokens?", "Add --practice to the same command: it calls no model and lets you try giving work, questions and review.", startCommand(runnerPath, "", true)));
            return steps;
        }
        boolean offline = source.kind() == TeamView.SourceKind.RUNNER_OFFLINE;
        RunnerStatus status = runner.get();
        String repo = status.repo().isBlank() ? "" : " on " + status.repo();
        if (offline) steps.add(new Step(Mark.PROBLEM, "The runner stopped answering " + Freshness.ago(source.quietSeconds()) + ".", "Start it again from inside your repo folder: " + start, start));
        else steps.add(new Step(Mark.DONE, "The runner is connected" + repo + ".", ""));
        boolean anyTool = false, sawTool = false;
        for (Map.Entry<String, String> check : status.checks().entrySet()) {
            String name = check.getKey(), value = check.getValue();
            String detail = value.contains(":") ? value.substring(value.indexOf(':') + 1).trim() : "";
            boolean tool = name.equals("claude") || name.equals("codex");
            sawTool |= tool;
            Mark mark;
            String title, help = "";
            if (RunnerStatus.ok(value)) {
                anyTool |= tool;
                mark = Mark.DONE;
                title = name + (detail.isEmpty() ? " is ready." : ": " + detail + ".");
            } else if (value.startsWith("missing")) {
                // One agent tool is enough, so a missing second one is a choice, not a fault.
                mark = Mark.PROBLEM;
                title = name + " is not set up.";
                help = detail.isEmpty() ? "" : "To fix: " + detail + ".";
            } else {
                mark = Mark.TODO;
                title = name + ": " + (detail.isEmpty() ? value : detail) + ".";
            }
            steps.add(new Step(offline ? Mark.WAS : mark, title, help));
        }
        if (sawTool && anyTool && !offline) {
            for (int i = 0; i < steps.size(); i++) {
                Step step = steps.get(i);
                if (step.mark() == Mark.PROBLEM && (step.title().startsWith("claude ") || step.title().startsWith("codex ")))
                    steps.set(i, new Step(Mark.TODO, step.title(), "Optional, the other agent tool is ready. " + step.help()));
            }
        }
        if (offline) return steps;
        long problems = steps.stream().filter(step -> step.mark() == Mark.PROBLEM).count();
        if (problems > 0) steps.add(new Step(Mark.TODO, "Fix the " + (problems == 1 ? "problem" : problems + " problems") + " above. This list updates by itself.", ""));
        else if (agents == 0) steps.add(new Step(Mark.TODO, "Give your first piece of work.", "Press G, type what should be done, press Enter."));
        else steps.add(new Step(Mark.DONE, "Everything is set up. " + agents + (agents == 1 ? " agent is" : " agents are") + " on the team.", "Press G to give work, N for what needs you."));
        return steps;
    }
}
