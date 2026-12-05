package io.github.thandra.botruntime.domain.session;

/** States of the per-conversation dialogue state machine. */
public enum DialogueState {
    AWAITING_INTENT,
    FILLING_SLOTS,
    CONFIRMING,
    HANDED_OVER
}
