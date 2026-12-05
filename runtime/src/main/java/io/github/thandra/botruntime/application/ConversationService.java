package io.github.thandra.botruntime.application;

import io.github.thandra.botruntime.domain.dialogue.DialogueEngine;
import io.github.thandra.botruntime.domain.dialogue.TurnResult;
import io.github.thandra.botruntime.domain.port.EventPublisher;
import io.github.thandra.botruntime.domain.port.SessionStore;
import io.github.thandra.botruntime.domain.port.VersionConflictException;
import io.github.thandra.botruntime.domain.session.ConversationEvent;
import io.github.thandra.botruntime.domain.session.Session;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Use-case layer. Each request: load session -> run one turn on a copy -> conditional save -> publish.
 *
 * <ul>
 *   <li><b>Stateless</b>: any instance can serve any turn; state lives in the SessionStore.</li>
 *   <li><b>Idempotent</b>: a retried messageId returns the stored reply without re-running the turn
 *       (no duplicate cancellations or double-booked callbacks).</li>
 *   <li><b>Concurrency-safe</b>: two simultaneous messages on one session cannot overwrite each other;
 *       the loser reloads and replays its turn on the new state (bounded retries).</li>
 *   <li>Events are published only after the state change is durable.</li>
 * </ul>
 */
public class ConversationService {
    static final int MAX_ATTEMPTS = 3;

    private final SessionStore store;
    private final EventPublisher events;
    private final DialogueEngine engine;
    private final Clock clock;
    private final Supplier<String> ids;
    private final Duration ttl;

    public ConversationService(SessionStore store, EventPublisher events, DialogueEngine engine, Clock clock,
                               Supplier<String> ids, Duration ttl) {
        this.store = store;
        this.events = events;
        this.engine = engine;
        this.clock = clock;
        this.ids = ids;
        this.ttl = ttl;
    }

    public ConversationService(SessionStore store, EventPublisher events, DialogueEngine engine, Clock clock) {
        this(store, events, engine, clock, () -> UUID.randomUUID().toString(), Duration.ofHours(24));
    }

    public record Reply(String sessionId, String reply, String state, String intent, double confidence,
                        boolean duplicate, long version) {}

    public Reply start() {
        Instant now = clock.instant();
        Session s = new Session(ids.get(), engine.bot().id(), now);
        s.setExpiresAt(now.plus(ttl));
        String greeting = engine.bot().response("greeting");
        s.addTranscript("bot", greeting);
        store.save(s, 0);
        events.publish(List.of(new ConversationEvent(ConversationEvent.SESSION_STARTED, s.getId(), s.getBotId(), 0,
                null, 0, Map.of(), now)));
        return new Reply(s.getId(), greeting, s.getState().name(), null, 0, false, s.getVersion());
    }

    public Reply handle(String sessionId, String messageId, String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("text must not be blank");
        }
        if (text.length() > 1000) {
            throw new IllegalArgumentException("text must be at most 1000 characters");
        }
        VersionConflictException last = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            Session stored = store.find(sessionId).orElseThrow(() -> new SessionNotFoundException(sessionId));
            if (messageId != null && messageId.equals(stored.getLastMessageId())) {
                return new Reply(sessionId, stored.getLastReply(), stored.getState().name(), null, 0, true, stored.getVersion());
            }
            Session working = stored.copy();
            Instant now = clock.instant();
            TurnResult turn = engine.handle(working, text.strip(), now);
            working.setLastMessageId(messageId);
            working.setLastReply(turn.reply());
            working.setExpiresAt(now.plus(ttl));
            try {
                store.save(working, stored.getVersion());
            } catch (VersionConflictException e) {
                last = e; // someone else updated the session: reload and replay this turn on fresh state
                continue;
            }
            events.publish(turn.events());
            return new Reply(sessionId, turn.reply(), turn.state().name(), turn.intent(), turn.confidence(), false,
                    working.getVersion());
        }
        throw last;
    }

    public Session get(String sessionId) {
        return store.find(sessionId).orElseThrow(() -> new SessionNotFoundException(sessionId));
    }
}
