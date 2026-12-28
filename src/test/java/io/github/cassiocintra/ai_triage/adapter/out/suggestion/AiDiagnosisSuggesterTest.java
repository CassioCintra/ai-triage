package io.github.cassiocintra.ai_triage.adapter.out.suggestion;

import com.sun.net.httpserver.HttpServer;
import io.github.cassiocintra.ai_triage.domain.Certainty;
import io.github.cassiocintra.ai_triage.domain.Diagnosis;
import io.github.cassiocintra.ai_triage.domain.FailedRollout;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

@SpringBootTest(properties = {"triage.ai.enabled=true", "triage.ai.timeout=500ms", "spring.ai.retry.backoff.initial-interval=10ms",
        "triage.discord.webhook-url="})
class AiDiagnosisSuggesterTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final List<String> REQUESTS = new CopyOnWriteArrayList<>();
    private static final HttpServer OLLAMA = startOllama();
    private static volatile String answer;
    private static volatile int status;
    private static volatile Duration delay;

    @Autowired
    private AiDiagnosisSuggester suggester;

    @Autowired
    private ChatClient.Builder clients;

    @DynamicPropertySource
    static void ollama(DynamicPropertyRegistry registry) {
        registry.add("spring.ai.ollama.base-url",
                () -> "http://" + OLLAMA.getAddress().getHostString() + ":" + OLLAMA.getAddress().getPort());
    }

    private static HttpServer startOllama() {
        try {
            var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            server.createContext("/api/chat", exchange -> {
                REQUESTS.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
                var body = JSON.writeValueAsBytes(Map.of("model", "m", "created_at", "2026-12-28T12:00:00Z",
                        "message", Map.of("role", "assistant", "content", answer), "done", true));
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @AfterAll
    static void stopOllama() {
        OLLAMA.stop(0);
    }

    @BeforeEach
    void reset() {
        REQUESTS.clear();
        status = 200;
        delay = Duration.ZERO;
        answer = answer("Porta ocupada", 2, "Libere a porta", true);
    }

    private static String answer(String cause, int line, String nextStep, boolean identified) {
        return JSON.writeValueAsString(Map.of("causaProvavel", cause, "linha", line, "proximoPasso", nextStep,
                "causaIdentificada", identified));
    }

    private static FailedRollout rollout(String evidence) {
        return new FailedRollout("ms-audit", "1.2.3", evidence);
    }

    private static JsonNode request() {
        assertThat(REQUESTS).hasSize(1);
        return JSON.readTree(REQUESTS.getFirst());
    }

    @Test
    void shouldQuoteOriginalLineWhenModelPointsToIt() {
        assertThat(suggester.suggest(rollout("Iniciando\nPort 8081 was already in use")))
                .contains(new Diagnosis("Porta ocupada", "Port 8081 was already in use", "Libere a porta",
                        Certainty.SUGGESTED));
    }

    @Test
    void shouldAskForVerdictLastWhenSendingTheSchema() {
        suggester.suggest(rollout("a\nb"));

        assertThat(request().at("/format/properties").propertyNames())
                .containsExactly("causaProvavel", "linha", "proximoPasso", "causaIdentificada");
        assertThat(request().at("/format/required")).hasSize(4);
    }

    @Test
    void shouldSendConfiguredModelWithoutThinking() {
        suggester.suggest(rollout("a\nb"));

        assertThat(request().at("/model").asString()).isEqualTo("qwen3.5:4b");
        assertThat(request().at("/think").toString()).isEqualTo("false");
        assertThat(request().at("/stream").asBoolean()).isFalse();
        assertThat(request().at("/options/num_ctx").asInt()).isEqualTo(8192);
        assertThat(request().at("/options/temperature").asDouble()).isZero();
    }

    @Test
    void shouldSendEvidenceUntouchedWhenItLooksLikeATemplate() {
        suggester.suggest(rollout("a\nvalor {nao_existe} <x> ${Y} 100%"));

        assertThat(request().at("/messages/0/role").asString()).isEqualTo("system");
        assertThat(request().at("/messages/1/content").asString()).contains("2: valor {nao_existe} <x> ${Y} 100%");
    }

    @Test
    void shouldSuggestNothingWhenModelDoesNotIdentifyTheCause() {
        answer = answer("palpite", 2, "passo", false);

        assertThat(suggester.suggest(rollout("a\nb"))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 3, -1})
    void shouldSuggestNothingWhenQuotedLineDoesNotExist(int line) {
        answer = answer("causa", line, "passo", true);

        assertThat(suggester.suggest(rollout("a\nb"))).isEmpty();
    }

    @Test
    void shouldReplaceNextStepWhenItNamesAVariableThatTheQuotedLineDoesNot() {
        answer = answer("Chave curta", 2, "Troque a DB_PASSWORD no Secret", true);

        var diagnosis = suggester.suggest(rollout("DB_PASSWORD: ***\nWeakKeyException: 128 bits")).orElseThrow();

        assertThat(diagnosis.probableCause()).isEqualTo("Chave curta");
        assertThat(diagnosis.nextStep()).isNotBlank().doesNotContain("DB_PASSWORD");
    }

    @Test
    void shouldKeepNextStepWhenQuotedLineNamesTheVariable() {
        answer = answer("Falta a DB_PASSWORD", 1, "Inclua a DB_PASSWORD no Secret", true);

        assertThat(suggester.suggest(rollout("couldn't find key DB_PASSWORD in Secret")).orElseThrow().nextStep())
                .isEqualTo("Inclua a DB_PASSWORD no Secret");
    }

    @Test
    void shouldSuggestNothingWhenCauseNamesAVariableThatTheQuotedLineDoesNot() {
        answer = answer("DB_PASSWORD curta", 1, "passo", true);

        assertThat(suggester.suggest(rollout("WeakKeyException: 128 bits"))).isEmpty();
    }

    @Test
    void shouldSuggestNothingWhenAnswerIsIncomplete() {
        answer = answer(" ", 1, "passo", true);
        assertThat(suggester.suggest(rollout("a\nb"))).isEmpty();

        answer = "{\"linha\": 1, \"causaIdentificada\": true}";
        assertThat(suggester.suggest(rollout("a\nb"))).isEmpty();
    }

    @Test
    void shouldFailWhenAnswerIsNotTheExpectedJson() {
        answer = "não sei";

        assertThatThrownBy(() -> suggester.suggest(rollout("a\nb"))).isInstanceOf(RuntimeException.class);
    }

    @Test
    void shouldTryThreeTimesWhenOllamaFails() {
        status = 500;

        assertTimeoutPreemptively(Duration.ofSeconds(3), () ->
                assertThatThrownBy(() -> suggester.suggest(rollout("a\nb"))).isInstanceOf(RuntimeException.class));
        assertThat(REQUESTS).hasSize(3);
    }

    @Test
    void shouldGiveUpWhenOllamaTakesTooLong() {
        delay = Duration.ofSeconds(8);

        assertTimeoutPreemptively(Duration.ofSeconds(3), () ->
                assertThatThrownBy(() -> suggester.suggest(rollout("a\nb"))).isInstanceOf(RuntimeException.class));
        assertThat(REQUESTS).hasSize(3);
    }

    @Test
    void shouldNotCallModelWhenDisabled() {
        var disabled = new AiDiagnosisSuggester(clients, new ClassPathResource("prompts/diagnose-rollback.txt"), false);

        assertThat(disabled.suggest(rollout("a\nb"))).isEmpty();
        assertThat(REQUESTS).isEmpty();
    }
}
