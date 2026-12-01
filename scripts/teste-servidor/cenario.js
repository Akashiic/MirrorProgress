// Teste de ponta a ponta do MirrorProgress num servidor 1.7.10 híbrido de verdade.
// Um bot (Hoshi) passa entre o grupo "padrao" (world) e o "skyblock" (hoshieky_ilhas) e o script confere, pelo
// que o servidor manda ao cliente, que cada grupo tem o seu inventário, XP e efeitos, sem perder nem duplicar nada.
//
//   node cenario.js [cenario.log]          (o servidor precisa de RCON e allow-flight; veja README.md)
const mc = require('minecraft-protocol');
const fml = require('./fml');
const modsExigidos = require('./mods-exigidos');
let MODS = [];
const fs = require('fs');
const { execFileSync } = require('child_process');

const OUT = process.argv[2] || 'cenario.log';
const T0 = Date.now();
fs.writeFileSync(OUT, '');
const log = (...a) => { const l = `[${((Date.now() - T0) / 1000).toFixed(1)}s] ` + a.join(' '); console.log(l); fs.appendFileSync(OUT, l + '\n'); };
const wait = ms => new Promise(r => setTimeout(r, ms));
const rcon = (...cmds) => { const out = execFileSync('python3', ['-I', __dirname + '/rcon.py', ...cmds]).toString(); log('RCON', out.replace(/§./g, '').trim().split('\n').join(' / ')); return out; };

const ID = { DIRT: 3, DIAMOND: 264, SWORD: 276, APPLE: 260 };
const failures = [];
const check = (cond, what) => { log(cond ? 'OK  ' : 'FALHOU', what); if (!cond) failures.push(what); };

function bot(name) {
  const c = mc.createClient({ host: '127.0.0.1', port: 25599, username: name, version: '1.7.10', tagHost: '\0FML\0' });
  fml(c, MODS);
  c.inv = new Array(45).fill(null);
  c.level = 0; c.effects = new Set(); c.health = 20; c.dead = false;
  const put = (slot, item) => { if (slot >= 0 && slot < 45) c.inv[slot] = item && item.blockId !== -1 ? item : null; };
  c.on('login', () => log(name, 'entrou'));
  c.on('window_items', p => { if (p.windowId === 0) p.items.forEach((it, i) => put(i, it)); });
  c.on('set_slot', p => { if (p.windowId === 0) put(p.slot, p.item); });
  c.on('experience', p => { c.level = p.level; });
  c.on('entity_effect', p => { c.effects.add(p.effectId); });
  c.on('remove_entity_effect', p => { c.effects.delete(p.effectId); });
  c.on('update_health', p => {
    c.health = p.health;
    if (p.health <= 0 && !c.dead) { c.dead = true; log(name, 'morreu; renascendo'); setTimeout(() => c.write('client_command', { payload: 0 }), 500); }
    if (p.health > 0) c.dead = false;
  });
  c.on('position', p => c.write('position_look', { x: p.x, stance: p.y - 1.62, y: p.y, z: p.z, yaw: p.yaw, pitch: p.pitch, onGround: true }));
  // Um cliente de verdade manda um pacote de movimento todo tick; no 1.7.10 é isso que faz o jogador "viver" no
  // servidor (efeitos, dano, fome). Sem isso, um efeito de dano só mata no próximo teleporte.
  let ticker = null;
  c.on('login', () => { ticker = setInterval(() => { try { c.write('flying', { onGround: true }); } catch (e) { /* desconectado */ } }, 50); });
  c.on('end', () => clearInterval(ticker));
  c.on('chat', p => { try { const o = JSON.parse(p.message); const t = (o.text || '') + (o.extra || []).map(e => e.text || e).join(''); log(name, 'CHAT:', t.replace(/§./g, '')); } catch (e) { /* ignore */ } });
  c.on('kick_disconnect', p => log(name, 'KICK', p.reason));
  c.on('error', e => log(name, 'ERRO', e.message));
  c.on('end', () => log(name, 'desconectou'));
  return c;
}

const count = (c, id) => c.inv.reduce((n, it) => n + (it && it.blockId === id ? it.itemCount : 0), 0);
const total = c => c.inv.reduce((n, it) => n + (it ? it.itemCount : 0), 0);
const hasNamedSword = c => c.inv.some(it => it && it.blockId === ID.SWORD && JSON.stringify(it.nbtData || {}).includes('Espada Teste'));
const connect = async name => { const c = bot(name); await wait(5000); return c; };

(async () => {
  MODS = await modsExigidos(); // num servidor com mods (ex.: o modpack), o cliente precisa dizer que os tem
  let A = await connect('Hoshi');
  // Começa do zero em todos os grupos, para o teste poder rodar várias vezes.
  rcon('mv tp Hoshi hoshieky_ilhas');
  await wait(1500);
  rcon('clear Hoshi', 'xp -1000L Hoshi');
  await wait(500);
  rcon('mv tp Hoshi world');
  await wait(1500);
  rcon('clear Hoshi', 'xp -1000L Hoshi', 'give Hoshi diamond 64',
    'give Hoshi diamond_sword 1 0 {display:{Name:"Espada Teste"},ench:[{id:16s,lvl:5s}]}',
    'xp 30L Hoshi', 'effect Hoshi 1 600 1');
  await wait(2000);
  check(count(A, ID.DIAMOND) === 64 && hasNamedSword(A), 'padrão preparado (64 diamantes, espada com nome, nível 30)');

  log('--- 1. padrão -> skyblock: começa do zero');
  rcon('mv tp Hoshi hoshieky_ilhas');
  await wait(3000);
  check(total(A) === 0, `inventário vazio no skyblock (itens: ${total(A)})`);
  check(A.level === 0, `nível 0 no skyblock (nível ${A.level})`);
  check(!A.effects.has(1), 'efeito de velocidade do padrão removido');
  rcon('give Hoshi dirt 5', 'xp 3L Hoshi');
  await wait(1500);

  log('--- 2. skyblock -> padrão: tudo de volta, exatamente igual');
  rcon('mv tp Hoshi world');
  await wait(3000);
  check(count(A, ID.DIAMOND) === 64, `64 diamantes de volta (${count(A, ID.DIAMOND)})`);
  check(hasNamedSword(A), 'espada voltou com nome e encantamento (NBT completo)');
  check(count(A, ID.DIRT) === 0, 'a terra do skyblock não veio junto');
  check(A.level === 30, `nível 30 de volta (${A.level})`);
  check(A.effects.has(1), 'efeito de velocidade de volta');

  log('--- 3. padrão -> skyblock: o progresso do skyblock continua lá');
  rcon('mv tp Hoshi hoshieky_ilhas');
  await wait(3000);
  check(count(A, ID.DIRT) === 5 && count(A, ID.DIAMOND) === 0, `5 terras e nenhum diamante (${count(A, ID.DIRT)} / ${count(A, ID.DIAMOND)})`);
  check(A.level === 3, `nível 3 do skyblock (${A.level})`);

  log('--- 4. sai no skyblock; o mundo some; entra de novo no mundo principal');
  A.end(); await wait(2000);
  rcon('mv unload hoshieky_ilhas');
  A = await connect('Hoshi');
  check(count(A, ID.DIAMOND) === 64 && count(A, ID.DIRT) === 0, `entrou em outro grupo e recebeu o progresso dele (${count(A, ID.DIAMOND)} diamantes, ${count(A, ID.DIRT)} terras)`);
  rcon('mv load hoshieky_ilhas');
  await wait(1500);
  rcon('mv tp Hoshi hoshieky_ilhas');
  await wait(3000);
  check(count(A, ID.DIRT) === 5 && count(A, ID.DIAMOND) === 0, `skyblock intacto depois disso (${count(A, ID.DIRT)} terras)`);

  log('--- 5. morre no skyblock e renasce no mundo principal (respawnWorld do Multiverse)');
  rcon('mvm set respawnWorld world hoshieky_ilhas', 'tp Hoshi 120 5 120');
  await wait(1500);
  rcon('effect Hoshi 7 1 5'); // dano instantâneo: o /kill do 1.7.10 não aceita nome
  await wait(5000);
  check(count(A, ID.DIAMOND) === 64 && hasNamedSword(A), `renasceu no padrão com o progresso do padrão (${count(A, ID.DIAMOND)} diamantes)`);
  check(count(A, ID.DIRT) === 0, 'a terra do skyblock não renasceu junto');
  rcon('mv tp Hoshi hoshieky_ilhas');
  await wait(3000);
  check(count(A, ID.DIRT) === 0 && count(A, ID.DIAMOND) === 0, `no skyblock: a terra ficou no chão onde ele morreu, nada do padrão apareceu (${count(A, ID.DIRT)} / ${count(A, ID.DIAMOND)})`);
  rcon('mvm set respawnWorld hoshieky_ilhas hoshieky_ilhas');

  log('--- 6. troca em sequência rápida (10 vezes) sem duplicar');
  rcon('give Hoshi apple 7');
  await wait(1000);
  for (let i = 0; i < 10; i++) { rcon(i % 2 === 0 ? 'mv tp Hoshi world' : 'mv tp Hoshi hoshieky_ilhas'); await wait(300); }
  await wait(2500);
  check(count(A, ID.APPLE) === 7 && count(A, ID.DIAMOND) === 0, `de volta ao skyblock: 7 maçãs, nenhum diamante (${count(A, ID.APPLE)} / ${count(A, ID.DIAMOND)})`);
  rcon('mv tp Hoshi world');
  await wait(3000);
  check(count(A, ID.DIAMOND) === 64 && count(A, ID.APPLE) === 0, `no padrão: 64 diamantes, nenhuma maçã (${count(A, ID.DIAMOND)} / ${count(A, ID.APPLE)})`);

  if (rcon('plugins').includes('HoshiekyBlock')) {
    log('--- 7. HoshiekyBlock: /ilha criar leva para o skyblock e troca o progresso');
    const hasIsland = /Ilha de Hoshi/.test(rcon('hb info Hoshi').replace(/§./g, ''));
    A.write('chat', { message: hasIsland ? '/ilha casa' : '/ilha criar' }); // a 2ª rodada já tem ilha
    await wait(15000);
    check(count(A, ID.APPLE) === 7 && count(A, ID.DIAMOND) === 0, `na ilha: o progresso do skyblock (${count(A, ID.APPLE)} maçãs, ${count(A, ID.DIAMOND)} diamantes)`);
    rcon('mv tp Hoshi world');
    await wait(3000);
    check(count(A, ID.DIAMOND) === 64 && count(A, ID.APPLE) === 0, `de volta ao padrão (${count(A, ID.DIAMOND)} diamantes)`);
    A.write('chat', { message: '/ilha casa' });
    await wait(9000);
    check(count(A, ID.APPLE) === 7 && count(A, ID.DIAMOND) === 0, `/ilha casa: o progresso do skyblock de novo (${count(A, ID.APPLE)} maçãs)`);
    rcon('mv tp Hoshi world');
    await wait(3000);
  }

  rcon('mp info Hoshi');
  A.end();
  await wait(1000);
  log(failures.length === 0 ? 'TUDO CERTO' : `${failures.length} FALHA(S): ${failures.join('; ')}`);
  process.exit(failures.length === 0 ? 0 : 1);
})().catch(e => { log('ERRO', e.stack); process.exit(2); });
