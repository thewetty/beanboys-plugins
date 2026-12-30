#!/bin/bash
# Builds the plugin. Needs Java 25, a Paper 26.3 server folder that has started once, and the Geyser-Spigot jar.
# Usage: build.sh <server folder> <Geyser-Spigot jar> <output jar>
set -e
cd "$(dirname "$0")"; rm -rf build/classes; mkdir -p build/classes
J=${JAVA25:-/usr/lib/jvm/java-25-openjdk-amd64}/bin
"$J/javac" --release 25 -Xlint:deprecation -d build/classes -cp "$(find "$1/libraries" -name '*.jar' | tr '\n' ':')$2" $(find src/main/java -name '*.java')
cp src/main/resources/* build/classes/
"$J/jar" --create --file "$3" --date 2026-01-01T00:00:00Z -C build/classes .
