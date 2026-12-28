package io.github.cassiocintra.ai_triage;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"triage.discord.webhook-url=", "triage.ai.enabled=false"})
@AutoConfigureMockMvc
@AutoConfigureMetrics
class AiTriageApplicationTests {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void shouldTriageWithoutLeakingSecretsWhenRollbackIsReported() throws Exception {
        mockMvc.perform(post("/rollbacks").contentType(MediaType.TEXT_PLAIN)
                        .param("service", "ms-audit").param("version", "1.2.3")
                        .content("password=s3gredo\nConnection to postgres:5432 refused"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.causaProvavel").value(containsString("Postgres")))
                .andExpect(content().string(not(containsString("s3gredo"))));
    }

    @Test
    void shouldExposeHealthAndMetrics() throws Exception {
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("jvm_memory_used_bytes{application=\"ai-triage\"")));
    }
}
