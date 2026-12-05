package io.github.thandra.botruntime.domain.nlu;

/**
 * Port for natural-language understanding. The runtime only depends on this interface, so the
 * rule-based engine can be swapped for an ML or LLM classifier without touching dialogue logic.
 */
public interface NluEngine {
    NluResult parse(String utterance);
}
