package io.github.thandra.botruntime.adapter.dynamodb;

import io.github.thandra.botruntime.domain.port.SessionStore;
import io.github.thandra.botruntime.domain.port.VersionConflictException;
import io.github.thandra.botruntime.domain.session.DialogueState;
import io.github.thandra.botruntime.domain.session.Session;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;

/**
 * Session state in DynamoDB.
 *
 * <ul>
 *   <li>Key design: partition key {@code sessionId} only. Every access is a point read/write by id,
 *       so there is no hot partition and no GSI cost.</li>
 *   <li>Optimistic locking: conditional PutItem on {@code version}; ConditionalCheckFailed maps to
 *       {@link VersionConflictException}, which the service retries on fresh state.</li>
 *   <li>Cost: one item, typically well under 1 KB, so one WRU per turn and 1 RRU per strongly
 *       consistent read. {@code expiresAt} (epoch seconds) is the table's TTL attribute, so
 *       abandoned sessions are deleted for free.</li>
 * </ul>
 */
public class DynamoDbSessionStore implements SessionStore {
    private final DynamoDbClient client;
    private final String table;

    public DynamoDbSessionStore(DynamoDbClient client, String table) {
        this.client = client;
        this.table = table;
    }

    @Override
    public Optional<Session> find(String sessionId) {
        GetItemResponse r = client.getItem(GetItemRequest.builder()
                .tableName(table)
                .key(Map.of("sessionId", AttributeValue.fromS(sessionId)))
                .consistentRead(true) // the next turn must see the previous turn's write
                .build());
        return r.hasItem() && !r.item().isEmpty() ? Optional.of(fromItem(r.item())) : Optional.empty();
    }

    @Override
    public void save(Session session, long expectedVersion) {
        long next = expectedVersion + 1;
        Map<String, AttributeValue> item = toItem(session, next);
        PutItemRequest.Builder req = PutItemRequest.builder().tableName(table).item(item);
        if (expectedVersion == 0) {
            req.conditionExpression("attribute_not_exists(sessionId)");
        } else {
            req.conditionExpression("#v = :expected")
                    .expressionAttributeNames(Map.of("#v", "version"))
                    .expressionAttributeValues(Map.of(":expected", AttributeValue.fromN(Long.toString(expectedVersion))));
        }
        try {
            client.putItem(req.build());
        } catch (ConditionalCheckFailedException e) {
            throw new VersionConflictException(session.getId(), expectedVersion);
        }
        session.setVersion(next);
    }

    static Map<String, AttributeValue> toItem(Session s, long version) {
        Map<String, AttributeValue> m = new HashMap<>();
        m.put("sessionId", AttributeValue.fromS(s.getId()));
        m.put("botId", AttributeValue.fromS(s.getBotId()));
        m.put("state", AttributeValue.fromS(s.getState().name()));
        putIfPresent(m, "activeIntent", s.getActiveIntent());
        putIfPresent(m, "pendingSlot", s.getPendingSlot());
        putIfPresent(m, "handoverReason", s.getHandoverReason());
        putIfPresent(m, "lastMessageId", s.getLastMessageId());
        putIfPresent(m, "lastReply", s.getLastReply());
        Map<String, AttributeValue> slots = new HashMap<>();
        s.getSlots().forEach((k, v) -> slots.put(k, AttributeValue.fromS(v)));
        m.put("slots", AttributeValue.fromM(slots));
        m.put("transcript", AttributeValue.fromL(s.getTranscript().stream().map(AttributeValue::fromS).toList()));
        m.put("turnCount", AttributeValue.fromN(Integer.toString(s.getTurnCount())));
        m.put("consecutiveFallbacks", AttributeValue.fromN(Integer.toString(s.getConsecutiveFallbacks())));
        m.put("slotRetries", AttributeValue.fromN(Integer.toString(s.getSlotRetries())));
        m.put("version", AttributeValue.fromN(Long.toString(version)));
        m.put("createdAt", AttributeValue.fromS(s.getCreatedAt().toString()));
        m.put("updatedAt", AttributeValue.fromS(s.getUpdatedAt().toString()));
        if (s.getExpiresAt() != null) {
            m.put("expiresAt", AttributeValue.fromN(Long.toString(s.getExpiresAt().getEpochSecond())));
        }
        return m;
    }

    static Session fromItem(Map<String, AttributeValue> m) {
        Session s = new Session(m.get("sessionId").s(), m.get("botId").s(), Instant.parse(m.get("createdAt").s()));
        s.setState(DialogueState.valueOf(m.get("state").s()));
        s.setActiveIntent(str(m, "activeIntent"));
        s.setPendingSlot(str(m, "pendingSlot"));
        s.setHandoverReason(str(m, "handoverReason"));
        s.setLastMessageId(str(m, "lastMessageId"));
        s.setLastReply(str(m, "lastReply"));
        if (m.containsKey("slots")) {
            m.get("slots").m().forEach((k, v) -> s.getSlots().put(k, v.s()));
        }
        if (m.containsKey("transcript")) {
            List<AttributeValue> lines = m.get("transcript").l();
            lines.forEach(v -> s.getTranscript().add(v.s()));
        }
        s.setTurnCount(Integer.parseInt(m.get("turnCount").n()));
        s.setConsecutiveFallbacks(Integer.parseInt(m.get("consecutiveFallbacks").n()));
        s.setSlotRetries(Integer.parseInt(m.get("slotRetries").n()));
        s.setVersion(Long.parseLong(m.get("version").n()));
        s.setUpdatedAt(Instant.parse(m.get("updatedAt").s()));
        if (m.containsKey("expiresAt")) {
            s.setExpiresAt(Instant.ofEpochSecond(Long.parseLong(m.get("expiresAt").n())));
        }
        return s;
    }

    private static void putIfPresent(Map<String, AttributeValue> m, String k, String v) {
        if (v != null) {
            m.put(k, AttributeValue.fromS(v));
        }
    }

    private static String str(Map<String, AttributeValue> m, String k) {
        return m.containsKey(k) ? m.get(k).s() : null;
    }
}
