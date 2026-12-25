# shellcheck shell=sh
# Shared by the scripts that run the platform on this machine. Source it from the repository root.

# Exports the settings of a file. Values already in the environment win. The file is read line by
# line instead of being sourced, because values may contain spaces.
load_settings() {
  while IFS= read -r line || [ -n "$line" ]; do
    name=${line%%=*}
    case $line in
      IAM_*=* | PORT=*) if eval "[ -z \"\${$name+set}\" ]"; then export "${line?}"; fi ;;
    esac
  done < "$1"
}

# Points the platform at the services of scripts/services.sh. Their ports start at the given number,
# which leaves the usual ones to installations that may already use them.
use_local_services() {
  export IAM_DB_PORT="$1" IAM_REDIS_PORT="$(($1 + 1))" IAM_SMTP_PORT="$(($1 + 2))" IAM_MAIL_UI_PORT="$(($1 + 3))"
  export IAM_DB_URL="jdbc:postgresql://127.0.0.1:$IAM_DB_PORT/iam"
  export IAM_REDIS_URL="redis://:$IAM_REDIS_PASSWORD@127.0.0.1:$IAM_REDIS_PORT"
  export IAM_SMTP_HOST=127.0.0.1 SERVER_ADDRESS=127.0.0.1
  # Each connection is a process of its own; the default of 20 suits a server.
  export IAM_DB_POOL_SIZE="${IAM_DB_POOL_SIZE:-6}"
}

# Runs a command until it ends or this script is interrupted, and lets it shut down properly.
run_until_stopped() {
  "$@" &
  child=$!
  trap 'kill $child 2> /dev/null' INT TERM
  wait $child || true
  # An interruption ends the first wait early, while the command is still shutting down.
  wait $child 2> /dev/null || true
}

# Suits one person on one machine: a small heap and the collector with the least overhead.
# shellcheck disable=SC2034 # used by the scripts that source this file
JAVA_SMALL="-Xmx320m -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -XX:+ExitOnOutOfMemoryError"
