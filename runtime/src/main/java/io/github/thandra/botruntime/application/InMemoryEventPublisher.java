package io.github.thandra.botruntime.application;

import io.github.thandra.botruntime.domain.port.EventPublisher;
import io.github.thandra.botruntime.domain.session.ConversationEvent;
import java.util.ArrayList;
import java.util.List;

/**
 * Test/simulation publisher that keeps events in memory.
 *
 * <p>Uses a synchronized ArrayList rather than CopyOnWriteArrayList: copy-on-write copies the whole
 * history on every publish, which made a 180k-turn benchmark quadratic (found while profiling).
 */
public class InMemoryEventPublisher implements EventPublisher {
    private final List<ConversationEvent> published = new ArrayList<>();

    @Override
    public synchronized void publish(List<ConversationEvent> events) {
        published.addAll(events);
    }

    public synchronized List<ConversationEvent> published() {
        return List.copyOf(published);
    }
}
