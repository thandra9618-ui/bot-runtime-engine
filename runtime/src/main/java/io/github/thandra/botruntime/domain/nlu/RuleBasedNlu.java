package io.github.thandra.botruntime.domain.nlu;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Transparent keyword/phrase intent classifier with a confidence threshold.
 *
 * <p>Score per intent = sum of matched keyword weights + 2.0 per matched phrase. Confidence is the
 * winner's share of total evidence, damped when evidence is thin, so "ok" alone never produces a
 * confident intent. Below {@code threshold} the result is {@link NluResult#FALLBACK}.
 */
public final class RuleBasedNlu implements NluEngine {

    private final List<IntentDefinition> intents;
    private final EntityExtractor extractor;
    private final double threshold;

    public RuleBasedNlu(List<IntentDefinition> intents, EntityExtractor extractor, double threshold) {
        // Keywords go through the same stemmer as utterance tokens; otherwise "status" (-> "statu")
        // or "thanks" (-> "thank") could never match. This bug was found by the dev-set evaluation.
        this.intents = intents.stream().map(RuleBasedNlu::stemKeywords).toList();
        this.extractor = extractor;
        this.threshold = threshold;
    }

    @Override
    public NluResult parse(String utterance) {
        String text = utterance == null ? "" : utterance;
        List<Entity> entities = extractor.extract(text);
        String norm = " " + normalise(text) + " ";
        List<String> tokens = Arrays.stream(norm.trim().split("\\s+")).map(RuleBasedNlu::stem).toList();

        String best = NluResult.FALLBACK;
        double bestScore = 0, total = 0;
        for (IntentDefinition def : intents) {
            double s = 0;
            for (String t : tokens) {
                s += def.keywords().getOrDefault(t, 0.0);
            }
            for (String p : def.phrases()) {
                if (norm.contains(" " + p + " ")) {
                    s += 2.0;
                }
            }
            total += s;
            if (s > bestScore) {
                bestScore = s;
                best = def.name();
            }
        }
        if (bestScore == 0) {
            return new NluResult(NluResult.FALLBACK, 0.0, entities);
        }
        double share = bestScore / total;
        double evidence = 1 - Math.exp(-bestScore); // 1.0 weight -> 0.63, 2.0 -> 0.86
        double confidence = round(share * evidence);
        return confidence >= threshold
                ? new NluResult(best, confidence, entities)
                : new NluResult(NluResult.FALLBACK, confidence, entities);
    }

    private static IntentDefinition stemKeywords(IntentDefinition d) {
        Map<String, Double> stemmed = new HashMap<>();
        d.keywords().forEach((k, w) -> stemmed.merge(stem(k), w, Math::max));
        return new IntentDefinition(d.name(), stemmed, d.phrases());
    }

    static String normalise(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9' ]", " ").replace("'", "").replaceAll("\\s+", " ").trim();
    }

    /** Deliberately tiny stemmer: enough to map "orders"/"ordered"/"ordering" to "order". */
    static String stem(String t) {
        if (t.length() > 5 && t.endsWith("ing")) {
            return t.substring(0, t.length() - 3);
        }
        if (t.length() > 4 && t.endsWith("ed")) {
            return t.substring(0, t.length() - 2);
        }
        if (t.length() > 3 && t.endsWith("s") && !t.endsWith("ss")) {
            return t.substring(0, t.length() - 1);
        }
        return t;
    }

    private static double round(double v) {
        return Math.round(v * 1000) / 1000.0;
    }

    public double threshold() {
        return threshold;
    }
}
