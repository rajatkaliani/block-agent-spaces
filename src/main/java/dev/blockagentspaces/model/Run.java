package dev.blockagentspaces.model;

import java.time.Instant;
import java.util.List;
import java.util.Locale;

/**
 * One attempt by an agent at a ticket, as the runner reported it. Everything here is the runner's
 * word: the game never inspects the repository itself, and it never merges or pushes anything.
 */
public record Run(String id, String agentId, String taskId, Status status, String summary, String branch, String commit,
                  List<String> changedFiles, Tests tests, String testSummary, String outputTail, Decision decision,
                  Instant startedAt, Instant updatedAt) {
    public enum Status {
        RUNNING, SUCCEEDED, FAILED, STOPPED;
        public static Status fromWire(String value) {
            try { return valueOf(value.trim().toUpperCase(Locale.ROOT)); }
            catch (RuntimeException unknown) { throw new IllegalArgumentException("status must be one of: RUNNING, SUCCEEDED, FAILED, STOPPED"); }
        }
    }

    /** NOT_RUN and UNKNOWN are different truths: one says nobody ran them, the other that nobody told us. */
    public enum Tests {
        PASSED, FAILED, NOT_RUN, UNKNOWN;
        public static Tests fromWire(String value) {
            if (value == null || value.isBlank()) return UNKNOWN;
            try { return valueOf(value.trim().toUpperCase(Locale.ROOT)); }
            catch (IllegalArgumentException unknown) { return UNKNOWN; }
        }
    }

    /** What the player decided about a finished run. Accepting marks it reviewed; it does not merge. */
    public enum Decision {
        PENDING, ACCEPTED, SENT_BACK;
        public static Decision fromWire(String value) {
            if (value == null || value.isBlank()) return PENDING;
            try { return valueOf(value.trim().toUpperCase(Locale.ROOT)); }
            catch (IllegalArgumentException unknown) { return PENDING; }
        }
    }

    public Run {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("run id is required");
        if (agentId == null || agentId.isBlank()) throw new IllegalArgumentException("run agentId is required");
        taskId = taskId == null ? "" : taskId;
        status = status == null ? Status.RUNNING : status;
        summary = summary == null ? "" : summary;
        branch = branch == null ? "" : branch;
        commit = commit == null ? "" : commit;
        changedFiles = changedFiles == null ? List.of() : List.copyOf(changedFiles);
        tests = tests == null ? Tests.UNKNOWN : tests;
        testSummary = testSummary == null ? "" : testSummary;
        outputTail = outputTail == null ? "" : outputTail;
        decision = decision == null ? Decision.PENDING : decision;
        startedAt = startedAt == null ? Instant.now() : startedAt;
        updatedAt = updatedAt == null ? startedAt : updatedAt;
    }

    public boolean finished() { return status != Status.RUNNING; }
    public boolean awaitingReview() { return status == Status.SUCCEEDED && decision == Decision.PENDING; }
    public boolean failedUnseen() { return status == Status.FAILED && decision == Decision.PENDING; }

    public Run decided(Decision next) {
        return new Run(id, agentId, taskId, status, summary, branch, commit, changedFiles, tests, testSummary, outputTail, next, startedAt, Instant.now());
    }
}
