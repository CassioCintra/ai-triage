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

import java.util.concurrent.Executor;

@Slf4j
@Service
@RequiredArgsConstructor
public class TriageRollbackService implements TriageRollbackUseCase {

    private final RollbackAnalyzer analyzer;
    private final DiagnosisSuggester suggester;
    private final TriageNotifier notifier;
    private final Executor suggestionExecutor;

    @Override
    public TriageResult triage(TriageRollbackCommand command) {
        var evidence = EvidenceMasker.mask(command.evidence());
        var rollout = new FailedRollout(command.service(), command.version(), evidence);
        var diagnosis = analyzer.analyze(rollout);
        log.info("Rollback triaged [service={}, version={}, certainty={}, cause={}]",
                command.service(), command.version(), diagnosis.certainty(), diagnosis.probableCause());
        notifySummary(rollout, diagnosis, command.buildUrl());
        if (!diagnosis.isConfirmed()) suggestInBackground(rollout, command.buildUrl());
        return new TriageResult(diagnosis, evidence);
    }

    private void suggestInBackground(FailedRollout rollout, String buildUrl) {
        try {
            suggestionExecutor.execute(() -> suggest(rollout, buildUrl));
        } catch (RuntimeException ex) {
            logMissingSuggestion(rollout, ex);
        }
    }

    private void suggest(FailedRollout rollout, String buildUrl) {
        try {
            suggester.suggest(rollout).ifPresent(suggestion -> {
                log.info("Cause suggested [service={}, version={}, cause={}]",
                        rollout.service(), rollout.version(), suggestion.probableCause());
                notifySummary(rollout, suggestion, buildUrl);
            });
        } catch (RuntimeException ex) {
            logMissingSuggestion(rollout, ex);
        }
    }

    private void notifySummary(FailedRollout rollout, Diagnosis diagnosis, String buildUrl) {
        try {
            notifier.notify(new RollbackNotice(rollout.service(), rollout.version(),
                    diagnosis.probableCause(), diagnosis.nextStep(), buildUrl, diagnosis.isSuggested()));
        } catch (RuntimeException ex) {
            log.warn("Notification not sent [service={}, version={}, error={}]",
                    rollout.service(), rollout.version(), ex.getClass().getSimpleName());
        }
    }

    private static void logMissingSuggestion(FailedRollout rollout, RuntimeException ex) {
        log.warn("Suggestion not available [service={}, version={}, error={}]",
                rollout.service(), rollout.version(), ex.getClass().getSimpleName());
    }
}
