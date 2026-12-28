# ai-triage

Microserviço interno da plataforma **Switchboard** que explica por que um deploy foi revertido. Recebe as evidências do pod
que falhou, esconde os segredos e devolve a causa provável. Hoje o diagnóstico é feito por regras; a análise por IA será
outra implementação de `RollbackAnalyzer`.

Roda no namespace `jenkins` do cluster. O deploy do Jenkins envia as evidências, e os manifestos ficam no `platform-ops`
(`k8s/jenkins/ai-triage.yaml`). A URL do Discord é guardada com `scripts/cluster/discord-webhook.sh`, também de lá.

## Stack

Java 25, Spring Boot 4.0.6, JUnit 5. Não usa banco, Kafka nem Consul.

## Rodando localmente

```bash
./mvnw spring-boot:run
```

```bash
curl -X POST 'http://localhost:8086/triage/v1/rollbacks?service=ms-audit&version=1.2.3' \
  -H 'Content-Type: text/plain' --data-binary @evidencias.txt
```

## API

`POST /triage/v1/rollbacks`, com as evidências (`describe`, eventos e logs) em texto puro no corpo, até 200.000 caracteres.

| Parâmetro     | Descrição                            |
|---------------|--------------------------------------|
| `service`     | Serviço que falhou                   |
| `version`     | Versão revertida                     |
| `buildUrl`    | Endereço da build no Jenkins (opcional) |

```json
{
  "causaProvavel": "O serviço não conseguiu usar o Postgres",
  "evidencia": "Connection to postgres:5432 refused.",
  "proximoPasso": "Confira se o Postgres está no ar e se o endereço, o banco e o usuário estão certos.",
  "registros": "evidências completas, já mascaradas"
}
```

Uma requisição inválida responde 400. A API não tem autenticação: no cluster, só o Jenkins deve alcançá-la (NetworkPolicy).

## Diagnóstico

As regras vão da causa ao sintoma, e vale a primeira que casar com alguma linha: memória, imagem, configuração, Postgres,
Kafka, Consul, aplicação que encerrou ao iniciar e aplicação que não ficou pronta. Sem nenhuma, a causa é "não identificada".

## Notificação

Com `DISCORD_WEBHOOK_URL` definida, cada triagem envia ao Discord o serviço, a versão, a causa, o próximo passo e o endereço da
build. As evidências não são enviadas. Sem a variável, nada é enviado. Se o Discord falhar ou passar de 3 segundos, o serviço
só registra um aviso e responde normalmente. A URL do webhook é um segredo: quem a tiver consegue publicar no canal.

## Segredos

`EvidenceMasker` roda antes da análise. Esconde senhas, tokens, chaves, `Authorization`, JWT, credenciais em URL, chaves
privadas e tokens de convite. O conteúdo recebido não vai para o log do serviço. O reconhecimento é por padrão de texto: um
segredo sem nome ou formato conhecido pode passar.

## Testes

```bash
./mvnw verify
```
