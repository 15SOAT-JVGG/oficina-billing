#!/usr/bin/env bash
set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
tmp_dir="$(mktemp -d)"
trap 'rm -rf "$tmp_dir"' EXIT
mkdir -p "$tmp_dir/bin"

cat > "$tmp_dir/bin/aws" <<'MOCK_AWS'
#!/usr/bin/env bash
set -euo pipefail
[[ "${1:-}" == s3 && "${2:-}" == cp ]] || exit 2
[[ "${3:-}" == "s3://test-bucket/oficina/config/v1/${NAMESPACE}/billing-database.json" ]] || exit 3
cp "$BILLING_CONTRACT_FIXTURE" "${4:?missing destination}"
MOCK_AWS
chmod +x "$tmp_dir/bin/aws"

export PATH="$tmp_dir/bin:$PATH"
export BILLING_CONTRACT_FIXTURE="$script_dir/test-fixtures/billing-database.json"
export NAMESPACE=homolog
export TF_STATE_BUCKET=test-bucket
export AWS_REGION=us-east-1
export GITHUB_ENV="$tmp_dir/github.env"

bash "$script_dir/load-database-contract.sh"
grep -qx 'POSTGRES_HOST=billing.example.invalid' "$GITHUB_ENV"
grep -qx 'POSTGRES_PORT=5432' "$GITHUB_ENV"
grep -qx 'POSTGRES_DB=oficina_billing' "$GITHUB_ENV"
grep -qx 'POSTGRES_USERNAME=billing_admin' "$GITHUB_ENV"
! grep -q 'PASSWORD' "$GITHUB_ENV"

export NAMESPACE=production
export GITHUB_ENV="$tmp_dir/invalid.env"
if bash "$script_dir/load-database-contract.sh" >/dev/null 2>&1; then
  echo 'A contract from another environment was accepted.' >&2
  exit 1
fi
[[ ! -s "$GITHUB_ENV" ]]

echo 'Billing database contract checks passed.'
