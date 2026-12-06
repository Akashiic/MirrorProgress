// Descobre os mods que o servidor exige do cliente: conecta uma vez sem mods e lê a recusa do FML
// ("Mod rejections [FMLMod:aether_legacy{v1.1.2.5}, ...]"). Num servidor sem mods, devolve [].
const mc = require('minecraft-protocol');
const fml = require('./fml');

// extra: more client options (e.g. customPackets, which the protocol library caches for every later client).
module.exports = function modsExigidos(username = 'Sonda', extra = {}) {
  return new Promise(resolve => {
    const c = mc.createClient({ host: '127.0.0.1', port: 25599, username, version: '1.7.10', tagHost: '\0FML\0', ...extra });
    fml(c, []);
    let mods = [];
    c.on('kick_disconnect', p => {
      mods = [...String(p.reason).matchAll(/FMLMod:([^{]+)\{([^}]*)\}/g)].map(m => [m[1], m[2]]);
    });
    c.on('login', () => c.end());
    c.on('error', () => {});
    const done = () => resolve(mods);
    c.on('end', () => setTimeout(done, 300));
    setTimeout(done, 8000);
  });
};
