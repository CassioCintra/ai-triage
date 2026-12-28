package io.github.cassiocintra.ai_triage.adapter.in.web;

import io.github.cassiocintra.ai_triage.adapter.in.web.response.TriageResponse;
import io.github.cassiocintra.ai_triage.application.port.in.TriageRollbackUseCase;
import io.github.cassiocintra.ai_triage.application.port.in.TriageRollbackUseCase.TriageRollbackCommand;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/rollbacks")
@RequiredArgsConstructor
public class RollbackController {

    private static final String IDENTIFIER = "[A-Za-z0-9._-]{1,100}";
    private static final String BUILD_URL = "https?://\\S{1,500}";
    private static final int MAX_EVIDENCE_LENGTH = 200_000;

    private final TriageRollbackUseCase triageRollbackUseCase;

    @PostMapping(consumes = MediaType.TEXT_PLAIN_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public TriageResponse triage(
            @RequestParam @Pattern(regexp = IDENTIFIER) String service,
            @RequestParam @Pattern(regexp = IDENTIFIER) String version,
            @RequestParam(required = false) @Pattern(regexp = BUILD_URL) String buildUrl,
            @RequestBody @NotBlank @Size(max = MAX_EVIDENCE_LENGTH) String evidence) {
        return TriageResponse.from(triageRollbackUseCase.triage(
                new TriageRollbackCommand(service, version, evidence, buildUrl)));
    }
}
