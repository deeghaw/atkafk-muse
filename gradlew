#!/bin/sh
# Gradle wrapper launcher (equivalente ao gradlew.bat para Linux/macOS).
# O repositório original só trazia o .bat; este script chama a mesma
# classe principal do gradle-wrapper.jar incluído no projeto.
set -e
APP_HOME=$(cd "$(dirname "$0")" && pwd)
if [ -n "$JAVA_HOME" ]; then
    JAVA="$JAVA_HOME/bin/java"
else
    JAVA="java"
fi
exec "$JAVA" -classpath "$APP_HOME/gradle/wrapper/gradle-wrapper.jar" \
    org.gradle.wrapper.GradleWrapperMain "$@"
