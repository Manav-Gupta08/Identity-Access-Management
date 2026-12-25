#!/bin/sh
# Runs private instances of the services the platform needs, reachable only from this machine and
# independent of any PostgreSQL or Redis already installed as a service.
#
# usage: services.sh start DIRECTORY SERVICE...   SERVICE is postgres, redis or mail
#        services.sh stop DIRECTORY
#
# Data, logs and process ids live in DIRECTORY. Ports and passwords come from the environment.
# With THROWAWAY=1, PostgreSQL trades durability for speed, which only suits data nobody will miss.
set -eu

root=$(cd "$(dirname "$0")/.." && pwd)
action=${1:?start or stop}
directory=${2:?directory}
shift 2

fail() { echo "$1" >&2; exit 1; }

# Debian and Homebrew keep some versions of these programs off the PATH.
for candidate in /usr/lib/postgresql/*/bin /opt/homebrew/opt/postgresql@*/bin /usr/local/opt/postgresql@*/bin; do
  if [ -x "$candidate/initdb" ]; then PATH=$PATH:$candidate; fi
done

start_postgres() {
  command -v initdb > /dev/null || fail "PostgreSQL 16 or newer is required"
  data=$directory/postgres
  export PGHOST=127.0.0.1 PGPORT="${IAM_DB_PORT:?}" PGUSER=postgres PGPASSWORD="${IAM_DB_SUPERUSER_PASSWORD:?}"
  if [ ! -d "$data" ]; then
    printf '%s\n' "$PGPASSWORD" > "$directory/password"
    initdb --pgdata "$data" --username postgres --pwfile "$directory/password" --auth scram-sha-256 \
      --encoding UTF8 --locale C --locale-provider icu --icu-locale und > "$directory/initdb.log" 2>&1 ||
      fail "Could not create the database; see $directory/initdb.log"
    rm "$directory/password"
  elif pg_ctl status --pgdata "$data" > /dev/null; then
    return
  fi
  options="-p $PGPORT -c listen_addresses=127.0.0.1 -c unix_socket_directories= -c shared_buffers=32MB -c max_connections=60"
  if [ "${THROWAWAY:-}" = 1 ]; then
    options="$options -c fsync=off -c full_page_writes=off -c synchronous_commit=off"
  fi
  pg_ctl start --wait --pgdata "$data" --log "$directory/postgres.log" --options "$options" > /dev/null ||
    fail "PostgreSQL did not start; see $directory/postgres.log"
  if ! psql --dbname iam --command '' > /dev/null 2>&1; then
    createdb iam
    psql --quiet --dbname iam --file "$root/infrastructure/roles.sql"
  fi
}

start_redis() {
  command -v redis-server > /dev/null || fail "Redis 7 or newer is required"
  if running redis; then return; fi
  if [ -n "$(redis-cli -h 127.0.0.1 -p "${IAM_REDIS_PORT:?}" ping 2> /dev/null)" ]; then
    fail "Port $IAM_REDIS_PORT is already used by another Redis"
  fi
  # Read from standard input, which keeps the password out of the process list. Memory must not be
  # reclaimed by eviction: losing a counter early would lift a limit.
  redis-server - > /dev/null <<SETTINGS
bind 127.0.0.1
port $IAM_REDIS_PORT
requirepass "${IAM_REDIS_PASSWORD:?}"
save ""
appendonly no
maxmemory 64mb
maxmemory-policy noeviction
daemonize yes
dir "$directory"
pidfile "$directory/redis.pid"
logfile "$directory/redis.log"
SETTINGS
  # It detaches before it listens.
  tries=0
  until REDISCLI_AUTH=$IAM_REDIS_PASSWORD redis-cli -h 127.0.0.1 -p "$IAM_REDIS_PORT" ping > /dev/null 2>&1; do
    tries=$((tries + 1))
    [ $tries -lt 50 ] || fail "Redis did not start; see $directory/redis.log"
    sleep 0.1
  done
}

start_mail() {
  command -v mailpit > /dev/null || fail "Mailpit is required to receive the platform's mail"
  if running mail; then return; fi
  nohup mailpit --smtp "127.0.0.1:${IAM_SMTP_PORT:?}" --listen "127.0.0.1:${IAM_MAIL_UI_PORT:?}" \
    --disable-version-check --quiet > "$directory/mail.log" 2>&1 < /dev/null &
  echo $! > "$directory/mail.pid"
}

running() {
  pid=$(cat "$directory/$1.pid" 2> /dev/null) && kill -0 "$pid" 2> /dev/null
}

case $action in
  start)
    umask 077
    mkdir -p "$directory"
    directory=$(cd "$directory" && pwd)
    for service in "$@"; do "start_$service"; done
    ;;
  stop)
    [ -d "$directory" ] || exit 0
    directory=$(cd "$directory" && pwd)
    if [ -d "$directory/postgres" ]; then
      pg_ctl stop --mode fast --pgdata "$directory/postgres" > /dev/null 2>&1 || true
    fi
    for service in redis mail; do
      if running $service; then
        kill "$(cat "$directory/$service.pid")"
        # Redis removes this file itself as it exits, so look at it anew each time.
        while running $service; do sleep 0.1; done
      fi
      rm -f "$directory/$service.pid"
    done
    ;;
  *) fail "Unknown action: $action" ;;
esac
