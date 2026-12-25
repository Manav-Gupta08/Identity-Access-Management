#!/bin/sh
# Runs the complete platform on this machine until it is interrupted: PostgreSQL, Redis, a mail
# catcher and the platform itself. Data is kept in .local between runs.
# usage: start.sh           builds first if nothing has been built yet
#        start.sh --build   builds again
#        start.sh --reset   removes the data and stops
set -eu

cd "$(dirname "$0")/.."
. scripts/common.sh
example=.env.example
data=.local/platform
if [ "${1:-}" = --reset ]; then
  ./scripts/services.sh stop $data
  rm -rf $data
  exit 0
fi

./scripts/setup.sh
load_settings "${example%.example}"
use_local_services 5440
if [ "${1:-}" = --build ] || [ ! -f backend/target/iam.jar ]; then ./scripts/build.sh; fi

trap './scripts/services.sh stop $data' EXIT
./scripts/services.sh start $data postgres redis mail

echo "Console  $IAM_PUBLIC_URL"
echo "Mail     http://localhost:$IAM_MAIL_UI_PORT"
echo "Stop with Ctrl+C."
# shellcheck disable=SC2086 # several options
LOG_FORMAT='' run_until_stopped java $JAVA_SMALL -jar backend/target/iam.jar
