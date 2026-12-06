#!/bin/bash
# Abre um cliente de verdade do modpack (Technic, Java 8, LWJGL 2) sem tela, num Xvfb, e conecta no servidor de teste.
# Uso: cliente-real.sh <pasta do modpack extraído> <java 8> <pasta assets do 1.7.10>
# Antes: python3 -I cliente-libs.py <pasta> <1.7.10.json da Mojang> <pasta>/bin/version.json  (baixa bibliotecas e natives)
# Depois: Xvfb :77 -screen 0 1280x720x24 &  ;  xdotool (DISPLAY=:77) para teclas/cliques; import -window root para fotos.
C=$1; J=$2; A=$3
cd "$C" || exit 1
CP="$C/bin/modpack.jar:$(cat classpath.txt):$C/bin/minecraft.jar"
export DISPLAY=${DISPLAY:-:77} LIBGL_ALWAYS_SOFTWARE=1
exec "$J" -Xmx5G -Xms1G -XX:+UseG1GC -Djava.library.path="$C/natives" \
  -Dfml.ignoreInvalidMinecraftCertificates=true -Dfml.ignorePatchDiscrepancies=true \
  -cp "$CP" net.minecraft.launchwrapper.Launch \
  --username Tester --version 1.7.10-Forge --gameDir "$C" --assetsDir "$A" --assetIndex 1.7.10 \
  --uuid 00000000000000000000000000000001 --accessToken 0 --userProperties '{}' --userType legacy \
  --width 1280 --height 720 --server 127.0.0.1 --port 25599 \
  --tweakClass cpw.mods.fml.common.launcher.FMLTweaker
