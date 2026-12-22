package dev.blockagentspaces.model;

import java.time.Instant;
import java.util.Map;

/**
 * Something the player asked for in the game that a runner outside the game has to carry out.
 * The game only queues it; the status says how far the runner has reported getting.
 */
public record Command(String id, String type, String agentId, Map<String, String> args,
                      Status status, String detail, Instant createdAt, Instant updatedAt) {
    public enum Status { QUEUED, CLAIMED, DONE, FAILED }

    public static final String CREATE_AGENT = "agent.create";
    public static final String ASSIGN = "agent.assign";
    public static final String STOP = "agent.stop";
    public static final String REMOVE_AGENT = "agent.remove";
    public static final String RETRY_RUN = "run.retry";
    public static final String SEND_BACK = "run.send_back";
    public static final String ACCEPT_RUN = "run.accept";
    public static final String CHECK_SETUP = "setup.check";

    public Command {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("command id is required");
        if (type == null || type.isBlank()) throw new IllegalArgumentException("command type is required");
        agentId = agentId == null ? "" : agentId;
        args = args == null ? Map.of() : Map.copyOf(args);
        status = status == null ? Status.QUEUED : status;
        detail = detail == null ? "" : detail;
        createdAt = createdAt == null ? Instant.now() : createdAt;
        updatedAt = updatedAt == null ? createdAt : updatedAt;
    }

    public Command with(Status next, String nextDetail) {
        return new Command(id, type, agentId, args, next, nextDetail, createdAt, Instant.now());
    }

    public boolean finished() { return status == Status.DONE || status == Status.FAILED; }
}
