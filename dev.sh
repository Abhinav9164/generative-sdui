#!/usr/bin/env bash
# Starts the backend (8080) and web app (5173). Ctrl+C stops both.
# Without ANTHROPIC_API_KEY the backend runs in mock mode.
set -e
cd "$(dirname "$0")"
source env.sh
[ -d web/node_modules ] || (cd web && npm ci)
# A second copy cannot open the database. Allow a few seconds for one that is still stopping.
busy() { lsof -nP -iTCP:8080 -sTCP:LISTEN >/dev/null 2>&1 || lsof server/data/sdui.mv.db >/dev/null 2>&1; }
for _ in 1 2 3 4 5 6 7 8 9 10; do busy || break; sleep 1; done
if busy; then
  echo "Another copy of the app is still running. Stop it with Ctrl+C in its terminal, then run this again."
  exit 1
fi
(cd server && mvn -q -B spring-boot:run) &
SERVER=$!
trap 'pkill -P $SERVER 2>/dev/null; kill $SERVER 2>/dev/null' EXIT
cd web && npm run dev
