package io.github.thandra.botruntime.domain.dialogue;

import java.util.List;

/**
 * A task the bot can complete: the intent that starts it, the slots it needs, an optional
 * confirmation step (for actions that change something) and the backend action to run.
 */
public record FlowDefinition(String intent, List<SlotDefinition> slots, String confirmTemplate, String action) {
    public FlowDefinition {
        slots = List.copyOf(slots);
    }

    public boolean needsConfirmation() {
        return confirmTemplate != null;
    }
}
