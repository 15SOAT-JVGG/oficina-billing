#!/usr/bin/env bash
set -euo pipefail

: "${NAMESPACE:?}" "${TF_STATE_BUCKET:?}" "${AWS_REGION:?}" "${GITHUB_ENV:?}"

contract_file="$(mktemp)"
trap 'rm -f "$contract_file"' EXIT

aws s3 cp \
  "s3://${TF_STATE_BUCKET}/oficina/config/v1/${NAMESPACE}/billing-database.json" \
  "$contract_file" \
  --region "$AWS_REGION" \
  --only-show-errors

jq -e --arg environment "$NAMESPACE" '
  .contract_version == 1 and
  .environment == $environment and
  (.postgres | type == "object") and
  (.postgres.host | type == "string" and length > 0) and
  (.postgres.port | type == "number" and floor == . and . >= 1 and . <= 65535) and
  (.postgres.database | type == "string" and length > 0) and
  (.postgres.username | type == "string" and length > 0)
' "$contract_file" >/dev/null || {
  echo "Billing PostgreSQL contract is invalid for environment ${NAMESPACE}." >&2
  exit 1
}

host="$(jq -er '.postgres.host' "$contract_file")"
port="$(jq -er '.postgres.port' "$contract_file")"
database="$(jq -er '.postgres.database' "$contract_file")"
username="$(jq -er '.postgres.username' "$contract_file")"

[[ "$host" =~ ^[A-Za-z0-9.-]+$ ]] || { echo 'Billing PostgreSQL host has an invalid format.' >&2; exit 1; }
[[ "$database" =~ ^[A-Za-z][A-Za-z0-9_]*$ ]] || { echo 'Billing PostgreSQL database has an invalid format.' >&2; exit 1; }
[[ "$username" =~ ^[A-Za-z][A-Za-z0-9_]*$ ]] || { echo 'Billing PostgreSQL username has an invalid format.' >&2; exit 1; }

{
  printf 'POSTGRES_HOST=%s\n' "$host"
  printf 'POSTGRES_PORT=%s\n' "$port"
  printf 'POSTGRES_DB=%s\n' "$database"
  printf 'POSTGRES_USERNAME=%s\n' "$username"
} >> "$GITHUB_ENV"

echo "Loaded Billing PostgreSQL settings for ${NAMESPACE}."
