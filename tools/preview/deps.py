"""Resolve all artifacts for the standalone desktop previews, without Android SDK."""
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import os
import platform
import shutil
import subprocess
import zipfile

arch = {"aarch64": "arm64", "x86_64": "x64"}[platform.machine()]
cache = Path(os.getenv("GRADLE_USER_HOME", Path.home() / ".gradle")) / "caches/modules-2/files-2.1"
deps = []


def add(group, artifacts, version):
    for artifact in artifacts.split():
        deps.append((group, artifact, version))


for group, artifacts in {
    "ui": "ui ui-text ui-unit ui-geometry ui-graphics ui-util",
    "foundation": "foundation foundation-layout",
    "runtime": "runtime runtime-saveable",
    "animation": "animation animation-core",
    "material3": "material3",
    "material": "material-icons-core material-ripple material",
}.items():
    add("org.jetbrains.compose." + group, " ".join(a + "-desktop" for a in artifacts.split()), "1.7.3")
add("org.jetbrains.skiko", f"skiko-awt skiko-awt-runtime-linux-{arch}", "0.8.18")
add("org.jetbrains.kotlinx", "kotlinx-coroutines-core-jvm kotlinx-coroutines-swing", "1.8.1")
add("org.json", "json", "20240303")
add("org.jetbrains.kotlinx", "atomicfu-jvm", "0.23.2")
add("androidx.collection", "collection-jvm", "1.4.0")
add("androidx.lifecycle", "lifecycle-runtime-desktop lifecycle-viewmodel-desktop lifecycle-common-jvm", "2.8.5")
add("org.jetbrains.androidx.lifecycle", "lifecycle-runtime-compose-desktop", "2.8.4")
add("org.jetbrains.kotlin", "kotlin-stdlib", "2.1.10")
add("org.commonmark", "commonmark commonmark-ext-gfm-tables", "0.24.0")
compiler = len(deps)
add("org.jetbrains.kotlin", "kotlin-compiler-embeddable kotlin-compose-compiler-plugin-embeddable kotlin-script-runtime", "2.1.10")
add("org.jetbrains.kotlin", "kotlin-reflect", "1.6.10")
add("org.jetbrains.intellij.deps", "trove4j", "1.0.20200330")
add("org.jetbrains", "annotations", "23.0.0")


def fetch(entry):
    i, (group, artifact, version) = entry
    directory = Path("compiler" if i >= compiler else "lib")
    directory.mkdir(exist_ok=True)
    origin = "https://dl.google.com/dl/android/maven2/" if group.startswith("androidx.") else "https://repo.maven.apache.org/maven2/"
    name = f"{artifact}-{version}.jar"
    target = directory / name
    if not zipfile.is_zipfile(target):
        source = next((cache / group / artifact / version).glob("*/" + name), None)
        if source:
            shutil.copyfile(source, target)
        else:
            url = origin + "/".join([group.replace(".", "/"), artifact, version, name])
            subprocess.run(["curl", "--retry", "2", "-fsSL", url, "-o", str(target)], check=True)
        if not zipfile.is_zipfile(target):
            raise ValueError(f"Invalid JAR {target}")
    return str(target)


with ThreadPoolExecutor(max_workers=4) as pool:
    paths = list(pool.map(fetch, enumerate(deps)))
Path("compiler.txt").write_text(":".join(paths[compiler:]))
Path("lib.txt").write_text(":".join(paths[:compiler]))
