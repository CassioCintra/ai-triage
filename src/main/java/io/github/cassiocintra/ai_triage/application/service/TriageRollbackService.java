package io.github.cassiocintra.ai_triage.application.service;

import io.github.cassiocintra.ai_triage.application.port.in.TriageRollbackUseCase;
import io.github.cassiocintra.ai_triage.application.port.out.RollbackAnalyzer;
import io.github.cassiocintra.ai_triage.domain.EvidenceMasker;
import io.github.cassiocintra.ai_triage.domain.FailedRollout;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class TriageRollbackService implements TriageRollbackUseCase {

    private final RollbackAnalyzer analyzer;

    @Override
    public TriageResult triage(TriageRollbackCommand command) {
        var evidence = EvidenceMasker.mask(command.evidence());
        var diagnosis = analyzer.analyze(
                new FailedRollout(command.service(), command.version(), command.environment(), evidence));
        log.info("Rollback triaged [service={}, version={}, environment={}, cause={}]",
                command.service(), command.version(), command.environment(), diagnosis.probableCause());
        return new TriageResult(diagnosis, evidence);
    }
}
