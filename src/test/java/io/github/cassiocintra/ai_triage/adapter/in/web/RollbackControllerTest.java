package io.github.cassiocintra.ai_triage.adapter.in.web;

import io.github.cassiocintra.ai_triage.application.port.in.TriageRollbackUseCase;
import io.github.cassiocintra.ai_triage.application.port.in.TriageRollbackUseCase.TriageResult;
import io.github.cassiocintra.ai_triage.application.port.in.TriageRollbackUseCase.TriageRollbackCommand;
import io.github.cassiocintra.ai_triage.domain.Certainty;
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

    private static MockHttpServletRequestBuilder rollback(String service, String version) {
        return post("/rollbacks").contentType(MediaType.TEXT_PLAIN)
                .param("service", service).param("version", version);
    }

    @Test
    void shouldReturnDiagnosisWhenEvidenceIsSent() throws Exception {
        when(useCase.triage(new TriageRollbackCommand("ms-audit", "1.2.3", "OOMKilled", "http://localhost:8085/job/1/")))
                .thenReturn(new TriageResult(new Diagnosis("causa", "linha", "passo", Certainty.SUGGESTED), "registros"));

        mockMvc.perform(rollback("ms-audit", "1.2.3").content("OOMKilled").header("X-Correlator", "abc")
                        .param("buildUrl", "http://localhost:8085/job/1/"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Correlator", "abc"))
                .andExpect(jsonPath("$.causaProvavel").value("causa"))
                .andExpect(jsonPath("$.evidencia").value("linha"))
                .andExpect(jsonPath("$.proximoPasso").value("passo"))
                .andExpect(jsonPath("$.sugestaoDaIa").value(true))
                .andExpect(jsonPath("$.registros").value("registros"));
    }

    @ParameterizedTest
    @CsvSource({"ms audit,1.2.3", "ms-audit,1/2"})
    void shouldRejectWhenParameterIsInvalid(String service, String version) throws Exception {
        mockMvc.perform(rollback(service, version).content("OOMKilled"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(useCase);
    }

    @Test
    void shouldRejectWhenBuildUrlIsNotAWebAddress() throws Exception {
        mockMvc.perform(rollback("ms-audit", "1.2.3").content("OOMKilled").param("buildUrl", "javascript:alert(1)"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(useCase);
    }

    @Test
    void shouldRejectWhenEvidenceIsMissing() throws Exception {
        mockMvc.perform(rollback("ms-audit", "1.2.3")).andExpect(status().isBadRequest());
        verifyNoInteractions(useCase);
    }

    @Test
    void shouldRejectWhenEvidenceIsTooLong() throws Exception {
        mockMvc.perform(rollback("ms-audit", "1.2.3").content("x".repeat(200_001)))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(useCase);
    }

    @Test
    void shouldHideDetailsWhenAnalysisFails() throws Exception {
        when(useCase.triage(any())).thenThrow(new IllegalStateException("detalhe interno"));

        mockMvc.perform(rollback("ms-audit", "1.2.3").content("OOMKilled"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred."));
    }
}
