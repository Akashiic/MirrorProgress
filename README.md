# MirrorProgress

**Progresso separado por grupo de mundos** para o Crucible 1.7.10 com Java 21.

O jogador tem um progresso no mundo principal e outro, totalmente separado, no SkyBlock (ou em qualquer outro modo
de jogo). Ao passar de um grupo para o outro, o progresso de onde ele saiu é guardado e o de onde ele chegou é
carregado. Ninguém precisa digitar nada: funciona sozinho.

| O que fica separado por grupo | |
|---|---|
| 🎒 Inventário e armadura | com o NBT completo: itens de mods voltam idênticos |
| 📦 Baú do fim (ender chest) | |
| ⭐ Nível e barra de XP | |
| ❤️ Vida, fome, saturação, fogo, ar | |
| 🧪 Efeitos de poção | |
| 🛏️ Cama (ponto de renascimento) | |
| 💍 Baubles / Baubles Expanded | anéis, amuletos, cintos... |
| 🎩 Cosmetic Armor Reworked | a armadura cosmética |
| 🗡️ Backhand | a mão secundária (é um slot do inventário) |
| 🪶 Aether | os acessórios |
| 🎒 Adventure Backpacks | a mochila nas costas (com tudo dentro) |
| 🚀 Galacticraft | máscara, tanques, paraquedas... e o progresso espacial |
| 🔨 Tinkers' Construct | a mochila (knapsack) e os acessórios |
| 🤖 Matter Overdrive | ser android (energia, habilidades, peças): android num grupo, humano no outro |
| 🧛 Witchery | vampiro e lobisomem e seus níveis, por grupo |
| 📖 Thaumcraft | pesquisas, aspectos e seus pontos, itens escaneados e warp |
| 🔮 Ars Magica 2 (+ AM2 Playground) | mana, nível mágico, XP, atributos, magias conhecidas, talentos, pontos, afinidades, o Rift e o Voice Vault |
| 🧩 Outros dados de mods no jogador | você escolhe quais (veja abaixo) |
| 🎮 Modo de jogo e /fly | desligados por padrão (o Multiverse costuma cuidar) |

## 🛡️ Por que é seguro

Os plugins antigos trocavam o inventário "pelo mundo de onde o jogador veio". Isso falha num crash, quando o jogador
entra direto em outro mundo, num portal de mod... e é aí que itens somem ou duplicam. O MirrorProgress foi feito ao
contrário:

- **O jogador carrega uma etiqueta** dizendo de qual grupo é o inventário que está com ele. Ela fica *dentro do
  próprio arquivo do jogador* do Minecraft, gravada junto com o inventário. Depois de um crash, os dois sempre
  concordam.
- **Grava antes de trocar.** O progresso de onde ele saiu vai para o disco *antes* de qualquer coisa mudar no
  jogador. Se a gravação falhar, nada é trocado e ele volta para onde estava.
- **Gravação atômica + backups.** Um arquivo nunca fica pela metade, e as últimas 15 versões de cada perfil ficam
  guardadas. Perfil corrompido? Usa o backup mais novo que dá para ler.
- **Os dois lados têm backup.** Tanto o progresso guardado (o grupo onde o jogador não está) quanto o que ele está
  usando agora: este ganha um backup a cada 10 minutos e quando ele sai do servidor (só se algo mudou).
- **Itens do cursor e da grade de craft** são guardados junto, em vez de caírem no chão do outro mundo.
- **Itens de mods removidos** nunca são apagados: ficam guardados no perfil esperando o mod voltar.
- **Pega até teleporte sem aviso** (portais e foguetes de mods): todo tick ele confere se alguém mudou de grupo.
- **Na dúvida, bloqueia.** Se algo estiver errado (config quebrada, servidor diferente), ninguém passa de um grupo
  para outro até resolver. Melhor bloquear do que perder item.

Testado com bots no **mesmo Crucible da produção** (staging-67b5303, Java 21) junto com o **HoshiekyBlock** e o
Multiverse: troca de ida e volta, itens com NBT, XP, efeitos, entrar direto em outro grupo, morte com renascimento em
outro grupo, 10 trocas seguidas, `/ilha criar` e `/ilha casa`, e **`kill -9` no servidor logo depois de uma troca** —
nada sumiu e nada duplicou. Os inventários de mods do TEOF 6.7 (Baubles Expanded, Cosmetic
Armor Reworked, Backhand, Aether, Adventure Backpacks, Galacticraft e Tinkers) também foram testados com os mods de
verdade: cada grupo fica com os seus. Ser android (Matter Overdrive), vampiro ou lobisomem (Witchery) e as
pesquisas do Thaumcraft também são por grupo: android no Mundo Principal é humano no SkyBlock, e quem vira lobisomem
no SkyBlock continua normal no Mundo Principal.

### 🔒 Armazenamento compartilhado no mundo (EnderStorage, Tesseract)

Baús, tanques e bolsas do EnderStorage e o Tesseract do Thermal Expansion guardam as coisas **no mundo**, ligadas por
uma frequência de cor que vale em todos os mundos — não ficam no jogador, então trocar o inventário não os separa (um
baú vermelho no SkyBlock abriria o mesmo conteúdo de um vermelho no Mundo Principal). Por isso, nos grupos listados em
`bloqueios` (por padrão, o `skyblock`), eles não podem ser colocados, abertos nem usados. O ender chest normal do
Minecraft não precisa disso: ele é do jogador e já é separado por grupo.

## 🚀 Instalação

1. Coloque o `MirrorProgress-x.y.z.jar` em `plugins/`.
2. Ligue o servidor uma vez e ajuste `plugins/MirrorProgress/config.yml` (os grupos).
3. `/mp recarregar`.

Já vem pronto para o HoshiekyBlock: o grupo `skyblock` tem o mundo `hoshieky_ilhas` e o Nether e o End das ilhas
(`hoshieky_ilhas/*`; sem isso, quem passa pelo portal da ilha recebe o inventário do Mundo Principal). Mundo que não está em nenhum
grupo cai no `grupo-padrao` (dimensões de mods, mundos novos...). Um `config.yml` de antes da 1.8.2 recebe o
`"hoshieky_ilhas/*"` sozinho ao ligar (com uma linha no console e a cópia anterior em `backups/configuracao/`).

> **Vindo do PerWorldInventory / EveryInventoryAPI?** Tire os dois (e o EverNifeCore, se nada mais usar). Na primeira
> entrada com o MirrorProgress, o inventário de cada jogador é considerado do `grupo-inicial` (o padrão) — quem
> estiver no SkyBlock nessa hora tem o inventário guardado no padrão e começa o SkyBlock do zero. Os inventários de
> SkyBlock guardados pelo plugin antigo não são importados.

## ⚙️ Configuração

```yaml
grupo-padrao: padrao
grupos:
  padrao:
    nome: "Mundo Principal"
    mundos: ["*"]             # todos os mundos...
  skyblock:
    nome: "SkyBlock"
    mundos: [hoshieky_ilhas, "hoshieky_ilhas/*"]  # ...menos os que outra categoria lista
separar:
  inventario: true
  experiencia: true
  # ...
mods:
  baubles: true
  propriedades-estendidas: [...]   # veja "Dados de mods" abaixo
```

O padrão usa `"*"` (todos os mundos: world, Nether, End, dimensões de mods, mundos novos) e as outras categorias
só listam os seus mundos para se separarem. Um nome exato sempre vence, e entre curingas vence o mais específico
(`"ilhas_*"` vence `"*"`), então a ordem no arquivo não importa. Todos os textos ficam em `mensagens.yml`.

### 🧩 Dados de mods

Muitos mods guardam coisas no jogador (a mochila do Tinkers, as estatísticas do Galacticraft...). Para separar
esses dados por grupo:

1. Com um jogador online, `/mp diagnostico <jogador>` lista os ids que existem no seu servidor.
2. `/mp diagnostico <jogador> testar` diz quais são **seguros** (o teste não muda nada no jogador).
3. Coloque os seguros em `mods.propriedades-estendidas` e `/mp recarregar`.

Se um mod não aceitar os dados direito na hora da troca, a troca é cancelada, o jogador volta como estava e o
console diz qual id tirar da lista.

### ✦ Mods permitidos por mundo

Edite `plugins/MirrorProgress/world-whitelist-mods.yml` e execute `/mp recarregar`. Cada grupo reúne mundos que
compartilham a mesma lista de mods permitidos. Os grupos da whitelist são independentes dos grupos de progresso.
Use os nomes dos mundos no Bukkit/Multiverse e os modids que aparecem antes de `:` no registro do Forge.

```yaml
restricao-absoluta: false
avisos-de-bloqueio: true
grupos:
  plots:
    nome: "Plots"
    mundos:
      - akashic/plotworld
    mods-permitidos: []
    ferramentas-permitidas:
      - "Mekanism:AtomicDisassembler"
      - "allthemodiumlegacy:processing_hammer"
    magias-permitidas: []
    receitas-das-ferramentas:
      - ferramenta: "allthemodiumlegacy:processing_hammer"
        resultados: ["allthemodiumlegacy:stripped_ancient_log"]
  decoracao:
    nome: "Decoração"
    mundos:
      - "akashic/decor_*"
    mods-permitidos: [chisel] # Minecraft + Chisel
```

Os nomes de mundo aceitam `*` e `?`. Nome exato tem prioridade, seguido pelo curinga mais específico.
Em caso de empate entre curingas, vale o primeiro grupo no arquivo. Maiúsculas e minúsculas são equivalentes.
`minecraft` é incluído automaticamente. `mods-permitidos` libera mods inteiros e pode ser omitido.
`quebrar-blocos-de-mods` (padrão `true`) deixa quebrar blocos de mods fora da lista, nos dois modos, desde que a
ferramenta na mão seja permitida; o que cair deles (inclusive o conteúdo de baús e máquinas) e não for permitido no
grupo some em vez de ir para o chão. Com `false`, esses blocos não podem ser quebrados.
Mundos que não correspondem a nenhum grupo ficam livres. Use `"*"` em um grupo para aplicar uma regra geral.

`/mp status` mostra o modo ativo e as listas de cada grupo. O console avisa sobre modids e itens que o Forge não reconhece.
Um erro ao recarregar mantém as listas anteriores. O MirrorProgress rejeita chaves YAML repetidas.
Se o arquivo estiver inválido ou faltar durante uma reinicialização, o plugin recupera a última versão
válida. Quando a recuperação falha, entra em contingência vanilla em todos os mundos até a correção.
Se a leitura do registro Forge falhar na inicialização, as ações que exigem identificar itens e blocos ficam
bloqueadas nos mundos da política em vigor.

O MirrorProgress adiciona opções ausentes a `config.yml`, `mensagens.yml` e `world-whitelist-mods.yml` na
inicialização e ao executar `/mp recarregar`. Cada opção nova entra ao lado das suas vizinhas, com o comentário que
a explica no arquivo do plugin; valores personalizados, grupos, listas, mapas de bloqueios e **todos os comentários**
são preservados. Uma cópia `*.pre-atualizacao` em `backups/configuracao/` guarda o arquivo anterior. Se o arquivo usa um formato que não dá para
editar no lugar (YAML em linha, como `{a: 1}`), ele fica como está, o console lista as opções novas e valem os
padrões do plugin.
Quem atualiza de uma versão antiga recebe `restricao-absoluta: false` (o padrão desde a 1.5) e um aviso no console:
até a 1.4, a whitelist também filtrava inventário, receitas, comandos e canais Forge (use `true` para manter isso).
Desde a versão 1.1.0, `mods-por-mundo.yml` pode ser migrado se `world-whitelist-mods.yml` nunca tiver sido criado.

| `restricao-absoluta` | Comportamento nos mundos da whitelist |
|---|---|
| `false` (padrão) | Restringe uso de itens e blocos, colocação, quebra, ataques com itens bloqueados, disparos, conjurações identificadas, baldes e dispensers (que colocariam fluidos, entidades e projéteis de mods no mundo). Inventário, coleta, bancada, comandos e canais Forge seguem o comportamento do servidor e dos mods. |
| `true` | Aplica também a restrição por dono em entidades-alvo, coleta, inventário, receitas, comandos e canais Forge. |

`avisos-de-bloqueio: false` desativa os avisos da whitelist. Com os avisos ativos, repetir a mesma ação bloqueada
não repete o aviso até passarem cinco segundos sem tentar; um bloqueio de outro mod é avisado na hora. Operações comuns de inventário,
coleta automática e pacotes barrados pelo modo absoluto são silenciosos. `avisos.onde` continua escolhendo
entre actionbar e chat. A permissão `mirrorprogress.mods.ignorar` funciona nos dois modos e vem desativada
por padrão, inclusive para OPs. Os bloqueios de armazenamento compartilhado em `config.yml` continuam a valer.

#### Ferramentas e magias individuais

- `ferramentas-permitidas` permite usar os itens listados, inclusive ao minerar ou atacar. Segure a ferramenta e
  execute `/mp item` para copiar o ID Forge exato, com as maiúsculas e minúsculas do registro. A ferramenta
  também pode entrar na bancada, como ingrediente ou resultado, quando os demais itens são permitidos.
- `magias-permitidas` aceita IDs Forge de itens mágicos e chaves individuais do Ars Magica 2. Para identificar uma
  magia do Ars Magica, segure o pergaminho ou selecione a magia no livro e copie a **Chave da magia ativa** de
  `/mp item`. Cada combinação de formas, componentes e modificadores tem sua própria chave. A integração
  individual do Ars Magica é para pergaminhos e livros.
- No modo absoluto, `receitas-das-ferramentas` libera receitas por ferramenta e resultado exatos, como as do Martelo de
  Processamento. A ferramenta precisa estar em `ferramentas-permitidas` e na receita da bancada. A liberação
  permite os ingredientes exigidos por essa receita e a retirada do resultado da bancada.

Quem tem a permissão `mirrorprogress.liberar` (OP por padrão) edita a whitelist em jogo com `/mp liberar`. Segure o
item no mundo cujo grupo deseja alterar. O comando escreve no `world-whitelist-mods.yml` só a linha nova, no lugar
certo, sem mexer nos comentários nem no resto do arquivo, e aplica a alteração na hora a todos os mundos do grupo.
`/mp liberar receita <ID>` usa a ferramenta na mão e o ID Forge exato do resultado. O comando também inclui a
ferramenta em `ferramentas-permitidas` se necessário. Antes de gravar, o resultado é relido e comparado com a regra
esperada; só num formato que não dá para editar no lugar o arquivo é regravado inteiro, e a versão anterior fica em
`world-whitelist-mods.yml.pre-edicao`. Se houver mudanças de regras no disco, use `/mp recarregar` antes de registrar
novas permissões.

Essas listas permitem o uso direto dos itens e da magia identificada. A verificação de blocos afetados depende
de o servidor emitir os eventos correspondentes, inclusive para ferramentas que mineram em área.

#### Ações Forge, comandos e habilidades

No modo absoluto, o MirrorProgress verifica automaticamente os canais de mods registrados no Forge.
Pacotes do jogador em canais de mods fora da lista são bloqueados antes de chegar ao mod. Isso cobre atalhos,
interfaces e pedidos de sincronização que usam esses canais. Canais de mod sem dono identificado também
são bloqueados. Os canais internos do Minecraft e do Forge usados na conexão continuam disponíveis.
O campo `canais-de-acoes` da versão 1.2.0 pode permanecer no YAML. Agora a regra abrange o canal inteiro.

`mods-de-habilidades` (padrão `[chromaticraft, akashic_chromatic_expansion]`) lista os mods cujas habilidades são
ativadas só por pacotes de rede próprios, sem evento do Forge para cancelar. No modo leve, os pacotes desses mods são
barrados nos grupos que não os permitem (com aviso ao jogador). As habilidades do ChromatiCraft que ficam ligadas
sozinhas (e as do Akashic Chromatic Expansion, que rodam nele) são desligadas a cada meio segundo, do mesmo jeito que o
próprio ChromatiCraft desliga, enquanto o jogador está num desses mundos.

Os dois modos verificam disparos e impactos de projéteis de mods quando o Bukkit identifica o projétil e o
jogador que disparou. Impactos usam o mundo atingido, inclusive se o atirador já tiver mudado de mundo.
O evento de pré-conjuração do Ars Magica também é verificado, preservando mana, habilidades aprendidas e perfis.
No modo leve, ações executadas exclusivamente por pacotes próprios precisam expor um evento ou ter integração
específica. O MirrorProgress mantém o tráfego de mods de inventário, mapa e anticheat nesse modo.

Poderes passivos e efeitos já aplicados, rituais automáticos e ações internas que não passam por um evento ou
canal identificável dependem de integração com o mod. Máquinas já instaladas continuam executando seus ticks.

## 🛠️ Crafts por grupo de mundos (CraftTweaker)

A pasta `plugins/MirrorProgress/crafts/` tem uma pasta por grupo do `config.yml` (ex.: `crafts/skyblock/`), com
scripts `.zs` do CraftTweaker. Eles valem **só nos mundos daquele grupo**, com prioridade máxima. Os mundos sem pasta
usam as receitas normais de `scripts/`.

- Depois que o CraftTweaker carrega os `scripts/` do servidor, o MirrorProgress parte dessas receitas e aplica os
  scripts de cada grupo numa cópia: tirar um craft (`recipes.remove`), trocar, criar outro, mudar a fornalha.
- Nos mundos do grupo, essa cópia substitui as receitas do servidor na bancada dos jogadores e enquanto o servidor
  processa esses mundos (fornalhas, máquinas que craftam sozinhas). Ao sair do grupo, valem as normais.
- Vale por grupo: bancada (`recipes.*`) e fornalha (`furnace.*`). Outros comandos (ModTweaker, oreDict,
  combustível...) são desfeitos na hora, com aviso, para não mudar o servidor inteiro; as transformações de
  ingrediente (`.reuse()`...) não valem por grupo. O NEI continua mostrando as receitas normais.
- **NEI:** com o fork do CraftTweaker que recebe camadas de scripts (`MineTweakerOverlayPacket`), cada jogador recebe
  só os scripts do grupo onde está, aplicados por cima dos normais; ao sair, só eles são desfeitos. O NEI mostra as
  receitas do grupo sem recarregar todos os scripts. Servidor e clientes precisam desse CraftTweaker; sem ele, as
  receitas funcionam mas o NEI mostra as normais.
- `/mp recarregar` ou `/mt reload` relê os scripts. O `/mp` mostra quantas receitas cada grupo muda e os avisos.
- `crafts/_exemplo/skyblock.zs` traz um exemplo comentado: renomeie a pasta para o nome do grupo para ativar.

## 💬 Comandos (staff)

`/mirrorprogress` ou `/mp` — permissão `mirrorprogress.admin` (OP). As telas são desenhadas para o chat padrão do
1.7.10 (320px de largura): título, seções centralizadas, colunas alinhadas ao pixel e, para quem está no jogo, dicas
ao passar o mouse e comandos que se escrevem sozinhos com um clique. No console, o mesmo texto sai sem interação.

| Comando | O que faz |
|---|---|
| `/mp` ou `/mp status` | Painel: alertas, itens, o que é separado, grupos com mundos e jogadores, whitelist e exceções. |
| `/mp ajuda` | Todos os comandos, cada um com explicação no mouse e clique para usar. |
| `/mp info <jogador>` | Em que grupo ele está e os perfis guardados. |
| `/mp ver <jogador> <grupo> [bau]` | Abre o inventário (ou o baú do fim) guardado, só para olhar. |
| `/mp diagnostico <jogador> [testar]` | Dados de mods no jogador e quais são seguros. |
| `/mp backups <jogador> <grupo>` | Versões antigas do perfil. |
| `/mp restaurar <jogador> <grupo> <n>` | Volta o perfil para o backup `n` (o atual vira backup). |
| `/mp recarregar` | Relê `config.yml`, `mensagens.yml` e `world-whitelist-mods.yml`. |
| `/mp item [jogador]` | Mostra o ID Forge do item na mão e a chave da magia ativa, quando disponível. |
| `/mp liberar item` | Adiciona o item na mão a `ferramentas-permitidas` no grupo atual (permissão `mirrorprogress.liberar`). |
| `/mp liberar magia` | Adiciona o item mágico na mão ou a magia ativa do Ars Magica 2 a `magias-permitidas`. |
| `/mp liberar receita <ID Forge do resultado>` | Libera o resultado na bancada quando a receita usa a ferramenta na mão. |

## 📁 Arquivos

| Onde | O quê |
|---|---|
| `world-whitelist-mods.yml` | Whitelist de mods, ferramentas e magias por grupo de mundos. |
| `perfis/<grupo>/<uuid>.yml` | O progresso guardado de cada jogador em cada grupo (dá para abrir e ler). |
| `backups/<grupo>/<uuid>/` | As versões anteriores (as terminadas em `-atual` são do progresso que estava em uso). |
| `logs/trocas-AAAA-MM.log` | Uma linha por troca: quem, de onde, para onde, quantos itens. |

## 🛠️ Para desenvolvedores

```bash
./gradlew build
```

Java 21 (o mesmo do Crucible de produção): records, sealed interfaces, switch moderno, `MethodHandle` no acesso
ao servidor e virtual thread no registro de trocas. O jar sai em `build/libs/`.
`scripts/teste-servidor/` tem o bot e o roteiro do teste num servidor de verdade.

```
src/main/java/com/akashic/mirrorprogress/
├── MirrorProgressPlugin.java   liga tudo; recarregar; modo seguro
├── group/      grupos de mundos e quem pertence a qual (puro, testado)
├── profile/    o perfil, o YAML dele e a gravação atômica com backups (testado)
├── state/      jogador ↔ perfil, e a etiqueta de grupo dentro do .dat
├── swap/       quando e como trocar; o registro de trocas
├── mods/       Baubles e dados de mods (IExtendedEntityProperties)
├── nms/        o pouco do servidor acessado por reflexão (itens com NBT completo)
├── listener/   entrada, saída, mudança de mundo, renascimento
└── command/    /mirrorprogress
```

<p align="center"><sub>Feito para a Rede Akashic ✦</sub></p>
