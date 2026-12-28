package io.github.cassiocintra.ai_triage.domain;

import java.time.Instant;

public record PastFailure(String service, String version, Instant occurredAt, String buildUrl) {}
