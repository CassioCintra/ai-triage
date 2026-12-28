package io.github.cassiocintra.ai_triage.application.service;

import io.github.cassiocintra.ai_triage.application.port.in.TriageRollbackUseCase.TriageRollbackCommand;
import io.github.cassiocintra.ai_triage.application.port.out.DiagnosisSuggester;
import io.github.cassiocintra.ai_triage.application.port.out.RollbackAnalyzer;
import io.github.cassiocintra.ai_triage.application.port.out.TriageNotifier;
import io.github.cassiocintra.ai_triage.domain.Certainty;
import io.github.cassiocintra.ai_triage.domain.Diagnosis;
import io.github.cassiocintra.ai_triage.domain.FailedRollout;
import io.github.cassiocintra.ai_triage.domain.RollbackNotice;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TriageRollbackServiceTest {

    private static final Diagnosis CAUSE = new Diagnosis("causa", "linha", "passo", Certainty.CONFIRMED);
    private static final Diagnosis SYMPTOM = new Diagnosis("encerrou", "linha", "passo", Certainty.SYMPTOM);
    private static final Diagnosis SUGGESTION = new Diagnosis("sugestão", "linha", "passo", Certainty.SUGGESTED);
    private static final TriageRollbackCommand COMMAND =
            new TriageRollbackCommand("ms-audit", "1.2.3", "password=s3gredo", "http://jenkins/1");
    private static final FailedRollout MASKED = new FailedRollout("ms-audit", "1.2.3", "password=***");

    @Mock
    private RollbackAnalyzer analyzer;

    @Mock
    private DiagnosisSuggester suggester;

    @Mock
    private TriageNotifier notifier;

    @InjectMocks
    private TriageRollbackService service;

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

        service.triage(COMMAND);

        verifyNoInteractions(suggester);
    }

    @ParameterizedTest
    @EnumSource(value = Certainty.class, names = {"SYMPTOM", "UNKNOWN"})
    void shouldUseSuggestionFromMaskedEvidenceWhenCauseIsNotConfirmed(Certainty certainty) {
        when(analyzer.analyze(any())).thenReturn(new Diagnosis("causa", "linha", "passo", certainty));
        when(suggester.suggest(MASKED)).thenReturn(Optional.of(SUGGESTION));

        assertThat(service.triage(COMMAND).diagnosis()).isEqualTo(SUGGESTION);
    }

    @Test
    void shouldKeepAnalysisWhenThereIsNoSuggestion() {
        when(analyzer.analyze(any())).thenReturn(SYMPTOM);
        when(suggester.suggest(any())).thenReturn(Optional.empty());

        assertThat(service.triage(COMMAND).diagnosis()).isEqualTo(SYMPTOM);
    }

    @Test
    void shouldKeepAnalysisWhenSuggestionFails() {
        when(analyzer.analyze(any())).thenReturn(SYMPTOM);
        when(suggester.suggest(any())).thenThrow(new IllegalStateException("fora do ar"));

        assertThat(service.triage(COMMAND).diagnosis()).isEqualTo(SYMPTOM);
    }

    @Test
    void shouldNotifySummaryWhenRollbackIsTriaged() {
        when(analyzer.analyze(any())).thenReturn(CAUSE);

        service.triage(COMMAND);

        verify(notifier).notify(new RollbackNotice("ms-audit", "1.2.3", "causa", "passo", "http://jenkins/1", false));
    }

    @Test
    void shouldNotifyAsSuggestionWhenDiagnosisWasSuggested() {
        when(analyzer.analyze(any())).thenReturn(SYMPTOM);
        when(suggester.suggest(any())).thenReturn(Optional.of(SUGGESTION));

        service.triage(COMMAND);

        verify(notifier).notify(new RollbackNotice("ms-audit", "1.2.3", "sugestão", "passo", "http://jenkins/1", true));
    }

    @Test
    void shouldReturnDiagnosisWhenNotificationFails() {
        when(analyzer.analyze(any())).thenReturn(CAUSE);
        doThrow(new IllegalStateException("fora do ar")).when(notifier).notify(any());

        assertThat(service.triage(COMMAND).diagnosis()).isEqualTo(CAUSE);
    }
}
