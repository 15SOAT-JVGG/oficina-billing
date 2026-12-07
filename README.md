# oficina-billing

Serviço de **Billing** da oficina mecânica (FIAP 16SOAT — Tech Challenge, Fase 4,
[spec #106](https://github.com/15SOAT-JVGG/oficina-app/issues/106)). Detém o **catálogo de
serviços e peças com preço**, extraído do monólito [`oficina-app`](https://github.com/15SOAT-JVGG/oficina-app)
([issue #107](https://github.com/15SOAT-JVGG/oficina-app/issues/107)), e o orçamento inicial com
snapshot dos itens solicitados ([issue #109](https://github.com/15SOAT-JVGG/oficina-app/issues/109)).
Os eventos de integração da #109 ainda são provisórios até validação conjunta com o OS. Decisão do
cliente, validade e cobrança (Mercado Pago) seguem pendentes. Saldo de estoque pertence ao Execution.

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

As rotas de estoque do monólito (`/admin/parts/low-stock`, `PATCH /admin/parts/{id}/stock`) não
existem aqui.

## Arquitetura

Hexagonal por bounded context (`catalog`, `estimate`, `shared`), domínio rico, um único modelo de erro
(`AppException` → `ApiErrorResponseDto`), Flyway dono do schema com Hibernate em `validate`.
Regras verificadas por ArchUnit e testes de contrato. Documentação em [`AGENTS.md`](AGENTS.md),
[`CONTEXT.md`](CONTEXT.md) e [`docs/`](docs/).

## Build e qualidade

```shell
./mvnw test                 # unitários e testes de arquitetura (*Test)
./mvnw verify               # gate completo: + *IT com Postgres real (Docker), Spotless, Checkstyle, PMD, SpotBugs, JaCoCo ≥ 85%
```

Relatório de cobertura em `target/jacoco-report/index.html`. O CI
([`.github/workflows/ci.yml`](.github/workflows/ci.yml)) roda Gitleaks, Semgrep, `verify` e
SonarCloud com quality gate bloqueante em todo PR.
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
Environment deste repositório, sem ampliar o escopo dos secrets da Organization. Billing também precisa das
variables `POSTGRES_HOST`, `POSTGRES_PORT`, `POSTGRES_DB`, `APP_EVENTS_AWS_SQS_QUEUE_URL`,
`APP_EVENTS_AWS_SNS_TOPIC_ARN` e `APP_PAYMENT_SQS_QUEUE_URL`; secrets `POSTGRES_USERNAME`,
`POSTGRES_PASSWORD` e `ESTIMATE_DECISION_TOKEN_SECRET`. `JWT_ISSUER` deve ser o mesmo usado pelo
OS e pela Lambda; `ESTIMATE_DECISION_BASE_URL` deve ser o endpoint público do Gateway para o
link assinado de decisão. `TF_STATE_BUCKET` e `AWS_REGION` são variables compartilhadas. SMTP é opcional
com `SMTP_MOCK=true`; para envio real configure `SMTP_HOST`, `SMTP_FROM` e os secrets
`SMTP_USERNAME`/`SMTP_PASSWORD`.

O endereço e credenciais do banco devem apontar apenas para o banco isolado do Billing. As
variables de banco/eventos dependem do provisionamento das issues #9 e #52; sem elas, o deploy
falha antes de aplicar os manifests. Este workflow prepara o caminho, mas não provisiona AWS.
