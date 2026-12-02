#!/usr/bin/env sh
# Gradle wrapper launcher
APP_HOME=$(cd "$(dirname "$0")" && pwd -P)
exec java -jar "$APP_HOME/gradle/wrapper/gradle-wrapper.jar" "$@"
