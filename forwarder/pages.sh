#!/bin/sh
# Cloudflare Pages wants the program among the page's files. Its build runs this; the copies stay out of Git.
set -e
cd "$(dirname "$0")"
cp worker.js site/_worker.js
printf '{"version":1,"include":["/api/*"],"exclude":[]}\n' > site/_routes.json
