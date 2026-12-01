// Estados de mods que mudam o jogador: android (Matter Overdrive), vampiro e lobisomem (Witchery) e pesquisas
// (Thaumcraft). Cada grupo tem o seu: android no padrão é humano no skyblock, e vice-versa.
// Precisa do plugin de teste (plugin-teste/) e dos mods no servidor; um jogador novo a cada rodada.
//   node cenario-estados.js
const mc = require('minecraft-protocol');
const fml = require('./fml');
const modsExigidos = require('./mods-exigidos');
const { execFileSync } = require('child_process');

const NAME = 'E' + Date.now().toString(36).slice(-8);
const wait = ms => new Promise(r => setTimeout(r, ms));
const rcon = (...c) => execFileSync('python3', ['-I', __dirname + '/rcon.py', ...c]).toString().replace(/§./g, '');
const failures = [];
const check = (cond, what) => { console.log(cond ? 'OK    ' : 'FALHOU', what); if (!cond) failures.push(what); };
const states = () => {
  const line = rcon(`mptest estados ${NAME}`).split('\n').find(l => l.includes('android=')) || '';
  const get = k => (line.match(new RegExp(k + '=(\\S+)')) || [])[1];
  return { android: get('android'), vampiro: get('vampiro'), lobisomem: get('lobisomem'), pesquisa: get('pesquisa'),
    nivel: get('nivelmagico'), pontos: get('pontos'), afinidade: get('afinidade'), rift: get('rift'), line: line.trim() };
};

(async () => {
  const mods = await modsExigidos();
  const c = mc.createClient({ host: '127.0.0.1', port: 25599, username: NAME, version: '1.7.10', tagHost: '\0FML\0' });
  fml(c, mods);
  c.on('error', () => {});
  c.on('kick_disconnect', p => console.log('KICK', p.reason));
  c.on('position', p => c.write('position_look', { x: p.x, stance: p.y - 1.62, y: p.y, z: p.z, yaw: p.yaw, pitch: p.pitch, onGround: true }));
  let ticker = null;
  c.on('login', () => { ticker = setInterval(() => { try { c.write('flying', { onGround: true }); } catch (e) { /* fechado */ } }, 50); });
  c.on('end', () => clearInterval(ticker));
  await wait(6000);

  rcon(`mv tp ${NAME} world`); await wait(2000);
  rcon(`mptest estado ${NAME} android`, `mptest estado ${NAME} vampiro`, `mptest estado ${NAME} pesquisa`,
    `mptest estado ${NAME} arsmagica padrao`); await wait(1000);
  let s = states(); console.log('   padrão:', s.line);
  check(s.android === 'true' && s.vampiro === '3' && s.pesquisa === 'true', 'no padrão virou android, vampiro e aprendeu uma pesquisa');
  const AM_PADRAO = st => st.nivel === '10' && st.pontos === '7' && st.afinidade === '0.5' && st.rift === 'rift-padrao';
  const AM_NOVO = st => st.nivel !== '10' && st.pontos !== '7' && st.afinidade !== '0.5' && !String(st.rift).startsWith('rift-padrao');
  check(AM_PADRAO(s), 'Ars Magica no padrão: nível mágico 10, 7 pontos, afinidade de fogo 50 (o mod guarda 0.5), item no Rift');

  const diag = rcon(`mp diagnostico ${NAME} testar`);
  const IDS = ['AndroidPlayer', 'WitcheryExtendedPlayer', 'ArsMagicaExProps', 'SpellKnowledgeData', 'AffinityData',
    'ArsMagicaVoidStorage', 'ArsMagicaVoiceVault'];
  console.log(diag.split('\n').filter(l => IDS.some(id => l.includes(id))).map(l => '   ' + l.trim().slice(0, 170)).join('\n'));
  check(IDS.every(id => new RegExp(id + '.*seguro').test(diag)), 'diagnóstico: Matter Overdrive, Witchery e Ars Magica seguros');

  rcon(`mv tp ${NAME} hoshieky_ilhas`); await wait(3000);
  s = states(); console.log('   skyblock:', s.line);
  check(s.android === 'false' && s.vampiro === '0' && s.lobisomem === '0' && s.pesquisa === 'false', 'no skyblock é humano normal e sem a pesquisa do padrão');
  check(AM_NOVO(s), 'Ars Magica no skyblock: começa do zero (nível, pontos, afinidade e Rift do padrão não vieram)');

  rcon(`mptest estado ${NAME} lobisomem`); await wait(1000);
  rcon(`mv tp ${NAME} world`); await wait(3000);
  s = states(); console.log('   padrão:', s.line);
  check(s.android === 'true' && s.vampiro === '3' && s.lobisomem === '0' && s.pesquisa === 'true', 'de volta ao padrão: android, vampiro e a pesquisa; o lobisomem do skyblock não veio');
  check(AM_PADRAO(s), 'Ars Magica de volta ao padrão: tudo como era');

  rcon(`mv tp ${NAME} hoshieky_ilhas`); await wait(3000);
  s = states(); console.log('   skyblock:', s.line);
  check(s.android === 'false' && s.vampiro === '0' && s.lobisomem === '2' && s.pesquisa === 'false', 'de volta ao skyblock: lobisomem (virou lá), não é android nem vampiro');
  check(AM_NOVO(s), 'Ars Magica de volta ao skyblock: nada do padrão');

  rcon(`mv tp ${NAME} world`); await wait(2000);
  c.end(); await wait(1000);
  console.log(failures.length ? `${failures.length} FALHA(S)` : 'TUDO CERTO');
  process.exit(failures.length ? 1 : 0);
})();
