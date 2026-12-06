// Crafts por grupo (crafts/<grupo>/*.zs) e a camada de scripts que o NEI de cada jogador recebe.
//
// Precisa: o CraftTweaker do fork (com MineTweakerOverlayPacket), o MirrorProgress, os scripts em
// plugins/MirrorProgress/crafts/padrao/ que removem os crafts do Ex Nihilo, e um mundo do grupo skyblock
// (hoshieky_ilhas). O bot monta 4 pedaços de minério de ferro do Ex Nihilo na grade 2x2 do inventário:
//   - no mundo padrão o craft foi removido: a grade não pode dar resultado, e o cliente recebe a camada "padrao";
//   - no skyblock vale o craft normal (cascalho de ferro), e o cliente recebe a camada vazia.
const mc = require('minecraft-protocol');
const fml = require('./fml');
const modsExigidos = require('./mods-exigidos');
const { execFileSync } = require('child_process');

const rcon = async (...cmds) => execFileSync('python3', ['-I', __dirname + '/rcon.py', ...cmds]).toString()
  .replace(/§./g, '').trim();

const NAME = 'Crafts';
const PIECE = process.env.PECA || 'exnihilo:exnihilo.iron_broken';
const SKYBLOCK = process.env.SKYBLOCK || 'hoshieky_ilhas';
const sleep = ms => new Promise(r => setTimeout(r, ms));
const results = [];
const check = (ok, what) => { results.push([ok, what]); console.log((ok ? 'OK   ' : 'FALHA') + ' ' + what); };

function readVarint(buf, o) { let n = 0, s = 0, b; do { b = buf[o++]; n |= (b & 0x7f) << s; s += 7; } while (b & 0x80); return [n, o]; }
function readUtf(buf, o) { let n; [n, o] = readVarint(buf, o); return [buf.toString('utf8', o, o + n), o + n]; }

/** MineTweakerOverlayPacket: discriminator 3, layer name, then name + content of each script. */
function decodeLayer(data) {
  const d = Buffer.from(data);
  if (d[0] !== 3) return null;
  let o = 1, layer, count;
  [layer, o] = readUtf(d, o);
  count = d.readInt32BE(o); o += 4;
  const scripts = {};
  for (let i = 0; i < count; i++) {
    let name; [name, o] = readUtf(d, o);
    const len = d.readInt32BE(o); o += 4;
    scripts[name] = d.toString('utf8', o, o + len); o += len;
  }
  return { layer, scripts };
}

(async () => {
  const mods = await modsExigidos('Sonda');
  console.log(`servidor exige ${mods.length} mods`);
  const client = mc.createClient({ host: '127.0.0.1', port: 25599, username: NAME, version: '1.7.10', tagHost: '\0FML\0' });
  fml(client, mods);
  const layers = [];
  const slots = {};
  let pos = null;
  client.on('custom_payload', p => {
    if (p.channel === 'MineTweaker3') {
      const layer = decodeLayer(p.data);
      if (layer) layers.push(layer);
    }
  });
  client.on('set_slot', p => { if (p.windowId === 0) slots[p.slot] = p.item; });
  client.on('window_items', p => { if (p.windowId === 0) p.items.forEach((it, i) => { slots[i] = it; }); });
  client.on('position', p => {
    pos = p;
    client.write('position', { x: p.x, stance: p.y + 1.62, y: p.y, z: p.z, onGround: true });
  });
  client.on('kick_disconnect', p => console.log('expulso: ' + p.reason));
  client.on('error', e => console.log('erro: ' + e.message));
  setInterval(() => { if (pos) client.write('flying', { onGround: true }); }, 50);
  await new Promise(r => client.once('login', r));
  console.log('entrou');

  let action = 1;
  const click = (slot, button, mode = 0) => client.write('window_click', {
    windowId: 0, slot, mouseButton: button, action: action++, mode, item: { blockId: -1 } });
  const empty = it => !it || it.blockId === -1 || it.blockId === undefined;

  async function craftTest(where, expectResult) {
    for (let s = 0; s <= 44; s++) delete slots[s];
    await rcon(`clear ${NAME}`);
    await sleep(500);
    await rcon(`give ${NAME} ${PIECE} 4`);
    await sleep(1500);
    const from = Object.keys(slots).map(Number).find(s => s >= 9 && !empty(slots[s]));
    if (from === undefined) { check(false, `${where}: o bot não recebeu ${PIECE}`); return; }
    click(from, 0);           // pega a pilha
    await sleep(200);
    for (const s of [1, 2, 3, 4]) { click(s, 1); await sleep(200); } // um em cada casa da grade 2x2
    await sleep(1500);
    const result = slots[0];
    if (expectResult) check(!empty(result), `${where}: a grade dá resultado (id ${empty(result) ? '-' : result.blockId})`);
    else check(empty(result), `${where}: a grade não dá resultado (craft removido no grupo)`);
    click(-999, 0);           // devolve o que está no cursor para fora
    await rcon(`clear ${NAME}`);
  }

  await sleep(6000);
  const padrao = layers.at(-1);
  check(padrao && padrao.layer === 'padrao', `ao entrar no mundo padrão recebe a camada "padrao" (${layers.map(l => l.layer || '""').join(', ') || 'nenhuma'})`);
  if (padrao) {
    const text = Object.values(padrao.scripts).join('\n');
    check(/recipes\.remove\(<exnihilo:/.test(text), `a camada leva os scripts do grupo (${Object.keys(padrao.scripts).join(', ')})`);
  }
  await craftTest('mundo padrão', false);

  layers.length = 0;
  console.log(await rcon(`mv tp ${NAME} ${SKYBLOCK}`));
  await sleep(4000);
  const sky = layers.at(-1);
  check(sky && sky.layer === '' && Object.keys(sky.scripts).length === 0, `ao entrar no skyblock recebe a camada vazia (${layers.map(l => JSON.stringify(l.layer)).join(', ') || 'nenhuma'})`);
  await craftTest('skyblock', true);

  layers.length = 0;
  console.log(await rcon(`mv tp ${NAME} world`));
  await sleep(4000);
  check(layers.at(-1) && layers.at(-1).layer === 'padrao', 'ao voltar ao mundo padrão recebe de novo a camada "padrao"');
  await craftTest('mundo padrão (de volta)', false);

  client.end();
  const failed = results.filter(r => !r[0]).length;
  console.log(`\n${results.length - failed}/${results.length} verificações passaram`);
  process.exit(failed ? 1 : 0);
})();
