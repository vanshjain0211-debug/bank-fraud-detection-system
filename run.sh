#!/bin/bash
set -e
DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$DIR"

if ! javac -version &>/dev/null; then
    if [ -d "/Library/Java/JavaVirtualMachines/jdk-26.jdk/Contents/Home" ]; then
        export JAVA_HOME="/Library/Java/JavaVirtualMachines/jdk-26.jdk/Contents/Home"
        export PATH="$JAVA_HOME/bin:$PATH"
    fi
fi

if [ "$1" = "--test" ]; then
    shift
    exec "$DIR/test.sh" "$@"
fi

SEP=":"
case "$(uname -s)" in
    MINGW*|MSYS*|CYGWIN*) SEP=";" ;;
esac

mkdir -p out
CLASSPATH="out"
if [ -d "lib" ] && compgen -G "lib/*.jar" > /dev/null; then
    for jar in lib/*.jar; do
        CLASSPATH="$CLASSPATH$SEP$jar"
    done
fi

javac -encoding UTF-8 -d out $(find com -name "*.java")
java -cp "$CLASSPATH" com.Main "$@"
