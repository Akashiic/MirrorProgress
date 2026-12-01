# Teste num servidor de verdade

Um bot entra num servidor 1.7.10 híbrido com o MirrorProgress e o Multiverse, passa de um grupo para o outro, e o
roteiro confere pelo que o servidor manda ao cliente que cada grupo tem o seu progresso.

| Arquivo | O que faz |
|---|---|
| `cenario.js` | Ida e volta padrão ↔ skyblock (inventário, espada com nome/encantamento, XP, efeitos); entrar direto em outro grupo (o mundo do skyblock descarregado); morrer no skyblock e renascer no padrão; 10 trocas seguidas. |
| `cenario-crash.js` | `antes`: prepara, desliga o salvamento e troca de grupo. Mate o servidor com `kill -9`, ligue de novo, e `depois` confere que nada sumiu nem duplicou. |
| `rcon.py` | Cliente RCON sem dependências (os roteiros mandam comandos ao servidor por ele). |
| `fml.js` | O aperto de mão FML (Forge 1.7.10) que o servidor exige do cliente (do HoshiekyBlock). |

## Montando o servidor

Foi usado o KCauldron 1.7.10-1614 (mesma família do Crucible) com Java 8; no Crucible de produção funciona igual.

1. O jar do servidor, `eula=true`, e no `server.properties`: `online-mode=false`, `server-port=25599`,
   `enable-rcon=true`, `rcon.port=25598`, `rcon.password=teste123`.
2. Em `plugins/`: `Multiverse-Core` e o `MirrorProgress`.
3. Crie o mundo do skyblock: `mv create hoshieky_ilhas normal -t FLAT`; e deixe em paz: `difficulty 0`.

## Rodando

```bash
npm install
```

```bash
node cenario.js cenario.log
```

```bash
node cenario-crash.js antes
```

(mate o servidor com `kill -9`, ligue de novo)

```bash
node cenario-crash.js depois
```
