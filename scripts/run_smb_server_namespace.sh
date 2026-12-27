#!/usr/bin/env bash
# Invoked only in a disposable hosted-runner PID/network namespace.
set -euo pipefail
umask 077
test "$#" -eq 5
base=$1
account=$2
java=$3
cp=$4
host_net=$5
stage=namespace_arguments
trap 'printf "SMB_SERVER_STAGE failed_%s\n" "$stage"' ERR
[[ "$base" =~ ^/tmp/filerion-smb-server-[A-Za-z0-9_]+$ ]]
[[ "$account" =~ ^[a-z_][a-z0-9_-]{0,31}$ ]]
stage=namespace_account
test "$(id -u)" = 0
test "$account" != root
test "$(id -u "$account")" != 0
stage=namespace_pid
test "$$" = 1
test "$(cat /proc/1/comm)" = bash
stage=namespace_network
test "$(readlink /proc/self/ns/net)" != "$host_net"
# Only loopback exists. No network interfaces or default route are added.
stage=namespace_interfaces
test "$(ip -o link show | wc -l)" -eq 1
ip link set lo up
test -z "$(ip route show)"
echo "SMB_SERVER_STAGE namespace_entered"
stage=private_passdb
serverdir="$base/server"
test -d "$serverdir" && test ! -L "$serverdir"
server=""
cleanup() {
  if [[ -n "$server" ]]; then
    kill "$server" 2>/dev/null || true
    wait "$server" 2>/dev/null || true
  fi
  rm -rf -- "$serverdir"
}
trap cleanup EXIT
IFS= read -r password
[[ "$password" =~ ^[0-9a-f]{48}$ ]]
# Private Samba-only passdb; never set a Unix password.
printf '%s\n%s\n' "$password" "$password" |
  smbpasswd -c "$serverdir/smb.conf" -s -a "$account" >/dev/null
testparm -s "$serverdir/smb.conf" >/dev/null 2>&1
echo "SMB_SERVER_STAGE private_passdb"
stage=listener
setsid smbd --foreground --no-process-group --configfile="$serverdir/smb.conf" \
  >"$serverdir/daemon.log" 2>&1 &
server=$!
for attempt in {1..40}; do
  kill -0 "$server"
  if ss -H -ltn 'sport = :1445' | grep -q '127\.0\.0\.1:1445'; then break; fi
  sleep 0.1
done
test "$(ss -H -ltn 'sport = :1445' | wc -l)" -eq 1
ss -H -ltn 'sport = :1445' | grep -q '127\.0\.0\.1:1445'
echo "SMB_SERVER_STAGE isolated_listener"
stage=java
# Run the candidate JARs without elevated privileges or runner secrets.
printf '%s\n' "$password" |
  runuser -u "$account" -- env -i PATH=/usr/bin:/bin HOME="$base" \
    "$java" -cp "$cp" SmbServerFixtureProbe "$account"
unset password
