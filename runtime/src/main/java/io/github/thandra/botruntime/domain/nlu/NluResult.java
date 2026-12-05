package io.github.thandra.botruntime.domain.nlu;

import java.util.List;
import java.util.Optional;

/** Output of NLU for one utterance: best intent, confidence in [0,1], extracted entities. */
public record NluResult(String intent, double confidence, List<Entity> entities) {
    public static final String FALLBACK = "fallback";

    public NluResult {
        entities = List.copyOf(entities);
    }

    public boolean isFallback() {
        return FALLBACK.equals(intent);
    }

    public Optional<Entity> firstEntity(String type) {
        return entities.stream().filter(e -> e.type().equals(type)).findFirst();
    }
}
