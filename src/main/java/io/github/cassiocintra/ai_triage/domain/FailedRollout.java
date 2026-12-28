package io.github.cassiocintra.ai_triage.domain;

public record FailedRollout(String service, String version, String environment, String evidence) {}
