package io.github.thandra.botruntime.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.thandra.botruntime.application.BotRuntimeFactory;
import io.github.thandra.botruntime.domain.dialogue.BotDefinitions;
import io.github.thandra.botruntime.domain.nlu.NluResult;
import io.github.thandra.botruntime.domain.nlu.RuleBasedNlu;
import org.junit.jupiter.api.Test;

class RuleBasedNluTest {
    private final RuleBasedNlu nlu = BotRuntimeFactory.nlu(BotDefinitions.customerService());

    @Test
    void recognisesCoreIntents() {
        assertEquals("check_order_status", nlu.parse("Where is my order?").intent());
        assertEquals("change_address", nlu.parse("I need to change my delivery address").intent());
        assertEquals("cancel_order", nlu.parse("please cancel my order").intent());
        assertEquals("book_callback", nlu.parse("can someone call me back").intent());
        assertEquals("speak_to_agent", nlu.parse("let me talk to a real person").intent());
        assertEquals("affirm", nlu.parse("yes go ahead").intent());
    }

    @Test
    void stemmingHandlesInflections() {
        assertEquals("check_order_status", nlu.parse("tracking my parcels").intent());
    }

    @Test
    void keywordsAreStemmedLikeTokens() {
        // Regression: "status" stems to "statu"; unstemmed keyword maps never matched it (found by dev-set eval).
        assertEquals("check_order_status", nlu.parse("what's the status of my delivery").intent());
        assertEquals("thanks", nlu.parse("thanks").intent());
    }

    @Test
    void gibberishFallsBackWithZeroConfidence() {
        NluResult r = nlu.parse("purple elephant sandwiches");
        assertTrue(r.isFallback());
        assertEquals(0.0, r.confidence());
    }

    @Test
    void confidenceIsBoundedAndEntitiesComeThrough() {
        NluResult r = nlu.parse("track order 123456");
        assertTrue(r.confidence() > 0.45 && r.confidence() <= 1.0);
        assertEquals("ORD-123456", r.firstEntity("ORDER_ID").orElseThrow().value());
    }

    @Test
    void nullAndEmptyAreSafe() {
        assertTrue(nlu.parse(null).isFallback());
        assertTrue(nlu.parse("   ").isFallback());
    }
}
