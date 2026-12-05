package io.github.thandra.botruntime.application;

import io.github.thandra.botruntime.domain.port.SessionStore;
import io.github.thandra.botruntime.domain.port.VersionConflictException;
import io.github.thandra.botruntime.domain.session.Session;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Local/test store with the same optimistic-lock semantics as the DynamoDB adapter. */
public class InMemorySessionStore implements SessionStore {
    private final ConcurrentHashMap<String, Session> data = new ConcurrentHashMap<>();

    @Override
    public Optional<Session> find(String id) {
        return Optional.ofNullable(data.get(id)).map(Session::copy);
    }

    @Override
    public void save(Session session, long expectedVersion) {
        data.compute(session.getId(), (id, current) -> {
            long currentVersion = current == null ? 0 : current.getVersion();
            if (currentVersion != expectedVersion) {
                throw new VersionConflictException(id, expectedVersion);
            }
            Session stored = session.copy();
            stored.setVersion(expectedVersion + 1);
            return stored;
        });
        session.setVersion(expectedVersion + 1);
    }

    public int size() {
        return data.size();
    }
}
