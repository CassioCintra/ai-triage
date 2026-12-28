# ai-triage

Microserviço interno da plataforma **Switchboard** que explica por que um deploy foi revertido. Recebe as evidências do pod
que falhou, esconde os segredos e devolve a causa provável. O diagnóstico é feito por regras; quando elas não acham a causa,
um modelo local (Ollama) pode sugerir uma.

Roda no namespace `jenkins` do cluster. O deploy do Jenkins envia as evidências, e os manifestos ficam no `platform-ops`
(`k8s/jenkins/ai-triage.yaml`). A URL do Discord é guardada com `scripts/cluster/discord-webhook.sh`, também de lá.

## Stack

Java 25, Spring Boot 4.0.6, Spring AI 2.0 com Ollama, Postgres com `pgvector` (opcional), JUnit 5. Não usa Kafka nem Consul.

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

## Sugestão da IA

Só é pedida quando as regras não acham a causa ou veem apenas um sintoma (as duas últimas regras). Roda em segundo plano, uma
por vez, sem atrasar a resposta ao Jenkins. Fica desligada por padrão.

| Variável     | Descrição                                          |
|--------------|----------------------------------------------------|
| `AI_ENABLED` | `true` liga a sugestão                             |
| `OLLAMA_URL` | Endereço do Ollama (`http://localhost:11434`)      |

```bash
ollama pull qwen3.5:4b
ollama pull qwen3-embedding:0.6b
AI_ENABLED=true ./mvnw spring-boot:run
```

- O modelo recebe só um trecho das evidências já mascaradas: sem linhas de stack trace nem repetições, com prioridade para os
  erros e para o final do log.
- Ele indica o número da linha que prova a causa, e o serviço copia o texto. Sem linha válida, a sugestão é descartada.
- Se ele citar uma variável de ambiente que não está nessa linha, a causa é descartada ou o próximo passo é trocado por um neutro.
- A sugestão chega só pelo Discord, em um segundo aviso que pede para conferir antes de aplicar. Sem `DISCORD_WEBHOOK_URL`,
  ela aparece apenas no log do serviço.
- Cada tentativa espera até 3 minutos. Se o Ollama falhar, há mais duas, após 10 e 30 segundos; depois disso, desiste.
- A fila fica na memória: se o serviço reiniciar no meio, a sugestão se perde, e o resultado das regras continua na build.

## Histórico de falhas

Mostra no Discord a falha anterior mais parecida, com serviço, versão, data e build. Fica desligado por padrão. A linha que prova
a causa vira um vetor (`qwen3-embedding:0.6b`), e o Postgres procura o mais próximo por semelhança de cosseno.

| Variável                    | Descrição                                               |
|-----------------------------|---------------------------------------------------------|
| `HISTORY_ENABLED`           | `true` liga o histórico                                 |
| `HISTORY_DATABASE_URL`      | URL JDBC (`jdbc:postgresql://localhost:5432/ai_triage`) |
| `HISTORY_DATABASE_USERNAME` | Usuário (`ai_triage`)                                   |
| `HISTORY_DATABASE_PASSWORD` | Senha                                                   |

- Só entram falhas com causa achada pelas regras ou sugerida pela IA. Sintomas como `CrashLoopBackOff` ligariam casos sem relação.
- Guarda serviço, versão, causa, a linha citada (já mascarada), build, data e vetor. Os registros completos não são guardados.
- Semelhança mínima de 0,70 (`triage.history.min-similarity`). É um corte conservador: o mesmo erro com outro número é achado,
  mas uma falha igual escrita de forma bem diferente pode passar.
- A causa anterior não é repetida como certeza, porque pode ter sido uma sugestão da IA.
- O serviço conecta e cria a tabela no primeiro uso. Com o banco fora do ar, ele sobe e faz a triagem normalmente.
- Trocar o modelo exige recalcular os vetores já gravados.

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

Os testes do histórico usam o Testcontainers e precisam do Docker.
