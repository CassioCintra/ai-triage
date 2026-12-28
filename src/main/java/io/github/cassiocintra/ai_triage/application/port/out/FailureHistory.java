package io.github.cassiocintra.ai_triage.application.port.out;

import io.github.cassiocintra.ai_triage.domain.Diagnosis;
import io.github.cassiocintra.ai_triage.domain.FailedRollout;
import io.github.cassiocintra.ai_triage.domain.PastFailure;

import java.util.Optional;

public interface FailureHistory {

    Optional<PastFailure> findSimilar(Diagnosis diagnosis);

    void record(FailedRollout rollout, Diagnosis diagnosis, String buildUrl);
}
