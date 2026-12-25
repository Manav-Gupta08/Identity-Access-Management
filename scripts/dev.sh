#!/bin/sh
# Runs the backend from its sources on port 8081, with its own database, Redis and mail catcher.
# The console comes from Vite in a second terminal; the script prints the command.
# usage: dev.sh          start
#        dev.sh --reset  remove the development data and stop
set -eu

cd "$(dirname "$0")/.."
example=.env.example
settings=${example%.example}
./scripts/setup.sh > /dev/null

export IAM_MAIL_UI_PORT=8026
compose() {
  docker compose --project-name iam-dev --file docker-compose.yml --file infrastructure/development.yml "$@"
}
if [ "${1:-}" = "--reset" ]; then
  compose down --volumes
  exit 0
fi

compose up --detach --wait postgres redis mailpit

# Read line by line instead of sourced, because values may contain spaces.
while IFS= read -r line || [ -n "$line" ]; do
  case $line in IAM_*=*) export "$line" ;; esac
done < "$settings"

# The browser talks to Vite, so that is the public address.
export IAM_PUBLIC_URL=http://localhost:5173 IAM_COOKIES_SECURE=false PORT=8081 MANAGEMENT_PORT=9091
export IAM_DB_URL=jdbc:postgresql://localhost:5433/iam
export IAM_REDIS_URL="redis://:$IAM_REDIS_PASSWORD@localhost:6380"
export IAM_SMTP_HOST=localhost IAM_SMTP_PORT=1026
export LOG_FORMAT=

echo
echo "Console, in a second terminal:"
echo "  cd frontend && npm install && IAM_BACKEND_URL=http://localhost:8081 npm run dev"
echo "Then open http://localhost:5173. Mail arrives at http://localhost:8026."
echo
cd backend
exec mvn --quiet spring-boot:run
