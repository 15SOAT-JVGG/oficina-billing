# Contratos de eventos da integração (issues #109 e #114)

Os schemas e exemplos v1 estão copiados como documentação e recursos de execução nos dois serviços.
A Oficina publica `work-order.opened` na outbox e consome os resultados; o Billing consome abertura,
resolve referências no seu catálogo e publica `estimate.created` ou `estimate.creation-failed`.
Testes de contrato em ambos os repositórios validam exemplos e mensagens serializadas. O fluxo do
Billing também é exercitado com PostgreSQL e SNS/SQS LocalStack. Apesar dessa cobertura, estes eventos
permanecem provisórios até validação conjunta do contrato pelo Billing e pelo OS; os exemplos não
representam eventos reais.

| Arquivo | Produtor | Consumidor |
| --- | --- | --- |
| `work-order-opened` | OS | Billing |
| `estimate-created` | Billing | OS |
| `estimate-creation-failed` | Billing | OS |
| `estimate-expired` | Billing | Execution |
| `execution-completed` | Execution | Billing |
| `billing-charge-issued` | Billing | OS |
| `payment-confirmed` | Billing | OS |
| `payment-declined` | Billing | OS (informativo) |

O envelope segue a spec #106; `traceparent` é atributo da mensagem, não campo JSON. SNS/SQS FIFO
agrupa por `workOrderId` e deduplica por `eventId`; a inbox persistida continua necessária. A abertura
tem `causationId` nulo. Os dois resultados usam o `eventId` da abertura como `causationId`.

Uma abertura sem solicitação inicial contém `services` e `parts` vazios e não cria orçamento inicial.
Quando há itens, identificadores são referências ao catálogo Billing e são resolvidos pelo Billing, não
pelo schema. Uma referência inválida ou serviço inativo resulta em falha sem orçamento parcial. O
schema valida a forma do evento, mas não substitui invariantes transacionais, deduplicação ou validação
de resultados contra a OS/saga/correlação/causa pendente.

## Reservation choreography (v1)

Execution's `parts.reserved` and `parts.reservation-failed` events are consumed from the shared
Execution FIFO subscription. Billing deduplicates each by `eventId` in `billing_event_inbox`.
Success stores two single-use decision token IDs and a durable mail job, changing the estimate to
`PENDING_NOTIFICATION`. Only after SMTP succeeds does Billing move it to `WAITING_APPROVAL` and
publish `estimate.sent-to-customer` with the estimate ID and expiry; the event never contains a
decision token. SMTP failures retry from the database job. Failure changes `PENDING_RESERVATION` to
`CANCELLED` and emits `estimate.cancelled` with the Execution `code` and `message` as `reason`.
The cancellation event's `causationId` is the failure event ID. The transaction commits inbox,
state transition and outbox together.

The customer or an operator can make one decision. The database transaction changes state, consumes
the decision tokens, and writes `estimate.approved` or `estimate.rejected` to the outbox. Both events
carry `estimateId` and `reservationId` (equal to the estimate ID), and use the `estimate.sent-to-customer`
event as `causationId`. Links are HMAC-signed with the dedicated Billing secret; only the e-mail has
the signed token.

`part.created` is a catalog event and has no OS, saga or correlation. Its envelope uses null for
those identifiers; its FIFO message group is `partId`. This is the documented catalog exception
for the envelope's `workOrderId` convention. `traceparent` remains a separate SNS/SQS message
attribute.

## Charge choreography (v1)

Billing consumes `execution.completed` using the shared full envelope and deduplicates by `eventId`.
It creates at most one charge per work order, inserts the charge and `billing.charge-issued` outbox
record in the same PostgreSQL transaction, then the payment gateway worker creates the order with the
work order as its idempotency key (a reissued order gets a new key). If `finalAmount` is absent, the approved estimate total is used. The currency
is BRL. The email is queued in a durable outbox and sent once the QR exists. Only a successful gateway approval emits
`payment.confirmed`; decline emits `payment.declined`, and timeout/absence of a response emits no
payment decision event. Both charge events carry `estimateId` so OS can validate the projection.
The fake adapter is configurable with `APP_PAYMENT_FAKE_OUTCOME=APPROVED|DECLINED|TIMEOUT` and
`APP_PAYMENT_FAKE_DELAY=...` in the `dev`, `test` and `local` build profiles. The Docker image uses `prod` unless
built with `--build-arg QUARKUS_BUILD_PROFILE=local`, which is only meant for Docker Compose; every other image uses Mercado Pago
([ADR-0005](../../adr/0005-mercado-pago-webhook-e-reconciliacao.md)).

The periodic Billing expiration worker selects due `WAITING_APPROVAL` estimates, changes each to `EXPIRED`, and writes one `estimate.expired` event in the same transaction. Its `causationId` is the `estimate.sent-to-customer` event ID. Execution consumes that event to release reserved parts and publishes `parts.released` with reason `ESTIMATE_EXPIRED`; the OS cancels only after that confirmation.
