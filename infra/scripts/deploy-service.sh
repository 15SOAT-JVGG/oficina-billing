#!/usr/bin/env bash
set -euo pipefail

: "${NAMESPACE:?}" "${ECR_REPOSITORY_URL:?}" "${IMAGE_TAG:?}" "${JWT_PUBLIC_KEY_B64:?}"
service=oficina-billing
config_file="$(mktemp)"
secret_file="$(mktemp)"
jwt_file="$(mktemp)"
trap 'rm -f "$config_file" "$secret_file" "$jwt_file"' EXIT
umask 077

write_config() { printf '%s=%s\n' "$1" "$2" >> "$config_file"; }
write_secret() { printf '%s=%s\n' "$1" "$2" >> "$secret_file"; }

for key in AWS_REGION POSTGRES_HOST POSTGRES_PORT POSTGRES_DB JWT_ISSUER ESTIMATE_DECISION_BASE_URL \
  APP_EVENTS_AWS_SQS_QUEUE_URL APP_EVENTS_AWS_SNS_TOPIC_ARN APP_PAYMENT_SQS_QUEUE_URL \
  SMTP_FROM SMTP_HOST SMTP_PORT SMTP_SSL SMTP_MOCK MERCADO_PAGO_EXTERNAL_POS_ID; do
  write_config "$key" "${!key:-}"
done
# As filas e o tópico ficam na mesma região do cluster; sem isto o serviço procura em us-east-1.
write_config APP_EVENTS_AWS_REGION "$AWS_REGION"
write_config MERCADO_PAGO_ORDER_EXPIRATION "${MERCADO_PAGO_ORDER_EXPIRATION:-PT168H}"
write_config POSTGRES_SSLMODE require
write_config POSTGRES_TRUST_ALL true
write_config JWT_PUBLIC_KEY_LOCATION file:/etc/jwt/publicKey.pem
write_config QUARKUS_MANAGEMENT_ENABLED true
write_config QUARKUS_MANAGEMENT_HOST 0.0.0.0
write_config QUARKUS_MANAGEMENT_PORT 9000
write_config QUARKUS_MANAGEMENT_ROOT_PATH /q
write_config OTEL_SDK_DISABLED false
write_config OTEL_EXPORTER_OTLP_ENDPOINT http://alloy.observability.svc.cluster.local:4317
write_config SWAGGER_UI_ENABLED true

for key in POSTGRES_USERNAME POSTGRES_PASSWORD ESTIMATE_DECISION_TOKEN_SECRET SMTP_USERNAME SMTP_PASSWORD \
  MERCADO_PAGO_ACCESS_TOKEN MERCADO_PAGO_WEBHOOK_SECRET; do
  write_secret "$key" "${!key:-}"
done

[[ -n "${POSTGRES_HOST:-}" && -n "${POSTGRES_USERNAME:-}" && -n "${POSTGRES_PASSWORD:-}" ]] || {
  echo 'Billing database host and credentials must be configured in the GitHub Environment.' >&2
  exit 1
}
for key in ESTIMATE_DECISION_TOKEN_SECRET APP_EVENTS_AWS_SQS_QUEUE_URL \
  APP_EVENTS_AWS_SNS_TOPIC_ARN APP_PAYMENT_SQS_QUEUE_URL; do
  [[ -n "${!key:-}" ]] || {
    echo "$key must be configured in the GitHub Environment before deploying Billing." >&2
    exit 1
  }
done
# Sem elas o serviço sobe, mas a cobrança fica pendente e o webhook recusa tudo.
for key in MERCADO_PAGO_EXTERNAL_POS_ID MERCADO_PAGO_ACCESS_TOKEN MERCADO_PAGO_WEBHOOK_SECRET; do
  [[ -n "${!key:-}" ]] || echo "::warning::$key is not configured; Mercado Pago charges will remain pending." >&2
done
if [[ "${SMTP_MOCK:-true}" == false ]]; then
  [[ -n "${SMTP_HOST:-}" && -n "${SMTP_FROM:-}" ]] || {
    echo 'SMTP_HOST and SMTP_FROM are required when SMTP_MOCK=false.' >&2
    exit 1
  }
fi
[[ -n "${JWT_ISSUER:-}" ]] || {
  echo 'JWT_ISSUER must match the OS and authentication Lambda environments.' >&2
  exit 1
}
[[ -n "${ESTIMATE_DECISION_BASE_URL:-}" ]] || {
  echo 'ESTIMATE_DECISION_BASE_URL must use the public API Gateway URL for customer links.' >&2
  exit 1
}
printf '%s' "$JWT_PUBLIC_KEY_B64" | base64 --decode > "$jwt_file"
grep -q 'BEGIN PUBLIC KEY' "$jwt_file" || { echo 'JWT_PUBLIC_KEY_B64 is not a PEM public key.' >&2; exit 1; }

kubectl create configmap "$service-config" --namespace "$NAMESPACE" --from-env-file="$config_file" \
  --dry-run=client -o yaml | kubectl apply -f -
kubectl create secret generic "$service-env" --namespace "$NAMESPACE" --from-env-file="$secret_file" \
  --dry-run=client -o yaml | kubectl apply -f -
kubectl create secret generic "$service-jwt" --namespace "$NAMESPACE" --from-file=publicKey.pem="$jwt_file" \
  --dry-run=client -o yaml | kubectl apply -f -

overlay="$GITHUB_WORKSPACE/k8s/overlays/$NAMESPACE"
cd "$overlay"
deployed_image="$(kubectl get deployment "$service" --namespace "$NAMESPACE" \
  -o jsonpath='{.spec.template.spec.containers[0].image}' 2>/dev/null || true)"
kustomize edit set image "$service=$ECR_REPOSITORY_URL:$IMAGE_TAG"
kubectl apply -k .
if [[ "$deployed_image" == "$ECR_REPOSITORY_URL:$IMAGE_TAG" ]]; then
  kubectl rollout restart "deployment/$service" --namespace "$NAMESPACE"
fi
kubectl rollout status "deployment/$service" --namespace "$NAMESPACE" --timeout=10m
hostname="$(kubectl get service "$service-gateway" --namespace "$NAMESPACE" \
  -o jsonpath='{.status.loadBalancer.ingress[0].hostname}')"
[[ -n "$hostname" ]] || { echo 'Internal NLB has no hostname after the service rollout.' >&2; exit 1; }
printf 'url=http://%s\n' "$hostname" >> "$GITHUB_OUTPUT"
