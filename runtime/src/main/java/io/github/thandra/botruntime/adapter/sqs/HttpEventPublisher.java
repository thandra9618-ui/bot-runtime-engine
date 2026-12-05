package io.github.thandra.botruntime.adapter.sqs;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.thandra.botruntime.domain.port.EventPublisher;
import io.github.thandra.botruntime.domain.session.ConversationEvent;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Local-profile publisher: posts events to the analytics service (stands in for SQS in docker-compose). */
public class HttpEventPublisher implements EventPublisher {
    private static final Logger log = LoggerFactory.getLogger(HttpEventPublisher.class);
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final ObjectMapper mapper;
    private final URI url;

    public HttpEventPublisher(ObjectMapper mapper, URI url) {
        this.mapper = mapper;
        this.url = url;
    }

    @Override
    public void publish(List<ConversationEvent> events) {
        if (events.isEmpty()) {
            return;
        }
        try {
            HttpRequest req = HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(2))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(events))).build();
            http.sendAsync(req, HttpResponse.BodyHandlers.discarding())
                    .exceptionally(e -> {
                        log.warn("analytics unavailable: {}", e.toString());
                        return null;
                    });
        } catch (Exception e) {
            log.warn("could not publish events: {}", e.toString());
        }
    }
}
