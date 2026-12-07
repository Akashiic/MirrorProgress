// Corações do Tinkers (heart canisters no inventário de acessórios) por grupo.
// Cada grupo guarda os seus canisters, e a vida máxima tem que seguir os canisters do grupo em que o jogador está,
// logo depois da troca, sem ele mexer no inventário do Tinkers. A vida atual também não pode ser cortada.
// Precisa: plugin-teste/ (/mptest coracoes|vida), Tinkers no servidor e um mundo do grupo skyblock.
const mc = require('minecraft-protocol');
const fml = require('./fml');
const modsExigidos = require('./mods-exigidos');
const { execFileSync } = require('child_process');

const rcon = (...cmds) => execFileSync('python3', ['-I', __dirname + '/rcon.py', ...cmds]).toString().replace(/§./g, '').trim();
const NAME = 'Coracao';
const SKYBLOCK = process.env.SKYBLOCK || 'hoshieky_ilhas';
const sleep = ms => new Promise(r => setTimeout(r, ms));
const results = [];
const check = (ok, what) => { results.push(ok); console.log((ok ? 'OK   ' : 'FALHA') + ' ' + what); };
function vida() {
  const m = rcon(`mptest vida ${NAME}`).match(/max=([\d.]+) atual=([\d.]+) canisters=(\d+)/);
  return { max: +m[1], atual: +m[2], canisters: +m[3] };
}
const go = async world => { rcon(`mvtp ${NAME} ${world}`, 'mvconfirm'); await sleep(4000); };

(async () => {
  // EndlessIDs: os pacotes de inventário ficam crus (o teste não lê itens pela rede).
  const customPackets = { '1.7': { play: { toClient: { types: {
    packet_set_slot: ['container', [{ name: 'windowId', type: 'i8' }, { name: 'slot', type: 'i16' }, { name: 'raw', type: 'restBuffer' }]],
    packet_window_items: ['container', [{ name: 'windowId', type: 'i8' }, { name: 'raw', type: 'restBuffer' }]],
  } } } } };
  const mods = await modsExigidos('Sonda', { customPackets });
  const c = mc.createClient({ host: '127.0.0.1', port: 25599, username: NAME, version: '1.7.10', tagHost: '\0FML\0', customPackets });
  fml(c, mods);
  let pos = null;
  c.on('position', p => { pos = p; c.write('position', { x: p.x, stance: p.y + 1.62, y: p.y, z: p.z, onGround: true }); });
  c.on('kick_disconnect', p => console.log('expulso: ' + p.reason));
  setInterval(() => { if (pos) c.write('flying', { onGround: true }); }, 50);
  await new Promise(r => c.once('login', r));
  await sleep(5000);
  rcon(`gamemode 0 ${NAME}`, `effect ${NAME} 11 600 10`);
  await go('world');
  rcon(`mptest coracoes ${NAME} 0`);
  await go(SKYBLOCK);
  rcon(`mptest coracoes ${NAME} 0`);
  await go('world');

  rcon(`mptest coracoes ${NAME} 5`);
  await sleep(1000);
  let v = vida();
  check(v.max === 30 && v.atual === 30, `padrão com 5 canisters: vida 30/30 (${v.atual}/${v.max})`);

  await go(SKYBLOCK);
  v = vida();
  check(v.canisters === 0 && v.max === 20, `skyblock sem canisters: vida máxima 20 (${v.max}, canisters ${v.canisters})`);
  rcon(`mptest coracoes ${NAME} 3`);
  await sleep(1000);
  v = vida();
  check(v.max === 26 && v.atual === 26, `skyblock com 3 canisters: vida 26/26 (${v.atual}/${v.max})`);

  await go('world');
  v = vida();
  check(v.canisters === 5 && v.max === 30, `de volta ao padrão: 5 canisters e vida máxima 30 (${v.canisters}, ${v.max})`);
  check(v.atual === 30, `de volta ao padrão: a vida volta inteira, sem corte (${v.atual})`);

  await go(SKYBLOCK);
  v = vida();
  check(v.canisters === 3 && v.max === 26 && v.atual === 26, `de volta ao skyblock: 3 canisters e vida 26/26 (${v.canisters}, ${v.atual}/${v.max})`);

  rcon(`mptest coracoes ${NAME} 0`);
  await go('world');
  rcon(`mptest coracoes ${NAME} 0`);
  c.end();
  const failed = results.filter(r => !r).length;
  console.log(`\n${results.length - failed}/${results.length} verificações passaram`);
  process.exit(failed ? 1 : 0);
})();
