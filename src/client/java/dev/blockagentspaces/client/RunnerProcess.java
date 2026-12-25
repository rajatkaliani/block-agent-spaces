package dev.blockagentspaces.client;

import dev.blockagentspaces.network.TeamPayloads;
import dev.blockagentspaces.setup.RunnerInstaller;
import dev.blockagentspaces.setup.RunnerLaunch;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * The runner, started by the game so nobody has to open a terminal. It only ever runs on the computer that hosts the
 * world (single player, or the one who opened it to others), on the player's say-so, and it stops with the world.
 * What it prints goes to config/block_agent_spaces/runner.log, and its last line is shown when it does not stay up.
 */
public final class RunnerProcess {
    private RunnerProcess() { }

    private static Process process;
    private static String repoName = "";
    private static boolean practice, hooked, triedThisWorld;
    private static RunnerLaunch.Remembered remembered;

    private static Path folder() { return FabricLoader.getInstance().getConfigDir().resolve("block_agent_spaces"); }
    private static Path script() { return folder().resolve(RunnerInstaller.FILE); }
    private static Path log() { return folder().resolve("runner.log"); }

    /** Only where the world is hosted: that is where the runner's pairing file and the game's listening port are. */
    static boolean canStartHere() { return Minecraft.getInstance().hasSingleplayerServer() && Files.isRegularFile(script()); }

    public static boolean alive() { return process != null && process.isAlive(); }
    static boolean startedHere() { return process != null; }
    static boolean inPractice() { return practice; }
    static String repoName() { return repoName; }

    static RunnerLaunch.Remembered remembered() {
        if (remembered == null) {
            remembered = RunnerLaunch.Remembered.NONE;
            try {
                Path file = folder().resolve("runner-settings.txt");
                if (Files.isRegularFile(file)) remembered = RunnerLaunch.Remembered.read(Files.readAllLines(file));
            } catch (IOException | RuntimeException ignored) {
                // Unreadable: nothing remembered.
            }
        }
        return remembered;
    }

    private static void remember(RunnerLaunch.Remembered next) {
        remembered = next;
        try {
            Files.createDirectories(folder());
            Files.write(folder().resolve("runner-settings.txt"), next.lines());
        } catch (IOException | RuntimeException ignored) {
            // Not remembered this time; nothing else depends on it.
        }
    }

    /** Starts the runner on the folder that was typed. Returns what happened, in words; an empty problem means it started. */
    static String start(String typedRepo, boolean inPractice) {
        if (!canStartHere()) return "The runner has to be started on the computer that hosts this world.";
        if (alive()) return "";
        TeamPayloads.Status status = ClientTeam.status();
        RunnerLaunch.Folder repo = RunnerLaunch.folder(typedRepo, System.getProperty("user.home", ""));
        if (!repo.ok()) return repo.problem();
        String os = System.getProperty("os.name");
        IOException last = null;
        for (String python : RunnerLaunch.pythons(os)) {
            List<String> command = RunnerLaunch.throughLoginShell(os, System.getenv("SHELL"), RunnerLaunch.command(python, script(), repo.path(), status == null ? 8787 : status.bridgePort(), inPractice));
            try {
                Files.deleteIfExists(log());
                ProcessBuilder builder = new ProcessBuilder(command).directory(repo.path().toFile()).redirectErrorStream(true).redirectOutput(log().toFile());
                builder.environment().put("PYTHONUNBUFFERED", "1");
                process = builder.start();
                practice = inPractice;
                repoName = repo.path().getFileName() == null ? repo.path().toString() : repo.path().getFileName().toString();
                remember(new RunnerLaunch.Remembered(repo.path().toString(), inPractice, true));
                if (!hooked) { hooked = true; Runtime.getRuntime().addShutdownHook(new Thread(RunnerProcess::kill)); }
                return "";
            } catch (IOException e) {
                last = e;
            }
        }
        return "Python 3 was not found on this computer" + (last == null ? "." : " (" + last.getMessage() + ").") + " Install it, or copy the command and run it yourself.";
    }

    /** Starts it again on the folder used last time, when the player has started it from the game before. */
    static void startAsLastTime() {
        RunnerLaunch.Remembered kept = remembered();
        TeamPayloads.Status status = ClientTeam.status();
        if (!kept.startByItself() || kept.repo().isBlank() || alive() || !canStartHere() || status != null && status.ready()) return;
        start(kept.repo(), kept.practice());
    }

    /** On entering a world: if the player started the runner from the game before, start it again without being asked. */
    static void onFirstStatus() {
        if (triedThisWorld) return;
        triedThisWorld = true;
        startAsLastTime();
    }

    /** Stops it, and stops starting it by itself until the player starts it again. */
    public static void stop() {
        kill();
        RunnerLaunch.Remembered kept = remembered();
        remember(new RunnerLaunch.Remembered(kept.repo(), kept.practice(), false));
    }

    /** Stops it without forgetting anything: the world closed or the game is quitting. */
    static void kill() {
        Process running = process;
        process = null;
        triedThisWorld = false;
        if (running == null) return;
        running.descendants().forEach(ProcessHandle::destroy);
        running.destroy();
    }

    /** When it was started here and is no longer running: its last words, so the reason is on screen and not in a file. */
    public static String failure() {
        if (process == null || process.isAlive()) return "";
        String lastLine = "";
        try {
            List<String> lines = Files.readAllLines(log());
            for (int i = lines.size() - 1; i >= 0 && lastLine.isEmpty(); i--) lastLine = lines.get(i).trim();
        } catch (IOException | RuntimeException ignored) {
            // No log to quote.
        }
        return "The runner stopped" + (lastLine.isEmpty() ? " without saying why." : ": " + lastLine);
    }
}
