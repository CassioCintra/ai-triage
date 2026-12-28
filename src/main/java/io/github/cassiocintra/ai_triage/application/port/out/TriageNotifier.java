package io.github.cassiocintra.ai_triage.application.port.out;

import io.github.cassiocintra.ai_triage.domain.RollbackNotice;

public interface TriageNotifier {

    void notify(RollbackNotice notice);
}
