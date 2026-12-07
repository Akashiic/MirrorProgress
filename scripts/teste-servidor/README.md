# Teste num servidor de verdade

Um bot entra no Crucible com o MirrorProgress, o HoshiekyBlock e o Multiverse, passa de um grupo para o outro, e o
roteiro confere pelo que o servidor manda ao cliente que cada grupo tem o seu progresso.

| Arquivo | O que faz |
|---|---|
| `cenario.js` | Ida e volta padrão ↔ skyblock (inventário, espada com nome/encantamento, XP, efeitos); entrar direto em outro grupo (o mundo do skyblock descarregado); morrer no skyblock e renascer no padrão; 10 trocas seguidas; `/ilha criar` e `/ilha casa` (se o HoshiekyBlock estiver no servidor). |
| `cenario-crash.js` | `antes`: prepara, desliga o salvamento e troca de grupo. Mate o servidor com `kill -9`, ligue de novo, e `depois` confere que nada sumiu nem duplicou. |
| `cenario-mods.js` | Os inventários de mods do modpack TEOF 6.7 (Baubles Expanded, Cosmetic Armor Reworked, Aether, Backhand, Adventure Backpacks, Galacticraft, Tinkers), e o bloqueio do baú do EnderStorage no skyblock (na própria ilha) com ele funcionando no padrão: coloca um item marcado em cada slot de mod em cada grupo e confere que cada grupo fica com os seus. Precisa do `plugin-teste/` e dos mods no servidor. |
| `cenario-estados.js` | Android (Matter Overdrive), vampiro e lobisomem (Witchery), uma pesquisa do Thaumcraft e o Ars Magica (nível mágico, pontos, afinidade, item no Rift) por grupo: vira android/vampiro e aprende no padrão, é humano e sem a pesquisa no skyblock, vira lobisomem lá, e cada grupo mantém o seu. Usa um jogador novo a cada rodada. |
| `cenario-crafts.js` | Crafts por grupo e o NEI: com `crafts/padrao/` removendo os crafts do Ex Nihilo, confere que no mundo padrão o jogador recebe a camada de scripts `padrao` e o craft de 4 pedaços de minério de ferro não acontece, e no skyblock recebe a camada vazia e o craft acontece (com um craft vanilla de controle nos dois). Entende o EndlessIDs do TEOF (`ENDLESSIDS=0` para um servidor sem ele). |
| `cenario-coracoes.js` | Corações do Tinkers (heart canisters) por grupo: a vida máxima segue os canisters do grupo logo depois da troca e a vida atual não é cortada. Precisa do `plugin-teste/` (`/mptest coracoes|vida`). |
| `cenario-ilhas.js` | Nether e End das ilhas do HoshiekyBlock (`hoshieky_ilhas/dimensions/nether` e `.../the_end`) no grupo skyblock: o inventário do skyblock vai junto para eles e o Mundo Principal tem outro; mede o tempo entre a troca de mundo e a chegada do inventário novo. Cria os dois mundos se o HoshiekyBlock não criou. Precisa do `plugin-teste/` (`/mptest mundo|tp|inv`). |
| `plugin-teste/` | Plugin só de teste (nunca vai para produção): `/mptest put|show` coloca e lê itens nos slots de cada mod pela API do próprio mod; `/mptest coracoes <jogador> <n>|vida <jogador>` põe canisters do Tinkers e lê a vida; `/mptest mundo <nome> <ambiente>|tp <jogador> <mundo>|inv <jogador>` cria um mundo, teleporta sem o Multiverse e lê o inventário; `/mptest receitas <item>` conta as receitas de bancada de um item; `/mptest camada aplicar <arquivo.zs>|limpar` usa a camada de scripts do CraftTweaker, o mesmo código que roda no cliente. `./build.sh` gera o jar. |
| `mods-exigidos.js` | Descobre os mods que o servidor exige do cliente (lendo a recusa do FML), para os bots entrarem num servidor com mods. |
| `rcon.py` | Cliente RCON sem dependências (os roteiros mandam comandos ao servidor por ele). |
| `fml.js` | O aperto de mão FML (Forge 1.7.10) que o servidor exige do cliente (do HoshiekyBlock). |

## Montando o servidor (o mesmo Crucible da produção, Java 21)

1. `server.jar` = `Crucible-1.7.10-staging-67b5303-dev-262-server.jar` (release `staging-67b5303` do CrucibleMC).
2. Em `mods/`: `lwjgl3ify` e `+unimixins-all` (Modrinth). O `java9args.txt` vem do repositório do lwjgl3ify.
3. Em `plugins/`: `Multiverse-Core` 2.5, `HoshiekyBlock` e `MirrorProgress` (e `MirrorProgressTeste` para o
   `cenario-mods.js`). Para os mods: do modpack, `aether`, `adventurebackpack`, `cosmeticarmorreworked`, `backhand`,
   `BaublesExpanded`, `CodeChickenCore`, `gtnhlib`, `Galacticraft` (+ `NotEnoughItems`), `TConstruct` (+ `Mantle`),
   `EnderStorage`, `ThermalExpansion` (+ `ThermalFoundation`, `CoFHCore`, `CoFHLib`), `MatterOverdrive`, `witchery`,
   `Thaumcraft` e `AM2.5` (+ `AnimationAPI`) em `mods/` (com `-Xmx6G`). O addon `AM2PlayGround` não carrega neste servidor
   de teste (o transformador dele quebra o Ars Magica aqui): teste sem ele. Nesse servidor de teste o Witchery derruba a conexão em qualquer morte
   (as poções dele não ficam registradas sem a configuração do modpack): rode o `cenario.js` sem ele.
4. `eula=true`, e no `server.properties`: `online-mode=false`, `server-port=25599`, `allow-flight=true` (o bot não
   simula física e cai no void), `enable-rcon=true`, `rcon.port=25598`, `rcon.password=teste123`.
5. Na primeira vez o Crucible baixa as bibliotecas; três vêm de `github.com/juanmuscaria/maven/raw/...` e, se essa
   URL for bloqueada, baixe de `raw.githubusercontent.com/juanmuscaria/maven/master/` (o `server-1.7.10.jar` e o
   `KImagine` ficam em `ThermosLibs/`) e grave ao lado de cada jar um `.md5` com o hash.
6. Ligue com a entrada do console parada (sem ela o console repete "Unknown command" até o watchdog derrubar):
   ```bash
   tail -f /dev/null | java -Xmx2G -Djava.security.manager=allow @java9args.txt -jar server.jar nogui
   ```

## Rodando

```bash
npm install
```

```bash
node cenario.js cenario.log
```

```bash
node cenario-mods.js
```

```bash
node cenario-estados.js
```

```bash
node cenario-crash.js antes
```

(mate o processo java do servidor com `kill -9`, ligue de novo)

```bash
node cenario-crash.js depois
```

## Cliente de verdade (NEI)

O NEI só pode ser conferido num cliente real. `cliente-libs.py` baixa as bibliotecas do 1.7.10/Forge (a lista vem do
`bin/version.json` do modpack Technic; os módulos `scala-xml`, `scala-swing` e `scala-parser-combinators` ficam em
`org/scala-lang/modules` no Maven Central) e `cliente-real.sh` abre o modpack num Xvfb (Mesa por software, Java 8).
Os mods do servidor precisam ter as mesmas versões do modpack, senão o FML recusa ("Mod rejections").
O jogo pausa sem foco: `xdotool windowfocus <janela "Minecraft 1.7.10">`. No inventário, `o` liga o NEI e `r` sobre um
item abre a receita; `logs/minetweaker.log` do cliente mostra `Applying script layer <grupo>`.
