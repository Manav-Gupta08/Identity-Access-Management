#!/bin/sh
# Runs the backend from its sources on port 8081, with services and data of its own. The console
# comes from Vite in a second terminal; the script prints the command.
# usage: dev.sh          start
#        dev.sh --reset  remove the development data and stop
set -eu

cd "$(dirname "$0")/.."
. scripts/common.sh
example=.env.example
data=.local/development
if [ "${1:-}" = --reset ]; then
  ./scripts/services.sh stop $data
  rm -rf $data
  exit 0
fi

# The browser talks to Vite, so that is the public address.
export IAM_PUBLIC_URL=http://localhost:5173 PORT=8081 MANAGEMENT_PORT=9091 LOG_FORMAT=
./scripts/setup.sh
load_settings "${example%.example}"
use_local_services 5450

trap './scripts/services.sh stop $data' EXIT
./scripts/services.sh start $data postgres redis mail

echo "Console, in a second terminal:  cd frontend && npm install && npm run dev"
echo "Then open http://localhost:5173. Mail arrives at http://localhost:$IAM_MAIL_UI_PORT."
echo "Stop with Ctrl+C."
run_until_stopped mvn --quiet --file backend/pom.xml spring-boot:run -Dspring-boot.run.jvmArguments="$JAVA_SMALL"
