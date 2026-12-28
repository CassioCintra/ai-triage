package io.github.cassiocintra.ai_triage.adapter.out.suggestion;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import io.github.cassiocintra.ai_triage.application.port.out.DiagnosisSuggester;
import io.github.cassiocintra.ai_triage.domain.Certainty;
import io.github.cassiocintra.ai_triage.domain.Diagnosis;
import io.github.cassiocintra.ai_triage.domain.FailedRollout;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.regex.Pattern;

@Component
public class AiDiagnosisSuggester implements DiagnosisSuggester {

    private static final Pattern VARIABLE = Pattern.compile("\\b[A-Z][A-Z0-9]{0,60}_[A-Z0-9_]{1,60}\\b");
    private static final String SAFE_NEXT_STEP = "Procure esse erro nos registros da build e confira a configuração ligada a ele.";

    private final ChatClient client;
    private final SystemMessage instructions;
    private final boolean enabled;

    public AiDiagnosisSuggester(ChatClient.Builder clients,
                                @Value("classpath:prompts/diagnose-rollback.txt") Resource instructions,
                                @Value("${triage.ai.enabled}") boolean enabled) {
        this.client = clients.build();
        this.instructions = new SystemMessage(instructions);
        this.enabled = enabled;
    }

    @Override
    public Optional<Diagnosis> suggest(FailedRollout rollout) {
        if (!enabled) return Optional.empty();
        var excerpt = EvidenceExcerpt.of(rollout.evidence());
        var answer = client.prompt()
                .messages(instructions, new UserMessage("<evidencias>\n" + excerpt.numbered() + "\n</evidencias>"))
                .call()
                .entity(Answer.class, spec -> spec.useProviderStructuredOutput());
        return Optional.ofNullable(answer).filter(Answer::isUsable).flatMap(usable -> usable.quoting(excerpt));
    }

    @JsonPropertyOrder({"causaProvavel", "linha", "proximoPasso", "causaIdentificada"})
    record Answer(String causaProvavel, int linha, String proximoPasso, boolean causaIdentificada) {

        boolean isUsable() {
            return causaIdentificada && hasText(causaProvavel) && hasText(proximoPasso);
        }

        Optional<Diagnosis> quoting(EvidenceExcerpt excerpt) {
            return excerpt.line(linha)
                    .filter(line -> namesOnlyVariablesFrom(line, causaProvavel))
                    .map(line -> new Diagnosis(causaProvavel.strip(), line,
                            namesOnlyVariablesFrom(line, proximoPasso) ? proximoPasso.strip() : SAFE_NEXT_STEP,
                            Certainty.SUGGESTED));
        }

        private static boolean namesOnlyVariablesFrom(String line, String text) {
            return VARIABLE.matcher(text).results().allMatch(variable -> line.contains(variable.group()));
        }

        private static boolean hasText(String text) {
            return text != null && !text.isBlank();
        }
    }
}
