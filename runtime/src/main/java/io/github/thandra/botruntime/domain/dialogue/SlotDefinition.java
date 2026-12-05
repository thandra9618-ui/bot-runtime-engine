package io.github.thandra.botruntime.domain.dialogue;

/**
 * A piece of information a flow must collect.
 *
 * @param entityType entity type that can fill this slot (from the NLU extractor)
 * @param prompt question asked when the slot is missing
 * @param retryPrompt question asked after an answer could not be used
 */
public record SlotDefinition(String name, String entityType, String prompt, String retryPrompt) {}
