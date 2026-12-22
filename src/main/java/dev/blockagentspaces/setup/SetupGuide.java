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

    public record Step(Mark mark, String title, String help) {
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
        String start = "python3 \"" + (runnerPath.isEmpty() ? "runner/block_agents_runner.py" : runnerPath) + "\" --repo /path/to/your/repo";
        if (runner.isEmpty()) {
            steps.add(new Step(Mark.TODO, "Start the runner. It is the small program that starts agents on your repo.", "In a terminal: " + start));
            steps.add(new Step(Mark.TODO, "Not ready to spend tokens?", "Add --practice to the same command: it calls no model and lets you try giving work, questions and review."));
            return steps;
        }
        boolean offline = source.kind() == TeamView.SourceKind.RUNNER_OFFLINE;
        RunnerStatus status = runner.get();
        String repo = status.repo().isBlank() ? "" : " on " + status.repo();
        if (offline) steps.add(new Step(Mark.PROBLEM, "The runner stopped answering " + Freshness.ago(source.quietSeconds()) + ".", "Start it again: " + start));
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
        if (problems > 0) steps.add(new Step(Mark.TODO, "Fix the " + (problems == 1 ? "problem" : problems + " problems") + " above, then run /blockagents setup again.", ""));
        else if (agents == 0) steps.add(new Step(Mark.TODO, "Give your first piece of work.", "Press G, type what should be done, press Enter."));
        else steps.add(new Step(Mark.DONE, "Everything is set up. " + agents + (agents == 1 ? " agent is" : " agents are") + " on the team.", "Press G to give work, N for what needs you."));
        return steps;
    }
}
