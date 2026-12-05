package io.github.thandra.botruntime.tools;

import io.github.thandra.botruntime.application.BotRuntimeFactory;
import io.github.thandra.botruntime.application.ConversationService;
import io.github.thandra.botruntime.application.FakeOrderBackend;
import io.github.thandra.botruntime.application.InMemorySessionStore;
import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * In-process latency of the runtime itself (NLU + dialogue + in-memory store), excluding network
 * and DynamoDB (events go to a no-op publisher). Separates "our CPU cost per turn" from infrastructure cost in the cost model.
 */
public final class LatencyBench {
    private static final List<String> SCRIPT = List.of(
            "hi", "I need to change my delivery address", "123456", "D02 X285", "yes",
            "where is my parcel", "ORD-123451", "thanks", "bye");

    public static void main(String[] args) {
        int conversations = args.length > 0 ? Integer.parseInt(args[0]) : 20_000;
        ConversationService svc = new ConversationService(new InMemorySessionStore(), events -> { },
                BotRuntimeFactory.engine(new FakeOrderBackend()), Clock.systemUTC());
        run(svc, 2_000); // JIT warm-up
        long[] ns = run(svc, conversations);
        Arrays.sort(ns);
        System.out.printf(Locale.ROOT, "{\"turns\": %d, \"p50_us\": %.1f, \"p95_us\": %.1f, \"p99_us\": %.1f, \"max_us\": %.1f}%n",
                ns.length, ns[ns.length / 2] / 1e3, ns[(int) (ns.length * 0.95)] / 1e3, ns[(int) (ns.length * 0.99)] / 1e3,
                ns[ns.length - 1] / 1e3);
    }

    private static long[] run(ConversationService svc, int conversations) {
        long[] ns = new long[conversations * SCRIPT.size()];
        int k = 0;
        for (int c = 0; c < conversations; c++) {
            String id = svc.start().sessionId();
            for (int i = 0; i < SCRIPT.size(); i++) {
                long t0 = System.nanoTime();
                svc.handle(id, "m" + i, SCRIPT.get(i));
                ns[k++] = System.nanoTime() - t0;
            }
        }
        return ns;
    }
}
