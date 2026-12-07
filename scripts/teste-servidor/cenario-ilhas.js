// Nether e End das ilhas do HoshiekyBlock: "hoshieky_ilhas/dimensions/nether" e ".../the_end" são do grupo skyblock.
// Quem está no skyblock com itens entra no Nether da ilha e continua com os mesmos itens; no Mundo Principal o
// inventário é outro. Também mede quanto tempo o inventário novo leva para chegar depois da troca de mundo.
// Precisa: plugin-teste/ (/mptest mundo|tp|inv) e "hoshieky_ilhas/*" no grupo skyblock (config de fábrica ou a
// atualização automática de um config antigo). O HoshiekyBlock antigo não cria esses mundos: o teste cria.
const mc = require('minecraft-protocol');
const fml = require('./fml');
const modsExigidos = require('./mods-exigidos');
const { execFileSync } = require('child_process');

const rcon = (...cmds) => execFileSync('python3', ['-I', __dirname + '/rcon.py', ...cmds]).toString().replace(/§./g, '').trim();
const NAME = 'Ilheu';
const ISLANDS = 'hoshieky_ilhas', NETHER = 'hoshieky_ilhas/dimensions/nether', END = 'hoshieky_ilhas/dimensions/the_end';
const sleep = ms => new Promise(r => setTimeout(r, ms));
const results = [];
const check = (ok, what) => { results.push(ok); console.log((ok ? 'OK   ' : 'FALHA') + ' ' + what); };
const inv = () => { const m = rcon(`mptest inv ${NAME}`).match(/^inv (\S+) ?(.*)$/m); return { world: m[1], items: m[2] || '' }; };

(async () => {
  const customPackets = { '1.7': { play: { toClient: { types: {
    packet_set_slot: ['container', [{ name: 'windowId', type: 'i8' }, { name: 'slot', type: 'i16' }, { name: 'raw', type: 'restBuffer' }]],
    packet_window_items: ['container', [{ name: 'windowId', type: 'i8' }, { name: 'raw', type: 'restBuffer' }]],
  } } } } };
  const mods = await modsExigidos('Sonda', { customPackets });
  const c = mc.createClient({ host: '127.0.0.1', port: 25599, username: NAME, version: '1.7.10', tagHost: '\0FML\0', customPackets });
  fml(c, mods);
  let pos = null, respawnAt = null, itemsAfterRespawn = null;
  c.on('position', p => { pos = p; c.write('position', { x: p.x, stance: p.y + 1.62, y: p.y, z: p.z, onGround: true }); });
  c.on('respawn', () => { respawnAt = Date.now(); itemsAfterRespawn = null; });
  const inventoryPacket = () => { if (respawnAt && itemsAfterRespawn === null) itemsAfterRespawn = Date.now() - respawnAt; };
  c.on('window_items', inventoryPacket);
  c.on('set_slot', inventoryPacket);
  c.on('kick_disconnect', p => console.log('expulso: ' + p.reason));
  setInterval(() => { if (pos) c.write('flying', { onGround: true }); }, 50);
  await new Promise(r => c.once('login', r));
  await sleep(5000);
  console.log('   ' + rcon(`mptest mundo ${NETHER} NETHER`) + ' | ' + rcon(`mptest mundo ${END} THE_END`));
  const groups = rcon('mp status');
  rcon(`gamemode 0 ${NAME}`, `effect ${NAME} 11 600 10`, `effect ${NAME} 12 600 1`);
  const go = async world => { respawnAt = null; console.log('   ' + rcon(`mptest tp ${NAME} ${world}`)); await sleep(2500); };

  await go('world');
  rcon(`clear ${NAME}`, `give ${NAME} minecraft:dirt 5`);
  await go(ISLANDS);
  const swapDelay = itemsAfterRespawn;
  rcon(`clear ${NAME}`, `give ${NAME} minecraft:cobblestone 20`);
  await sleep(500);
  let v = inv();
  check(v.world === ISLANDS && v.items === 'COBBLESTONE:20', `skyblock: 20 pedregulhos (${v.world}: ${v.items})`);

  await go(NETHER);
  v = inv();
  check(v.world === NETHER && v.items === 'COBBLESTONE:20', `Nether da ilha: os mesmos 20 pedregulhos (${v.world}: ${v.items})`);
  rcon(`give ${NAME} minecraft:netherrack 3`);
  await go(END);
  v = inv();
  check(v.world === END && v.items === 'COBBLESTONE:20,NETHERRACK:3', `End da ilha: o mesmo inventário (${v.world}: ${v.items})`);

  await go('world');
  v = inv();
  check(v.world === 'world' && v.items === 'DIRT:5', `Mundo Principal: outro inventário, 5 terras (${v.world}: ${v.items})`);
  await go(NETHER);
  v = inv();
  check(v.items === 'COBBLESTONE:20,NETHERRACK:3', `do Mundo Principal direto para o Nether da ilha: inventário do skyblock (${v.items})`);

  console.log(`   do Mundo Principal para a ilha, o inventário novo chegou ${swapDelay} ms depois da troca de mundo`);
  check(swapDelay !== null && swapDelay < 500, 'a troca acontece junto com a troca de mundo (menos de 0,5 s)');

  await go('world');
  rcon(`clear ${NAME}`);
  c.end();
  const failed = results.filter(r => !r).length;
  console.log(`\n${results.length - failed}/${results.length} verificações passaram`);
  process.exit(failed ? 1 : 0);
})();
