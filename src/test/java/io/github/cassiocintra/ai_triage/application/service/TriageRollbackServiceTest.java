package io.github.cassiocintra.ai_triage.application.service;

import io.github.cassiocintra.ai_triage.application.port.in.TriageRollbackUseCase.TriageRollbackCommand;
import io.github.cassiocintra.ai_triage.application.port.out.DiagnosisSuggester;
import io.github.cassiocintra.ai_triage.application.port.out.FailureHistory;
import io.github.cassiocintra.ai_triage.application.port.out.RollbackAnalyzer;
import io.github.cassiocintra.ai_triage.application.port.out.TriageNotifier;
import io.github.cassiocintra.ai_triage.domain.Certainty;
import io.github.cassiocintra.ai_triage.domain.Diagnosis;
import io.github.cassiocintra.ai_triage.domain.FailedRollout;
import io.github.cassiocintra.ai_triage.domain.PastFailure;
import io.github.cassiocintra.ai_triage.domain.RollbackNotice;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.RejectedExecutionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TriageRollbackServiceTest {

    private static final Diagnosis CAUSE = new Diagnosis("causa", "linha", "passo", Certainty.CONFIRMED);
    private static final Diagnosis SYMPTOM = new Diagnosis("encerrou", "linha", "passo", Certainty.SYMPTOM);
    private static final Diagnosis SUGGESTION = new Diagnosis("sugestão", "linha", "passo", Certainty.SUGGESTED);
    private static final TriageRollbackCommand COMMAND =
            new TriageRollbackCommand("ms-audit", "1.2.3", "password=s3gredo", "http://jenkins/1");
    private static final FailedRollout MASKED = new FailedRollout("ms-audit", "1.2.3", "password=***");

    private static final RollbackNotice SYMPTOM_NOTICE =
            new RollbackNotice("ms-audit", "1.2.3", "encerrou", "passo", "http://jenkins/1", false, null);
    private static final RollbackNotice SUGGESTION_NOTICE =
            new RollbackNotice("ms-audit", "1.2.3", "sugestão", "passo", "http://jenkins/1", true, null);

    private static final PastFailure SIMILAR =
            new PastFailure("ms-auth", "1.0.0", Instant.parse("2026-12-12T12:00:00Z"), "http://jenkins/0");

    @Mock
    private RollbackAnalyzer analyzer;

    @Mock
    private DiagnosisSuggester suggester;

    @Mock
    private FailureHistory history;

    @Mock
    private TriageNotifier notifier;

    private final List<Runnable> backgroundTasks = new ArrayList<>();
    private TriageRollbackService service;

    @BeforeEach
    void createService() {
        service = new TriageRollbackService(analyzer, suggester, history, notifier, backgroundTasks::add);
    }

    private void triageAndRunBackgroundTasks() {
        service.triage(COMMAND);
        backgroundTasks.forEach(Runnable::run);
    }

    @Test
    void shouldAnalyzeAndReturnOnlyMaskedEvidenceWhenItContainsSecrets() {
        when(analyzer.analyze(MASKED)).thenReturn(CAUSE);

        var result = service.triage(COMMAND);

        assertThat(result.diagnosis()).isEqualTo(CAUSE);
        assertThat(result.maskedEvidence()).isEqualTo("password=***");
    }

    @Test
    void shouldNotAskForSuggestionWhenCauseIsConfirmed() {
        when(analyzer.analyze(any())).thenReturn(CAUSE);

        triageAndRunBackgroundTasks();

        verifyNoInteractions(suggester);
        verify(notifier).notify(new RollbackNotice("ms-audit", "1.2.3", "causa", "passo", "http://jenkins/1", false, null));
    }

    @Test
    void shouldAnswerBeforeAskingForSuggestion() {
        when(analyzer.analyze(any())).thenReturn(SYMPTOM);

        assertThat(service.triage(COMMAND).diagnosis()).isEqualTo(SYMPTOM);

        verify(notifier).notify(SYMPTOM_NOTICE);
        verifyNoInteractions(suggester);
        assertThat(backgroundTasks).hasSize(1);
    }

    @ParameterizedTest
    @EnumSource(value = Certainty.class, names = {"SYMPTOM", "UNKNOWN"})
    void shouldNotifySuggestionFromMaskedEvidenceAfterTheAnalysis(Certainty certainty) {
        when(analyzer.analyze(any())).thenReturn(new Diagnosis("encerrou", "linha", "passo", certainty));
        when(suggester.suggest(MASKED)).thenReturn(Optional.of(SUGGESTION));

        triageAndRunBackgroundTasks();

        var inOrder = inOrder(notifier);
        inOrder.verify(notifier).notify(SYMPTOM_NOTICE);
        inOrder.verify(notifier).notify(SUGGESTION_NOTICE);
    }

    @Test
    void shouldNotifyOnlyTheAnalysisWhenThereIsNoSuggestion() {
        when(analyzer.analyze(any())).thenReturn(SYMPTOM);
        when(suggester.suggest(any())).thenReturn(Optional.empty());

        triageAndRunBackgroundTasks();

        verify(notifier).notify(SYMPTOM_NOTICE);
        verifyNoMoreInteractions(notifier);
    }

    @Test
    void shouldNotBreakTheWorkerWhenSuggestionFails() {
        when(analyzer.analyze(any())).thenReturn(SYMPTOM);
        when(suggester.suggest(any())).thenThrow(new IllegalStateException("fora do ar"));

        assertThatCode(this::triageAndRunBackgroundTasks).doesNotThrowAnyException();
        verify(notifier).notify(SYMPTOM_NOTICE);
        verifyNoMoreInteractions(notifier);
    }

    @Test
    void shouldNotifySimilarFailureAndThenRecordWhenCauseIsConfirmed() {
        when(analyzer.analyze(any())).thenReturn(CAUSE);
        when(history.findSimilar(CAUSE)).thenReturn(Optional.of(SIMILAR));

        triageAndRunBackgroundTasks();

        var inOrder = inOrder(history, notifier);
        inOrder.verify(history).findSimilar(CAUSE);
        inOrder.verify(notifier).notify(
                new RollbackNotice("ms-audit", "1.2.3", "causa", "passo", "http://jenkins/1", false, SIMILAR));
        inOrder.verify(history).record(MASKED, CAUSE, "http://jenkins/1");
    }

    @Test
    void shouldSendOneNoticeWhenThereAreSuggestionAndSimilarFailure() {
        when(analyzer.analyze(any())).thenReturn(SYMPTOM);
        when(suggester.suggest(any())).thenReturn(Optional.of(SUGGESTION));
        when(history.findSimilar(SUGGESTION)).thenReturn(Optional.of(SIMILAR));

        triageAndRunBackgroundTasks();

        verify(notifier).notify(SYMPTOM_NOTICE);
        verify(notifier).notify(
                new RollbackNotice("ms-audit", "1.2.3", "sugestão", "passo", "http://jenkins/1", true, SIMILAR));
        verifyNoMoreInteractions(notifier);
        verify(history).record(MASKED, SUGGESTION, "http://jenkins/1");
    }

    @Test
    void shouldKeepSymptomOutOfHistoryWhenThereIsNoSuggestion() {
        when(analyzer.analyze(any())).thenReturn(SYMPTOM);
        when(suggester.suggest(any())).thenReturn(Optional.empty());

        triageAndRunBackgroundTasks();

        verifyNoInteractions(history);
    }

    @Test
    void shouldNotifySuggestionWhenHistoryFails() {
        when(analyzer.analyze(any())).thenReturn(SYMPTOM);
        when(suggester.suggest(any())).thenReturn(Optional.of(SUGGESTION));
        when(history.findSimilar(any())).thenThrow(new IllegalStateException("fora do ar"));
        doThrow(new IllegalStateException("fora do ar")).when(history).record(any(), any(), any());

        assertThatCode(this::triageAndRunBackgroundTasks).doesNotThrowAnyException();
        verify(notifier).notify(SUGGESTION_NOTICE);
    }

    @Test
    void shouldReturnDiagnosisWhenBackgroundQueueIsFull() {
        when(analyzer.analyze(any())).thenReturn(SYMPTOM);
        var full = new TriageRollbackService(analyzer, suggester, history, notifier, task -> {
            throw new RejectedExecutionException("cheia");
        });

        assertThat(full.triage(COMMAND).diagnosis()).isEqualTo(SYMPTOM);
    }

    @Test
    void shouldReturnDiagnosisWhenNotificationFails() {
        when(analyzer.analyze(any())).thenReturn(CAUSE);
        doThrow(new IllegalStateException("fora do ar")).when(notifier).notify(any());

        assertThat(service.triage(COMMAND).diagnosis()).isEqualTo(CAUSE);
    }
}
