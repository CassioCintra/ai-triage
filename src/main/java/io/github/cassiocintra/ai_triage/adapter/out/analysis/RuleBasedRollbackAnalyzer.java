package io.github.cassiocintra.ai_triage.adapter.out.analysis;

import io.github.cassiocintra.ai_triage.application.port.out.RollbackAnalyzer;
import io.github.cassiocintra.ai_triage.domain.Certainty;
import io.github.cassiocintra.ai_triage.domain.Diagnosis;
import io.github.cassiocintra.ai_triage.domain.FailedRollout;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

@Component
public class RuleBasedRollbackAnalyzer implements RollbackAnalyzer {

    private static final int MAX_LINE_LENGTH = 500;

    private static final Diagnosis UNIDENTIFIED = new Diagnosis(
            "Causa não identificada",
            "Nenhuma falha conhecida apareceu nos registros.",
            "Leia os registros completos, começando pelo log do container anterior.",
            Certainty.UNKNOWN);

    private static final List<Rule> RULES_FROM_CAUSE_TO_SYMPTOM = List.of(
            rule("OOMKilled|java\\.lang\\.OutOfMemoryError",
                    "O container ficou sem memória",
                    "Compare o limite de memória do Deployment e o -Xmx com o consumo do serviço no Grafana."),
            rule("ImagePullBackOff|ErrImagePull|InvalidImageName",
                    "O cluster não conseguiu baixar a imagem",
                    "Confira se a versão foi publicada no Docker Hub e se o cluster tem acesso a ele."),
            rule("CreateContainerConfigError|(?:configmap|secret) \"[^\"]+\" not found|couldn't find key"
                            + "|Could not resolve placeholder|Failed to bind properties",
                    "Falta uma configuração ou ela é inválida",
                    "Confira os arquivos k8s/*.env do serviço e as chaves do Secret do ambiente."),
            rule("Connection to (?!node )\\S{1,300} refused|password authentication failed"
                            + "|FATAL: (?:database|role) |UnknownHostException: postgres",
                    "O serviço não conseguiu usar o Postgres",
                    "Confira se o Postgres está no ar e se o endereço, o banco e o usuário estão certos."),
            rule("Connection to node -?\\d+ .{0,300}could not be established|Bootstrap broker \\S{1,300} .{0,300}disconnected"
                            + "|No resolvable bootstrap urls",
                    "O serviço não conseguiu acessar o Kafka",
                    "Confira se o Kafka está no ar e o valor de SPRING_KAFKA_BOOTSTRAPSERVERS."),
            rule("(?i)consul.{0,300}(?:connection refused|unknownhost|timed out)|(?:connection refused|unknownhost|timed out).{0,300}consul",
                    "O serviço não conseguiu acessar o Consul",
                    "Confira se o Consul está no ar e se o consul-setup terminou."),
            symptom("APPLICATION FAILED TO START|Application run failed|Back-off restarting failed container|CrashLoopBackOff",
                    "A aplicação encerrou durante a inicialização",
                    "Procure a primeira exceção no log do container anterior."),
            symptom("(?:Readiness|Startup) probe failed",
                    "A aplicação não ficou pronta a tempo",
                    "Confira a porta e o caminho do health check e quais dependências ele verifica."));

    @Override
    public Diagnosis analyze(FailedRollout rollout) {
        var lines = rollout.evidence().lines().map(String::strip).toList();
        return RULES_FROM_CAUSE_TO_SYMPTOM.stream()
                .flatMap(rule -> rule.diagnose(lines).stream())
                .findFirst()
                .orElse(UNIDENTIFIED);
    }

    private static Rule rule(String regex, String probableCause, String nextStep) {
        return new Rule(Pattern.compile(regex), probableCause, nextStep, Certainty.CONFIRMED);
    }

    private static Rule symptom(String regex, String probableCause, String nextStep) {
        return new Rule(Pattern.compile(regex), probableCause, nextStep, Certainty.SYMPTOM);
    }

    private record Rule(Pattern pattern, String probableCause, String nextStep, Certainty certainty) {

        Optional<Diagnosis> diagnose(List<String> lines) {
            return lines.stream()
                    .filter(line -> pattern.matcher(line).find())
                    .findFirst()
                    .map(line -> new Diagnosis(probableCause, shorten(line), nextStep, certainty));
        }

        private static String shorten(String line) {
            return line.length() <= MAX_LINE_LENGTH ? line : line.substring(0, MAX_LINE_LENGTH);
        }
    }
}
