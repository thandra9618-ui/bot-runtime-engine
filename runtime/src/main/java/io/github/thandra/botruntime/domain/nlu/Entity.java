package io.github.thandra.botruntime.domain.nlu;

/** A typed span extracted from the user's utterance, e.g. ORDER_ID "ORD-123456". */
public record Entity(String type, String value, int start, int end) {}
