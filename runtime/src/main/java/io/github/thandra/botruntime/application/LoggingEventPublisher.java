package io.github.thandra.botruntime.application;

import io.github.thandra.botruntime.domain.port.EventPublisher;
import io.github.thandra.botruntime.domain.session.ConversationEvent;
import java.util.List;
import java.util.function.Consumer;

/** Bounded-memory publisher for the local profile when no analytics service is configured. */
public class LoggingEventPublisher implements EventPublisher {
    private final Consumer<String> sink;

    public LoggingEventPublisher(Consumer<String> sink) {
        this.sink = sink;
    }

    @Override
    public void publish(List<ConversationEvent> events) {
        events.forEach(e -> sink.accept(e.type() + " session=" + e.sessionId() + " turn=" + e.turn() + " intent=" + e.intent()));
    }
}
