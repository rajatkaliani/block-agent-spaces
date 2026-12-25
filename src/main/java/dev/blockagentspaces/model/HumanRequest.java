package dev.blockagentspaces.model;

import java.time.Instant;
import java.util.List;

/** A question or a permission an agent is waiting on the player for. */
public record HumanRequest(String id, String agentId, String kind, String prompt, List<String> options,
                           boolean answered, String answer, Instant createdAt, Instant answeredAt) {
    public static final String QUESTION = "question";
    public static final String APPROVAL = "approval";

    public HumanRequest {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("request id is required");
        if (agentId == null || agentId.isBlank()) throw new IllegalArgumentException("request agentId is required");
        kind = APPROVAL.equalsIgnoreCase(kind) ? APPROVAL : QUESTION;
        prompt = prompt == null ? "" : prompt;
        options = options == null ? List.of() : List.copyOf(options);
        answer = answer == null ? "" : answer;
        createdAt = createdAt == null ? Instant.now() : createdAt;
    }

    public boolean open() { return !answered; }

    public HumanRequest answeredWith(String text) {
        return new HumanRequest(id, agentId, kind, prompt, options, true, text, createdAt, Instant.now());
    }
}
