package dev.blockagentspaces.bridge;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Controls who may mutate the loopback bridge. A local address is not an
 * identity boundary: browsers, plugins, and other processes can all reach it.
 */
public final class BridgeAccessPolicy {
    public static final String TOKEN_PROPERTY = "blockagentspaces.bridge.token";
    public static final String TOKEN_ENVIRONMENT = "BLOCK_AGENT_SPACES_BRIDGE_TOKEN";
    public static final String DEMO_PROPERTY = "blockagentspaces.bridge.demo";
    public static final String DEMO_ENVIRONMENT = "BLOCK_AGENT_SPACES_BRIDGE_DEMO";

    private final String pairingToken;
    private final boolean explicitDemoMode;

    private BridgeAccessPolicy(String pairingToken, boolean explicitDemoMode) {
        this.pairingToken = pairingToken == null ? "" : pairingToken.trim();
        this.explicitDemoMode = explicitDemoMode && this.pairingToken.isBlank();
    }

    public static BridgeAccessPolicy fromEnvironment() {
        String token = firstNonBlank(System.getProperty(TOKEN_PROPERTY), System.getenv(TOKEN_ENVIRONMENT));
        boolean demo = Boolean.parseBoolean(firstNonBlank(System.getProperty(DEMO_PROPERTY), System.getenv(DEMO_ENVIRONMENT)));
        return new BridgeAccessPolicy(token, demo);
    }

    /**
     * The same as {@link #fromEnvironment()}, except that when nobody configured a token the game
     * makes one itself and keeps it in {@code tokenFile}. A runner on the same computer reads that
     * file, so pairing needs no copying; other programs that cannot read the file stay locked out.
     */
    public static BridgeAccessPolicy fromEnvironmentOrFile(java.nio.file.Path tokenFile) {
        BridgeAccessPolicy configured = fromEnvironment();
        if (configured.hasConfiguredToken() || configured.isExplicitDemoMode()) return configured;
        try {
            if (java.nio.file.Files.isRegularFile(tokenFile)) {
                String saved = java.nio.file.Files.readString(tokenFile).trim();
                if (saved.length() >= 16) return new BridgeAccessPolicy(saved, false);
            }
            byte[] random = new byte[24];
            new java.security.SecureRandom().nextBytes(random);
            String token = java.util.HexFormat.of().formatHex(random);
            java.nio.file.Files.createDirectories(tokenFile.getParent());
            java.nio.file.Files.writeString(tokenFile, token + "\n");
            try { java.nio.file.Files.setPosixFilePermissions(tokenFile, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")); }
            catch (UnsupportedOperationException notPosix) { /* Windows keeps the user profile's own protection. */ }
            return new BridgeAccessPolicy(token, false);
        } catch (java.io.IOException unwritable) {
            return configured;
        }
    }

    /** Creates a policy for tests or a server-side configuration adapter. */
    public static BridgeAccessPolicy configured(String pairingToken, boolean explicitDemoMode) {
        return new BridgeAccessPolicy(pairingToken, explicitDemoMode);
    }

    public boolean mutationAllowed(String authorization, String tokenHeader) {
        if (explicitDemoMode) return true;
        if (pairingToken.isBlank()) return false;
        String supplied = bearerToken(authorization);
        if (supplied == null) supplied = tokenHeader;
        return supplied != null && MessageDigest.isEqual(
            pairingToken.getBytes(StandardCharsets.UTF_8), supplied.getBytes(StandardCharsets.UTF_8));
    }

    public boolean requiresPairing() { return !explicitDemoMode; }
    public boolean isExplicitDemoMode() { return explicitDemoMode; }
    public boolean hasConfiguredToken() { return !pairingToken.isBlank(); }
    public String modeLabel() { return explicitDemoMode ? "explicit_demo" : pairingToken.isBlank() ? "pairing_required" : "paired"; }

    private static String bearerToken(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) return null;
        String token = authorization.substring("Bearer ".length()).trim();
        return token.isEmpty() ? null : token;
    }

    private static String firstNonBlank(String first, String second) {
        return first != null && !first.isBlank() ? first : second == null ? "" : second;
    }
}
