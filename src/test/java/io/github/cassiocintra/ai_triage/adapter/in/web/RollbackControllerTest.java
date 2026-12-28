package io.github.cassiocintra.ai_triage.adapter.in.web;

import io.github.cassiocintra.ai_triage.application.port.in.TriageRollbackUseCase;
import io.github.cassiocintra.ai_triage.application.port.in.TriageRollbackUseCase.TriageResult;
import io.github.cassiocintra.ai_triage.application.port.in.TriageRollbackUseCase.TriageRollbackCommand;
import io.github.cassiocintra.ai_triage.domain.Diagnosis;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(RollbackController.class)
class RollbackControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private TriageRollbackUseCase useCase;

    private static MockHttpServletRequestBuilder rollback(String service, String version, String environment) {
        return post("/rollbacks").contentType(MediaType.TEXT_PLAIN)
                .param("service", service).param("version", version).param("environment", environment);
    }

    @Test
    void shouldReturnDiagnosisWhenEvidenceIsSent() throws Exception {
        when(useCase.triage(new TriageRollbackCommand("ms-audit", "1.2.3-dev.4", "dev", "OOMKilled")))
                .thenReturn(new TriageResult(new Diagnosis("causa", "linha", "passo"), "registros"));

        mockMvc.perform(rollback("ms-audit", "1.2.3-dev.4", "dev").content("OOMKilled").header("X-Correlator", "abc"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Correlator", "abc"))
                .andExpect(jsonPath("$.causaProvavel").value("causa"))
                .andExpect(jsonPath("$.evidencia").value("linha"))
                .andExpect(jsonPath("$.proximoPasso").value("passo"))
                .andExpect(jsonPath("$.registros").value("registros"));
    }

    @ParameterizedTest
    @CsvSource({"ms audit,1.2.3,dev", "ms-audit,1/2,dev", "ms-audit,1.2.3,teste"})
    void shouldRejectWhenParameterIsInvalid(String service, String version, String environment) throws Exception {
        mockMvc.perform(rollback(service, version, environment).content("OOMKilled"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(useCase);
    }

    @Test
    void shouldRejectWhenEvidenceIsMissing() throws Exception {
        mockMvc.perform(rollback("ms-audit", "1.2.3", "dev")).andExpect(status().isBadRequest());
        verifyNoInteractions(useCase);
    }

    @Test
    void shouldRejectWhenEvidenceIsTooLong() throws Exception {
        mockMvc.perform(rollback("ms-audit", "1.2.3", "dev").content("x".repeat(200_001)))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(useCase);
    }

    @Test
    void shouldHideDetailsWhenAnalysisFails() throws Exception {
        when(useCase.triage(any())).thenThrow(new IllegalStateException("detalhe interno"));

        mockMvc.perform(rollback("ms-audit", "1.2.3", "dev").content("OOMKilled"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred."));
    }
}
