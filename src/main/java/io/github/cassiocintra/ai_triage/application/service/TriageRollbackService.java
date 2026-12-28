package io.github.cassiocintra.ai_triage.application.service;

import io.github.cassiocintra.ai_triage.application.port.in.TriageRollbackUseCase;
import io.github.cassiocintra.ai_triage.application.port.out.DiagnosisSuggester;
import io.github.cassiocintra.ai_triage.application.port.out.RollbackAnalyzer;
import io.github.cassiocintra.ai_triage.application.port.out.TriageNotifier;
import io.github.cassiocintra.ai_triage.domain.Diagnosis;
import io.github.cassiocintra.ai_triage.domain.EvidenceMasker;
import io.github.cassiocintra.ai_triage.domain.FailedRollout;
import io.github.cassiocintra.ai_triage.domain.RollbackNotice;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class TriageRollbackService implements TriageRollbackUseCase {

    private final RollbackAnalyzer analyzer;
    private final DiagnosisSuggester suggester;
    private final TriageNotifier notifier;

    @Override
    public TriageResult triage(TriageRollbackCommand command) {
        var evidence = EvidenceMasker.mask(command.evidence());
        var diagnosis = diagnose(new FailedRollout(command.service(), command.version(), evidence));
        log.info("Rollback triaged [service={}, version={}, certainty={}, cause={}]",
                command.service(), command.version(), diagnosis.certainty(), diagnosis.probableCause());
        notifySummary(command, diagnosis);
        return new TriageResult(diagnosis, evidence);
    }

    private Diagnosis diagnose(FailedRollout rollout) {
        var diagnosis = analyzer.analyze(rollout);
        if (diagnosis.isConfirmed()) return diagnosis;
        try {
            return suggester.suggest(rollout).orElse(diagnosis);
        } catch (RuntimeException ex) {
            log.warn("Suggestion not available [service={}, version={}, error={}]",
                    rollout.service(), rollout.version(), ex.getClass().getSimpleName());
            return diagnosis;
        }
    }

    private void notifySummary(TriageRollbackCommand command, Diagnosis diagnosis) {
        try {
            notifier.notify(new RollbackNotice(command.service(), command.version(),
                    diagnosis.probableCause(), diagnosis.nextStep(), command.buildUrl(),
                    diagnosis.isSuggested()));
        } catch (RuntimeException ex) {
            log.warn("Notification not sent [service={}, version={}, error={}]",
                    command.service(), command.version(), ex.getClass().getSimpleName());
        }
    }
}
