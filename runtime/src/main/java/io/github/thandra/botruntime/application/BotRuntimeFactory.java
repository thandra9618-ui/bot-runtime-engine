package io.github.thandra.botruntime.application;

import io.github.thandra.botruntime.domain.dialogue.BotDefinition;
import io.github.thandra.botruntime.domain.dialogue.BotDefinitions;
import io.github.thandra.botruntime.domain.dialogue.DialogueEngine;
import io.github.thandra.botruntime.domain.dialogue.HandoverPolicy;
import io.github.thandra.botruntime.domain.nlu.EntityExtractor;
import io.github.thandra.botruntime.domain.nlu.RuleBasedNlu;
import io.github.thandra.botruntime.domain.port.ActionExecutor;

/** Wires the default engine; used by Spring config, the CLI and tests alike. */
public final class BotRuntimeFactory {
    public static final double NLU_THRESHOLD = 0.45;

    private BotRuntimeFactory() {}

    public static RuleBasedNlu nlu(BotDefinition bot) {
        return new RuleBasedNlu(bot.intents(), new EntityExtractor(), NLU_THRESHOLD);
    }

    public static DialogueEngine engine(ActionExecutor actions) {
        BotDefinition bot = BotDefinitions.customerService();
        return new DialogueEngine(bot, nlu(bot), actions, HandoverPolicy.defaults());
    }
}
