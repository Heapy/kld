"""Bundle fixed-version files only. Never publish or mutate a remote repository."""
from pathlib import Path
from hashlib import sha256
from shutil import copyfile
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

version = next(s.split("=")[1] for s in Path("gradle.properties").read_text().splitlines() if s.startswith("version="))
name = f"kld-{version}"
out = Path("build/release")
out.mkdir(parents=True, exist_ok=True)
cli = out / f"{name}.jar"
dist = out / f"{name}.zip"
repo = out / f"{name}-repository.zip"
copyfile(f"kld-cli/build/libs/{cli.name}", cli)
copyfile(f"kld-cli/build/distributions/{dist.name}", dist)
staging = Path("build/staging")
poms = sorted(staging.rglob(f"{version}/*.pom"))
if len(poms) != 5:
    raise SystemExit(f"Expected four modules and a plugin marker, got {poms}")
with ZipFile(repo, "w") as archive:
    for pom in poms:
        for path in sorted(pom.parent.glob("*")):
            info = ZipInfo(path.relative_to(staging).as_posix(), (2000, 1, 1, 0, 0, 0))
            archive.writestr(info, path.read_bytes(), compress_type=ZIP_DEFLATED)
sums = "".join(f"{sha256(p.read_bytes()).hexdigest()}  {p.name}\n" for p in (cli, dist, repo))
(out / "SHA256SUMS").write_text(sums)
print(sums)
