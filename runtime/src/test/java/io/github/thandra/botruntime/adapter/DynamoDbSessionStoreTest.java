package io.github.thandra.botruntime.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.thandra.botruntime.adapter.dynamodb.DynamoDbSessionStore;
import io.github.thandra.botruntime.domain.port.VersionConflictException;
import io.github.thandra.botruntime.domain.session.DialogueState;
import io.github.thandra.botruntime.domain.session.Session;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.PutItemResponse;

class DynamoDbSessionStoreTest {
    private final DynamoDbClient client = mock(DynamoDbClient.class);
    private final DynamoDbSessionStore store = new DynamoDbSessionStore(client, "bot-sessions");

    private Session sample() {
        Session s = new Session("s1", "customer-service-v1", Instant.parse("2026-12-05T10:00:00Z"));
        s.setState(DialogueState.FILLING_SLOTS);
        s.setActiveIntent("change_address");
        s.setPendingSlot("eircode");
        s.getSlots().put("order_id", "ORD-123456");
        s.addTranscript("user", "change my address");
        s.setTurnCount(2);
        s.setExpiresAt(Instant.parse("2026-12-06T10:00:00Z"));
        return s;
    }

    @Test
    void firstSaveRequiresItemNotToExist() {
        when(client.putItem(any(PutItemRequest.class))).thenReturn(PutItemResponse.builder().build());
        Session s = sample();
        store.save(s, 0);
        ArgumentCaptor<PutItemRequest> req = ArgumentCaptor.forClass(PutItemRequest.class);
        verify(client).putItem(req.capture());
        assertEquals("attribute_not_exists(sessionId)", req.getValue().conditionExpression());
        assertEquals("1", req.getValue().item().get("version").n());
        assertEquals("1796551200", req.getValue().item().get("expiresAt").n()); // TTL in epoch seconds
        assertEquals(1, s.getVersion());
    }

    @Test
    void updateIsConditionalOnExpectedVersion() {
        when(client.putItem(any(PutItemRequest.class))).thenReturn(PutItemResponse.builder().build());
        store.save(sample(), 4);
        ArgumentCaptor<PutItemRequest> req = ArgumentCaptor.forClass(PutItemRequest.class);
        verify(client).putItem(req.capture());
        assertEquals("#v = :expected", req.getValue().conditionExpression());
        assertEquals("4", req.getValue().expressionAttributeValues().get(":expected").n());
        assertEquals("5", req.getValue().item().get("version").n());
    }

    @Test
    void conditionalCheckFailureBecomesVersionConflict() {
        when(client.putItem(any(PutItemRequest.class))).thenThrow(ConditionalCheckFailedException.builder().message("no").build());
        Session s = sample();
        assertThrows(VersionConflictException.class, () -> store.save(s, 4));
        assertEquals(0, s.getVersion()); // in-memory version untouched on failure
    }

    @Test
    void itemRoundTripPreservesState() {
        Session original = sample();
        original.setVersion(0);
        when(client.putItem(any(PutItemRequest.class))).thenReturn(PutItemResponse.builder().build());
        store.save(original, 0);
        ArgumentCaptor<PutItemRequest> req = ArgumentCaptor.forClass(PutItemRequest.class);
        verify(client).putItem(req.capture());
        when(client.getItem(any(GetItemRequest.class))).thenReturn(GetItemResponse.builder().item(req.getValue().item()).build());

        Session loaded = store.find("s1").orElseThrow();
        assertEquals(DialogueState.FILLING_SLOTS, loaded.getState());
        assertEquals("eircode", loaded.getPendingSlot());
        assertEquals("ORD-123456", loaded.getSlots().get("order_id"));
        assertEquals(original.getTranscript(), loaded.getTranscript());
        assertEquals(1, loaded.getVersion());
        assertEquals(original.getExpiresAt(), loaded.getExpiresAt());
    }

    @Test
    void missingItemIsEmptyAndReadsAreStronglyConsistent() {
        when(client.getItem(any(GetItemRequest.class))).thenReturn(GetItemResponse.builder().build());
        Optional<Session> s = store.find("nope");
        assertTrue(s.isEmpty());
        ArgumentCaptor<GetItemRequest> req = ArgumentCaptor.forClass(GetItemRequest.class);
        verify(client).getItem(req.capture());
        assertTrue(req.getValue().consistentRead());
    }
}
