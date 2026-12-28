package io.github.cassiocintra.ai_triage.domain;

public record RollbackNotice(String service, String version, String probableCause, String nextStep, String buildUrl,
                             boolean suggested, PastFailure similar) {}
