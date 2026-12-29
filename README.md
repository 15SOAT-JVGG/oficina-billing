# oficina-billing

[![Quality Gate](https://sonarcloud.io/api/project_badges/measure?project=15SOAT-JVGG_oficina-billing&metric=alert_status)](https://sonarcloud.io/summary/new_code?id=15SOAT-JVGG_oficina-billing)
[![Cobertura](https://sonarcloud.io/api/project_badges/measure?project=15SOAT-JVGG_oficina-billing&metric=coverage)](https://sonarcloud.io/summary/new_code?id=15SOAT-JVGG_oficina-billing)

Serviço de **Billing** da oficina mecânica (FIAP 16SOAT — Tech Challenge, Fase 4,
[spec #106](https://github.com/15SOAT-JVGG/oficina-app/issues/106)). Detém o **catálogo de
serviços e peças com preço**, extraído do monólito [`oficina-app`](https://github.com/15SOAT-JVGG/oficina-app)
([issue #107](https://github.com/15SOAT-JVGG/oficina-app/issues/107)), e o orçamento inicial com
snapshot dos itens solicitados ([issue #109](https://github.com/15SOAT-JVGG/oficina-app/issues/109)).
Também envia o
orçamento para decisão do cliente e cobra a Ordem de Serviço concluída pelo [Mercado Pago](#mercado-pago).
Saldo de estoque pertence ao Execution.

## Stack

Java 21 · Quarkus 3.32 · Hibernate Reactive + Panache · PostgreSQL 16 (banco e schema
`oficina_billing` próprios) · Flyway · SmallRye JWT (RS256, só validação) · OpenAPI/Swagger ·
JUnit 5, Mockito, REST-assured, Testcontainers, ArchUnit · JaCoCo ≥ 85% · SonarCloud.

## Como subir

```shell
docker compose up                      # Postgres + aplicação, sem configuração prévia
# API: http://localhost:8080  ·  Swagger: http://localhost:8080/q/swagger-ui  ·  Health: http://localhost:9000/q/health
```

Para desenvolvimento:

```shell
docker compose up -d postgres
cp ../oficina-app/.local-jwt/publicKey.pem .local-jwt/publicKey.pem   # chave pública do OS Service
POSTGRES_PORT=5433 ./mvnw quarkus:dev
```

O Billing **não emite token**: valida os JWT de ADMIN/MECHANIC emitidos pelo OS Service com a
chave pública dele (`JWT_PUBLIC_KEY_LOCATION`) e o mesmo issuer (`JWT_ISSUER`, padrão
`oficina-api`). Variáveis de ambiente em [`.env.example`](.env.example).

## Rotas

Mesmos caminhos, verbos, status, papéis, DTOs e mensagens de validação do `oficina-app`
([contrato](docs/architecture/rest-contracts.md)):

| Recurso | Rotas | Leitura | Escrita |
|---|---|---|---|
| Serviços | `GET/POST /admin/services`, `GET/PUT/DELETE /admin/services/{id}` | ADMIN, MECHANIC | ADMIN |
| Peças | `GET/POST /admin/parts`, `GET/PUT/DELETE /admin/parts/{id}` | ADMIN, MECHANIC | ADMIN |
| Webhook de pagamento | `POST /v1/public/payments/mercado-pago/webhook` | — | assinatura HMAC |

As rotas de estoque do monólito (`/admin/parts/low-stock`, `PATCH /admin/parts/{id}/stock`) não
existem aqui.

## Arquitetura

Hexagonal por bounded context (`catalog`, `estimate`, `payment`, `shared`), domínio rico, um único modelo de erro
(`AppException` → `ApiErrorResponseDto`), Flyway dono do schema com Hibernate em `validate`.
Regras verificadas por ArchUnit e testes de contrato. Documentação em [`AGENTS.md`](AGENTS.md),
[`CONTEXT.md`](CONTEXT.md) e [`docs/`](docs/).

## Mercado Pago

Depois da execução concluída, o Billing cria uma order de QR dinâmico (`POST /v1/orders`), envia o QR por
e-mail e só confirma o pagamento após consultar `GET /v1/orders/{id}` e conferir referência, valor e moeda. A
consulta é provocada pelo webhook assinado e, sem ele, por uma reconciliação a cada 60 segundos
([ADR-0005](docs/adr/0005-mercado-pago-webhook-e-reconciliacao.md)). Voltar ao navegador não confirma nada.

| Variável | Onde | Uso |
|---|---|---|
| `MERCADO_PAGO_ACCESS_TOKEN` | Secret | Token do vendedor de teste |
| `MERCADO_PAGO_WEBHOOK_SECRET` | Secret | Chave gerada ao configurar o webhook |
| `MERCADO_PAGO_EXTERNAL_POS_ID` | Variable | `external_id` do caixa |
| `MERCADO_PAGO_ORDER_EXPIRATION` | opcional | Validade do QR (padrão `PT168H`, sete dias) |

Sem credenciais o serviço sobe, a cobrança fica pendente e o webhook recusa tudo. Os perfis `dev`, `test` e
`local` usam o gateway falso; qualquer outro usa o Mercado Pago.

### Preparar a conta de teste

1. Em [Suas integrações](https://www.mercadopago.com.br/developers/panel/app), crie a aplicação de QR e as
   contas de teste de vendedor e comprador (Brasil). Use o token do vendedor de teste.
2. Crie a loja (`POST /users/{USER_ID}/stores`) e o caixa (`POST /v2/pos`) conforme
   [Criar loja e caixa](https://www.mercadopago.com.br/developers/pt/docs/qr-code/create-store-and-pos). O
   `external_id` do caixa é o `MERCADO_PAGO_EXTERNAL_POS_ID`.
3. Entre no painel com o **vendedor de teste** e abra a aplicação dele. Em **Webhooks > Configurar notificações**, aba
   **Modo de teste**, informe
   `https://<api-gateway>/v1/public/payments/mercado-pago/webhook`, marque **Order (Mercado Pago)** e guarde a
   chave gerada em `MERCADO_PAGO_WEBHOOK_SECRET`. A documentação indica o modo de produção para o vendedor de teste,
   mas só o de teste notificou os pagamentos de orders `ORDTST...`.
4. Pague o QR do e-mail com o app do Mercado Pago logado no comprador de teste.

### Referências e Postman

- MCP oficial: `https://mcp.mercadopago.com/mcp` ([conexão](https://www.mercadopago.com.br/developers/pt/docs/mcp-server/connection),
  [tools](https://www.mercadopago.com.br/developers/pt/docs/mcp-server/tools)). Ajuda no desenvolvimento; não é
  dependência de runtime.
- OpenAPI oficial: <https://github.com/mercadopago/openapi>.
- [Migração do QR dinâmico para Orders](https://www.mercadopago.com.br/developers/pt/docs/qr-code/migrate-dynamic-qr-model-to-orders).

Para gerar a collection completa: no Postman, **Import > Link**, cole
`https://raw.githubusercontent.com/mercadopago/openapi/master/spec3.yaml` e importe como **Postman Collection**.

O fluxo de QR já vem pronto em [`postman/`](postman/): importe a
[collection](postman/Mercado-Pago-Orders.postman_collection.json) e o
[environment modelo](postman/Mercado-Pago-Sandbox.postman_environment.json), preencha `accessToken` e
`externalPosId` só no valor atual e rode criar, consultar e cancelar, nessa ordem.

### Base da integração

| Item | Valor |
|---|---|
| Revisão do OpenAPI | [`73bc0e4`](https://github.com/mercadopago/openapi/blob/73bc0e498b966591b9d27ef1222d1fdecdbf42d7/spec3.yaml), de 04/08/2026, consultada em 26/12/2026 |
| Produto | QR Code presencial, API de Orders (`type: "qr"`, modo `dynamic`) |
| País | Brasil (MLB), BRL |
| Resultado do sandbox | Local, 26/12/2026: order `ORDTST01MAST9RNQZE21YES3MSX67CAC` de R$ 10,00 paga pelo comprador de teste (`processed`/`accredited`); a reconciliação levou a cobrança a `PAID` e publicou `payment.confirmed`. Com OS, Billing e Execution e um túnel até o webhook, a order `ORDTST01MAT3N2BQPVPR27029Q3MWK8P` de R$ 12,00 foi confirmada pela notificação assinada cerca de 5 s após o pagamento, e a OS passou a `CONFIRMED`. **Pendente**: homolog (15SOAT-JVGG/oficina-app#117) |

Nessa revisão o OpenAPI descreve `/v1/orders` só para pagamento online: não traz `type: "qr"`, `config.qr`,
`type_response.qr_data` nem `currency`. O contrato de QR seguiu a
[referência do produto](https://www.mercadopago.com.br/developers/pt/reference/in-person-payments/qr-code/orders/create-order/post).

## Build e qualidade

```shell
./mvnw test                 # unitários e testes de arquitetura (*Test)
./mvnw verify               # gate completo: + *IT com Postgres real (Docker), Spotless, Checkstyle, PMD, SpotBugs, JaCoCo ≥ 85%
```

Relatório de cobertura em `target/jacoco-report/index.html`. O CI
([`.github/workflows/ci.yml`](.github/workflows/ci.yml)) roda Gitleaks, Semgrep, `verify` e
SonarCloud com quality gate bloqueante em todo PR e a cada push na `main`. A cobertura publicada está em
[sonarcloud.io](https://sonarcloud.io/component_measures?id=15SOAT-JVGG_oficina-billing&metric=coverage).

## Papel na Saga

A Saga é [coreografada](https://github.com/15SOAT-JVGG/oficina-app#saga-coreografada): não há orquestrador, e o Billing
reage a fatos dos outros serviços.

| Consome | Publica |
|---|---|
| `work-order.opened` | `estimate.created` ou `estimate.creation-failed` |
| `parts.reserved` | `estimate.sent-to-customer` |
| `parts.reservation-failed` | `estimate.cancelled` (compensação) |
| decisão do cliente ou prazo vencido | `estimate.approved`, `estimate.rejected` ou `estimate.expired` |
| `execution.completed` | `billing.charge-issued` e depois `payment.confirmed` ou `payment.declined` |

## Observabilidade

Logs JSON, métricas em `:9000/q/metrics` e tracing OpenTelemetry. Cada mensagem consumida abre um span filho do
`traceparent` recebido, com `saga.id`, `work_order.id` e `event.type`, e o evento publicado leva esse contexto adiante.
O tracing fica desligado localmente (`OTEL_SDK_DISABLED=true`) e ligado nos manifestos.

# Deploy em EKS

`k8s/base` contém somente os recursos do Billing; `k8s/overlays/homolog` e
`k8s/overlays/production` selecionam os namespaces existentes. O workflow `Deploy oficina-billing`
roda `./mvnw verify`, publica uma imagem no ECR com o SHA completo do commit, aplica somente o
Deployment/Services/HPA do Billing, aguarda readiness e publica `billing-upstream.json` somente
quando o NLB tem listener e target saudável. Depois chama a reconciliação do API Gateway e valida
`GET /admin/services` com um token ADMIN emitido pelo OS. O rollback manual recebe um SHA que já
existe no ECR; não reconstrói uma imagem antiga.

Cada GitHub Environment (`homolog` e `production`) precisa ter `KUBE_CONFIG_B64` e
`JWT_PUBLIC_KEY_B64` do OS. Para homolog, use os secrets
`HOMOLOG_AWS_ACCESS_KEY_ID`, `HOMOLOG_AWS_SECRET_ACCESS_KEY` e `HOMOLOG_AWS_SESSION_TOKEN`; para
production, `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` e `AWS_SESSION_TOKEN`. Cadastre-os no
Environment deste repositório, sem ampliar o escopo dos secrets da Organization. O workflow carrega
`POSTGRES_HOST`, `POSTGRES_PORT`, `POSTGRES_DB` e `POSTGRES_USERNAME` do contrato não sensível
`s3://$TF_STATE_BUCKET/oficina/config/v1/<ambiente>/billing-database.json`, publicado após o apply do
`oficina-infra-db`. Configure `BILLING_DB_PASSWORD` como secret e use o mesmo valor em `oficina-infra-db`;
`POSTGRES_PASSWORD` é aceito como fallback temporário. Configure também as variables
`APP_EVENTS_AWS_SQS_QUEUE_URL`, `APP_EVENTS_AWS_SNS_TOPIC_ARN` e `APP_PAYMENT_SQS_QUEUE_URL`, e a secret
`ESTIMATE_DECISION_TOKEN_SECRET`. Para cobrar, configure a variable `MERCADO_PAGO_EXTERNAL_POS_ID` e as secrets
`MERCADO_PAGO_ACCESS_TOKEN` e `MERCADO_PAGO_WEBHOOK_SECRET`. `JWT_ISSUER` deve ser o mesmo usado pelo
OS e pela Lambda; `ESTIMATE_DECISION_BASE_URL` deve ser o endpoint público do Gateway para o
link assinado de decisão. `TF_STATE_BUCKET` e `AWS_REGION` são variables compartilhadas. SMTP é opcional
com `SMTP_MOCK=true`; para envio real configure `SMTP_HOST`, `SMTP_FROM` e os secrets
`SMTP_USERNAME`/`SMTP_PASSWORD`.

O deploy precisa de `s3:GetObject` no contrato do ambiente e falha antes de aplicar manifests se ele
estiver ausente ou pertencer a outro ambiente. O Flyway já cria o schema `oficina_billing` e suas
tabelas na inicialização; não foi necessária uma migration nova para trocar de endpoint, database ou
credencial. Em local, o Compose continua configurando o Postgres e executa as migrations existentes
sem acesso AWS.

O endereço e credenciais apontam para o banco dedicado do Billing. O contrato depende do provisionamento
e apply da issue #9; conectividade do cluster e recursos de eventos ainda dependem das issues #51/#52.
Este workflow prepara o caminho, mas não provisiona nem aplica AWS.
