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
const KEYS = ['baubles', 'cosarmor', 'aether', 'backhand', 'mochila'];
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
    c.on('position', p => c.write('position_look', { x: p.x, stance: p.y - 1.62, y: p.y, z: p.z, yaw: p.yaw, pitch: p.pitch, onGround: true }));
    let ticker = null;
    c.on('login', () => { ticker = setInterval(() => { try { c.write('flying', { onGround: true }); } catch (e) { /* fechado */ } }, 50); });
    c.on('end', () => clearInterval(ticker));
    setTimeout(() => resolve(c), 6000);
  });
}

(async () => {
  const A = await connect(await modsExigidos());

  rcon('mv tp Hoshi world'); await wait(2000);
  rcon(`mptest put Hoshi ${P}`); await wait(1000);
  let s = show();
  console.log('   padrão:', s);
  check(all(s, P), 'itens de teste colocados em todos os slots de mods no padrão');

  const diag = rcon('mp diagnostico Hoshi testar');
  console.log(diag.split('\n').filter(l => /aether_legacy:player_aether|abp\.property/.test(l)).map(l => '   ' + l.trim()).join('\n'));
  check(/aether_legacy:player_aether.*seguro/.test(diag) && /abp\.property.*seguro/.test(diag), 'diagnóstico: Aether e Adventure Backpacks seguros');

  rcon('mv tp Hoshi hoshieky_ilhas'); await wait(3000);
  s = show();
  console.log('   skyblock:', s);
  check(none(s, P), 'no skyblock: nenhum item de mod do padrão veio junto');
  rcon(`mptest put Hoshi ${S}`); await wait(1000);

  rcon('mv tp Hoshi world'); await wait(3000);
  s = show();
  console.log('   padrão:', s);
  check(all(s, P), 'de volta ao padrão: cada slot de mod com o item do padrão');

  rcon('mv tp Hoshi hoshieky_ilhas'); await wait(3000);
  s = show();
  console.log('   skyblock:', s);
  check(all(s, S) && none(s, P), 'de volta ao skyblock: cada slot de mod com o item do skyblock');

  rcon('mv tp Hoshi world'); await wait(2000);
  A.end(); await wait(1000);
  console.log(failures.length ? `${failures.length} FALHA(S)` : 'TUDO CERTO');
  process.exit(failures.length ? 1 : 0);
})();
