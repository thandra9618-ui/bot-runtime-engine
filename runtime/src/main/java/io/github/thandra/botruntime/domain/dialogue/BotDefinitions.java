package io.github.thandra.botruntime.domain.dialogue;

import static io.github.thandra.botruntime.domain.nlu.EntityExtractor.EIRCODE;
import static io.github.thandra.botruntime.domain.nlu.EntityExtractor.ORDER_ID;
import static io.github.thandra.botruntime.domain.nlu.EntityExtractor.PHONE;
import static io.github.thandra.botruntime.domain.nlu.EntityExtractor.TIME_WINDOW;

import io.github.thandra.botruntime.domain.nlu.IntentDefinition;
import java.util.List;
import java.util.Map;

/** The sample bot: an Irish online retailer's customer-service assistant. */
public final class BotDefinitions {
    private BotDefinitions() {}

    public static BotDefinition customerService() {
        List<IntentDefinition> intents = List.of(
                new IntentDefinition("greeting", Map.of("hi", 1.5, "hiya", 1.5, "hello", 1.5, "hey", 1.2, "morning", 0.6),
                        List.of("good morning", "good afternoon")),
                new IntentDefinition("goodbye", Map.of("bye", 2.0, "goodbye", 2.0, "cheer", 0.8),
                        List.of("thats all", "that is all", "see you")),
                new IntentDefinition("thanks", Map.of("thank", 1.5, "thanks", 1.5, "thx", 1.2), List.of("thank you")),
                new IntentDefinition("check_order_status",
                        Map.of("order", 0.8, "where", 1.0, "status", 1.2, "track", 1.5, "deliver", 0.7, "delivery", 0.6, "arrive", 1.0,
                                "parcel", 1.0, "package", 1.0, "come", 0.6),
                        List.of("where is my order", "wheres my order", "track my order", "order status", "has my order shipped", "on the way")),
                new IntentDefinition("change_address",
                        Map.of("address", 1.6, "change", 0.8, "eircode", 1.4, "move", 0.6, "update", 0.6, "redirect", 1.2),
                        List.of("change my address", "change the delivery address", "wrong address", "new address")),
                new IntentDefinition("cancel_order",
                        Map.of("cancel", 1.2, "refund", 0.8, "order", 0.3),
                        List.of("cancel my order", "cancel the order", "cancel order", "dont want the order")),
                new IntentDefinition("book_callback",
                        Map.of("callback", 2.0, "call", 1.0, "ring", 1.0, "phone", 1.0),
                        List.of("call me back", "ring me back", "call back", "book a callback")),
                new IntentDefinition("speak_to_agent",
                        Map.of("agent", 1.6, "human", 1.8, "person", 1.0, "operator", 1.6, "representative", 1.6),
                        List.of("speak to someone", "talk to a person", "real person", "speak to an agent", "talk to someone", "customer service",
                                "put me through")),
                new IntentDefinition("affirm", Map.of("yes", 1.6, "yeah", 1.5, "yep", 1.5, "correct", 1.3, "sure", 1.0, "ok", 0.9, "please", 0.3),
                        List.of("go ahead", "thats right", "that is right", "do it")),
                new IntentDefinition("deny", Map.of("no", 1.6, "nope", 1.6, "wrong", 0.8), List.of("dont do", "do not", "no thanks")),
                new IntentDefinition("cancel_flow", Map.of("nevermind", 1.6, "stop", 1.0),
                        List.of("never mind", "forget it", "start over", "forget about it")));

        Map<String, FlowDefinition> flows = Map.of(
                "check_order_status", new FlowDefinition("check_order_status", List.of(
                        new SlotDefinition("order_id", ORDER_ID, "Sure. What's your order number? It's 6 digits, e.g. ORD-123456.",
                                "Sorry, I couldn't find an order number there. It's the 6 digits on your confirmation email.")),
                        null, "order.lookup"),
                "change_address", new FlowDefinition("change_address", List.of(
                        new SlotDefinition("order_id", ORDER_ID, "Which order is this for? Please give me the 6-digit order number.",
                                "I need the 6-digit order number to change the address."),
                        new SlotDefinition("eircode", EIRCODE, "What's the Eircode of the new delivery address?",
                                "That doesn't look like a valid Eircode. It's 7 characters, like D02 X285.")),
                        "Just to confirm: change delivery for {order_id} to {eircode}?", "order.change_address"),
                "cancel_order", new FlowDefinition("cancel_order", List.of(
                        new SlotDefinition("order_id", ORDER_ID, "Which order would you like to cancel?",
                                "Please give me the 6-digit order number you want to cancel.")),
                        "Are you sure you want to cancel {order_id}?", "order.cancel"),
                "book_callback", new FlowDefinition("book_callback", List.of(
                        new SlotDefinition("phone", PHONE, "What number should we call you on?",
                                "I couldn't read that as an Irish phone number. Try something like 087 123 4567."),
                        new SlotDefinition("time_window", TIME_WINDOW, "When suits you: this morning, this afternoon, or tomorrow?",
                                "Please pick a time like 'tomorrow morning' or '3pm'.")),
                        "Book a callback to {phone} for {time_window}?", "crm.book_callback"));

        Map<String, String> responses = Map.ofEntries(
                Map.entry("greeting", "Hi! I can track an order, change a delivery address, cancel an order or book a callback. What do you need?"),
                Map.entry("goodbye", "Thanks for contacting us. Bye for now!"),
                Map.entry("thanks", "You're welcome! Anything else?"),
                Map.entry("affirm", "Great. What can I help you with?"),
                Map.entry("deny", "No problem. Is there something else I can do?"),
                Map.entry("cancel_flow", "Okay. What would you like to do instead?"),
                Map.entry("how_can_i_help", "How can I help?"),
                Map.entry("anything_else", "Is there anything else I can help with?"),
                Map.entry("cancelled", "Okay, I've stopped that. Anything else?"),
                Map.entry("confirm_yes_no", "Sorry, is that a yes or a no?"),
                Map.entry("handover", "I'm connecting you to one of our team now. They'll see our conversation so you won't need to repeat yourself."),
                Map.entry("in_queue", "You're in the queue for an agent; someone will be with you shortly."));

        List<String> fallbacks = List.of(
                "Sorry, I didn't get that. I can track an order, change an address, cancel an order or book a callback.",
                "I'm still not sure what you need. Could you rephrase?");

        return new BotDefinition("customer-service-v1", intents, flows, responses, fallbacks);
    }
}
