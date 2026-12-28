package io.github.cassiocintra.ai_triage;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"triage.discord.webhook-url=", "triage.ai.enabled=false", "triage.history.enabled=true",
        "triage.history.url=jdbc:postgresql://localhost:1/nada", "spring.ai.ollama.base-url=http://localhost:1",
        "spring.ai.retry.backoff.initial-interval=10ms"})
@AutoConfigureMockMvc
class HistoryOutageTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void shouldStartAndTriageWhenDatabaseIsDown() throws Exception {
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mockMvc.perform(post("/rollbacks").contentType(MediaType.TEXT_PLAIN)
                        .param("service", "ms-audit").param("version", "1.2.3")
                        .content("Connection to postgres:5432 refused"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.causaProvavel").value(containsString("Postgres")));
    }
}
