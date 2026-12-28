package io.github.cassiocintra.ai_triage.domain;

public record Diagnosis(String probableCause, String evidence, String nextStep, Certainty certainty) {

    public boolean isConfirmed() {
        return certainty == Certainty.CONFIRMED;
    }

    public boolean isSuggested() {
        return certainty == Certainty.SUGGESTED;
    }
}
