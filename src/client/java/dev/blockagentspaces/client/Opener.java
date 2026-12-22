package dev.blockagentspaces.client;

import dev.blockagentspaces.links.Links;
import dev.blockagentspaces.network.TeamPayloads;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Opens things outside the game: a file in the editor, a web page in the browser. What may be opened is decided
 * by {@link Links}; this only knows where the repository is on this computer and how to hand an address to it.
 */
final class Opener {
    private Opener() { }

    private static String editorPattern;

    /** Where to look for a file: the agent's own copy of the repository first (its work lives there), then the repository. */
    static List<Path> roots(String agentId) {
        List<Path> roots = new ArrayList<>();
        TeamPayloads.Status status = ClientTeam.status();
        if (status == null) return roots;
        try {
            if (agentId != null && agentId.matches("[\\w.-]{1,128}") && !agentId.startsWith(".") && !status.worktrees().isBlank()) roots.add(Path.of(status.worktrees()).resolve(agentId));
            if (!status.repoPath().isBlank()) roots.add(Path.of(status.repoPath()));
        } catch (RuntimeException ignored) {
            // A folder name this computer cannot read as a path: the runner is somewhere else.
        }
        return roots;
    }

    static Optional<Path> file(String reference, String agentId) { return Links.file(reference, roots(agentId)); }

    static String repoWeb() {
        TeamPayloads.Status status = ClientTeam.status();
        return status == null ? "" : status.repoWeb();
    }

    /** Shows a file in the editor. Returns what happened, in words for the screen. */
    static String openFile(Path file, int line) {
        Optional<String> address = Links.editorAddress(editorPattern(), file, line);
        if (address.isEmpty()) return "The editor setting in config/block_agent_spaces/editor.txt is not an editor address.";
        return launch(address.get()) ? "Opened " + file.getFileName() + " in your editor." : "Could not start your editor for " + file.getFileName() + ".";
    }

    /** Web pages are shown in full and opened only on a yes, because the words may have come from an agent. */
    static void askToOpen(Screen from, String address) {
        Links.web(address).ifPresent(safe -> Minecraft.getInstance().setScreenAndShow(new OpenLinkScreen(from, safe)));
    }

    static boolean openWeb(String address) { return Links.web(address).map(Opener::launch).orElse(false); }

    private static boolean launch(String address) {
        try {
            new ProcessBuilder(Links.openCommand(System.getProperty("os.name"), address)).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Which editor: the first line of config/block_agent_spaces/editor.txt, for example cursor://file{path}:{line};
     * VS Code when there is no such file.
     */
    private static String editorPattern() {
        if (editorPattern == null) {
            editorPattern = "";
            try {
                Path setting = Minecraft.getInstance().gameDirectory.toPath().resolve("config/block_agent_spaces/editor.txt");
                if (Files.isRegularFile(setting)) editorPattern = Files.readAllLines(setting).stream().map(String::trim).filter(line -> !line.isEmpty() && !line.startsWith("#")).findFirst().orElse("");
            } catch (Exception ignored) {
                // Unreadable setting: VS Code.
            }
        }
        return editorPattern;
    }
}
