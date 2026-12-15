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
