package io.github.thandra.botruntime.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.thandra.botruntime.adapter.dynamodb.DynamoDbSessionStore;
import io.github.thandra.botruntime.adapter.sqs.HttpEventPublisher;
import io.github.thandra.botruntime.adapter.sqs.SqsEventPublisher;
import io.github.thandra.botruntime.application.BotRuntimeFactory;
import io.github.thandra.botruntime.application.ConversationService;
import io.github.thandra.botruntime.application.FakeOrderBackend;
import io.github.thandra.botruntime.application.LoggingEventPublisher;
import io.github.thandra.botruntime.application.InMemorySessionStore;
import io.github.thandra.botruntime.domain.dialogue.DialogueEngine;
import io.github.thandra.botruntime.domain.port.ActionExecutor;
import io.github.thandra.botruntime.domain.port.EventPublisher;
import io.github.thandra.botruntime.domain.port.SessionStore;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClientBuilder;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.SqsClientBuilder;

/**
 * Wiring. Profile "local" (default): in-memory store, events posted to the analytics service over HTTP.
 * Profile "aws": DynamoDB sessions + SQS events (set AWS_ENDPOINT to point at LocalStack).
 */
@Configuration
public class RuntimeConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    ActionExecutor actionExecutor() {
        return new FakeOrderBackend();
    }

    @Bean
    DialogueEngine dialogueEngine(ActionExecutor actions) {
        return BotRuntimeFactory.engine(actions);
    }

    @Bean
    ConversationService conversationService(SessionStore store, EventPublisher events, DialogueEngine engine, Clock clock,
                                            @Value("${runtime.session-ttl:PT24H}") Duration ttl) {
        return new ConversationService(store, events, engine, clock, () -> UUID.randomUUID().toString(), ttl);
    }

    @Configuration
    @Profile("!aws")
    static class Local {
        @Bean
        SessionStore sessionStore() {
            return new InMemorySessionStore();
        }

        @Bean
        EventPublisher eventPublisher(ObjectMapper mapper, @Value("${runtime.analytics-url:}") String analyticsUrl) {
            // Never accumulate events in memory in a long-running process: log them instead.
            Logger log = LoggerFactory.getLogger("conversation-events");
            return analyticsUrl.isBlank() ? new LoggingEventPublisher(log::info) : new HttpEventPublisher(mapper, URI.create(analyticsUrl));
        }
    }

    @Configuration
    @Profile("aws")
    static class Aws {
        @Bean
        DynamoDbClient dynamoDbClient(@Value("${aws.region:eu-west-1}") String region, @Value("${aws.endpoint:}") String endpoint) {
            DynamoDbClientBuilder b = DynamoDbClient.builder().region(Region.of(region));
            if (!endpoint.isBlank()) {
                b.endpointOverride(URI.create(endpoint));
            }
            return b.build();
        }

        @Bean
        SqsClient sqsClient(@Value("${aws.region:eu-west-1}") String region, @Value("${aws.endpoint:}") String endpoint) {
            SqsClientBuilder b = SqsClient.builder().region(Region.of(region));
            if (!endpoint.isBlank()) {
                b.endpointOverride(URI.create(endpoint));
            }
            return b.build();
        }

        @Bean
        SessionStore sessionStore(DynamoDbClient client, @Value("${runtime.dynamodb.table:bot-sessions}") String table) {
            return new DynamoDbSessionStore(client, table);
        }

        @Bean
        EventPublisher eventPublisher(SqsClient sqs, ObjectMapper mapper, @Value("${runtime.sqs.queue-url}") String queueUrl) {
            return new SqsEventPublisher(sqs, mapper, queueUrl);
        }
    }
}
