package io.github.thandra.botruntime.tools;

import io.github.thandra.botruntime.application.BotRuntimeFactory;
import io.github.thandra.botruntime.domain.dialogue.BotDefinitions;
import io.github.thandra.botruntime.domain.nlu.NluResult;
import io.github.thandra.botruntime.domain.nlu.RuleBasedNlu;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Runs the production NLU over a labelled test set (utterance TAB expected_intent) and writes
 * predictions as TSV for the Python evaluation report. Usage: NluEvalCli in.tsv out.tsv
 */
public final class NluEvalCli {
    public static void main(String[] args) throws IOException {
        RuleBasedNlu nlu = BotRuntimeFactory.nlu(BotDefinitions.customerService());
        List<String> out = new ArrayList<>();
        out.add("utterance\texpected\tpredicted\tconfidence");
        for (String line : Files.readAllLines(Path.of(args[0]), StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            String[] parts = line.split("\t");
            NluResult r = nlu.parse(parts[0]);
            out.add(parts[0] + "\t" + parts[1] + "\t" + r.intent() + "\t" + r.confidence());
        }
        Files.write(Path.of(args[1]), out, StandardCharsets.UTF_8);
        System.out.println("wrote " + (out.size() - 1) + " predictions to " + args[1]);
    }
}
