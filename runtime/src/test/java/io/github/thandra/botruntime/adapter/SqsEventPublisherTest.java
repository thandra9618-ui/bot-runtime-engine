package io.github.thandra.botruntime.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.thandra.botruntime.adapter.sqs.SqsEventPublisher;
import io.github.thandra.botruntime.domain.session.ConversationEvent;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchRequest;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchResponse;

class SqsEventPublisherTest {
    private final SqsClient sqs = mock(SqsClient.class);
    private final SqsEventPublisher publisher =
            new SqsEventPublisher(sqs, new ObjectMapper().findAndRegisterModules(), "https://sqs.eu-west-1.amazonaws.com/123/events");

    private static ConversationEvent ev(int i) {
        return new ConversationEvent(ConversationEvent.INTENT_RECOGNISED, "s1", "bot", i, "greeting", 0.9, Map.of(),
                Instant.parse("2026-12-05T10:00:00Z"));
    }

    @Test
    void batchesInGroupsOfTen() {
        when(sqs.sendMessageBatch(any(SendMessageBatchRequest.class))).thenReturn(SendMessageBatchResponse.builder().build());
        publisher.publish(IntStream.range(0, 23).mapToObj(SqsEventPublisherTest::ev).toList());
        ArgumentCaptor<SendMessageBatchRequest> req = ArgumentCaptor.forClass(SendMessageBatchRequest.class);
        verify(sqs, times(3)).sendMessageBatch(req.capture());
        assertEquals(List.of(10, 10, 3), req.getAllValues().stream().map(r -> r.entries().size()).toList());
        assertTrue(req.getAllValues().get(0).entries().get(0).messageBody().contains("\"type\":\"INTENT_RECOGNISED\""));
    }

    @Test
    void sqsOutageDoesNotFailTheTurn() {
        when(sqs.sendMessageBatch(any(SendMessageBatchRequest.class))).thenThrow(new RuntimeException("sqs down"));
        publisher.publish(List.of(ev(1))); // must not throw
        verify(sqs).sendMessageBatch(any(SendMessageBatchRequest.class));
    }

    @Test
    void noEventsNoCalls() {
        publisher.publish(List.of());
        verify(sqs, times(0)).sendMessageBatch(any(SendMessageBatchRequest.class));
    }
}
