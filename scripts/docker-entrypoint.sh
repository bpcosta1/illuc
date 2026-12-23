#!/usr/bin/env sh
set -eu

SECRETS_DIR="${ILLUC_SECRETS_DIR:-/run/illuc-secrets}"
DB_PASSWORD_FILE="$SECRETS_DIR/db_password"
INSTANCE_PASSWORD_FILE="$SECRETS_DIR/instance_password"

write_secret_atomic() {
  target="$1"
  value="$2"
  trailing_newline="$3"

  tmp=$(mktemp "$SECRETS_DIR/.tmp.XXXXXX")
  chmod 600 "$tmp"
  if [ "$trailing_newline" = "yes" ]; then
    printf '%s\n' "$value" > "$tmp"
  else
    printf '%s' "$value" > "$tmp"
  fi
  mv -f "$tmp" "$target"
}

if [ "${1:-}" = "init" ]; then
  umask 077

  if [ ! -d "$SECRETS_DIR" ] || [ ! -w "$SECRETS_DIR" ]; then
    printf 'illuc-init: secrets directory %s is missing or not writable.\n' "$SECRETS_DIR" >&2
    exit 1
  fi

  if [ -n "${DB_PASSWORD:-}" ]; then
    write_secret_atomic "$DB_PASSWORD_FILE" "$DB_PASSWORD" "no"
  elif [ ! -s "$DB_PASSWORD_FILE" ]; then
    db_pw=$(openssl rand -hex 24 | tr -d '\r\n')
    write_secret_atomic "$DB_PASSWORD_FILE" "$db_pw" "no"
    printf 'illuc-init: generated unique database password in %s.\n' "$DB_PASSWORD_FILE"
  fi

  if [ -z "${ILLUC_PASSWORD:-}" ] && [ ! -s "$INSTANCE_PASSWORD_FILE" ]; then
    instance_pw=$(openssl rand -base64 24 | tr '+/' '-_' | tr -d '=\r\n')
    write_secret_atomic "$INSTANCE_PASSWORD_FILE" "$instance_pw" "yes"
    printf 'illuc-init: generated unique initial instance password in %s.\n' "$INSTANCE_PASSWORD_FILE"
    printf 'illuc-init: retrieve it with: docker compose exec app cat %s\n' "$INSTANCE_PASSWORD_FILE"
  fi

  exit 0
fi

if [ -z "${ILLUC_UPDATE_REPOSITORY:-}" ] && [ -n "${ILLUC_DEFAULT_UPDATE_REPOSITORY:-}" ]; then
  ILLUC_UPDATE_REPOSITORY="$ILLUC_DEFAULT_UPDATE_REPOSITORY"
  export ILLUC_UPDATE_REPOSITORY
fi

if [ -z "${DB_PASSWORD:-}" ] && [ -s "$DB_PASSWORD_FILE" ]; then
  DB_PASSWORD=$(tr -d '\r\n' < "$DB_PASSWORD_FILE")
  export DB_PASSWORD
fi

if [ -z "${ILLUC_PASSWORD:-}" ]; then
  if [ -s "$INSTANCE_PASSWORD_FILE" ]; then
    ILLUC_PASSWORD=$(tr -d '\r\n' < "$INSTANCE_PASSWORD_FILE")
    export ILLUC_PASSWORD
    printf 'illuc: using generated instance password (retrieve with: docker compose exec app cat %s)\n' "$INSTANCE_PASSWORD_FILE"
  else
    printf 'illuc: ILLUC_PASSWORD is not set and %s does not exist. Start with docker compose up -d or set ILLUC_PASSWORD.\n' "$INSTANCE_PASSWORD_FILE" >&2
    exit 1
  fi
fi

exec /app/bin/illuc "$@"
