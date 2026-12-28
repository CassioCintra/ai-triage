package io.github.cassiocintra.ai_triage.adapter.out.analysis;

import io.github.cassiocintra.ai_triage.domain.Certainty;
import io.github.cassiocintra.ai_triage.domain.Diagnosis;
import io.github.cassiocintra.ai_triage.domain.FailedRollout;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class RuleBasedRollbackAnalyzerTest {

    private final RuleBasedRollbackAnalyzer analyzer = new RuleBasedRollbackAnalyzer();

    private Diagnosis analyze(String evidence) {
        return analyzer.analyze(new FailedRollout("ms-audit", "1.2.3", evidence));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
            Reason:       OOMKilled                                                          | memória
            Terminating due to java.lang.OutOfMemoryError: Java heap space                   | memória
            Warning  Failed  kubelet  Error: ImagePullBackOff                                | imagem
            Warning  Failed  kubelet  Error: configmap "ms-audit-1.2.3-ab" not found         | configuração
            Error: couldn't find key EMAIL_API_KEY in Secret switchboard/switchboard         | configuração
            Could not resolve placeholder 'EMAIL_API_KEY' in value "${EMAIL_API_KEY}"        | configuração
            Connection to postgres:5432 refused. Check that the hostname is correct          | Postgres
            FATAL: password authentication failed for user "app"                             | Postgres
            Connection to node -1 (kafka/10.0.0.1:9092) could not be established             | Kafka
            I/O error on GET request for "http://consul:8500/v1/kv": Connection refused      | Consul
            Application run failed                                                           | encerrou
            Warning  BackOff  kubelet  Back-off restarting failed container app              | encerrou
            Readiness probe failed: HTTP probe failed with statuscode: 503                   | pronta
            """)
    void shouldIdentifyCauseWhenEvidenceMatchesKnownFailure(String line, String cause) {
        var diagnosis = analyze("=== eventos ===\n   " + line + "\noutra linha");

        assertThat(diagnosis.probableCause()).contains(cause);
        assertThat(diagnosis.evidence()).isEqualTo(line);
        assertThat(diagnosis.nextStep()).isNotBlank();
    }

    @Test
    void shouldPreferSpecificCauseWhenSymptomsComeFirst() {
        var diagnosis = analyze("""
                Readiness probe failed: connection refused
                Back-off restarting failed container app
                Application run failed
                Connection to postgres:5432 refused
                """);

        assertThat(diagnosis.probableCause()).contains("Postgres");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Reason: OOMKilled              | CONFIRMED
            Application run failed         | SYMPTOM
            Readiness probe failed: 404    | SYMPTOM
            Started in 4.2 seconds         | UNKNOWN
            """)
    void shouldTellCauseFromSymptomWhenEvidenceIsAnalyzed(String line, Certainty certainty) {
        assertThat(analyze(line).certainty()).isEqualTo(certainty);
    }

    @Test
    void shouldReportUnidentifiedCauseWhenNothingMatches() {
        var diagnosis = analyze("Started MsAuditApplication in 4.2 seconds");

        assertThat(diagnosis.probableCause()).contains("não identificada");
        assertThat(diagnosis.nextStep()).isNotBlank();
    }

    @Test
    void shouldShortenEvidenceWhenLineIsTooLong() {
        assertThat(analyze("OOMKilled " + "x".repeat(5_000)).evidence()).hasSize(500);
    }

    @ParameterizedTest
    @ValueSource(strings = {"consul ", "timed out ", "Connection to ", "Connection to node 1 ", "Bootstrap broker a "})
    void shouldFinishQuicklyWhenEvidenceIsLargeAndRepetitive(String fragment) {
        var evidence = fragment.repeat(200_000 / fragment.length());

        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> analyze(evidence));
    }
}
