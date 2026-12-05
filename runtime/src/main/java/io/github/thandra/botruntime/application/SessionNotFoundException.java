package io.github.thandra.botruntime.application;

public class SessionNotFoundException extends RuntimeException {
    public SessionNotFoundException(String id) {
        super("session not found: " + id);
    }
}
