#!/usr/bin/env bash
# Runs on the Bliss server itself (its GitHub Actions runner), from a checkout of development.
#   deploy-server.sh                       build + test web and server, back up, swap, check health, roll back on failure
#   deploy-server.sh apk <file> <version>  publish a signed APK to in-app updates
set -euo pipefail
live=${BLISS_HOME:-$HOME/bliss}
backups=${BLISS_BACKUPS:-$HOME/bliss-backups}
public=${BLISS_PUBLIC:-https://chat.sirajudheen.dev}

if [ "${1:-}" = apk ]; then
  apk=${2:?apk file}; name=${3:?version name}
  code=$(sed -n 's/.*versionCode = \([0-9]*\).*/\1/p' native-android/app/build.gradle.kts | head -1)
  install -m 644 "$apk" "$live/bliss.apk.new"
  mv "$live/bliss.apk.new" "$live/bliss.apk"
  echo "$name $code" > "$live/bliss.apk.version"
  echo "published Bliss $name ($code)"
  exit 0
fi

healthy() {
  [ "$(systemctl --user show bliss -p ActiveState --value)" = active ] || return 1
  # Signed out, the sync endpoint answers 401: the server and the tunnel both work.
  for _ in 1 2 3 4 5 6; do
    [ "$(curl -s -o /dev/null -w '%{http_code}' "$public/api/sync/messages")" = 401 ] && return 0
    sleep 3
  done
  return 1
}

npm ci --no-audit --no-fund --loglevel=error
VITE_API_BASE_URL=/api node_modules/.bin/vite build --outDir backend/web --logLevel warn
cd backend
export CGO_ENABLED=1
go test -tags standalone ./...
go build -tags standalone -buildvcs=false -ldflags "-s -w" -o bliss.new .

ts=$(date +%Y%m%d-%H%M%S)
backup="$backups/$ts-pre-$(git rev-parse --short HEAD)"
mkdir -p "$backup"
systemctl --user stop bliss
cp -a "$live/bliss" "$live"/bliss.db* "$backup/"
install -m 755 bliss.new "$live/bliss"
rm -f bliss.new
systemctl --user start bliss
sleep 3
if ! healthy; then
  echo "unhealthy: restoring the previous binary" >&2
  systemctl --user stop bliss
  cp -a "$backup/bliss" "$live/bliss"
  systemctl --user start bliss
  exit 1
fi
python3 -c "import sqlite3,sys; r=sqlite3.connect(sys.argv[1]).execute('pragma integrity_check').fetchone()[0]; print('db', r); sys.exit(r!='ok')" "$live/bliss.db"
# Keep only the newest deploy backup (other folders in bliss-backups are left alone).
ls -d "$backups"/[0-9]*-pre-* | grep -v "^$backup$" | xargs -r rm -rf
echo "deployed $(git rev-parse --short HEAD), backup $backup"
