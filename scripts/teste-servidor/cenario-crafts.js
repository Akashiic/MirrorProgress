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
  // EndlessIDs (no TEOF) escreve o id do item com 4 bytes em vez de 2. Só os pacotes de inventário que este teste usa
  // são lidos e escritos aqui, com o id no tamanho certo (ENDLESSIDS=0 para um servidor sem ele).
  const idBytes = process.env.ENDLESSIDS === '0' ? 2 : 4;
  const customPackets = { '1.7': {
    play: {
      toClient: { types: {
        packet_set_slot: ['container', [{ name: 'windowId', type: 'i8' }, { name: 'slot', type: 'i16' },
          { name: 'raw', type: 'restBuffer' }]],
        packet_window_items: ['container', [{ name: 'windowId', type: 'i8' }, { name: 'raw', type: 'restBuffer' }]],
      } },
      toServer: { types: { packet_window_click: ['container', [{ name: 'windowId', type: 'i8' }, { name: 'slot', type: 'i16' },
        { name: 'mouseButton', type: 'i8' }, { name: 'action', type: 'i16' }, { name: 'mode', type: 'i8' },
        { name: 'raw', type: 'restBuffer' }]] } },
    } } };
  const mods = await modsExigidos('Sonda', { customPackets });
  console.log(`servidor exige ${mods.length} mods`);
  const client = mc.createClient({ host: '127.0.0.1', port: 25599, username: NAME, version: '1.7.10', tagHost: '\0FML\0',
    customPackets });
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
  // The item id is all this test needs: -1 is an empty slot.
  client.on('set_slot', p => {
    if (p.windowId !== 0 || !p.raw) return;
    const raw = Buffer.from(p.raw);
    slots[p.slot] = readItem(raw, 0)[0];
    if (process.env.DEBUG) console.log(`set_slot ${p.slot} -> ${slots[p.slot].blockId} (${raw.toString('hex')})`);
  });
  /** One item from a slot buffer: id (-1 = empty), then count, damage and gzipped NBT (length -1 = none). */
  function readItem(buf, o) {
    const id = idBytes === 4 ? buf.readInt32BE(o) : buf.readInt16BE(o);
    let end = o + idBytes;
    if (id !== -1) {
      const nbt = buf.readInt16BE(end + 3);
      end += 5 + (nbt > 0 ? nbt : 0);
    }
    return [{ blockId: id, raw: buf.subarray(o, end) }, end];
  }
  client.on('window_items', p => {
    if (p.windowId !== 0 || !p.raw) return;
    const buf = Buffer.from(p.raw);
    const count = buf.readInt16BE(0);
    let o = 2;
    for (let i = 0; i < count; i++) {
      let item; [item, o] = readItem(buf, o);
      slots[i] = item;
    }
  });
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
  // A click the server disagrees with must be acknowledged, or it ignores every later click in that window.
  client.on('transaction', p => {
    if (process.env.DEBUG) console.log('transaction', JSON.stringify(p));
    if (!p.accepted) client.write('transaction', { windowId: p.windowId, action: p.action, accepted: true });
  });
  const click = (slot, button, mode = 0) => process.env.DEBUG && console.log(`click ${slot} ${button}`) || client.write('window_click', {
    windowId: 0, slot, mouseButton: button, action: action++, mode,
    raw: (slots[slot] && slots[slot].raw) || Buffer.alloc(idBytes, 0xff) }); // what the client believes is in the slot
  const empty = it => !it || it.blockId === -1 || it.blockId === undefined;

  async function craftTest(where, expectResult, piece = PIECE) {
    for (let s = 0; s <= 44; s++) delete slots[s];
    await rcon(`clear ${NAME}`);
    await sleep(500);
    await rcon(`give ${NAME} ${piece} 4`);
    await sleep(1500);
    const from = Object.keys(slots).map(Number).find(s => s >= 9 && !empty(slots[s]));
    if (from === undefined) { check(false, `${where}: o bot não recebeu ${piece}`); return; }
    click(from, 0);           // pega a pilha
    await sleep(200);
    for (const s of [1, 2, 3, 4]) { click(s, 1); await sleep(200); } // um em cada casa da grade 2x2
    await sleep(1000);
    // The client works the result out by itself in 1.7.10: take it (shift-click) and see whether the grid was used.
    click(0, 0, 1);
    await sleep(1000);
    // Accepted clicks are not echoed back. Claim a wrong item on an empty slot: the server refuses the click and
    // sends the whole inventory as it really is.
    for (const s of [1, 2, 3, 4]) delete slots[s];
    const stone = Buffer.alloc(idBytes + 5);
    if (idBytes === 4) stone.writeInt32BE(1, 0); else stone.writeInt16BE(1, 0);
    stone.writeInt8(1, idBytes); stone.writeInt16BE(0, idBytes + 1); stone.writeInt16BE(-1, idBytes + 3);
    client.write('window_click', { windowId: 0, slot: 44, mouseButton: 0, action: action++, mode: 0, raw: stone });
    await sleep(1500);
    if ([1, 2, 3, 4].some(s => slots[s] === undefined)) { check(false, `${where}: o servidor não reenviou o inventário`); return; }
    const used = [1, 2, 3, 4].every(s => empty(slots[s]));
    if (expectResult) check(used, `${where}: o craft acontece (a grade foi consumida)`);
    else check(!used, `${where}: o craft não acontece (os 4 itens ficam na grade)`);
    await rcon(`clear ${NAME}`);
  }

  await sleep(6000);
  const padrao = layers.at(-1);
  check(padrao && padrao.layer === 'padrao', `ao entrar no mundo padrão recebe a camada "padrao" (${layers.map(l => l.layer || '""').join(', ') || 'nenhuma'})`);
  if (padrao) {
    const text = Object.values(padrao.scripts).join('\n');
    check(/recipes\.remove\(<exnihilo:/.test(text), `a camada leva os scripts do grupo (${Object.keys(padrao.scripts).join(', ')})`);
  }
  await craftTest('controle no mundo padrão (4 tábuas = mesa de trabalho)', true, 'minecraft:planks');
  await craftTest('mundo padrão', false);

  layers.length = 0;
  console.log(await rcon(`mvtp ${NAME} ${SKYBLOCK}`, 'mvconfirm'));
  await sleep(4000);
  const sky = layers.at(-1);
  check(sky && sky.layer === '' && Object.keys(sky.scripts).length === 0, `ao entrar no skyblock recebe a camada vazia (${layers.map(l => JSON.stringify(l.layer)).join(', ') || 'nenhuma'})`);
  await craftTest('controle no skyblock (4 tábuas = mesa de trabalho)', true, 'minecraft:planks');
  await craftTest('skyblock', true);

  layers.length = 0;
  console.log(await rcon(`mvtp ${NAME} world`, 'mvconfirm'));
  await sleep(4000);
  check(layers.at(-1) && layers.at(-1).layer === 'padrao', 'ao voltar ao mundo padrão recebe de novo a camada "padrao"');
  await craftTest('mundo padrão (de volta)', false);

  client.end();
  const failed = results.filter(r => !r[0]).length;
  console.log(`\n${results.length - failed}/${results.length} verificações passaram`);
  process.exit(failed ? 1 : 0);
})();
