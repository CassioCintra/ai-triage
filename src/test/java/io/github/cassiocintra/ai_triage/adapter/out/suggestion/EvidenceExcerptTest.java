package io.github.cassiocintra.ai_triage.adapter.out.suggestion;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class EvidenceExcerptTest {

    @Test
    void shouldNumberLinesInOriginalOrder() {
        var excerpt = EvidenceExcerpt.of("primeira\n\n  segunda  \nterceira");

        assertThat(excerpt.numbered()).isEqualTo("1: primeira\n2: segunda\n3: terceira");
        assertThat(excerpt.line(2)).contains("segunda");
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 2, Integer.MAX_VALUE, Integer.MIN_VALUE})
    void shouldFindNothingWhenLineDoesNotExist(int number) {
        assertThat(EvidenceExcerpt.of("única").line(number)).isEmpty();
    }

    @Test
    void shouldDropStackFramesAndRepeatedLines() {
        var excerpt = EvidenceExcerpt.of("""
                Caused by: java.io.IOException: No space left on device
                \tat java.base/java.io.FileOutputStream.open(FileOutputStream.java:10)
                \t... 27 more
                Caused by: java.io.IOException: No space left on device
                Restart Count: 5
                """);

        assertThat(excerpt.numbered())
                .isEqualTo("1: Caused by: java.io.IOException: No space left on device\n2: Restart Count: 5");
    }

    @Test
    void shouldKeepErrorAndLastLinesWhenEvidenceIsTooLong() {
        var noise = new StringBuilder();
        for (var i = 0; i < 5_000; i++) noise.append("INFO linha comum ").append(i).append('\n');

        var excerpt = EvidenceExcerpt.of(noise + "ERROR falha decisiva\n" + noise.toString().replace("comum", "final"));

        assertThat(excerpt.numbered()).hasSizeLessThanOrEqualTo(EvidenceExcerpt.MAX_LENGTH)
                .contains("falha decisiva", "linha final 4999")
                .doesNotContain("linha comum 0\n");
    }

    @Test
    void shouldKeepLastLinesWhenErrorsAloneExceedTheLimit() {
        var errors = new StringBuilder();
        for (var i = 0; i < 5_000; i++) errors.append("ERROR falha ").append(i).append('\n');

        var excerpt = EvidenceExcerpt.of(errors + "última linha");

        assertThat(excerpt.numbered()).hasSizeLessThanOrEqualTo(EvidenceExcerpt.MAX_LENGTH)
                .contains("1: ERROR falha 0\n", "última linha");
    }

    @Test
    void shouldShortenLineWhenItIsTooLong() {
        assertThat(EvidenceExcerpt.of("x".repeat(5_000)).line(1).orElseThrow()).hasSize(500);
    }

    @ParameterizedTest
    @ValueSource(strings = {" ", "\tat ", "... ", "error ", "at a.b("})
    void shouldFinishQuicklyWhenEvidenceIsLargeAndRepetitive(String fragment) {
        var evidence = fragment.repeat(200_000 / fragment.length());

        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> EvidenceExcerpt.of(evidence));
    }
}
