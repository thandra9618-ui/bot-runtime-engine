package io.github.thandra.botruntime.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.thandra.botruntime.domain.nlu.Entity;
import io.github.thandra.botruntime.domain.nlu.EntityExtractor;
import java.util.List;
import org.junit.jupiter.api.Test;

class EntityExtractorTest {
    private final EntityExtractor x = new EntityExtractor();

    private String first(String text, String type) {
        return x.extract(text).stream().filter(e -> e.type().equals(type)).map(Entity::value).findFirst().orElse(null);
    }

    @Test
    void orderIdVariantsNormalise() {
        assertEquals("ORD-123456", first("my order is ORD-123456", EntityExtractor.ORDER_ID));
        assertEquals("ORD-123456", first("ord 123456 please", EntityExtractor.ORDER_ID));
        assertEquals("ORD-654321", first("it's 654321", EntityExtractor.ORDER_ID));
        assertEquals(null, first("order 12345", EntityExtractor.ORDER_ID));
    }

    @Test
    void eircodeValidatedAndFormatted() {
        assertEquals("D02 X285", first("new address is d02x285", EntityExtractor.EIRCODE));
        assertEquals("D6W 1234", first("D6W 1234", EntityExtractor.EIRCODE));
        assertEquals("H91 E2K3", first("Galway H91 E2K3", EntityExtractor.EIRCODE));
        assertEquals(null, first("B12 3456", EntityExtractor.EIRCODE)); // B is not a valid routing-key letter
    }

    @Test
    void phoneNumbersAreNotMistakenForOrderIds() {
        List<Entity> es = x.extract("call me on 087 123 4567");
        assertEquals("0871234567", first("call me on 087 123 4567", EntityExtractor.PHONE));
        assertTrue(es.stream().noneMatch(e -> e.type().equals(EntityExtractor.ORDER_ID)));
        assertEquals("+353871234567", first("+353 87 123 4567", EntityExtractor.PHONE));
    }

    @Test
    void timeWindowsAndEmail() {
        assertEquals("tomorrow morning", first("tomorrow morning works", EntityExtractor.TIME_WINDOW));
        assertEquals("3pm", first("any time after 3pm", EntityExtractor.TIME_WINDOW));
        assertEquals("siva@example.ie", first("email Siva@Example.ie", EntityExtractor.EMAIL));
    }
}
