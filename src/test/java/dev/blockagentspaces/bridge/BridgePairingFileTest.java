package dev.blockagentspaces.bridge;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class BridgePairingFileTest {
    @Test void theGameMakesItsOwnTokenOnceAndKeepsUsingIt(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("block_agent_spaces").resolve("bridge-token.txt");

        BridgeAccessPolicy first = BridgeAccessPolicy.fromEnvironmentOrFile(file);
        String token = Files.readString(file).trim();
        BridgeAccessPolicy second = BridgeAccessPolicy.fromEnvironmentOrFile(file);

        assertEquals("paired", first.modeLabel());
        assertEquals(48, token.length());
        assertTrue(first.mutationAllowed("Bearer " + token, null));
        assertFalse(first.mutationAllowed("Bearer guess", null));
        assertFalse(first.mutationAllowed(null, null));
        assertTrue(second.mutationAllowed(null, token), "a restart keeps the same pairing");
    }
}
