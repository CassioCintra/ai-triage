package io.github.cassiocintra.ai_triage.adapter.out.history;

import com.zaxxer.hikari.HikariDataSource;
import io.github.cassiocintra.ai_triage.config.HistoryConfig;
import io.github.cassiocintra.ai_triage.domain.Certainty;
import io.github.cassiocintra.ai_triage.domain.Diagnosis;
import io.github.cassiocintra.ai_triage.domain.FailedRollout;
import io.github.cassiocintra.ai_triage.domain.PastFailure;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@Testcontainers
class PostgresFailureHistoryTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    private final EmbeddingModel embeddings = mock();
    private final HistoryConfig config = new HistoryConfig();
    private final HikariDataSource dataSource = dataSource(POSTGRES.getJdbcUrl());

    private HikariDataSource dataSource(String url) {
        return config.historyDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private PostgresFailureHistory history(HikariDataSource source, boolean enabled) {
        return new PostgresFailureHistory(JdbcClient.create(source), config.historyMigrations(source), embeddings,
                enabled, 0.70);
    }

    private final PostgresFailureHistory history = history(dataSource, true);

    @BeforeEach
    void createEmptyTable() {
        config.historyMigrations(dataSource).migrate();
        JdbcClient.create(dataSource).sql("truncate failure").update();
        meaning("porta 8081 em uso", 1, 0);
        meaning("porta 8086 em uso", 0.9, 0.436);
        meaning("endereço em uso", 0.72, 0.694);
        meaning("disco cheio", 0.6, 0.8);
    }

    @AfterEach
    void closeConnections() {
        dataSource.close();
    }

    private void meaning(String line, double x, double y) {
        var vector = new float[1024];
        vector[0] = (float) x;
        vector[1] = (float) y;
        when(embeddings.embed(line)).thenReturn(vector);
    }

    private static Diagnosis failure(String line) {
        return new Diagnosis("causa", line, "passo", Certainty.CONFIRMED);
    }

    private void record(String version, String line) {
        history.record(new FailedRollout("ms-auth", version, "evidências completas"), failure(line), "http://jenkins/" + version);
    }

    @Test
    void shouldFindNothingWhenHistoryIsEmpty() {
        assertThat(history.findSimilar(failure("porta 8081 em uso"))).isEmpty();
    }

    @Test
    void shouldFindRecordedFailureWhenMeaningIsClose() {
        record("1.0.0", "porta 8081 em uso");

        var similar = history.findSimilar(failure("porta 8086 em uso")).orElseThrow();

        assertThat(similar).extracting(PastFailure::service, PastFailure::version, PastFailure::buildUrl)
                .containsExactly("ms-auth", "1.0.0", "http://jenkins/1.0.0");
        assertThat(similar.occurredAt()).isCloseTo(Instant.now(), within(1, ChronoUnit.MINUTES));
    }

    @Test
    void shouldFindNothingWhenMeaningIsFar() {
        record("1.0.0", "disco cheio");

        assertThat(history.findSimilar(failure("porta 8081 em uso"))).isEmpty();
    }

    @Test
    void shouldFindTheClosestFailureWhenThereAreSeveral() {
        record("1.0.0", "porta 8086 em uso");
        record("1.1.0", "endereço em uso");

        assertThat(history.findSimilar(failure("porta 8081 em uso"))).map(PastFailure::version).contains("1.0.0");
    }

    @Test
    void shouldFindTheLatestFailureWhenTheErrorIsTheSame() {
        record("1.0.0", "porta 8081 em uso");
        record("1.1.0", "porta 8081 em uso");

        assertThat(history.findSimilar(failure("porta 8081 em uso"))).map(PastFailure::version).contains("1.1.0");
    }

    @Test
    void shouldAcceptFailureWithoutBuildUrl() {
        history.record(new FailedRollout("ms-auth", "1.0.0", "x"), failure("disco cheio"), null);

        assertThat(history.findSimilar(failure("disco cheio")).orElseThrow().buildUrl()).isNull();
    }

    @Test
    void shouldNotStoreTheEvidenceSentByJenkins() {
        record("1.0.0", "porta 8081 em uso");

        assertThat(JdbcClient.create(dataSource).sql("select to_jsonb(f)::text from failure f").query(String.class).single())
                .contains("porta 8081 em uso").doesNotContain("evidências completas");
    }

    @Test
    void shouldFailQuicklyWhenDatabaseIsDown() {
        try (var unreachable = dataSource("jdbc:postgresql://localhost:1/nada")) {
            var offline = history(unreachable, true);

            assertTimeoutPreemptively(Duration.ofSeconds(8), () ->
                    assertThatThrownBy(() -> offline.findSimilar(failure("disco cheio"))).isInstanceOf(RuntimeException.class));
        }
    }

    @Test
    void shouldDoNothingWhenDisabled() {
        try (var unreachable = dataSource("jdbc:postgresql://localhost:1/nada")) {
            EmbeddingModel unused = mock();
            var disabled = new PostgresFailureHistory(JdbcClient.create(unreachable),
                    config.historyMigrations(unreachable), unused, false, 0.70);

            disabled.record(new FailedRollout("ms-auth", "1.0.0", "x"), failure("disco cheio"), null);

            assertThat(disabled.findSimilar(failure("disco cheio"))).isEmpty();
            verifyNoInteractions(unused);
        }
    }
}
