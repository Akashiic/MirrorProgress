// Inventários de mods do modpack (Baubles Expanded, Cosmetic Armor Reworked, Aether, Backhand, Adventure Backpacks)
// seguindo o grupo. Precisa do plugin de teste (plugin-teste/) e dos mods no servidor; veja README.md.
//   node cenario-mods.js
const mc = require('minecraft-protocol');
const fml = require('./fml');
const modsExigidos = require('./mods-exigidos');
const { execFileSync } = require('child_process');

const wait = ms => new Promise(r => setTimeout(r, ms));
const rcon = (...c) => execFileSync('python3', ['-I', __dirname + '/rcon.py', ...c]).toString().replace(/§./g, '');
const failures = [];
const check = (cond, what) => { console.log(cond ? 'OK    ' : 'FALHOU', what); if (!cond) failures.push(what); };
const show = () => { const out = rcon('mptest show Hoshi'); const line = out.split('\n').find(l => l.includes('baubles=')) || out; return line.trim(); };
const KEYS = ['baubles', 'cosarmor', 'aether', 'backhand', 'mochila', 'galacticraft', 'tinkers', 'tinkersacc'];
const all = (line, value) => KEYS.every(k => line.includes(`${k}=${k}-${value}`));
const none = (line, value) => KEYS.every(k => !line.includes(`${k}-${value}`));
// Marcas novas a cada rodada, para o roteiro poder rodar várias vezes.
const RUN = Date.now().toString(36);
const P = 'padrao' + RUN;
const S = 'skyblock' + RUN;

function connect(mods) {
  return new Promise(resolve => {
    const c = mc.createClient({ host: '127.0.0.1', port: 25599, username: 'Hoshi', version: '1.7.10', tagHost: '\0FML\0' });
    fml(c, mods);
    c.on('error', () => {});
    c.on('kick_disconnect', p => console.log('KICK', p.reason));
    c.on('position', p => { c.pos = p; c.write('position_look', { x: p.x, stance: p.y - 1.62, y: p.y, z: p.z, yaw: p.yaw, pitch: p.pitch, onGround: true }); });
    c.chatLog = [];
    c.on('chat', p => { try { const o = JSON.parse(p.message); c.chatLog.push(((o.text || '') + (o.extra || []).map(e => e.text || e).join('')).replace(/§./g, '')); } catch (e) { /* ignore */ } });
    let ticker = null;
    c.on('login', () => { ticker = setInterval(() => { try { c.write('flying', { onGround: true }); } catch (e) { /* fechado */ } }, 50); });
    c.on('end', () => clearInterval(ticker));
    setTimeout(() => resolve(c), 6000);
  });
}

(async () => {
  const A = await connect(await modsExigidos());

  rcon('mvtp Hoshi world', 'mvconfirm'); await wait(2000);
  rcon(`mptest put Hoshi ${P}`); await wait(1000);
  let s = show();
  console.log('   padrão:', s);
  check(all(s, P), 'itens de teste colocados em todos os slots de mods no padrão');

  const diag = rcon('mp diagnostico Hoshi testar');
  const IDS = ['aether_legacy:player_aether', 'abp.property', 'GCPlayerStats', 'TConstruct'];
  console.log(diag.split('\n').filter(l => IDS.some(id => l.includes(id))).map(l => '   ' + l.trim().slice(0, 160)).join('\n'));
  check(IDS.every(id => new RegExp(id.replace('.', '\\.') + '.*seguro').test(diag)), 'diagnóstico: Aether, Adventure Backpacks, Galacticraft e Tinkers seguros');

  rcon('mvtp Hoshi hoshieky_ilhas', 'mvconfirm'); await wait(3000);
  s = show();
  console.log('   skyblock:', s);
  check(none(s, P), 'no skyblock: nenhum item de mod do padrão veio junto');
  rcon(`mptest put Hoshi ${S}`); await wait(1000);

  rcon('mvtp Hoshi world', 'mvconfirm'); await wait(3000);
  s = show();
  console.log('   padrão:', s);
  check(all(s, P), 'de volta ao padrão: cada slot de mod com o item do padrão');

  rcon('mvtp Hoshi hoshieky_ilhas', 'mvconfirm'); await wait(3000);
  s = show();
  console.log('   skyblock:', s);
  check(all(s, S) && none(s, P), 'de volta ao skyblock: cada slot de mod com o item do skyblock');

  // Bloqueio: um baú do EnderStorage não pode ser colocado no skyblock (guarda itens compartilhados entre mundos).
  const tryPlace = async world => {
    if (world === 'ilha') {
      A.write('chat', { message: '/ilha casa' }); // na própria ilha, onde o HoshiekyBlock deixa construir
      await wait(7000);
    } else {
      rcon(`mvtp Hoshi ${world}`, 'mvconfirm'); await wait(2500);
    }
    rcon('clear Hoshi', 'give Hoshi EnderStorage:enderChest 1'); await wait(800);
    A.write('held_item_slot', { slotId: 0 });
    A.chatLog.length = 0;
    // Uma pedra 2 blocos à frente, um abaixo dos pés, no mundo do jogador; o bot clica no topo dela.
    const at = rcon('mptest pedra Hoshi 0 -1 2').match(/bloco (-?\d+) (-?\d+) (-?\d+)/).slice(1).map(Number);
    const [x, y, z] = at;
    await wait(300);
    A.write('block_place', { location: { x, y, z }, direction: 1, heldItem: { blockId: -1 }, cursorX: 8, cursorY: 16, cursorZ: 8 });
    await wait(1500);
    const placed = rcon('mptest bloco Hoshi 0 -1 2');
    rcon('mptest limpar Hoshi 0 -1 2', 'clear Hoshi');
    if (process.env.DEBUG) console.log("   [debug]", world, JSON.stringify({ x, y, z }), placed.trim().split("\n").pop(), JSON.stringify(A.chatLog));
    return { placed: !/acima=AIR/.test(placed), blockedMsg: A.chatLog.some(l => l.includes('não funciona neste mundo')) };
  };
  const sky = await tryPlace('ilha');
  check(!sky.placed && sky.blockedMsg, `skyblock (na própria ilha): baú do EnderStorage barrado (colocado: ${sky.placed}, aviso: ${sky.blockedMsg})`);
  const main = await tryPlace('world');
  check(main.placed, `padrão: baú do EnderStorage funciona normalmente (colocado: ${main.placed})`);

  rcon('mvtp Hoshi world', 'mvconfirm'); await wait(2000);
  A.end(); await wait(1000);
  console.log(failures.length ? `${failures.length} FALHA(S)` : 'TUDO CERTO');
  process.exit(failures.length ? 1 : 0);
})();
