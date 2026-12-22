package dev.blockagentspaces.setup;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Puts the runner script, which ships inside the mod, beside the pairing file in the game's config
 * folder, so there is nothing else to download and the setup help can name its exact path. The file
 * is the mod's own and is replaced when a newer mod carries a different one.
 */
public final class RunnerInstaller {
    public static final String RESOURCE = "/block_agent_spaces/block_agents_runner.py", FILE = "block_agents_runner.py";

    private RunnerInstaller() { }

    /** Returns where the script is, or an empty string when it could not be written. Never throws. */
    public static String install(Path folder) {
        try (InputStream in = RunnerInstaller.class.getResourceAsStream(RESOURCE)) {
            if (in == null) return "";
            return install(folder, in.readAllBytes());
        } catch (IOException | RuntimeException error) {
            return "";
        }
    }

    static String install(Path folder, byte[] script) throws IOException {
        Path target = folder.resolve(FILE);
        Files.createDirectories(folder);
        if (!Files.isRegularFile(target) || !Arrays.equals(Files.readAllBytes(target), script)) Files.write(target, script);
        return target.toAbsolutePath().toString();
    }
}
