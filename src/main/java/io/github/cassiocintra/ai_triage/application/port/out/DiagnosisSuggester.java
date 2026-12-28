package io.github.cassiocintra.ai_triage.application.port.out;

import io.github.cassiocintra.ai_triage.domain.Diagnosis;
import io.github.cassiocintra.ai_triage.domain.FailedRollout;

import java.util.Optional;

public interface DiagnosisSuggester {

    Optional<Diagnosis> suggest(FailedRollout rollout);
}
