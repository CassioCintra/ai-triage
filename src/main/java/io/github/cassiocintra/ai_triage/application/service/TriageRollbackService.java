package io.github.cassiocintra.ai_triage.application.service;

import io.github.cassiocintra.ai_triage.application.port.in.TriageRollbackUseCase;
import io.github.cassiocintra.ai_triage.application.port.out.DiagnosisSuggester;
import io.github.cassiocintra.ai_triage.application.port.out.FailureHistory;
import io.github.cassiocintra.ai_triage.application.port.out.RollbackAnalyzer;
import io.github.cassiocintra.ai_triage.application.port.out.TriageNotifier;
import io.github.cassiocintra.ai_triage.domain.Diagnosis;
import io.github.cassiocintra.ai_triage.domain.EvidenceMasker;
import io.github.cassiocintra.ai_triage.domain.FailedRollout;
import io.github.cassiocintra.ai_triage.domain.PastFailure;
import io.github.cassiocintra.ai_triage.domain.RollbackNotice;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.concurrent.Executor;

@Slf4j
@Service
@RequiredArgsConstructor
public class TriageRollbackService implements TriageRollbackUseCase {

    private final RollbackAnalyzer analyzer;
    private final DiagnosisSuggester suggester;
    private final FailureHistory history;
    private final TriageNotifier notifier;
    private final Executor backgroundExecutor;

    @Override
    public TriageResult triage(TriageRollbackCommand command) {
        var evidence = EvidenceMasker.mask(command.evidence());
        var rollout = new FailedRollout(command.service(), command.version(), evidence);
        var diagnosis = analyzer.analyze(rollout);
        log.info("Rollback triaged [service={}, version={}, certainty={}, cause={}]",
                command.service(), command.version(), diagnosis.certainty(), diagnosis.probableCause());
        notifySummary(rollout, diagnosis, command.buildUrl(), null);
        investigateInBackground(rollout, diagnosis, command.buildUrl());
        return new TriageResult(diagnosis, evidence);
    }

    private void investigateInBackground(FailedRollout rollout, Diagnosis diagnosis, String buildUrl) {
        try {
            backgroundExecutor.execute(() -> investigate(rollout, diagnosis, buildUrl));
        } catch (RuntimeException ex) {
            logFailure("Investigation not started", rollout, ex);
        }
    }

    private void investigate(FailedRollout rollout, Diagnosis diagnosis, String buildUrl) {
        var cause = diagnosis.isConfirmed() ? Optional.of(diagnosis) : suggest(rollout);
        cause.ifPresent(found -> {
            var similar = findSimilar(rollout, found);
            if (found.isSuggested() || similar.isPresent()) {
                notifySummary(rollout, found, buildUrl, similar.orElse(null));
            }
            record(rollout, found, buildUrl);
        });
    }

    private Optional<Diagnosis> suggest(FailedRollout rollout) {
        try {
            var suggestion = suggester.suggest(rollout);
            suggestion.ifPresent(found -> log.info("Cause suggested [service={}, version={}, cause={}]",
                    rollout.service(), rollout.version(), found.probableCause()));
            return suggestion;
        } catch (RuntimeException ex) {
            logFailure("Suggestion not available", rollout, ex);
            return Optional.empty();
        }
    }

    private Optional<PastFailure> findSimilar(FailedRollout rollout, Diagnosis diagnosis) {
        try {
            return history.findSimilar(diagnosis);
        } catch (RuntimeException ex) {
            logFailure("History not available", rollout, ex);
            return Optional.empty();
        }
    }

    private void record(FailedRollout rollout, Diagnosis diagnosis, String buildUrl) {
        try {
            history.record(rollout, diagnosis, buildUrl);
        } catch (RuntimeException ex) {
            logFailure("Failure not recorded", rollout, ex);
        }
    }

    private void notifySummary(FailedRollout rollout, Diagnosis diagnosis, String buildUrl, PastFailure similar) {
        try {
            notifier.notify(new RollbackNotice(rollout.service(), rollout.version(), diagnosis.probableCause(),
                    diagnosis.nextStep(), buildUrl, diagnosis.isSuggested(), similar));
        } catch (RuntimeException ex) {
            logFailure("Notification not sent", rollout, ex);
        }
    }

    private static void logFailure(String message, FailedRollout rollout, RuntimeException ex) {
        log.warn("{} [service={}, version={}, error={}]",
                message, rollout.service(), rollout.version(), ex.getClass().getSimpleName());
    }
}
