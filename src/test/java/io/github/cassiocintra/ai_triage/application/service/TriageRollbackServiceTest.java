package io.github.cassiocintra.ai_triage.application.service;

import io.github.cassiocintra.ai_triage.application.port.in.TriageRollbackUseCase.TriageRollbackCommand;
import io.github.cassiocintra.ai_triage.application.port.out.RollbackAnalyzer;
import io.github.cassiocintra.ai_triage.application.port.out.TriageNotifier;
import io.github.cassiocintra.ai_triage.domain.Certainty;
import io.github.cassiocintra.ai_triage.domain.Diagnosis;
import io.github.cassiocintra.ai_triage.domain.FailedRollout;
import io.github.cassiocintra.ai_triage.domain.RollbackNotice;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TriageRollbackServiceTest {

    @Mock
    private RollbackAnalyzer analyzer;

    @Mock
    private TriageNotifier notifier;

    @InjectMocks
    private TriageRollbackService service;

    @Test
    void shouldAnalyzeAndReturnOnlyMaskedEvidenceWhenItContainsSecrets() {
        var diagnosis = new Diagnosis("causa", "linha", "passo", Certainty.CONFIRMED);
        when(analyzer.analyze(new FailedRollout("ms-audit", "1.2.3", "password=***"))).thenReturn(diagnosis);

        var result = service.triage(new TriageRollbackCommand("ms-audit", "1.2.3", "password=s3gredo", "http://jenkins/1"));

        assertThat(result.diagnosis()).isEqualTo(diagnosis);
        assertThat(result.maskedEvidence()).isEqualTo("password=***");
    }

    @Test
    void shouldNotifySummaryWhenRollbackIsTriaged() {
        when(analyzer.analyze(any())).thenReturn(new Diagnosis("causa", "linha", "passo", Certainty.CONFIRMED));

        service.triage(new TriageRollbackCommand("ms-audit", "1.2.3", "registros", "http://jenkins/1"));

        verify(notifier).notify(new RollbackNotice("ms-audit", "1.2.3", "causa", "passo", "http://jenkins/1"));
    }

    @Test
    void shouldReturnDiagnosisWhenNotificationFails() {
        var diagnosis = new Diagnosis("causa", "linha", "passo", Certainty.CONFIRMED);
        when(analyzer.analyze(any())).thenReturn(diagnosis);
        doThrow(new IllegalStateException("fora do ar")).when(notifier).notify(any());

        var result = service.triage(new TriageRollbackCommand("ms-audit", "1.2.3", "registros", null));

        assertThat(result.diagnosis()).isEqualTo(diagnosis);
    }
}
