package io.github.cassiocintra.ai_triage.domain;

public record Diagnosis(String probableCause, String evidence, String nextStep, Certainty certainty) {}
