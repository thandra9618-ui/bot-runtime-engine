package io.github.thandra.botruntime.adapter.web;

import io.github.thandra.botruntime.adapter.web.Dtos.MessageRequest;
import io.github.thandra.botruntime.adapter.web.Dtos.SessionView;
import io.github.thandra.botruntime.adapter.web.Dtos.TurnResponse;
import io.github.thandra.botruntime.application.ConversationService;
import io.github.thandra.botruntime.domain.session.Session;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * POST /api/v1/conversations                    start a conversation (201 + Location)
 * POST /api/v1/conversations/{id}/messages      send one user turn (idempotent on messageId)
 * GET  /api/v1/conversations/{id}               current state, slots and transcript (agent desktop view)
 */
@RestController
@RequestMapping("/api/v1/conversations")
public class ConversationController {
    private final ConversationService service;

    public ConversationController(ConversationService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<TurnResponse> start() {
        ConversationService.Reply r = service.start();
        return ResponseEntity.created(URI.create("/api/v1/conversations/" + r.sessionId())).body(toResponse(r));
    }

    @PostMapping("/{sessionId}/messages")
    public TurnResponse message(@PathVariable String sessionId, @Valid @RequestBody MessageRequest req) {
        return toResponse(service.handle(sessionId, req.messageId(), req.text()));
    }

    @GetMapping("/{sessionId}")
    public SessionView get(@PathVariable String sessionId) {
        Session s = service.get(sessionId);
        return new SessionView(s.getId(), s.getBotId(), s.getState().name(), s.getActiveIntent(), s.getPendingSlot(),
                s.getSlots(), s.getTurnCount(), s.getHandoverReason(), s.getTranscript(), s.getUpdatedAt(), s.getExpiresAt());
    }

    private static TurnResponse toResponse(ConversationService.Reply r) {
        return new TurnResponse(r.sessionId(), r.reply(), r.state(), r.intent(), r.confidence(), r.duplicate());
    }
}
