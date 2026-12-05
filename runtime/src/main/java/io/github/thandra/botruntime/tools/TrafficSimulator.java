package io.github.thandra.botruntime.tools;

import io.github.thandra.botruntime.application.BotRuntimeFactory;
import io.github.thandra.botruntime.application.ConversationService;
import io.github.thandra.botruntime.application.FakeOrderBackend;
import io.github.thandra.botruntime.application.InMemoryEventPublisher;
import io.github.thandra.botruntime.application.InMemorySessionStore;
import io.github.thandra.botruntime.domain.session.ConversationEvent;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.stream.Collectors;

/**
 * Drives the real runtime with seeded, varied customer conversations and writes every published
 * event as JSON lines, in the same shape SQS carries. The analytics service ingests the file.
 * Usage: TrafficSimulator out.jsonl [conversations] [seed]
 */
public final class TrafficSimulator {

    /** Each persona: weight, then the customer's lines. "#ORDER" becomes a random 6-digit order id. */
    private static final List<Object[]> PERSONAS = List.of(
            new Object[] {30, List.of("hi", "where is my order", "#ORDER", "thanks", "bye")},
            new Object[] {15, List.of("track order #ORDER", "great, thank you")},
            new Object[] {12, List.of("I need to change my delivery address", "#ORDER", "D02 X285", "yes", "bye")},
            new Object[] {8, List.of("please cancel my order #ORDER", "yes", "thanks")},
            new Object[] {5, List.of("cancel order #ORDER", "no", "bye")},
            new Object[] {8, List.of("can someone call me back", "087 123 4567", "tomorrow morning", "yes", "thanks")},
            new Object[] {7, List.of("I want to speak to a human")},
            new Object[] {5, List.of("do you sell bicycles", "what are your opening hours")},
            new Object[] {4, List.of("change my address for #ORDER", "somewhere in Cork", "the house by the church")},
            new Object[] {3, List.of("where's my order", "this is useless")},
            new Object[] {3, List.of("change my address", "actually just call me back", "0861234567", "this afternoon", "yes")});

    public static void main(String[] args) throws IOException {
        Path out = Path.of(args[0]);
        int n = args.length > 1 ? Integer.parseInt(args[1]) : 2000;
        Random rnd = new Random(args.length > 2 ? Long.parseLong(args[2]) : 42L);
        InMemoryEventPublisher events = new InMemoryEventPublisher();
        ConversationService svc = new ConversationService(new InMemorySessionStore(), events,
                BotRuntimeFactory.engine(new FakeOrderBackend()), Clock.fixed(Instant.parse("2026-12-05T09:00:00Z"), ZoneOffset.UTC));
        int total = PERSONAS.stream().mapToInt(p -> (Integer) p[0]).sum();
        for (int c = 0; c < n; c++) {
            List<String> lines = pick(rnd.nextInt(total));
            String order = String.format(Locale.ROOT, "%06d", 100000 + rnd.nextInt(900000));
            String id = svc.start().sessionId();
            int i = 0;
            for (String line : lines) {
                svc.handle(id, "m" + (i++), line.replace("#ORDER", order));
            }
        }
        List<String> json = new ArrayList<>();
        for (ConversationEvent e : events.published()) {
            json.add(toJson(e));
        }
        Files.write(out, json, StandardCharsets.UTF_8);
        System.out.println("simulated " + n + " conversations, " + json.size() + " events -> " + out);
    }

    @SuppressWarnings("unchecked")
    private static List<String> pick(int r) {
        for (Object[] p : PERSONAS) {
            r -= (Integer) p[0];
            if (r < 0) {
                return (List<String>) p[1];
            }
        }
        throw new IllegalStateException();
    }

    static String toJson(ConversationEvent e) {
        String attrs = e.attributes().entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(a -> q(a.getKey()) + ":" + q(a.getValue())).collect(Collectors.joining(",", "{", "}"));
        return "{\"type\":" + q(e.type()) + ",\"sessionId\":" + q(e.sessionId()) + ",\"botId\":" + q(e.botId())
                + ",\"turn\":" + e.turn() + ",\"intent\":" + (e.intent() == null ? "null" : q(e.intent()))
                + ",\"confidence\":" + e.confidence() + ",\"attributes\":" + attrs + ",\"timestamp\":" + q(e.timestamp().toString()) + "}";
    }

    private static String q(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> b.append(ch < 0x20 ? String.format("\\u%04x", (int) ch) : ch);
            }
        }
        return b.append('"').toString();
    }
}
