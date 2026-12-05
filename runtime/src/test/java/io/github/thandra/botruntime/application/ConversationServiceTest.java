package io.github.thandra.botruntime.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.thandra.botruntime.domain.port.VersionConflictException;
import io.github.thandra.botruntime.domain.session.ConversationEvent;
import io.github.thandra.botruntime.domain.session.Session;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ConversationServiceTest {
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-05T10:00:00Z"), ZoneOffset.UTC);
    private InMemorySessionStore store;
    private InMemoryEventPublisher events;
    private ConversationService svc;

    @BeforeEach
    void setUp() {
        store = new InMemorySessionStore();
        events = new InMemoryEventPublisher();
        svc = new ConversationService(store, events, BotRuntimeFactory.engine(new FakeOrderBackend()), clock);
    }

    private long count(String type) {
        return events.published().stream().filter(e -> e.type().equals(type)).count();
    }

    @Test
    void startCreatesSessionWithTtlAndEvent() {
        ConversationService.Reply r = svc.start();
        Session s = svc.get(r.sessionId());
        assertEquals(1, s.getVersion());
        assertEquals(Instant.parse("2026-12-06T10:00:00Z"), s.getExpiresAt());
        assertEquals(1, count(ConversationEvent.SESSION_STARTED));
    }

    @Test
    void retriedMessageIsNotProcessedTwice() {
        String id = svc.start().sessionId();
        svc.handle(id, "m1", "cancel my order 123456");
        ConversationService.Reply first = svc.handle(id, "m2", "yes");
        ConversationService.Reply retry = svc.handle(id, "m2", "yes");
        assertTrue(retry.duplicate());
        assertEquals(first.reply(), retry.reply());
        assertEquals(1, count(ConversationEvent.FLOW_COMPLETED)); // order cancelled exactly once
        assertEquals(2, svc.get(id).getTurnCount());
    }

    @Test
    void versionConflictIsRetriedOnFreshState() {
        AtomicInteger conflicts = new AtomicInteger(1);
        InMemorySessionStore flaky = new InMemorySessionStore() {
            @Override
            public void save(Session s, long expected) {
                if (expected > 0 && conflicts.getAndDecrement() > 0) {
                    throw new VersionConflictException(s.getId(), expected);
                }
                super.save(s, expected);
            }
        };
        ConversationService service = new ConversationService(flaky, events, BotRuntimeFactory.engine(new FakeOrderBackend()), clock);
        String id = service.start().sessionId();
        ConversationService.Reply r = service.handle(id, "m1", "hello");
        assertFalse(r.duplicate());
        assertEquals(1, service.get(id).getTurnCount()); // conflicting attempt left no trace
    }

    @Test
    void persistentConflictSurfacesAfterBoundedRetries() {
        InMemorySessionStore alwaysConflicts = new InMemorySessionStore() {
            @Override
            public void save(Session s, long expected) {
                if (expected > 0) {
                    throw new VersionConflictException(s.getId(), expected);
                }
                super.save(s, expected);
            }
        };
        ConversationService service = new ConversationService(alwaysConflicts, events, BotRuntimeFactory.engine(new FakeOrderBackend()), clock);
        String id = service.start().sessionId();
        assertThrows(VersionConflictException.class, () -> service.handle(id, "m1", "hello"));
        assertEquals(1, count(ConversationEvent.SESSION_STARTED));
        assertEquals(0, count(ConversationEvent.INTENT_RECOGNISED)); // nothing published for the failed turn
    }

    @Test
    void concurrentMessagesNeverLoseUpdates() throws Exception {
        String id = svc.start().sessionId();
        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            String msg = "m" + i;
            results.add(pool.submit(() -> {
                go.await();
                try {
                    svc.handle(id, msg, "hello");
                    return true;
                } catch (VersionConflictException e) {
                    return false;
                }
            }));
        }
        go.countDown();
        int ok = 0;
        for (Future<Boolean> f : results) {
            ok += f.get(10, TimeUnit.SECONDS) ? 1 : 0;
        }
        pool.shutdown();
        assertTrue(ok >= 1);
        assertEquals(ok, svc.get(id).getTurnCount()); // every acknowledged turn is in the stored state
    }

    @Test
    void validationAndMissingSession() {
        String id = svc.start().sessionId();
        assertThrows(IllegalArgumentException.class, () -> svc.handle(id, "m1", "  "));
        assertThrows(IllegalArgumentException.class, () -> svc.handle(id, "m1", "x".repeat(1001)));
        assertThrows(SessionNotFoundException.class, () -> svc.handle("nope", "m1", "hi"));
    }
}
