#!/bin/bash
# Usage: ./build.sh [install|test|release] — compile against the installed IntelliJ, write dist/agent-tabs-<version>.jar; `install` copies it into the IDE plugins dir (restart to apply); `test` also runs the JUnit tests in test/; `release` tags v<version> and publishes a GitHub release
set -euo pipefail
cd "$(dirname "$0")"
IDE="${IDE:-$HOME/Applications/IntelliJ IDEA.app/Contents}"
[ -d "$IDE" ] || IDE="/Applications/IntelliJ IDEA.app/Contents"
# JDK 21+; falls back to the IDE's bundled runtime
JAVAC="${JAVAC:-$(/usr/libexec/java_home -F -v 21+ 2>/dev/null || true)/bin/javac}"
[ -x "$JAVAC" ] || JAVAC="$IDE/jbr/Contents/Home/bin/javac"
export PATH="$(dirname "$JAVAC"):$PATH"
VERSION=$(sed -n 's:.*<version>\(.*\)</version>.*:\1:p' resources/META-INF/plugin.xml)
rm -rf out && mkdir -p out/classes dist
"$JAVAC" --release 21 -nowarn -encoding UTF-8 -cp "$IDE/lib/*:$IDE/plugins/terminal/lib/*:$IDE/plugins/terminal/lib/modules/*" -d out/classes src/seunggabi/*.java
cp -R resources/. out/classes/
JAR="dist/agent-tabs-${VERSION}.jar"
(cd out/classes && jar cf "../../$JAR" .)
echo "built: $JAR"
if [ "${1:-}" = test ]; then
  # JUnit 5 console launcher from Maven Central, checked against its SHA-256 and kept in .junit/
  JUNIT_VER=1.14.5 JUNIT_SHA=beab16fb1a3e7d474e5831a9d6411f31c2e6f58b3b3330e4fd6dd84a296211fb
  JUNIT=".junit/junit-platform-console-standalone-$JUNIT_VER.jar"
  if [ ! -f "$JUNIT" ]; then
    mkdir -p .junit
    curl -fsSL -o "$JUNIT.part" "https://repo1.maven.org/maven2/org/junit/platform/junit-platform-console-standalone/$JUNIT_VER/junit-platform-console-standalone-$JUNIT_VER.jar"
    echo "$JUNIT_SHA  $JUNIT.part" | shasum -a 256 -c - >/dev/null && mv "$JUNIT.part" "$JUNIT"
  fi
  CP="out/classes:$IDE/lib/*:$IDE/plugins/terminal/lib/*:$IDE/plugins/terminal/lib/modules/*"
  mkdir -p out/test
  "$JAVAC" --release 21 -nowarn -encoding UTF-8 -cp "$CP:$JUNIT" -d out/test test/seunggabi/*.java
  # the java launcher (not JUnit's own -cp) expands the lib/* wildcards; JUnit goes before the IDE's own copy, and the
  # IDE test framework's auto-registered extensions are turned off
  "$(dirname "$JAVAC")/java" -cp "out/test:$JUNIT:$CP" org.junit.platform.console.ConsoleLauncher execute \
    --disable-banner --disable-ansi-colors --details=tree --details-theme=ascii --scan-classpath out/test \
    --config=junit.jupiter.extensions.autodetection.enabled=false
fi
if [ "${1:-}" = install ]; then
  IDE_VER=$(python3 -c "import json,sys;v=json.load(open(sys.argv[1]))['version'].split('.');print(v[0]+'.'+v[1])" "$IDE/Resources/product-info.json")
  PLUGINS="$HOME/Library/Application Support/JetBrains/IntelliJIdea${IDE_VER}/plugins"
  # the old id (Branch Tab Title) must not load next to Agent Tabs: move it aside, never delete
  if [ -d "$PLUGINS/branch-title" ]; then
    OLD="/tmp$PLUGINS/branch-title"; [ -e "$OLD" ] && OLD="${OLD}_$(date +%Y%m%d_%H%M%S)"
    mkdir -p "$(dirname "$OLD")" && mv "$PLUGINS/branch-title" "$OLD" && echo "moved old plugin to: $OLD"
  fi
  DEST="$PLUGINS/agent-tabs/lib"
  mkdir -p "$DEST" && cp "$JAR" "$DEST/agent-tabs.jar"
  echo "installed: $DEST — restart the IDE"
fi
if [ "${1:-}" = release ]; then
  git diff --quiet && git diff --cached --quiet || { echo "commit first"; exit 1; }
  git tag "v$VERSION" && git push origin HEAD "v$VERSION"
  gh release create "v$VERSION" "$JAR" --title "v$VERSION" --latest \
    --notes "$(sed -n 's:.*<change-notes><!\[CDATA\[\(.*\)\]\]></change-notes>.*:\1:p' resources/META-INF/plugin.xml | sed 's:<br>:\n:g' | head -1)"
fi
