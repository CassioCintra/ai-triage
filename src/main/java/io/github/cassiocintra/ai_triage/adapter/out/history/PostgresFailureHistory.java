package io.github.cassiocintra.ai_triage.adapter.out.history;

import io.github.cassiocintra.ai_triage.application.port.out.FailureHistory;
import io.github.cassiocintra.ai_triage.domain.Diagnosis;
import io.github.cassiocintra.ai_triage.domain.FailedRollout;
import io.github.cassiocintra.ai_triage.domain.PastFailure;
import org.flywaydb.core.Flyway;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Optional;

@Component
public class PostgresFailureHistory implements FailureHistory {

    private static final String FIND_SIMILAR = """
            SELECT service, version, occurred_at, build_url
            FROM failure
            WHERE 1 - (embedding <=> CAST(:embedding AS vector)) >= :minSimilarity
            ORDER BY embedding <=> CAST(:embedding AS vector), occurred_at DESC
            LIMIT 1
            """;
    private static final String RECORD = """
            INSERT INTO failure (service, version, probable_cause, evidence, certainty, build_url, embedding)
            VALUES (:service, :version, :probableCause, :evidence, :certainty, :buildUrl, CAST(:embedding AS vector))
            """;

    private final JdbcClient client;
    private final Flyway migrations;
    private final EmbeddingModel embeddings;
    private final boolean enabled;
    private final double minSimilarity;
    private boolean migrated;

    public PostgresFailureHistory(JdbcClient client, Flyway migrations, EmbeddingModel embeddings,
                                  @Value("${triage.history.enabled}") boolean enabled,
                                  @Value("${triage.history.min-similarity}") double minSimilarity) {
        this.client = client;
        this.migrations = migrations;
        this.embeddings = embeddings;
        this.enabled = enabled;
        this.minSimilarity = minSimilarity;
    }

    @Override
    public Optional<PastFailure> findSimilar(Diagnosis diagnosis) {
        if (!enabled) return Optional.empty();
        migrateOnce();
        return client.sql(FIND_SIMILAR)
                .param("embedding", embeddingOf(diagnosis))
                .param("minSimilarity", minSimilarity)
                .query((row, number) -> new PastFailure(row.getString("service"), row.getString("version"),
                        row.getTimestamp("occurred_at").toInstant(), row.getString("build_url")))
                .optional();
    }

    @Override
    public void record(FailedRollout rollout, Diagnosis diagnosis, String buildUrl) {
        if (!enabled) return;
        migrateOnce();
        client.sql(RECORD)
                .param("service", rollout.service())
                .param("version", rollout.version())
                .param("probableCause", diagnosis.probableCause())
                .param("evidence", diagnosis.evidence())
                .param("certainty", diagnosis.certainty().name())
                .param("buildUrl", buildUrl)
                .param("embedding", embeddingOf(diagnosis))
                .update();
    }

    private String embeddingOf(Diagnosis diagnosis) {
        return Arrays.toString(embeddings.embed(diagnosis.evidence()));
    }

    private synchronized void migrateOnce() {
        if (migrated) return;
        migrations.migrate();
        migrated = true;
    }
}
