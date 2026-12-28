package io.github.cassiocintra.ai_triage.adapter.in.web.response;

import io.github.cassiocintra.ai_triage.application.port.in.TriageRollbackUseCase.TriageResult;

public record TriageResponse(String causaProvavel, String evidencia, String proximoPasso, boolean sugestaoDaIa,
                             String registros) {

    public static TriageResponse from(TriageResult result) {
        var diagnosis = result.diagnosis();
        return new TriageResponse(diagnosis.probableCause(), diagnosis.evidence(), diagnosis.nextStep(),
                diagnosis.isSuggested(), result.maskedEvidence());
    }
}
