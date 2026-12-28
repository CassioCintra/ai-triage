package io.github.cassiocintra.ai_triage.adapter.out.notification;

import io.github.cassiocintra.ai_triage.application.port.out.TriageNotifier;
import io.github.cassiocintra.ai_triage.domain.RollbackNotice;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Component
public class DiscordNotifier implements TriageNotifier {

    private static final int MAX_FIELD_LENGTH = 1_024;
    private static final int RED = 0xD93025;

    private final String webhookUrl;
    private final RestClient client;

    public DiscordNotifier(@Value("${triage.discord.webhook-url}") String webhookUrl,
                           @Value("${triage.discord.timeout}") Duration timeout) {
        this.webhookUrl = webhookUrl;
        var requests = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(timeout).build());
        requests.setReadTimeout(timeout);
        this.client = RestClient.builder().requestFactory(requests).build();
    }

    @Override
    public void notify(RollbackNotice notice) {
        if (webhookUrl.isBlank()) return;
        client.post()
                .uri(URI.create(webhookUrl))
                .contentType(MediaType.APPLICATION_JSON)
                .body(messageOf(notice))
                .retrieve()
                .toBodilessEntity();
    }

    private static Map<String, Object> messageOf(RollbackNotice notice) {
        var fields = new ArrayList<Map<String, String>>();
        fields.add(field(notice.suggested() ? "Causa provável (sugestão da IA)" : "Causa provável", notice.probableCause()));
        fields.add(field(notice.suggested() ? "Próximo passo (confira antes de aplicar)" : "Próximo passo", notice.nextStep()));
        if (notice.buildUrl() != null) fields.add(field("Build", notice.buildUrl()));
        return Map.of(
                "allowed_mentions", Map.of("parse", List.of()),
                "embeds", List.of(Map.of(
                        "title", "Deploy revertido: %s %s".formatted(notice.service(), notice.version()),
                        "color", RED,
                        "fields", fields)));
    }

    private static Map<String, String> field(String name, String value) {
        return Map.of("name", name, "value",
                value.length() <= MAX_FIELD_LENGTH ? value : value.substring(0, MAX_FIELD_LENGTH));
    }
}
