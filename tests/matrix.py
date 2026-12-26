"""Integration suite for staged Gradle publications. Run from the repository root."""
import os
import subprocess as sp
import sys
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
os.chdir(ROOT)
FIXTURE = Path("tests/gradle")
REPO = FIXTURE / "build/repo/fixture"
OUT = Path("build/clients")
CLI = Path("kld-cli/build/libs/kld-0.1.0.jar")
RUNTIMES = (8, 11, 17, 21, 25)
STDLIBS = (
    "1.9.0", "1.9.10", "1.9.20", "1.9.21", "1.9.22", "1.9.23", "1.9.24", "1.9.25",
    "2.0.0", "2.0.10", "2.0.20", "2.0.21",
    "2.1.0", "2.1.10", "2.1.20", "2.1.21",
    "2.2.0", "2.2.10", "2.2.20", "2.2.21",
    "2.3.0", "2.3.10", "2.3.20", "2.3.21",
    "2.4.0", "2.4.10", "2.4.20", "2.4.21",
    "2.5.0",
)


def run(*cmd, success=True):
    result = sp.run(cmd, text=True, stdout=sp.PIPE, stderr=sp.STDOUT)
    if (result.returncode == 0) != success:
        sys.exit(f"Failed {cmd}\n{result.stdout}")
    return result.stdout


def runtime(version):
    home = os.getenv(f"JAVA_{version}_HOME") or os.getenv(f"JAVA_HOME_{version}_X64")
    if home:
        java = Path(home) / "bin/java"
    else:
        java = next((Path.home() / ".sdkman/candidates/java").glob(f"{version}.*-librca/bin/java"), None)
    if not java:
        sys.exit(f"Set JAVA_{version}_HOME")
    expected = "1.8" if version == 8 else str(version)
    assert f'version "{expected}.' in run(java, "-version")
    return java


def published(name):
    base = REPO / f"{name}-standalone/1.0/{name}-standalone-1.0"
    pom = ET.parse(str(base) + ".pom")
    assert not pom.findall(".//{*}dependency")
    jar = Path(str(base) + ".jar")
    with zipfile.ZipFile(jar) as archive:
        assert not any(n.startswith("kotlin/") or n.endswith(".kotlin_module") for n in archive.namelist())
        assert "META-INF/KLD-NOTICE.txt" in archive.namelist()
    assert "KLD verified" in run("java", "-jar", CLI, "verify", jar)
    return jar


def client(jvm, kmp, target, original=None):
    cp = os.pathsep.join(map(str, [jvm, kmp]))
    OUT.mkdir(exist_ok=True, parents=True)
    run("javac", "--release", str(target), "-cp", cp, "-d", OUT, "tests/Client.java")
    for v in RUNTIMES:
        if v < target:
            continue
        result = run(runtime(v), "-Xverify:all", "-cp", cp + os.pathsep + str(OUT), "Client")
        assert result.strip().endswith("OK"), result
        if original:
            baseline = run(runtime(v), "-Xverify:all", "-cp", original + os.pathsep + str(OUT), "Client")
            assert result == baseline, (v, result, baseline)


def build(kgp, stdlib, target, cache=False):
    args = ["./gradlew", "--no-watch-fs", "-p", FIXTURE, "--configuration-cache",
            ":jvm:fixtureRuntime", ":jvm:publishKldStandalonePublicationToFixtureRepository",
            ":kmp:publishKldStandalonePublicationToFixtureRepository",
            f"-PkotlinVersion={kgp}", f"-PstdlibVersion={stdlib}", "-Ptarget=" + ("1.8" if target == 8 else str(target))]
    if cache:
        args += [":kmp:compileKotlinJs", ":kmp:generatePomFileForJvmPublication"]
    log = run(*args, "--rerun-tasks")
    assert log.count("kotlin-stdlib " + stdlib) >= 2, log
    jvm, kmp = published("jvm"), published("kmp")
    std = FIXTURE / f"jvm/build/runtime/kotlin-stdlib-{stdlib}.jar"
    original = FIXTURE / "jvm/build/libs/jvm-1.0.jar"
    original_kmp = FIXTURE / "kmp/build/libs/kmp-jvm-1.0.jar"
    client(jvm, kmp, target, os.pathsep.join(map(str, [original, original_kmp, std])))
    if cache:
        cli = ["java", "-Xverify:all", "-jar", CLI]
        assert "KLD verified" in run(*cli, "verify", CLI)
        assert run("jdeps", "--print-module-deps", CLI).strip() == "java.base"
        relinked = OUT / "relinked.jar"
        run(*cli, "link", "kld-cli/build/bootstrap/kld-cli-0.1.0-bootstrap.jar",
            "--stdlib", std, "-o", relinked)
        assert relinked.read_bytes() == CLI.read_bytes()
        assert "ArraysKt.sum" in run(*cli, "analyze", original, "--stdlib", std)
        linked = OUT / "cli.jar"
        run(*cli, "link", original, "--stdlib", std, "-o", linked)
        assert linked.read_bytes() == jvm.read_bytes()
        assert "KLD warning:" in run(*cli, "verify", original, "--mode", "warn")
        run(*cli, "verify", original, success=False)
        run(*cli, "verify", "absent.jar", "--mode", "warn", success=False)
        run(*cli, "link", original, "--stdlib", std, "-o", linked, "--mode", "warn", success=False)
        assert "audit only" in run("./gradlew", "--no-watch-fs", "-p", FIXTURE, ":kmp:kldCheck", "-Pkld.mode=warn")
        before = jvm.read_bytes(), kmp.read_bytes()
        log = run(*args)
        assert "Reusing configuration cache" in log and log.count("kldLink UP-TO-DATE") == 2, log
        run(*args, "--rerun-tasks")
        assert before == (jvm.read_bytes(), kmp.read_bytes())
        assert "kotlin-stdlib" in (FIXTURE / "kmp/build/publications/jvm/pom-default.xml").read_text()
    print(f"PASS KGP {kgp}, stdlib {stdlib}, bytecode {target}, JDK {[v for v in RUNTIMES if v >= target]}", flush=True)


if __name__ == "__main__":
    if "--maven" in sys.argv:
        client(Path("tests/maven/target/example-1.0-standalone.jar"), published("kmp"), 8)
        output = OUT / "absent-audit.jar"
        cmd = ["mvn", "-B", "-ntp", "-Dmaven.repo.local=" + str(ROOT / "build/m2"), "-f", "tests/maven",
               "io.heapy:kld-maven-plugin:0.1.0:link", f"-Dkld.output={output.resolve()}"]
        assert "audit only" in run(*cmd, "-Dkld.mode=warn")
        assert not output.exists()
        broken = OUT / "missing-types.jar"
        with zipfile.ZipFile(broken, "w") as archive:
            archive.write(OUT / "Client.class", "Client.class")
        cmd.append(f"-Dkld.input={broken.resolve()}")
        assert "KLD warning:" in run(*cmd, "-Dkld.mode=warn")
        run(*cmd, "-Dkld.mode=error", success=False)
        assert not output.exists()
        print("PASS Maven on five runtimes and strict/warning modes")
    else:
        build("2.5.0", "2.5.0", 8, cache=True)
        if "--smoke" not in sys.argv:
            for v in STDLIBS[:-1]:
                build("2.5.0", v, 8)
            for kgp, target in [("2.3.20", 11), ("2.4.21", 17), ("2.5.0", 21), ("2.5.0", 25)]:
                build(kgp, kgp, target)
            build("2.5.0", "2.5.0", 8)
