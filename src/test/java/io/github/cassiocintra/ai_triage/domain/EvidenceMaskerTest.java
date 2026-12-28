package io.github.cassiocintra.ai_triage.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class EvidenceMaskerTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "password=s3gredo",
            "SPRING_DATASOURCE_PASSWORD: s3gredo",
            "{\"clientSecret\": \"s3gredo\"}",
            "password='um s3gredo longo'",
            "api-key=s3gredo",
            "access_token=s3gredo&page=1",
            "jdbc:postgresql://postgres:5432/ms_audit?user=app&password=s3gredo",
            "Authorization: Bearer s3gredo.abc-123",
            "Authorization: Basic s3gredo==",
            "using bearer s3gredo-abcdef",
            "postgresql://app:s3gredo@postgres:5432/ms_audit",
            "redis://:p@s3gredo@redis:6379",
            "token eyJhbGciOiJSUzI1NiJ9.s3gredo.assinatura",
            "GET /users/v1/invites/s3gredo/accept",
            "-----BEGIN PRIVATE KEY-----\ns3gredo\n-----END PRIVATE KEY-----"
    })
    void shouldHideSecretWhenEvidenceContainsIt(String evidence) {
        assertThat(EvidenceMasker.mask(evidence)).contains("***").doesNotContain("s3gredo");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "FATAL: password authentication failed for user \"app\"",
            "Error: secret \"switchboard\" not found",
            "couldn't find key EMAIL_API_KEY in Secret switchboard/switchboard",
            "POSTGRES_PASSWORD:  <set to the key 'POSTGRES_PASSWORD' in secret 'postgres'>  Optional: false",
            "InvalidTokenException: signature mismatch",
            "Connection to postgres:5432 refused",
            "jdbc:postgresql://postgres:5432/ms_audit"
    })
    void shouldKeepTextWhenItHelpsTheDiagnosis(String evidence) {
        assertThat(EvidenceMasker.mask(evidence)).isEqualTo(evidence);
    }

    @Test
    void shouldKeepSurroundingTextWhenMasking() {
        assertThat(EvidenceMasker.mask("url=postgresql://app:abc@postgres:5432/db\npassword=abc, retry=3"))
                .isEqualTo("url=postgresql://***@postgres:5432/db\npassword=***, retry=3");
    }

    @ParameterizedTest
    @ValueSource(strings = {"password", "://", "eyJa-", "bearer ", "-----BEGIN PRIVATE KEY-----"})
    void shouldFinishQuicklyWhenEvidenceIsLargeAndRepetitive(String fragment) {
        var evidence = fragment.repeat(200_000 / fragment.length());

        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> EvidenceMasker.mask(evidence));
    }
}
