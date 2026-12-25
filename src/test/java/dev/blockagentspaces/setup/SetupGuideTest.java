package dev.blockagentspaces.setup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.blockagentspaces.model.RunnerStatus;
import dev.blockagentspaces.team.TeamView;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SetupGuideTest {
    private static final TeamView.Source LIVE = new TeamView.Source(TeamView.SourceKind.LIVE, 1, "LIVE");
    private static final TeamView.Source EMPTY = new TeamView.Source(TeamView.SourceKind.EMPTY, 0, "NO AGENTS YET");

    private static RunnerStatus runner(String... pairs) {
        Map<String, String> checks = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) checks.put(pairs[i], pairs[i + 1]);
        return new RunnerStatus("runner", "my-app", checks, Instant.now());
    }

    @Test void aFreshInstallIsToldExactlyHowToStartTheRunner() {
        List<SetupGuide.Step> steps = SetupGuide.steps(true, 8787, Optional.empty(), EMPTY, 0, "/games/config/block_agent_spaces/block_agents_runner.py");
        assertEquals(SetupGuide.Mark.DONE, steps.get(0).mark());
        assertEquals(SetupGuide.Mark.TODO, steps.get(1).mark());
        assertTrue(steps.get(1).help().contains("from inside your repo folder: python3 \"/games/config/block_agent_spaces/block_agents_runner.py\""));
        assertEquals("python3 \"/games/config/block_agent_spaces/block_agents_runner.py\" --practice", steps.get(2).copy());
        assertTrue(steps.get(2).help().contains("--practice"));
    }

    @Test void aBridgeThatDidNotStartIsTheOnlyThingSaid() {
        List<SetupGuide.Step> steps = SetupGuide.steps(false, 8787, Optional.empty(), EMPTY, 0, "");
        assertEquals(1, steps.size());
        assertEquals(SetupGuide.Mark.PROBLEM, steps.get(0).mark());
    }

    @Test void oneMissingAgentToolIsOptionalWhenTheOtherIsReady() {
        List<SetupGuide.Step> steps = SetupGuide.steps(true, 8787, Optional.of(runner("git", "ok", "claude", "ok: signed in", "codex", "missing: run codex login")), LIVE, 0, "");
        SetupGuide.Step codex = steps.stream().filter(step -> step.title().startsWith("codex")).findFirst().orElseThrow();
        assertEquals(SetupGuide.Mark.TODO, codex.mark());
        assertTrue(codex.help().contains("Optional"));
        assertTrue(codex.help().contains("run codex login"));
        assertTrue(steps.getLast().title().contains("first piece of work"));
    }

    @Test void noAgentToolAtAllIsAProblemWithItsFix() {
        List<SetupGuide.Step> steps = SetupGuide.steps(true, 8787, Optional.of(runner("claude", "missing: pip install claude-agent-sdk", "codex", "missing: run codex login")), LIVE, 0, "");
        assertEquals(2, steps.stream().filter(step -> step.mark() == SetupGuide.Mark.PROBLEM).count());
        assertTrue(steps.getLast().title().contains("2 problems"));
    }

    @Test void aSilentRunnerMakesEveryCheckLastKnown() {
        TeamView.Source offline = new TeamView.Source(TeamView.SourceKind.RUNNER_OFFLINE, 90, "RUNNER OFFLINE");
        List<SetupGuide.Step> steps = SetupGuide.steps(true, 8787, Optional.of(runner("git", "ok", "claude", "ok")), offline, 3, "");
        assertEquals(SetupGuide.Mark.PROBLEM, steps.get(1).mark());
        assertTrue(steps.get(1).help().contains("Start it again"));
        assertTrue(steps.stream().skip(2).allMatch(step -> step.mark() == SetupGuide.Mark.WAS));
        assertFalse(steps.getLast().title().contains("Everything is set up"));
    }

    @Test void everythingReadySaysSoAndEveryLineCarriesItsMarkInWords() {
        List<SetupGuide.Step> steps = SetupGuide.steps(true, 8787, Optional.of(runner("git", "ok", "claude", "ok")), LIVE, 2, "");
        assertTrue(steps.getLast().title().contains("Everything is set up. 2 agents are"));
        assertTrue(steps.stream().allMatch(step -> step.line().startsWith("[done] ")));
    }

    @Test void theRunnerScriptIsWrittenOnceAndReplacedWhenItChanges(@TempDir Path folder) throws Exception {
        String path = RunnerInstaller.install(folder.resolve("config"), "one".getBytes());
        assertEquals("one", Files.readString(Path.of(path)));
        long written = Files.getLastModifiedTime(Path.of(path)).toMillis();
        RunnerInstaller.install(folder.resolve("config"), "one".getBytes());
        assertEquals(written, Files.getLastModifiedTime(Path.of(path)).toMillis());
        RunnerInstaller.install(folder.resolve("config"), "two".getBytes());
        assertEquals("two", Files.readString(Path.of(path)));
    }

    @org.junit.jupiter.api.Test void agentsCannotBeWorkedWithUntilARunnerWithAnAgentToolIsConnected() {
        TeamView.Source live = new TeamView.Source(TeamView.SourceKind.LIVE, 0, "live"), offline = new TeamView.Source(TeamView.SourceKind.RUNNER_OFFLINE, 90, "offline");
        java.util.function.Function<java.util.Map<String, String>, java.util.Optional<RunnerStatus>> with = checks -> java.util.Optional.of(new RunnerStatus("runner", "my-app", checks, java.time.Instant.now()));
        org.junit.jupiter.api.Assertions.assertEquals(SetupGuide.Readiness.NO_RUNNER, SetupGuide.readiness(java.util.Optional.empty(), live));
        org.junit.jupiter.api.Assertions.assertEquals(SetupGuide.Readiness.NO_AGENT_TOOL, SetupGuide.readiness(with.apply(java.util.Map.of("git", "ok", "repo", "ok: my-app", "claude", "missing: run claude login", "codex", "missing: install codex")), live));
        org.junit.jupiter.api.Assertions.assertEquals(SetupGuide.Readiness.READY, SetupGuide.readiness(with.apply(java.util.Map.of("git", "ok", "repo", "ok: my-app", "claude", "missing: run claude login", "codex", "ok: signed in")), live), "one agent tool is enough");
        org.junit.jupiter.api.Assertions.assertEquals(SetupGuide.Readiness.NOT_A_REPO, SetupGuide.readiness(with.apply(java.util.Map.of("git", "ok", "repo", "missing: /tmp/x is not a git repository", "claude", "ok")), live));
        org.junit.jupiter.api.Assertions.assertEquals(SetupGuide.Readiness.PRACTICE, SetupGuide.readiness(with.apply(java.util.Map.of("git", "ok", "repo", "ok: my-app", "practice", "ok", "mode", "warn: practice mode, no model is called")), live));
        org.junit.jupiter.api.Assertions.assertEquals(SetupGuide.Readiness.RUNNER_QUIET, SetupGuide.readiness(with.apply(java.util.Map.of("claude", "ok")), offline), "what a silent runner last said does not count");
        org.junit.jupiter.api.Assertions.assertTrue(SetupGuide.Readiness.PRACTICE.ready() && SetupGuide.Readiness.READY.ready() && !SetupGuide.Readiness.NO_AGENT_TOOL.ready());
    }

    @org.junit.jupiter.api.Test void theStartCommandNamesTheRunnerTheRepoAndPracticeMode() {
        org.junit.jupiter.api.Assertions.assertEquals("python3 \"/games/config/block_agents_runner.py\" --repo \"~/code/my app\" --practice", SetupGuide.startCommand("/games/config/block_agents_runner.py", " ~/code/my app ", true));
        org.junit.jupiter.api.Assertions.assertEquals("python3 \"runner/block_agents_runner.py\"", SetupGuide.startCommand("", "", false), "no placeholder to edit: with no folder the runner uses the one it is started in");
        List<SetupGuide.Step> fresh = SetupGuide.steps(true, 8787, Optional.empty(), new TeamView.Source(TeamView.SourceKind.EMPTY, 0, "empty"), 0, "/games/config/block_agents_runner.py");
        org.junit.jupiter.api.Assertions.assertTrue(fresh.stream().anyMatch(step -> step.copy().equals("python3 \"/games/config/block_agents_runner.py\"")), "the step that names a command carries it whole, ready to copy");
        org.junit.jupiter.api.Assertions.assertTrue(fresh.stream().noneMatch(step -> step.line().contains("/path/to/your")));
    }
}
