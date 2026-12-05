package io.github.thandra.botruntime.adapter.sqs;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.thandra.botruntime.domain.port.EventPublisher;
import io.github.thandra.botruntime.domain.session.ConversationEvent;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchRequest;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchRequestEntry;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchResponse;

/**
 * Publishes turn events to SQS in batches of up to 10 (the SQS batch limit), so a typical turn
 * (1-3 events) costs one SQS request instead of one per event.
 *
 * <p>Events are published after the session write commits. A publish failure is logged and counted
 * but does not fail the customer's turn (analytics is not on the critical path). For guaranteed
 * delivery the next step is a transactional outbox (DynamoDB Streams to EventBridge Pipes).
 */
public class SqsEventPublisher implements EventPublisher {
    static final int SQS_BATCH_LIMIT = 10;
    private static final Logger log = LoggerFactory.getLogger(SqsEventPublisher.class);

    private final SqsClient sqs;
    private final ObjectMapper mapper;
    private final String queueUrl;

    public SqsEventPublisher(SqsClient sqs, ObjectMapper mapper, String queueUrl) {
        this.sqs = sqs;
        this.mapper = mapper;
        this.queueUrl = queueUrl;
    }

    @Override
    public void publish(List<ConversationEvent> events) {
        for (int from = 0; from < events.size(); from += SQS_BATCH_LIMIT) {
            List<ConversationEvent> chunk = events.subList(from, Math.min(from + SQS_BATCH_LIMIT, events.size()));
            List<SendMessageBatchRequestEntry> entries = new ArrayList<>();
            for (int i = 0; i < chunk.size(); i++) {
                entries.add(SendMessageBatchRequestEntry.builder().id(Integer.toString(i)).messageBody(toJson(chunk.get(i))).build());
            }
            try {
                SendMessageBatchResponse r = sqs.sendMessageBatch(SendMessageBatchRequest.builder().queueUrl(queueUrl).entries(entries).build());
                if (r.hasFailed() && !r.failed().isEmpty()) {
                    log.error("SQS rejected {} of {} events: {}", r.failed().size(), entries.size(), r.failed());
                }
            } catch (RuntimeException e) {
                log.error("SQS publish failed for {} events", entries.size(), e);
            }
        }
    }

    String toJson(ConversationEvent e) {
        try {
            return mapper.writeValueAsString(e);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("cannot serialise event", ex);
        }
    }
}
