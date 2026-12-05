package io.github.thandra.botruntime.domain.dialogue;

import io.github.thandra.botruntime.domain.nlu.IntentDefinition;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Declarative description of a bot: intents (NLU data), flows, and canned responses. */
public record BotDefinition(
        String id, List<IntentDefinition> intents, Map<String, FlowDefinition> flows,
        Map<String, String> responses, List<String> fallbackPrompts) {

    public BotDefinition {
        intents = List.copyOf(intents);
        flows = Map.copyOf(flows);
        responses = Map.copyOf(responses);
        fallbackPrompts = List.copyOf(fallbackPrompts);
    }

    public Optional<FlowDefinition> flow(String intent) {
        return Optional.ofNullable(flows.get(intent));
    }

    public String response(String key) {
        return responses.getOrDefault(key, "");
    }
}
