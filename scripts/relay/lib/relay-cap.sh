# shellcheck shell=bash
# Sourced by the scripts that call the relay's admin routes. `relay_admin_cap` prints the admin secret for
# its caller to capture; on failure it prints nothing, says why on stderr and returns 1.
#
# LOGS_ADMIN_CAP wins when set. Otherwise the secret is read from the relay box's .env over SSH. The box is
# found by its domain name, never an IP or an ~/.ssh/config alias, so a server move does not break this.
# Another server: DT_RELAY_SSH=user@host (or an alias).

RELAY_SSH_DEFAULT="bitnami@brennan.games"
RELAY_SSH_KEY="$HOME/.ssh/claude-lightsail"
RELAY_ENV_FILE="/home/bitnami/server/dp-relay/.env"

relay_admin_cap() {
  if [ -n "${LOGS_ADMIN_CAP:-}" ]; then
    printf '%s' "$LOGS_ADMIN_CAP"
    return 0
  fi

  local host="${DT_RELAY_SSH:-$RELAY_SSH_DEFAULT}" errors cap reason code=0
  errors="$(mktemp)" || return 1
  # Only SSH's stderr is ever shown: its stdout is the secret.
  cap="$(ssh -n -o BatchMode=yes -o ConnectTimeout=15 -o IdentitiesOnly=yes -i "$RELAY_SSH_KEY" "$host" \
    "grep -E '^LOGS_ADMIN_CAP=' $RELAY_ENV_FILE | head -1 | cut -d= -f2-" 2>"$errors")" || code=$?
  reason="$(cat "$errors")"
  rm -f "$errors"

  if [ "$code" -ne 0 ]; then
    echo "error: could not read LOGS_ADMIN_CAP: ssh $host failed (exit $code): ${reason:-no reason given}" >&2
    return 1
  fi
  cap="$(printf '%s' "$cap" | tr -d "\r\"'")"
  if [ -z "$cap" ]; then
    echo "error: connected to $host, but found no LOGS_ADMIN_CAP in $RELAY_ENV_FILE${reason:+: $reason}" >&2
    return 1
  fi
  printf '%s' "$cap"
}
