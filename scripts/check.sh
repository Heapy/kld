#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
./gradlew --no-watch-fs clean
./gradlew --no-watch-fs build publishAllPublicationsToStagingRepository
python3 tests/matrix.py
mvn -B -ntp -Dkotlin.compiler.daemon=false -Dmaven.repo.local="$PWD/build/m2" -f tests/maven clean package
python3 tests/matrix.py --maven
python3 tests/site.py
python3 tests/quickstart.py
python3 scripts/bundle.py
