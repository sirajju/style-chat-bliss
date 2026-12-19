#!/usr/bin/env bash
# Intended for the user systemd unit described in backend/README.md.
set -euo pipefail
umask 077
: "${BLISS_BACKUP_DEST:?Set the SCP destination in backup.env}"
: "${BLISS_BACKUP_RECIPIENT:?Set your GPG encryption key fingerprint}"
[[ $BLISS_BACKUP_DEST == *:* && $BLISS_BACKUP_DEST != -* ]] || { echo "Use host:/absolute/path as destination" >&2; exit 1; }
[[ $BLISS_BACKUP_RECIPIENT =~ ^[A-Fa-f0-9]{40,64}$ ]] || { echo "Use a full GPG fingerprint" >&2; exit 1; }
cd "${BLISS_HOME:-$HOME/bliss}"
[[ -f bliss.db && -x bliss ]] || { echo "Missing Bliss database or executable" >&2; exit 1; }
gpg --batch --list-keys "$BLISS_BACKUP_RECIPIENT" >/dev/null
exec 9>.backup.lock
flock -n 9 || exit 1
stage=$(mktemp -d .backup.XXXXXXXX)
restart=0
cleanup(){
  if (( restart )); then systemctl --user start bliss.service || echo "Bliss restart failed" >&2; fi
  rm -rf -- "$stage"
}
trap cleanup EXIT
trap 'exit 1' INT TERM HUP
systemctl --user is-active --quiet bliss.service || { echo "Bliss service is inactive" >&2; exit 1; }
restart=1
systemctl --user stop bliss.service
mkdir "$stage/snapshot"
shopt -s nullglob
files=(bliss bliss.db bliss.db-wal* bliss.db-shm*)
[[ ! -d media ]] || files+=(media)
[[ ! -f bliss-mail.json ]] || files+=(bliss-mail.json)
cp -a --reflink=auto -- "${files[@]}" "$stage/snapshot/"
systemctl --user start bliss.service
restart=0
name="bliss-$(date -u +%Y%m%dT%H%M%SZ).tar.gpg"
tar -C "$stage/snapshot" -cf - . | gpg --batch --trust-model always --encrypt --recipient "$BLISS_BACKUP_RECIPIENT" --output "$stage/$name"
scp -o BatchMode=yes -o StrictHostKeyChecking=yes -o ConnectTimeout=20 "$stage/$name" "${BLISS_BACKUP_DEST%/}/"
echo "Uploaded $name"
