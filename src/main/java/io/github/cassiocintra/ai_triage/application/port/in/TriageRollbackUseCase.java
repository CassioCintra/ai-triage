package io.github.cassiocintra.ai_triage.application.port.in;

import io.github.cassiocintra.ai_triage.domain.Diagnosis;

public interface TriageRollbackUseCase {

    TriageResult triage(TriageRollbackCommand command);

    record TriageRollbackCommand(String service, String version, String environment, String evidence) {}

    record TriageResult(Diagnosis diagnosis, String maskedEvidence) {}
}
