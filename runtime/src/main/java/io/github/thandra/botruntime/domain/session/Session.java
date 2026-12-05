package io.github.thandra.botruntime.domain.session;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Everything the runtime needs to resume a conversation on any instance: the service itself is
 * stateless and this object lives in the session store (DynamoDB in production).
 *
 * <p>{@code version} supports optimistic locking: a save only succeeds if the stored version still
 * equals the version that was read. {@code lastMessageId}/{@code lastReply} make message handling
 * idempotent when a client or queue retries the same message.
 */
public final class Session {
    public static final int TRANSCRIPT_LIMIT = 12;

    private final String id;
    private final String botId;
    private DialogueState state = DialogueState.AWAITING_INTENT;
    private String activeIntent;
    private String pendingSlot;
    private final Map<String, String> slots = new LinkedHashMap<>();
    private int turnCount;
    private int consecutiveFallbacks;
    private int slotRetries;
    private String handoverReason;
    private String lastMessageId;
    private String lastReply;
    private final List<String> transcript = new ArrayList<>();
    private long version;
    private final Instant createdAt;
    private Instant updatedAt;
    private Instant expiresAt;

    public Session(String id, String botId, Instant createdAt) {
        this.id = id;
        this.botId = botId;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
    }

    /** Deep copy, so a failed save or a retry never leaves a half-mutated object behind. */
    public Session copy() {
        Session c = new Session(id, botId, createdAt);
        c.state = state;
        c.activeIntent = activeIntent;
        c.pendingSlot = pendingSlot;
        c.slots.putAll(slots);
        c.turnCount = turnCount;
        c.consecutiveFallbacks = consecutiveFallbacks;
        c.slotRetries = slotRetries;
        c.handoverReason = handoverReason;
        c.lastMessageId = lastMessageId;
        c.lastReply = lastReply;
        c.transcript.addAll(transcript);
        c.version = version;
        c.updatedAt = updatedAt;
        c.expiresAt = expiresAt;
        return c;
    }

    public void resetFlow() {
        activeIntent = null;
        pendingSlot = null;
        slots.clear();
        slotRetries = 0;
        state = DialogueState.AWAITING_INTENT;
    }

    public void addTranscript(String speaker, String text) {
        transcript.add(speaker + ": " + text);
        while (transcript.size() > TRANSCRIPT_LIMIT) {
            transcript.remove(0);
        }
    }

    // --- accessors (explicit, so the DynamoDB mapper needs no reflection magic) ---
    public String getId() { return id; }
    public String getBotId() { return botId; }
    public DialogueState getState() { return state; }
    public void setState(DialogueState s) { state = s; }
    public String getActiveIntent() { return activeIntent; }
    public void setActiveIntent(String v) { activeIntent = v; }
    public String getPendingSlot() { return pendingSlot; }
    public void setPendingSlot(String v) { pendingSlot = v; }
    public Map<String, String> getSlots() { return slots; }
    public int getTurnCount() { return turnCount; }
    public void setTurnCount(int v) { turnCount = v; }
    public int getConsecutiveFallbacks() { return consecutiveFallbacks; }
    public void setConsecutiveFallbacks(int v) { consecutiveFallbacks = v; }
    public int getSlotRetries() { return slotRetries; }
    public void setSlotRetries(int v) { slotRetries = v; }
    public String getHandoverReason() { return handoverReason; }
    public void setHandoverReason(String v) { handoverReason = v; }
    public String getLastMessageId() { return lastMessageId; }
    public void setLastMessageId(String v) { lastMessageId = v; }
    public String getLastReply() { return lastReply; }
    public void setLastReply(String v) { lastReply = v; }
    public List<String> getTranscript() { return transcript; }
    public long getVersion() { return version; }
    public void setVersion(long v) { version = v; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant v) { updatedAt = v; }
    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant v) { expiresAt = v; }
}
