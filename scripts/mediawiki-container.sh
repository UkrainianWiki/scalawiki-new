#!/usr/bin/env bash
# Starts, stops and describes the throw-away MediaWiki of the Container tests.
#   up    start the container, install the wiki once, print the API endpoint
#   down  remove the container and all its data
#   url   print the API endpoint
#   env   print export lines for eval: the endpoint and the bot password generated at install
set -euo pipefail
cd "$(dirname "$0")/.."

PORT="${MEDIAWIKI4S_CONTAINER_PORT:-8080}"
URL="http://localhost:${PORT}/api.php"

compose() { docker compose -f docker/mediawiki/compose.yml "$@"; }

up() {
  compose up -d
  local waited=0
  until compose exec -T mediawiki curl -sS -o /dev/null http://localhost/ 2>/dev/null; do
    if [ "$waited" -ge 60 ]; then
      echo "mediawiki-container: the web server did not answer within 60 s" >&2
      exit 1
    fi
    sleep 1
    waited=$((waited + 1))
  done
  compose exec -T -e "MEDIAWIKI4S_SERVER=http://localhost:${PORT}" mediawiki bash /setup.sh
  if ! curl -fsS "${URL}?action=query&meta=siteinfo&format=json" | grep -q '"sitename"'; then
    echo "mediawiki-container: ${URL} does not answer a siteinfo query" >&2
    exit 1
  fi
  echo "$URL"
}

case "${1:-}" in
  up) up ;;
  down) compose down --volumes ;;
  url) echo "$URL" ;;
  env) compose exec -T mediawiki cat /var/www/data/mediawiki4s.env ;;
  *)
    echo "usage: scripts/mediawiki-container.sh up|down|url|env" >&2
    exit 2
    ;;
esac
