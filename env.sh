# Puts the project-local Java, Maven and Node on PATH. Usage: source env.sh
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]:-$0}")" && pwd)"
if [ -d "$ROOT/.tools" ]; then
  export JAVA_HOME="$(echo "$ROOT"/.tools/jdk-*/Contents/Home)"
  export PATH="$JAVA_HOME/bin:$(echo "$ROOT"/.tools/apache-maven-*/bin):$(echo "$ROOT"/.tools/node-*/bin):$PATH"
fi
