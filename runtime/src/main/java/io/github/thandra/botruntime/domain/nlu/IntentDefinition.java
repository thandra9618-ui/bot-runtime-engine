package io.github.thandra.botruntime.domain.nlu;

import java.util.List;
import java.util.Map;

/**
 * Training data for one intent in the rule-based engine.
 *
 * @param keywords stemmed token -> weight
 * @param phrases multi-word phrases that are strong evidence (matched on the normalised utterance)
 */
public record IntentDefinition(String name, Map<String, Double> keywords, List<String> phrases) {
    public IntentDefinition {
        keywords = Map.copyOf(keywords);
        phrases = List.copyOf(phrases);
    }
}
