#!/usr/bin/env bash
# Compila o plugin de teste (nunca vai para produção): scripts/teste-servidor/plugin-teste/build.sh
set -euo pipefail
cd "$(dirname "$0")"
rm -rf out && mkdir -p out
javac --release 21 -nowarn -cp ../../../libs/crucible-api-1.7.10-staging-67b53034.jar -d out src/teste/*.java
cp plugin.yml out/
jar cf MirrorProgressTeste.jar -C out .
echo "MirrorProgressTeste.jar pronto"
