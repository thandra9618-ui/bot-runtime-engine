package io.github.thandra.botruntime.adapter.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Request/response contracts for the v1 REST API. */
public final class Dtos {
    private Dtos() {}

    /** messageId is client-generated (e.g. a UUID) and makes retries safe. */
    public record MessageRequest(
            @NotBlank @Size(max = 100) String messageId,
            @NotBlank @Size(max = 1000) String text) {}

    public record TurnResponse(String sessionId, String reply, String state, String intent, double confidence,
                               boolean duplicate) {}

    public record SessionView(String sessionId, String botId, String state, String activeIntent, String pendingSlot,
                              Map<String, String> slots, int turnCount, String handoverReason, List<String> transcript,
                              Instant updatedAt, Instant expiresAt) {}
}
