#!/usr/bin/env bash
# Linux desktop preview of the app's actual composables using synthetic inputs.
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
tools="$root/tools/preview"
mkdir -p "$root/.build/preview"
cd "$root/.build/preview"
python3 "$tools/deps.py"
mkdir -p classes
cp "$tools"/{Test,Glue}.kt .
cp "$root"/app/src/main/res/drawable/{symbol_*.xml,ic_codex_official.png} classes/
python3 "$tools/prepare.py"
python3 "$tools/fixtures.py"
lib=$(cat lib.txt)
compiler=$(cat compiler.txt)
export JAVA_TOOL_OPTIONS="-Xmx660m -XX:ActiveProcessorCount=2 -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -Djava.awt.headless=true"
javac -cp "$lib" -d classes "$root/app/src/main/java/local/codex/mobile/ui/Strikethrough.java"
java -cp "$compiler:$lib" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
    -jvm-target 17 -no-stdlib -no-reflect -Xplugin=compiler/kotlin-compose-compiler-plugin-embeddable-2.1.10.jar \
    -cp "classes:$lib" -d classes *.kt
java -cp "classes:$lib" local.codex.mobile.ui.TestKt
