package io.github.thandra.botruntime.domain.port;

public class VersionConflictException extends RuntimeException {
    public VersionConflictException(String sessionId, long expected) {
        super("version conflict on session " + sessionId + " (expected " + expected + ")");
    }
}
