package io.github.thandra.botruntime.application;

import io.github.thandra.botruntime.domain.dialogue.ActionResult;
import io.github.thandra.botruntime.domain.port.ActionExecutor;
import java.util.Map;

/**
 * Deterministic stand-in for the order system and CRM, so the demo and tests behave the same
 * every run. Orders ending in 0 are "not found"; ending in 9 are already dispatched (cannot cancel).
 */
public class FakeOrderBackend implements ActionExecutor {

    @Override
    public ActionResult execute(String action, Map<String, String> slots) {
        String order = slots.getOrDefault("order_id", "");
        return switch (action) {
            case "order.lookup" -> order.endsWith("0")
                    ? new ActionResult(false, "I couldn't find order " + order + ". Please check the number on your confirmation email.")
                    : new ActionResult(true, "Order " + order + " is " + status(order) + ".");
            case "order.change_address" -> order.endsWith("9")
                    ? new ActionResult(false, "Order " + order + " has already been dispatched, so the address can't be changed online.")
                    : new ActionResult(true, "Done: " + order + " will now be delivered to " + slots.get("eircode") + ".");
            case "order.cancel" -> order.endsWith("9")
                    ? new ActionResult(false, "Order " + order + " has already been dispatched, so it can't be cancelled. You can return it free within 30 days.")
                    : new ActionResult(true, "Order " + order + " is cancelled. Your refund will appear in 3-5 working days.");
            case "crm.book_callback" -> new ActionResult(true,
                    "Booked: we'll call " + slots.get("phone") + " " + slots.get("time_window") + ".");
            default -> new ActionResult(false, "Sorry, I can't do that right now.");
        };
    }

    private static String status(String order) {
        int d = order.charAt(order.length() - 1) - '0';
        return switch (d % 3) {
            case 0 -> "being packed and should ship tomorrow";
            case 1 -> "out for delivery today";
            default -> "with the courier and due in 2 working days";
        };
    }
}
