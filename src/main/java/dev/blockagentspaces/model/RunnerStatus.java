package dev.blockagentspaces.model;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The last thing the runner said about itself: which repository it works in and whether each
 * thing it needs (git, Claude, Codex, a test command) is set up. Each check reads "ok: detail",
 * "warn: detail" or "missing: detail".
 */
public record RunnerStatus(String id, String repo, Map<String, String> checks, Instant lastHeardAt, String path, String worktrees, String web) {
    /** Without the places: where the repository and the agents' copies are on disk, and its address on the web. */
    public RunnerStatus(String id, String repo, Map<String, String> checks, Instant lastHeardAt) { this(id, repo, checks, lastHeardAt, "", "", ""); }

    public RunnerStatus {
        path = path == null ? "" : path;
        worktrees = worktrees == null ? "" : worktrees;
        web = web == null ? "" : web;
        id = id == null || id.isBlank() ? "runner" : id;
        repo = repo == null ? "" : repo;
        checks = checks == null ? Map.of() : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(checks));
        lastHeardAt = lastHeardAt == null ? Instant.now() : lastHeardAt;
    }

    public static boolean ok(String check) { return check != null && check.startsWith("ok"); }
    public long missing() { return checks.values().stream().filter(value -> value.startsWith("missing")).count(); }
}
