package dev.blockagentspaces.setup;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What the game needs to decide before it starts the runner itself, so nobody has to paste a command into a terminal:
 * which folder is the repository, and the exact program and arguments to run.
 *
 * The runner is only ever started on the player's own computer, on their click (or because they said to keep doing
 * so), as a plain program with its arguments passed one by one; nothing typed is ever read as a command.
 */
public final class RunnerLaunch {
    private RunnerLaunch() { }

    /** A folder the player named: either the real repository folder, or in words why it cannot be used. */
    public record Folder(Path path, String problem) {
        public boolean ok() { return path != null; }
    }

    /** Reads what was typed as a folder. "~" is the home folder. It must exist and be a git repository. */
    public static Folder folder(String typed, String home) {
        String text = typed == null ? "" : typed.trim();
        if (text.length() >= 2 && (text.startsWith("\"") && text.endsWith("\"") || text.startsWith("'") && text.endsWith("'"))) text = text.substring(1, text.length() - 1).trim();
        if (text.isEmpty()) return new Folder(null, "Type your repo folder first, for example ~/code/my-app.");
        if (text.equals("~")) text = home;
        else if (text.startsWith("~/") || text.startsWith("~\\")) text = home + text.substring(1);
        try {
            Path path = Path.of(text).toAbsolutePath().normalize();
            if (!Files.isDirectory(path)) return new Folder(null, "There is no folder at " + path + ".");
            if (!Files.exists(path.resolve(".git"))) return new Folder(null, path + " is not a git repository (it has no .git). Run git init there, or pick your project's top folder.");
            return new Folder(path, "");
        } catch (InvalidPathException | SecurityException e) {
            return new Folder(null, "That is not a folder name this computer understands.");
        }
    }

    /** The programs to try for Python, most likely first for this operating system. */
    public static List<String> pythons(String osName) {
        return (osName == null ? "" : osName.toLowerCase(Locale.ROOT)).contains("win") ? List.of("py", "python", "python3") : List.of("python3", "python");
    }

    /** The runner as a program and its arguments, in order. */
    public static List<String> command(String python, Path script, Path repo, int bridgePort, boolean practice) {
        List<String> command = new ArrayList<>(List.of(python, script.toString(), "--repo", repo.toString(), "--bridge", "http://127.0.0.1:" + bridgePort));
        if (practice) command.add("--practice");
        return command;
    }

    /**
     * On a Mac or Linux a game opened from an icon does not have the terminal's search path, so Python or the Claude
     * and Codex commands the player installed may not be found. Starting through their login shell fixes that. The
     * command is still handed over as separate arguments ("$@"); none of it is ever written into the shell's own line.
     */
    public static List<String> throughLoginShell(String osName, String shell, List<String> command) {
        boolean windows = (osName == null ? "" : osName.toLowerCase(Locale.ROOT)).contains("win");
        if (windows || shell == null || !(shell.endsWith("/zsh") || shell.endsWith("/bash"))) return command;
        List<String> wrapped = new ArrayList<>(List.of(shell, "-lc", "exec \"$@\"", "runner"));
        wrapped.addAll(command);
        return wrapped;
    }

    /** What is kept between sessions: the folder, whether practice mode was chosen, and whether to start by itself next time. */
    public record Remembered(String repo, boolean practice, boolean startByItself) {
        public static final Remembered NONE = new Remembered("", false, false);

        public List<String> lines() { return List.of("repo=" + repo, "practice=" + practice, "start_by_itself=" + startByItself); }

        public static Remembered read(List<String> lines) {
            String repo = "";
            boolean practice = false, start = false;
            for (String line : lines) {
                int equals = line.indexOf('=');
                if (equals < 0) continue;
                String key = line.substring(0, equals).trim(), value = line.substring(equals + 1).trim();
                switch (key) {
                    case "repo" -> repo = value;
                    case "practice" -> practice = value.equals("true");
                    case "start_by_itself" -> start = value.equals("true");
                    default -> { }
                }
            }
            return new Remembered(repo, practice, start);
        }
    }
}
