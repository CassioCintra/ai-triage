package io.github.cassiocintra.ai_triage.application.service;

import io.github.cassiocintra.ai_triage.application.port.in.TriageRollbackUseCase.TriageRollbackCommand;
import io.github.cassiocintra.ai_triage.application.port.out.RollbackAnalyzer;
import io.github.cassiocintra.ai_triage.domain.Diagnosis;
import io.github.cassiocintra.ai_triage.domain.FailedRollout;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TriageRollbackServiceTest {

    @Mock
    private RollbackAnalyzer analyzer;

    @InjectMocks
    private TriageRollbackService service;

    @Test
    void shouldAnalyzeAndReturnOnlyMaskedEvidenceWhenItContainsSecrets() {
        var diagnosis = new Diagnosis("causa", "linha", "passo");
        when(analyzer.analyze(new FailedRollout("ms-audit", "1.2.3", "prod", "password=***"))).thenReturn(diagnosis);

        var result = service.triage(new TriageRollbackCommand("ms-audit", "1.2.3", "prod", "password=s3gredo"));

        assertThat(result.diagnosis()).isEqualTo(diagnosis);
        assertThat(result.maskedEvidence()).isEqualTo("password=***");
    }
}
