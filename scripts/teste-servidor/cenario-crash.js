// Crash no meio do caminho: o servidor é morto com kill -9 logo depois de uma troca, antes de salvar o jogador.
//   node cenario-crash.js antes     prepara (64 diamantes no padrão, 7 maçãs no skyblock), troca e avisa a hora do kill
//   (mate o servidor com kill -9 e ligue de novo)
//   node cenario-crash.js depois    confere que nada sumiu nem duplicou
const mc = require('minecraft-protocol');
const fml = require('./fml');
const { execFileSync } = require('child_process');

const phase = process.argv[2];
const wait = ms => new Promise(r => setTimeout(r, ms));
const rcon = (...c) => execFileSync('python3', ['-I', __dirname + '/rcon.py', ...c]).toString();
const failures = [];
const check = (cond, what) => { console.log(cond ? 'OK    ' : 'FALHOU', what); if (!cond) failures.push(what); };

function bot() {
  const c = mc.createClient({ host: '127.0.0.1', port: 25599, username: 'Hoshi', version: '1.7.10', tagHost: '\0FML\0' });
  fml(c, []);
  c.inv = new Array(45).fill(null);
  const put = (s, it) => { if (s >= 0 && s < 45) c.inv[s] = it && it.blockId !== -1 ? it : null; };
  c.on('window_items', p => { if (p.windowId === 0) p.items.forEach((it, i) => put(i, it)); });
  c.on('set_slot', p => { if (p.windowId === 0) put(p.slot, p.item); });
  c.on('position', p => c.write('position_look', { x: p.x, stance: p.y - 1.62, y: p.y, z: p.z, yaw: p.yaw, pitch: p.pitch, onGround: true }));
  c.on('error', () => {});
  return c;
}
const count = (c, id) => c.inv.reduce((n, it) => n + (it && it.blockId === id ? it.itemCount : 0), 0);

(async () => {
  const A = bot();
  await wait(5000);
  if (phase === 'antes') {
    rcon('mv tp Hoshi hoshieky_ilhas'); await wait(1500);
    rcon('clear Hoshi', 'give Hoshi apple 7'); await wait(500);
    rcon('mv tp Hoshi world'); await wait(1500);
    rcon('clear Hoshi', 'give Hoshi diamond 64'); await wait(500);
    rcon('save-all'); await wait(2000);          // o .dat no disco: no padrão, com 64 diamantes
    rcon('save-off');                             // daqui em diante o Minecraft não grava mais nada
    rcon('mv tp Hoshi hoshieky_ilhas'); await wait(1000);
    check(count(A, 260) === 7 && count(A, 264) === 0, `trocou para o skyblock (${count(A, 260)} maçãs)`);
    console.log('MATE O SERVIDOR AGORA (kill -9)');
    await wait(60000);
  } else {
    const d = count(A, 264), a = count(A, 260);
    console.log(`voltou do crash com ${d} diamantes e ${a} maçãs`);
    rcon('mv tp Hoshi world'); await wait(2000);
    const d1 = count(A, 264), a1 = count(A, 260);
    rcon('mv tp Hoshi hoshieky_ilhas'); await wait(2000);
    const d2 = count(A, 264), a2 = count(A, 260);
    check(d1 === 64 && a1 === 0, `padrão: 64 diamantes e nenhuma maçã (${d1} / ${a1})`);
    check(d2 === 0 && a2 === 7, `skyblock: 7 maçãs e nenhum diamante (${a2} / ${d2})`);
    check(d1 + d2 === 64 && a1 + a2 === 7, 'nada sumiu e nada duplicou');
    console.log(failures.length ? 'FALHOU' : 'TUDO CERTO');
    A.end(); await wait(500);
    process.exit(failures.length ? 1 : 0);
  }
})();
