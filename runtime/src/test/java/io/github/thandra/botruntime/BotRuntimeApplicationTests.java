package io.github.thandra.botruntime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.thandra.botruntime.adapter.web.Dtos.TurnResponse;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/** Full stack on a random port: real HTTP, real Spring wiring, in-memory store (local profile). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BotRuntimeApplicationTests {
    @Autowired
    TestRestTemplate http;

    @Test
    void endToEndChangeAddressConversation() {
        ResponseEntity<TurnResponse> start = http.postForEntity("/api/v1/conversations", null, TurnResponse.class);
        assertEquals(HttpStatus.CREATED, start.getStatusCode());
        String id = start.getBody().sessionId();
        String url = "/api/v1/conversations/" + id + "/messages";

        http.postForObject(url, Map.of("messageId", "1", "text", "change my delivery address for order 123456"), TurnResponse.class);
        TurnResponse confirm = http.postForObject(url, Map.of("messageId", "2", "text", "D02 X285"), TurnResponse.class);
        assertEquals("CONFIRMING", confirm.state());
        TurnResponse done = http.postForObject(url, Map.of("messageId", "3", "text", "yes"), TurnResponse.class);
        assertTrue(done.reply().startsWith("Done"));

        TurnResponse retry = http.postForObject(url, Map.of("messageId", "3", "text", "yes"), TurnResponse.class);
        assertTrue(retry.duplicate());
    }

    @Test
    void healthEndpointIsUp() {
        ResponseEntity<String> r = http.getForEntity("/actuator/health", String.class);
        assertEquals(HttpStatus.OK, r.getStatusCode());
    }
}
