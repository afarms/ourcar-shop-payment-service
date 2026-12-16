# ourcar-shop-payment-service

Pagamento e estorno simulados em Java 21, Spring Boot 3.5.16, PostgreSQL, Liquibase e SQS. O núcleo Java mantém as regras de transição. O controller interno recebe dados tipados e o presenter produz envelopes v1. Os adapters implementam os gateways e os repositórios JDBC concentram SQL e locks.

## Webhook do gateway simulado

`POST /api/v1/webhooks/payments` recebe JSON UTF-8 com os seguintes campos.

```json
{
  "eventId": "10000000-0000-4000-8000-000000000001",
  "paymentId": "70000000-0000-4000-8000-000000000007",
  "status": "APPROVED",
  "amount": "125.00",
  "currency": "BRL",
  "occurredAt": "2026-12-09T15:10:00Z"
}
```

Use `APPROVED` ou `DECLINED` e o valor congelado do pagamento. `eventId` identifica o evento do gateway. `occurredAt` é o horário UTC da decisão, que pode anteceder a entrega. O gateway assina o corpo original com os cabeçalhos abaixo.

| Cabeçalho | Valor |
| --- | --- |
| `X-Webhook-Timestamp` | Horário da assinatura em segundos Unix, dentro da tolerância configurada |
| `X-Webhook-Signature` | `sha256=<hex>`, usando HMAC-SHA256 com `PAYMENT_WEBHOOK_SECRET` sobre os bytes de `timestamp + "." + corpo original` |

O webhook retorna `204` ao aplicar ou reaproveitar o resultado, `401` para assinatura inválida ou vencida, `400` para corpo inválido, `404` para pagamento inexistente e `409` para transição ou identidade do evento conflitante. Um retry conserva o corpo e o `eventId`. O gateway pode gerar cabeçalhos novos quando a assinatura anterior expirar.

## Mensageria e banco

| Fila | Contrato v1 |
| --- | --- |
| `payment-command-queue` | Recebe `CreatePayment` e `CancelPayment` |
| `notification-command-queue` | O Payment publica `SendEmail(PAYMENT_CODE)` com `buyerEmail`, código, URL mock e prazo para envio SMTP pela Notification Lambda |
| `orchestrator-command-queue` | Recebe `PaymentApproved`, `PaymentFailed(PAYMENT_DECLINED)` e `SagaActionApplied(CancelPayment)` |

O cancelamento devolve `VOIDED`, `REFUNDED` ou `NO_CHARGE`. Sem cobrança, o cancelamento persiste um bloqueio para o `CreatePayment` tardio. Uma aprovação de cobrança já cancelada ou registrada pelo gateway a partir do prazo é estornada no mock e emitida para reconciliação pelo orquestrador. O pagamento permanece `REFUNDED`. As respostas do webhook usam a revisão de `CreatePayment`. A confirmação de cancelamento repete a revisão e inclui o ID do `CancelPayment`. O orquestrador continua responsável por emitir `PaymentFailed(PAYMENT_EXPIRED)`.

A migration `000001_create_payments.sql` cria `payments`, com unicidade de SAGA, estados e timestamps. A `000002_create_payment_messages.sql` cria `payment_inbox`, `payment_webhook_events` e `payment_outbox`. O lock de linha serializa webhook e cancelamento. Inbox, mutação e outbox compartilham o commit. O SQS de entrada é confirmado depois da transação, e a outbox reutiliza o mesmo ID e corpo em retries. Logs de falha usam identificadores e tipos de erro, com e-mail, segredo e conteúdo das mensagens omitidos.

## Execução e produção

```powershell
docker compose up -d --wait postgres
mvn spring-boot:run
mvn -B test
mvn -B -Pintegration verify
```

### Cobertura com JaCoCo e SonarQube Cloud

Com Java 21 e Docker em execução, rode `mvn -B -Pintegration clean verify`. O JaCoCo reúne os testes unitários e o `PaymentIT` com PostgreSQL descartável. Abra `target/site/jacoco/index.html` para navegar por classe. O scanner importa `target/site/jacoco/jacoco.xml`. Para medir só os testes unitários, use `mvn -B clean verify`.

1. No [projeto do Payment](https://sonarcloud.io/dashboard?id=afarms_ourcar-shop-payment-service), acesse **Administration → Analysis Method** e desative **Automatic Analysis** para usar a análise via CI.
2. Gere um token em **My Account → Security** no SonarQube Cloud. No GitHub, salve-o como `SONAR_TOKEN` em **Settings → Secrets and variables → Actions → New repository secret**. Nunca grave o valor no código.
3. Com o [workflow de CI](.github/workflows/ci.yml) na `main`, abra **Actions → CI · ourcar-shop-payment-service → Run workflow** e selecione `main`. Confira a etapa do scanner e procure `JaCoCo XML Report Importer` no log.
4. Em **Measures → Coverage**, selecione **Overall Code** para o projeto inteiro ou **New Code** para alterações recentes. O artefato `jacoco-payment` contém o relatório HTML e o XML.

### Validação e publicação

| Evento | O que o GitHub Actions executa |
| --- | --- |
| Abertura ou atualização de PR | O CI executa os testes e gera o JaCoCo. PRs internos para `main` também aguardam o Quality Gate. Forks e Dependabot fazem apenas testes e cobertura. |
| Push na `main` após merge ou atualização direta | O [CI/CD](.github/workflows/cd.yml) chama o CI para validar o commit integrado. Só após aprovação publica no ECR e atualiza o EKS. |
| Execução manual de `ci.yml` na `main` | Valida a versão e atualiza o Sonar sem publicar imagem. |
| Execução manual de `cd.yml` na `main` | Repete a validação antes de publicar. Desmarque `deploy_to_eks` para publicar apenas no ECR. |

Na `main`, falhas nos testes, ausência de `SONAR_TOKEN`, reprovação do Quality Gate ou espera superior a 300 s pelo resultado impedem a publicação. O PR mede o código novo e a análise da `main` atualiza o projeto integrado. Para exigir a validação antes do merge, configure o check **Java 21 / Maven** como obrigatório na regra da `main`.

O CI guarda o JAR por sete dias. O CD baixa o artefato da mesma execução e monta a imagem com o estágio `verified` do Dockerfile. Se a tag imutável do commit já existir no ECR, o CD reutiliza essa imagem. O comando local `docker build .` continua compilando a aplicação a partir do código-fonte.

O perfil `local` usa PostgreSQL em `localhost:5435`, sem clientes AWS. Defina `PAYMENT_WEBHOOK_SECRET` com pelo menos 32 bytes UTF-8 para habilitar validação de assinaturas locais. Com o segredo vazio, o serviço rejeita o webhook. Em produção o segredo é obrigatório. O perfil de integração usa PostgreSQL 17 via Testcontainers.

| Variável | Valor |
| --- | --- |
| `SPRING_PROFILES_ACTIVE` | `prod` na AWS |
| `AWS_REGION` | Região das filas |
| `DB_HOST`, `DB_PASSWORD` | DNS do RDS e senha do usuário |
| `DB_PORT`, `DB_USERNAME` | Padrões `5432` e `payment_user` em produção |
| `DB_SSL_ROOT_CERT` | Caminho do bundle CA do RDS no pod |
| `PAYMENT_COMMAND_QUEUE_URL` | URL da fila de entrada |
| `ORCHESTRATOR_COMMAND_QUEUE_URL`, `NOTIFICATION_COMMAND_QUEUE_URL` | URLs das filas de saída |
| `PAYMENT_WEBHOOK_SECRET` | Segredo HMAC compartilhado com o gateway |
| `PAYMENT_WEBHOOK_TOLERANCE` | Padrão `PT5M` |
| `PAYMENT_MOCK_BASE_URL` | Base HTTPS com barra final, padrão `https://payments.example.com/p/` |
| `SERVER_PORT` | Padrão `8084` |

O perfil `prod` conecta a `ourcar_shop_payment_db` com `sslmode=verify-full` e usa as credenciais da role IRSA. As probes são `/actuator/health/liveness` e `/actuator/health/readiness`. A readiness inclui o PostgreSQL.
