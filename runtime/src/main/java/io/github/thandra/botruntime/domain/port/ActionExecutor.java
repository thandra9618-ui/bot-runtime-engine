package io.github.thandra.botruntime.domain.port;

import io.github.thandra.botruntime.domain.dialogue.ActionResult;
import java.util.Map;

/** Port to the systems that actually do things (order system, CRM, scheduling). */
public interface ActionExecutor {
    ActionResult execute(String action, Map<String, String> slots);
}
