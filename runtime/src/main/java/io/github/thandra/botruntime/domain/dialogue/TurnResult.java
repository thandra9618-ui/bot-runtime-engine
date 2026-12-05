package io.github.thandra.botruntime.domain.dialogue;

import io.github.thandra.botruntime.domain.session.ConversationEvent;
import io.github.thandra.botruntime.domain.session.DialogueState;
import java.util.List;

/** What one user turn produced: the reply, the new state and the events to publish. */
public record TurnResult(String reply, DialogueState state, String intent, double confidence,
                         List<ConversationEvent> events) {
    public TurnResult {
        events = List.copyOf(events);
    }
}
