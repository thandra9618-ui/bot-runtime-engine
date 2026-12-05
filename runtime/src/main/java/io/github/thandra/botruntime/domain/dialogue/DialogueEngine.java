package io.github.thandra.botruntime.domain.dialogue;

import io.github.thandra.botruntime.domain.nlu.Entity;
import io.github.thandra.botruntime.domain.nlu.NluEngine;
import io.github.thandra.botruntime.domain.nlu.NluResult;
import io.github.thandra.botruntime.domain.port.ActionExecutor;
import io.github.thandra.botruntime.domain.session.ConversationEvent;
import io.github.thandra.botruntime.domain.session.DialogueState;
import io.github.thandra.botruntime.domain.session.Session;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The bot runtime: one call = one user turn. Pure function of (session, utterance) plus the
 * injected NLU and action ports, so it is deterministic and unit-testable without any framework.
 *
 * <p>State machine: AWAITING_INTENT -> FILLING_SLOTS -> (CONFIRMING) -> action -> AWAITING_INTENT,
 * with HANDED_OVER reachable from any state (explicit request, frustration, repeated failure).
 */
public final class DialogueEngine {
    public static final String AFFIRM = "affirm";
    public static final String DENY = "deny";
    public static final String CANCEL = "cancel_flow";

    private final BotDefinition bot;
    private final NluEngine nlu;
    private final ActionExecutor actions;
    private final HandoverPolicy handover;

    public DialogueEngine(BotDefinition bot, NluEngine nlu, ActionExecutor actions, HandoverPolicy handover) {
        this.bot = bot;
        this.nlu = nlu;
        this.actions = actions;
        this.handover = handover;
    }

    public BotDefinition bot() {
        return bot;
    }

    public TurnResult handle(Session s, String utterance, Instant now) {
        Turn t = new Turn(s, now);
        s.setTurnCount(s.getTurnCount() + 1);
        s.addTranscript("user", utterance);

        if (s.getState() == DialogueState.HANDED_OVER) {
            return t.finish(bot.response("in_queue"), null, 0);
        }
        NluResult r = nlu.parse(utterance);
        Optional<String> reason = handover.immediate(r, utterance);
        if (reason.isPresent()) {
            return t.finish(handOver(t, reason.get()), r.intent(), r.confidence());
        }
        String reply = switch (s.getState()) {
            case CONFIRMING -> onConfirming(t, r);
            case FILLING_SLOTS -> onFillingSlots(t, r, utterance);
            default -> onAwaitingIntent(t, r);
        };
        return t.finish(reply, r.intent(), r.confidence());
    }

    // ---------------------------------------------------------------- state handlers

    private String onAwaitingIntent(Turn t, NluResult r) {
        Session s = t.session;
        if (r.isFallback()) {
            return fallback(t, r, "no_intent");
        }
        s.setConsecutiveFallbacks(0);
        Optional<FlowDefinition> flow = bot.flow(r.intent());
        if (flow.isPresent()) {
            return startFlow(t, flow.get(), r);
        }
        t.event(ConversationEvent.INTENT_RECOGNISED, r.intent(), r.confidence(), Map.of());
        String canned = bot.response(r.intent());
        return canned.isEmpty() ? bot.response("how_can_i_help") : canned;
    }

    private String onFillingSlots(Turn t, NluResult r, String utterance) {
        Session s = t.session;
        FlowDefinition flow = bot.flow(s.getActiveIntent()).orElseThrow();
        if (CANCEL.equals(r.intent()) || DENY.equals(r.intent())) {
            return cancel(t);
        }
        int before = s.getSlots().size();
        fillSlots(t, flow, r);
        if (s.getSlots().size() > before) {
            s.setSlotRetries(0);
            s.setConsecutiveFallbacks(0);
            return next(t, flow);
        }
        // Digression: user asked for a different task mid-flow -> switch to it
        Optional<FlowDefinition> other = bot.flow(r.intent());
        if (other.isPresent() && !other.get().intent().equals(flow.intent())) {
            return startFlow(t, other.get(), r);
        }
        s.setSlotRetries(s.getSlotRetries() + 1);
        t.event(ConversationEvent.FALLBACK, r.intent(), r.confidence(), Map.of("reason", "slot_not_filled", "slot", s.getPendingSlot()));
        if (handover.tooManySlotRetries(s.getSlotRetries())) {
            return handOver(t, "slot_retries_exceeded");
        }
        return slot(flow, s.getPendingSlot()).retryPrompt();
    }

    private String onConfirming(Turn t, NluResult r) {
        Session s = t.session;
        FlowDefinition flow = bot.flow(s.getActiveIntent()).orElseThrow();
        if (AFFIRM.equals(r.intent())) {
            s.setConsecutiveFallbacks(0);
            return execute(t, flow);
        }
        if (DENY.equals(r.intent()) || CANCEL.equals(r.intent())) {
            return cancel(t);
        }
        Optional<FlowDefinition> other = bot.flow(r.intent());
        if (other.isPresent()) {
            return startFlow(t, other.get(), r);
        }
        s.setConsecutiveFallbacks(s.getConsecutiveFallbacks() + 1);
        t.event(ConversationEvent.FALLBACK, r.intent(), r.confidence(), Map.of("reason", "unclear_confirmation"));
        if (handover.tooManyFallbacks(s.getConsecutiveFallbacks())) {
            return handOver(t, "repeated_fallback");
        }
        return bot.response("confirm_yes_no") + " " + render(flow.confirmTemplate(), s.getSlots());
    }

    // ---------------------------------------------------------------- transitions

    private String startFlow(Turn t, FlowDefinition flow, NluResult r) {
        Session s = t.session;
        s.resetFlow();
        s.setActiveIntent(flow.intent());
        t.event(ConversationEvent.INTENT_RECOGNISED, flow.intent(), r.confidence(), Map.of());
        fillSlots(t, flow, r);
        return next(t, flow);
    }

    private String next(Turn t, FlowDefinition flow) {
        Session s = t.session;
        for (SlotDefinition slot : flow.slots()) {
            if (!s.getSlots().containsKey(slot.name())) {
                s.setState(DialogueState.FILLING_SLOTS);
                s.setPendingSlot(slot.name());
                return slot.prompt();
            }
        }
        s.setPendingSlot(null);
        if (flow.needsConfirmation()) {
            s.setState(DialogueState.CONFIRMING);
            return render(flow.confirmTemplate(), s.getSlots());
        }
        return execute(t, flow);
    }

    private String execute(Turn t, FlowDefinition flow) {
        Session s = t.session;
        ActionResult res = actions.execute(flow.action(), Map.copyOf(s.getSlots()));
        Map<String, String> attrs = new HashMap<>(s.getSlots());
        attrs.put("action", flow.action());
        attrs.put("success", String.valueOf(res.success()));
        t.event(ConversationEvent.FLOW_COMPLETED, flow.intent(), 1.0, attrs);
        s.resetFlow();
        return res.message() + " " + bot.response("anything_else");
    }

    private String cancel(Turn t) {
        Session s = t.session;
        t.event(ConversationEvent.FLOW_CANCELLED, s.getActiveIntent(), 1.0, Map.of());
        s.resetFlow();
        return bot.response("cancelled");
    }

    private String fallback(Turn t, NluResult r, String why) {
        Session s = t.session;
        s.setConsecutiveFallbacks(s.getConsecutiveFallbacks() + 1);
        t.event(ConversationEvent.FALLBACK, r.intent(), r.confidence(), Map.of("reason", why));
        if (handover.tooManyFallbacks(s.getConsecutiveFallbacks())) {
            return handOver(t, "repeated_fallback");
        }
        List<String> prompts = bot.fallbackPrompts();
        return prompts.get((s.getConsecutiveFallbacks() - 1) % prompts.size());
    }

    private String handOver(Turn t, String reason) {
        Session s = t.session;
        Map<String, String> attrs = new HashMap<>(s.getSlots());
        attrs.put("reason", reason);
        attrs.put("transcript", String.join(" | ", s.getTranscript()));
        if (s.getActiveIntent() != null) {
            attrs.put("active_intent", s.getActiveIntent());
        }
        t.event(ConversationEvent.HANDOVER_REQUESTED, s.getActiveIntent(), 1.0, attrs);
        s.setState(DialogueState.HANDED_OVER);
        s.setHandoverReason(reason);
        s.setPendingSlot(null);
        return bot.response("handover");
    }

    // ---------------------------------------------------------------- helpers

    private void fillSlots(Turn t, FlowDefinition flow, NluResult r) {
        Session s = t.session;
        for (SlotDefinition slot : flow.slots()) {
            if (s.getSlots().containsKey(slot.name())) {
                continue;
            }
            Optional<Entity> e = r.firstEntity(slot.entityType());
            if (e.isPresent()) {
                s.getSlots().put(slot.name(), e.get().value());
                t.event(ConversationEvent.SLOT_FILLED, flow.intent(), r.confidence(), Map.of("slot", slot.name()));
            }
        }
    }

    private static SlotDefinition slot(FlowDefinition flow, String name) {
        return flow.slots().stream().filter(sl -> sl.name().equals(name)).findFirst().orElseThrow();
    }

    static String render(String template, Map<String, String> slots) {
        String out = template;
        for (Map.Entry<String, String> e : slots.entrySet()) {
            out = out.replace("{" + e.getKey() + "}", e.getValue());
        }
        return out;
    }

    /** Collects events for one turn and finalises the session bookkeeping. */
    private static final class Turn {
        final Session session;
        final Instant now;
        final List<ConversationEvent> events = new ArrayList<>();

        Turn(Session session, Instant now) {
            this.session = session;
            this.now = now;
        }

        void event(String type, String intent, double confidence, Map<String, String> attrs) {
            events.add(new ConversationEvent(type, session.getId(), session.getBotId(), session.getTurnCount(),
                    intent, confidence, attrs, now));
        }

        TurnResult finish(String reply, String intent, double confidence) {
            session.addTranscript("bot", reply);
            session.setUpdatedAt(now);
            return new TurnResult(reply, session.getState(), intent, confidence, events);
        }
    }
}
