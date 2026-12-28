#!/bin/sh
# Converts an avatar (.unitypackage, .zip, .fbx) to a .joim from the command line: no server, no database, no login.
#   tools/convert_model.sh [options] <file>       (without arguments: the options)
# Needs the core installed (mvn install -pl joi-core -DskipTests) and Blender with the VRM add-on. JAVA_HOME: a JDK 25+.
set -e
root="$(cd "$(dirname "$0")/.." && pwd)"
core="$root/joi-core"
classpath="$core/target/convert.classpath"
if [ ! -d "$core/target/classes" ]; then
    echo "build the core first: mvn install -pl joi-core -DskipTests" >&2
    exit 2
fi
if [ ! -s "$classpath" ] || [ "$core/pom.xml" -nt "$classpath" ]; then
    (cd "$root" && mvn -o -q -pl joi-core dependency:build-classpath -Dmdep.outputFile="$classpath" -Dmdep.includeScope=runtime) >&2
fi
exec "${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$core/target/classes:$(cat "$classpath")" \
    com.github.enerccio.joi.domain.bodies.ConvertModel "$@"
