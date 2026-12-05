package io.github.thandra.botruntime.domain.dialogue;

import io.github.thandra.botruntime.domain.nlu.NluResult;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Decides when the bot should stop trying and route to a human agent. Kept separate from the
 * engine because contact-centre teams tune these rules independently of flows.
 */
public final class HandoverPolicy {
    public static final String AGENT_INTENT = "speak_to_agent";

    private final int maxConsecutiveFallbacks;
    private final int maxSlotRetries;
    private final List<String> frustrationMarkers;

    public HandoverPolicy(int maxConsecutiveFallbacks, int maxSlotRetries, List<String> frustrationMarkers) {
        this.maxConsecutiveFallbacks = maxConsecutiveFallbacks;
        this.maxSlotRetries = maxSlotRetries;
        this.frustrationMarkers = List.copyOf(frustrationMarkers);
    }

    public static HandoverPolicy defaults() {
        return new HandoverPolicy(2, 2, List.of("useless", "ridiculous", "not helping", "waste of time", "terrible", "furious"));
    }

    /** Reason to hand over immediately, before any flow logic runs. */
    public Optional<String> immediate(NluResult nlu, String utterance) {
        if (AGENT_INTENT.equals(nlu.intent())) {
            return Optional.of("customer_requested");
        }
        String lower = utterance.toLowerCase(Locale.ROOT);
        return frustrationMarkers.stream().anyMatch(lower::contains) ? Optional.of("frustration_detected") : Optional.empty();
    }

    public boolean tooManyFallbacks(int consecutiveFallbacks) {
        return consecutiveFallbacks >= maxConsecutiveFallbacks;
    }

    public boolean tooManySlotRetries(int retries) {
        return retries >= maxSlotRetries;
    }
}
