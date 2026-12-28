package io.github.cassiocintra.ai_triage.application.port.out;

import io.github.cassiocintra.ai_triage.domain.Diagnosis;
import io.github.cassiocintra.ai_triage.domain.FailedRollout;

public interface RollbackAnalyzer {

    Diagnosis analyze(FailedRollout rollout);
}
