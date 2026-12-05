package io.github.thandra.botruntime.domain.port;

import io.github.thandra.botruntime.domain.session.ConversationEvent;
import java.util.List;

/** Port for asynchronous conversation events (SQS in production). */
public interface EventPublisher {
    void publish(List<ConversationEvent> events);
}
