#!/bin/sh
# Builds and starts a separate, throwaway installation, runs the browser tests against it and
# removes it again. Arguments are passed on to Playwright.
set -eu

root=$(cd "$(dirname "$0")/.." && pwd)
workspace=$(mktemp -d)
settings=$workspace/settings
compose() {
  docker compose --project-directory "$root" --file "$root/docker-compose.yml" \
    --project-name iam-e2e --env-file "$settings" "$@"
}
finish() {
  status=$?
  if [ "$status" -ne 0 ]; then compose logs --no-color --tail 80 backend || true; fi
  compose down --volumes --timeout 5 > /dev/null 2>&1 || true
  rm -rf "$workspace"
  exit "$status"
}
trap finish EXIT
trap 'exit 130' INT TERM

"$root/scripts/setup.sh" "$settings" > /dev/null
# Every test comes from the same address, so only the limits per address are raised.
cat >> "$settings" <<SETTINGS
IAM_PUBLIC_URL=http://localhost:8090
IAM_PORT=8090
IAM_MAIL_UI_PORT=8091
IAM_LOGINS_PER_ADDRESS=1000
IAM_RECOVERIES_PER_ADDRESS=1000
SETTINGS

if [ "${E2E_SKIP_BUILD:-}" = "" ]; then compose build; fi
compose up --detach --wait --no-build
[ -d "$root/examples/demo-client/node_modules" ] ||
  npm --prefix "$root/examples/demo-client" ci --no-audit --no-fund

cd "$root/frontend"
E2E_URL=http://localhost:8090 E2E_MAIL=http://localhost:8091 npx playwright test "$@"
