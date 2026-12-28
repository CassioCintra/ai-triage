package io.github.cassiocintra.ai_triage.adapter.out.notification;

import com.sun.net.httpserver.HttpServer;
import io.github.cassiocintra.ai_triage.domain.PastFailure;
import io.github.cassiocintra.ai_triage.domain.RollbackNotice;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DiscordNotifierTest {

    private static final RollbackNotice NOTICE =
            new RollbackNotice("ms-audit", "1.2.3", "causa", "passo", "http://localhost:8085/job/1/", false, null);

    private static final PastFailure SIMILAR = new PastFailure("ms-auth", "1.0.0",
            Instant.parse("2026-12-12T02:30:00Z"), "http://localhost:8085/job/9/");

    private final List<String> received = new CopyOnWriteArrayList<>();
    private final CountDownLatch released = new CountDownLatch(1);
    private HttpServer server;
    private volatile int status = 204;
    private volatile boolean hanging;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/webhook", exchange -> {
            received.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            if (hanging) await();
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        released.countDown();
        server.stop(0);
    }

    private void await() {
        try {
            released.await();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private DiscordNotifier notifier() {
        var url = "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort() + "/webhook";
        return new DiscordNotifier(url, Duration.ofMillis(500));
    }

    private JsonNode message() {
        assertThat(received).hasSize(1);
        return JsonMapper.builder().build().readTree(received.getFirst());
    }

    @Test
    void shouldSendSummaryWithoutMentionsWhenWebhookIsConfigured() {
        notifier().notify(NOTICE);

        var message = message();
        assertThat(message.at("/allowed_mentions/parse").isArray()).isTrue();
        assertThat(message.at("/allowed_mentions/parse")).isEmpty();
        assertThat(message.at("/embeds/0/title").asString()).contains("ms-audit", "1.2.3");
        assertThat(message.at("/embeds/0/fields").toString())
                .contains("causa", "passo", "http://localhost:8085/job/1/");
    }

    @Test
    void shouldOmitBuildWhenUrlIsUnknown() {
        notifier().notify(new RollbackNotice("ms-audit", "1.2.3", "causa", "passo", null, false, null));

        assertThat(message().at("/embeds/0/fields")).hasSize(2);
    }

    @Test
    void shouldWarnReaderWhenDiagnosisIsASuggestion() {
        notifier().notify(new RollbackNotice("ms-audit", "1.2.3", "causa", "passo", null, true, null));

        assertThat(message().at("/embeds/0/title").asString()).contains("Sugestão da IA", "ms-audit", "1.2.3");
        assertThat(message().at("/embeds/0/fields/1/name").asString()).contains("confira antes de aplicar");
    }

    @Test
    void shouldShowSimilarFailureTogetherWithTheSuggestion() {
        notifier().notify(new RollbackNotice("ms-audit", "1.2.3", "causa", "passo", null, true, SIMILAR));

        assertThat(message().at("/embeds/0/title").asString()).contains("Sugestão da IA");
        assertThat(message().at("/embeds/0/fields/2/name").asString()).isEqualTo("Parecida com");
        assertThat(message().at("/embeds/0/fields/2/value").asString())
                .contains("ms-auth 1.0.0", "11/12/2026", "http://localhost:8085/job/9/");
    }

    @Test
    void shouldShowOnlyTheSimilarFailureWhenCauseWasAlreadyNotified() {
        notifier().notify(new RollbackNotice("ms-audit", "1.2.3", "causa", "passo", null, false, SIMILAR));

        assertThat(message().at("/embeds/0/title").asString()).contains("Falha parecida", "ms-audit", "1.2.3");
        assertThat(message().at("/embeds/0/fields").toString()).contains("causa", "ms-auth").doesNotContain("passo");
    }

    @Test
    void shouldOmitSimilarBuildWhenUrlIsUnknown() {
        var withoutBuild = new PastFailure("ms-auth", "1.0.0", SIMILAR.occurredAt(), null);

        notifier().notify(new RollbackNotice("ms-audit", "1.2.3", "causa", "passo", null, false, withoutBuild));

        assertThat(message().at("/embeds/0/fields").toString()).doesNotContain("null");
    }

    @Test
    void shouldShortenTextWhenItExceedsDiscordLimit() {
        notifier().notify(new RollbackNotice("ms-audit", "1.2.3", "x".repeat(5_000), "passo", null, false, null));

        assertThat(message().at("/embeds/0/fields/0/value").asString()).hasSize(1_024);
    }

    @Test
    void shouldStayOffWhenWebhookIsNotConfigured() {
        assertThatCode(() -> new DiscordNotifier("", Duration.ofMillis(500)).notify(NOTICE)).doesNotThrowAnyException();
    }

    @Test
    void shouldFailWhenDiscordRefusesTheMessage() {
        status = 404;

        assertThatThrownBy(() -> notifier().notify(NOTICE)).isInstanceOf(HttpClientErrorException.NotFound.class);
    }

    @Test
    void shouldGiveUpWhenDiscordTakesTooLong() {
        hanging = true;

        assertThatThrownBy(() -> notifier().notify(NOTICE)).isInstanceOf(ResourceAccessException.class);
    }
}
