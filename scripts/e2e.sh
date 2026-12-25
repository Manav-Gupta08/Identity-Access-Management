#!/bin/sh
# Builds the platform, starts a throwaway installation, runs the browser tests against it and
# removes it again. Arguments are passed on to Playwright. E2E_SKIP_BUILD=1 uses the last build.
set -eu

cd "$(dirname "$0")/.."
. scripts/common.sh
workspace=$(mktemp -d)
platform=
finish() {
  status=$?
  trap - EXIT
  if [ "$status" -ne 0 ]; then tail -n 60 "$workspace/platform.log" 2> /dev/null || true; fi
  if [ -n "$platform" ]; then kill "$platform" && wait "$platform" || true; fi
  ./scripts/services.sh stop "$workspace/services"
  rm -rf "$workspace"
  exit "$status"
}
trap finish EXIT
trap 'exit 130' INT TERM

if [ -z "${E2E_SKIP_BUILD:-}" ]; then ./scripts/build.sh; fi
npm --prefix examples/demo-client ci --no-audit --no-fund --loglevel=error

# Every test comes from the same address, so only the limits per address are raised.
export IAM_PUBLIC_URL=http://localhost:8090 PORT=8090 MANAGEMENT_PORT=9190
export IAM_LOGINS_PER_ADDRESS=1000 IAM_RECOVERIES_PER_ADDRESS=1000
./scripts/setup.sh "$workspace/settings" > /dev/null
load_settings "$workspace/settings"
use_local_services 5460
THROWAWAY=1 ./scripts/services.sh start "$workspace/services" postgres redis mail

# shellcheck disable=SC2086 # several options
java $JAVA_SMALL -jar backend/target/iam.jar > "$workspace/platform.log" 2>&1 &
platform=$!
until curl --silent --fail --output /dev/null "http://localhost:$MANAGEMENT_PORT/actuator/health/readiness"; do
  kill -0 $platform 2> /dev/null || { echo "The platform did not start" >&2; exit 1; }
  sleep 0.5
done

export E2E_URL="$IAM_PUBLIC_URL" E2E_MAIL="http://localhost:$IAM_MAIL_UI_PORT"
export PGHOST=127.0.0.1 PGPORT="$IAM_DB_PORT" PGUSER=postgres PGPASSWORD="$IAM_DB_SUPERUSER_PASSWORD" PGDATABASE=iam
(cd frontend && npx playwright test "$@")
