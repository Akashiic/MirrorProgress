# Baixa as bibliotecas do cliente 1.7.10 + Forge (e os natives de Linux) e escreve classpath.txt na pasta do modpack.
import json, os, sys, urllib.request, zipfile
root = sys.argv[1]; vjson = sys.argv[2]; fjson = sys.argv[3]
libdir = os.path.join(root, 'libraries'); natdir = os.path.join(root, 'natives')
os.makedirs(libdir, exist_ok=True); os.makedirs(natdir, exist_ok=True)
REPOS = ['https://libraries.minecraft.net/', 'https://repo1.maven.org/maven2/', 'https://maven.minecraftforge.net/']
names = [l['name'] for l in json.load(open(vjson))['libraries']]
names += [l['name'] for l in json.load(open(fjson))['libraries'] if not l['name'].startswith('net.minecraftforge:forge')]
seen = {}
for n in names:
    g, a, v = n.split(':')
    seen[(g, a)] = v  # later (forge) versions win
cp = []
def fetch(path, dest):
    if os.path.exists(dest) and os.path.getsize(dest) > 0: return True
    for r in REPOS:
        try:
            with urllib.request.urlopen(r + path, timeout=60) as resp: data = resp.read()
            open(dest, 'wb').write(data); return True
        except Exception: pass
    print('FALTA', path); return False
for (g, a), v in seen.items():
    base = f"{g.replace('.', '/')}/{a}/{v}/{a}-{v}"
    if a in ('lwjgl-platform', 'jinput-platform', 'twitch-platform', 'twitch-external-platform'):
        if a in ('lwjgl-platform', 'jinput-platform'):
            dest = os.path.join(libdir, f'{a}-{v}-natives-linux.jar')
            if fetch(base + '-natives-linux.jar', dest):
                with zipfile.ZipFile(dest) as z:
                    for m in z.namelist():
                        if m.endswith('.so'): z.extract(m, natdir)
        continue
    dest = os.path.join(libdir, f'{a}-{v}.jar')
    if fetch(base + '.jar', dest): cp.append(os.path.abspath(dest))
open(os.path.join(root, 'classpath.txt'), 'w').write(':'.join(cp))
print(len(cp), 'bibliotecas')
