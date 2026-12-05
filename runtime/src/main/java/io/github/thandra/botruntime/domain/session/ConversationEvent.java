package io.github.thandra.botruntime.domain.session;

import java.time.Instant;
import java.util.Map;

/** Domain event emitted by a turn; published to SQS and consumed by the analytics service. */
public record ConversationEvent(
        String type, String sessionId, String botId, int turn, String intent, double confidence,
        Map<String, String> attributes, Instant timestamp) {

    public static final String SESSION_STARTED = "SESSION_STARTED";
    public static final String INTENT_RECOGNISED = "INTENT_RECOGNISED";
    public static final String FALLBACK = "FALLBACK";
    public static final String SLOT_FILLED = "SLOT_FILLED";
    public static final String FLOW_COMPLETED = "FLOW_COMPLETED";
    public static final String FLOW_CANCELLED = "FLOW_CANCELLED";
    public static final String HANDOVER_REQUESTED = "HANDOVER_REQUESTED";

    public ConversationEvent {
        attributes = Map.copyOf(attributes);
    }
}
