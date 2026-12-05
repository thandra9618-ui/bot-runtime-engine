package io.github.thandra.botruntime.domain.port;

import io.github.thandra.botruntime.domain.session.Session;
import java.util.Optional;

/** Port for conversation state. Implementations must enforce the optimistic-lock contract. */
public interface SessionStore {
    Optional<Session> find(String sessionId);

    /**
     * Persist {@code session} only if the stored version equals {@code expectedVersion}
     * (0 = must not exist yet). On success the stored and in-memory version become expectedVersion + 1.
     *
     * @throws VersionConflictException if another writer got there first
     */
    void save(Session session, long expectedVersion);
}
