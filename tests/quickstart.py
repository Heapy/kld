"""Reproduce the landing page from the source and commands printed in the guide."""
from html import unescape
import os
from pathlib import Path
import re
import subprocess as sp
import tempfile
from zipfile import ZipFile

from matrix import ROOT, runtime


def listings(html):
    return {name: unescape(re.sub(r"<[^>]*>", "", body))
            for name, body in re.findall(r'<code id="([^"]+)">(.*?)</code>', html, re.S)}


home = (ROOT / "docs/index.html").read_text()
example = listings(home)
guide = listings((ROOT / "docs/guide.html").read_text())
assert example["numbers"] == guide["numbers"]
assert " ".join(example["call"].split()) in " ".join(guide["client"].split())

# Gradle runs on 25. Use the advertised target JVM for the client and both baselines.
env = dict(os.environ, KLD_HOME=str(ROOT), JAVA_HOME=str(runtime(25).parent.parent))
client_env = dict(env, PATH=str(runtime(17).parent) + os.pathsep + env["PATH"])


def run(name, *, success=True, client=False):
    result = sp.run(["sh", "-ec", guide[name]], cwd=work, text=True, env=client_env if client else env,
                    stdout=sp.PIPE, stderr=sp.STDOUT)
    assert (result.returncode == 0) == success, f"{name}\n{result.stdout}"
    return result.stdout.strip()


with tempfile.TemporaryDirectory() as directory:
    work = Path(directory)
    (work / "gradle.properties").write_text("kotlin.compiler.execution.strategy=in-process\n"
                                            "org.gradle.vfs.watch=false\n"
                                            "org.gradle.kotlin.dsl.skipMetadataVersionCheck=false\n")
    source = work / "src/main/kotlin/Numbers.kt"
    source.parent.mkdir(parents=True)
    source.write_text(guide["numbers"] + "\n")
    (work / "settings.gradle.kts").write_text(guide["settings"])
    (work / "Client.java").write_text(guide["client"])
    build = work / "build.gradle.kts"
    build.write_text(guide["build"] + "\n")

    assert "6 linked methods in 2 helper classes" in run("link")
    assert run("run-linked", client=True) == "42"
    assert "NoClassDefFoundError: kotlin/jvm/internal/Intrinsics" in run("run-original", success=False, client=True)
    with build.open("a") as out:
        out.write("\n" + guide["copy-stdlib"] + "\n")
    assert run("run-stdlib", client=True).splitlines()[-1] == "42"

    original = work / "build/libs/numbers-1.0.jar"
    linked = work / "build/libs/numbers-standalone-1.0.jar"
    stdlib = work / "build/runtime/kotlin-stdlib-2.5.0.jar"
    sizes = [f"{original.stat().st_size / 1024:.1f} KiB",
             f"{(original.stat().st_size + stdlib.stat().st_size) / 1024**2:.2f} MiB",
             f"{linked.stat().st_size / 1024:.1f} KiB"]
    assert re.findall(r"<td>([\d.]+ [KM]iB)</td>", home) == sizes, sizes
    print("Java 17 client: missing Intrinsics, 42, 42. JAR sizes:", *sizes)

    calls = re.findall(r"(\d+): invokestatic\s+#\d+\s+// Method ([^:]+):", run("disassemble"))
    actual = [(pc, re.sub(r"kld/internal/h[0-9a-f]+/", "kld/…/", target)) for pc, target in calls]
    shown = re.findall(r"(\d+)\s+invokestatic\s+(\S+)", example["calls-before"] + "\n" + example["calls-after"])
    assert actual == shown and len(actual) == 4, (actual, shown)

    # A single source-level call also reaches the null check's exception path.
    with ZipFile(linked) as archive:
        helpers = sorted(path[:-6].replace("/", ".") for path in archive.namelist()
                         if path.startswith("kld/") and path.endswith(".class"))
    methods = []
    for helper in helpers:
        header = sp.check_output(["javap", "-cp", linked, "-p", helper], text=True)
        methods.append(helper.split(".")[-1])
        methods.extend(re.findall(r"public static \S+ (.+);", header.replace("java.lang.", "")))
    assert methods == [line.strip() for line in example["methods"].splitlines() if line], methods

    assert "KLD verified out.jar" in run("commands")
    assert linked.read_bytes() == (work / "out.jar").read_bytes()
    assert run("jdeps") == "java.base"

    source.write_text(example["fold"])
    assert "5 linked methods" in run("link")
    source.write_text(example["pair"])
    assert "kotlin/Pair" in run("link", success=False)
    source.write_text(example["point"])
    assert "KLD verified" in run("link")
    print("Verified both bytecode listings, CLI, fold, Pair rejection and Point replacement")
