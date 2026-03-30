#!/usr/bin/env bash
# Usa JDK 11 per eseguire Gradle (Gradle 6.7: Java 17 dà IllegalAccessError, Java 21 dà class file 65).
set -e
cd "$(dirname "$0")"
if [[ -n "$JAVA_HOME" ]]; then
  VER=$("$JAVA_HOME/bin/java" -version 2>&1 | head -1)
  if [[ "$VER" == *"version \"17"* ]] || [[ "$VER" == *"version \"21"* ]] || [[ "$VER" == *"version \"22"* ]]; then
    JAVA_HOME=""
  fi
fi
if [[ -z "$JAVA_HOME" ]] && command -v /usr/libexec/java_home &>/dev/null; then
  for v in 11 1.8; do
    JAVA_HOME=$(/usr/libexec/java_home -v "$v" 2>/dev/null) && break
  done
fi
if [[ -z "$JAVA_HOME" ]]; then
  echo "Imposta JAVA_HOME su JDK 11 (es: export JAVA_HOME=\$(/usr/libexec/java_home -v 11))"
  echo "Oppure: brew install openjdk@11"
  exit 1
fi
export JAVA_HOME
exec ./gradlew "$@"
