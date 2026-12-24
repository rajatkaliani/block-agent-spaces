package dev.blockagentspaces.setup;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RunnerLaunchTest {
    @Test void theFolderMustBeARealGitRepository(@TempDir Path temp) throws Exception {
        Path repo = Files.createDirectories(temp.resolve("code/my app/.git")).getParent();
        Path plain = Files.createDirectories(temp.resolve("notes"));

        assertEquals(repo, RunnerLaunch.folder(repo.toString(), temp.toString()).path());
        assertEquals(repo, RunnerLaunch.folder("~/code/my app", temp.toString()).path(), "~ is the home folder");
        assertEquals(repo, RunnerLaunch.folder("  \"" + repo + "\"  ", temp.toString()).path(), "a pasted path may still have its quotes");
        assertTrue(RunnerLaunch.folder("", temp.toString()).problem().contains("Type your repo folder"));
        assertTrue(RunnerLaunch.folder(temp.resolve("missing").toString(), temp.toString()).problem().contains("no folder"));
        assertTrue(RunnerLaunch.folder(plain.toString(), temp.toString()).problem().contains("not a git repository"));
        assertFalse(RunnerLaunch.folder(plain.toString(), temp.toString()).ok());
    }

    @Test void theRunnerIsStartedAsAProgramWithItsArgumentsOneByOne() {
        Path script = Path.of("/games/config/block_agent_spaces/block_agents_runner.py"), repo = Path.of("/home/me/my app; rm -rf x");
        List<String> command = RunnerLaunch.command("python3", script, repo, 8787, true);
        assertEquals(List.of("python3", script.toString(), "--repo", repo.toString(), "--bridge", "http://127.0.0.1:8787", "--practice"), command, "a folder name is one argument whatever it contains");
        assertFalse(RunnerLaunch.command("python3", script, repo, 9000, false).contains("--practice"));
        assertEquals("python3", RunnerLaunch.pythons("Mac OS X").getFirst());
        assertEquals("py", RunnerLaunch.pythons("Windows 11").getFirst());
    }

    @Test void aLoginShellOnlyPassesTheArgumentsAlong() {
        List<String> command = List.of("python3", "/x/runner.py", "--repo", "/home/me/a; touch pwned");
        assertEquals(List.of("/bin/zsh", "-lc", "exec \"$@\"", "runner", "python3", "/x/runner.py", "--repo", "/home/me/a; touch pwned"), RunnerLaunch.throughLoginShell("Mac OS X", "/bin/zsh", command));
        assertEquals(command, RunnerLaunch.throughLoginShell("Windows 11", "/bin/zsh", command));
        assertEquals(command, RunnerLaunch.throughLoginShell("Linux", "/usr/bin/fish", command), "an unfamiliar shell is not guessed at");
        assertEquals(command, RunnerLaunch.throughLoginShell("Linux", null, command));
    }

    @Test void whatIsRememberedSurvivesBeingWrittenAndRead() {
        RunnerLaunch.Remembered kept = new RunnerLaunch.Remembered("/home/me/my=app", true, true);
        assertEquals(kept, RunnerLaunch.Remembered.read(kept.lines()));
        assertEquals(RunnerLaunch.Remembered.NONE, RunnerLaunch.Remembered.read(List.of("nonsense", "")));
    }
}
