package io.github.thandra.botruntime.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.thandra.botruntime.application.BotRuntimeFactory;
import io.github.thandra.botruntime.application.FakeOrderBackend;
import io.github.thandra.botruntime.domain.dialogue.DialogueEngine;
import io.github.thandra.botruntime.domain.dialogue.TurnResult;
import io.github.thandra.botruntime.domain.session.ConversationEvent;
import io.github.thandra.botruntime.domain.session.DialogueState;
import io.github.thandra.botruntime.domain.session.Session;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DialogueEngineTest {
    private static final Instant NOW = Instant.parse("2026-12-05T10:00:00Z");
    private DialogueEngine engine;
    private Session s;
    private final List<ConversationEvent> events = new ArrayList<>();

    @BeforeEach
    void setUp() {
        engine = BotRuntimeFactory.engine(new FakeOrderBackend());
        s = new Session("s1", "customer-service-v1", NOW);
        events.clear();
    }

    private TurnResult say(String text) {
        TurnResult r = engine.handle(s, text, NOW);
        events.addAll(r.events());
        return r;
    }

    private long count(String type) {
        return events.stream().filter(e -> e.type().equals(type)).count();
    }

    @Test
    void orderStatusAcrossTwoTurns() {
        TurnResult r1 = say("where is my order");
        assertEquals(DialogueState.FILLING_SLOTS, r1.state());
        assertEquals("order_id", s.getPendingSlot());
        TurnResult r2 = say("ORD-123451");
        assertTrue(r2.reply().contains("out for delivery"), r2.reply());
        assertEquals(DialogueState.AWAITING_INTENT, r2.state());
        assertEquals(1, count(ConversationEvent.FLOW_COMPLETED));
    }

    @Test
    void entitiesInFirstUtterancePrefillSlots() {
        TurnResult r = say("track order 123452");
        assertTrue(r.reply().contains("ORD-123452"), r.reply());
        assertEquals(1, count(ConversationEvent.FLOW_COMPLETED));
    }

    @Test
    void changeAddressNeedsConfirmation() {
        say("I need to change my delivery address");
        say("123456");
        TurnResult confirm = say("D02 X285");
        assertEquals(DialogueState.CONFIRMING, confirm.state());
        assertTrue(confirm.reply().contains("ORD-123456") && confirm.reply().contains("D02 X285"));
        TurnResult done = say("yes");
        assertTrue(done.reply().startsWith("Done"), done.reply());
        assertEquals(0, s.getSlots().size());
    }

    @Test
    void denyingConfirmationCancelsWithoutAction() {
        say("cancel my order 123456");
        TurnResult r = say("no");
        assertEquals(DialogueState.AWAITING_INTENT, r.state());
        assertEquals(0, count(ConversationEvent.FLOW_COMPLETED));
        assertEquals(1, count(ConversationEvent.FLOW_CANCELLED));
    }

    @Test
    void failedBackendActionIsReportedHonestly() {
        say("cancel my order 123459");
        TurnResult r = say("yes");
        assertTrue(r.reply().contains("already been dispatched"));
        ConversationEvent done = events.stream().filter(e -> e.type().equals(ConversationEvent.FLOW_COMPLETED)).findFirst().orElseThrow();
        assertEquals("false", done.attributes().get("success"));
    }

    @Test
    void digressionSwitchesFlow() {
        say("change my address");
        TurnResult r = say("actually can you call me back");
        assertEquals("book_callback", s.getActiveIntent());
        assertEquals("phone", s.getPendingSlot());
        assertEquals(DialogueState.FILLING_SLOTS, r.state());
    }

    @Test
    void invalidSlotValueRepromptsThenHandsOver() {
        say("change my address for 123456");
        TurnResult retry = say("B12 3456");
        assertTrue(retry.reply().contains("Eircode"));
        assertEquals(DialogueState.FILLING_SLOTS, retry.state());
        TurnResult r = say("somewhere in dublin");
        assertEquals(DialogueState.HANDED_OVER, r.state());
        assertEquals("slot_retries_exceeded", s.getHandoverReason());
    }

    @Test
    void twoConsecutiveFallbacksHandOver() {
        assertEquals(DialogueState.AWAITING_INTENT, say("blorp").state());
        TurnResult r = say("zzz qqq");
        assertEquals(DialogueState.HANDED_OVER, r.state());
        assertEquals("repeated_fallback", s.getHandoverReason());
    }

    @Test
    void recognisedTurnResetsFallbackCounter() {
        say("blorp");
        say("hello");
        assertEquals(DialogueState.AWAITING_INTENT, say("blorp").state());
    }

    @Test
    void explicitAgentRequestAndFrustrationHandOverImmediately() {
        say("where is my order");
        TurnResult r = say("I want to speak to an agent");
        assertEquals(DialogueState.HANDED_OVER, r.state());
        ConversationEvent h = events.stream().filter(e -> e.type().equals(ConversationEvent.HANDOVER_REQUESTED)).findFirst().orElseThrow();
        assertEquals("customer_requested", h.attributes().get("reason"));
        assertEquals("check_order_status", h.attributes().get("active_intent"));
        assertTrue(h.attributes().get("transcript").contains("where is my order"));

        Session other = new Session("s2", "customer-service-v1", NOW);
        assertEquals(DialogueState.HANDED_OVER, engine.handle(other, "this bot is useless", NOW).state());
    }

    @Test
    void handedOverSessionStaysHandedOver() {
        say("agent please");
        TurnResult r = say("where is my order");
        assertEquals(DialogueState.HANDED_OVER, r.state());
        assertTrue(r.reply().contains("queue"));
        assertTrue(r.events().isEmpty());
    }

    @Test
    void transcriptIsBounded() {
        for (int i = 0; i < 20; i++) {
            say("hello");
        }
        assertEquals(Session.TRANSCRIPT_LIMIT, s.getTranscript().size());
        assertEquals(20, s.getTurnCount());
    }
}
