// Aperto de mão FML (Forge 1.7.10, protocolo 2) para bots do minecraft-protocol.
function varint(n) { const b = []; do { let t = n & 0x7f; n >>>= 7; if (n) t |= 0x80; b.push(t); } while (n); return Buffer.from(b); }
function str(s) { const d = Buffer.from(s, 'utf8'); return Buffer.concat([varint(d.length), d]); }
function readVarint(buf, o) { let n = 0, s = 0, b; do { b = buf[o++]; n |= (b & 0x7f) << s; s += 7; } while (b & 0x80); return [n, o]; }
function readStr(buf, o) { let n; [n, o] = readVarint(buf, o); return [buf.toString('utf8', o, o + n), o + n]; }

module.exports = function fml(client, mods, onLog = () => {}) {
  const send = (data) => client.write('custom_payload', { channel: 'FML|HS', data });
  client.on('custom_payload', (p) => {
    if (p.channel !== 'FML|HS') return;
    const d = Buffer.from(p.data);
    const disc = d.readInt8(0);
    if (disc === 0) {
      client.write('custom_payload', { channel: 'REGISTER', data: Buffer.from('FML|HS\0FML\0FML|MP\0FORGE') });
      send(Buffer.from([1, 2]));
      const list = mods || [];
      send(Buffer.concat([Buffer.from([2]), varint(list.length), ...list.map(m => Buffer.concat([str(m[0]), str(m[1])]))]));
    } else if (disc === 2) {
      let o = 1, n; [n, o] = readVarint(d, o);
      const server = [];
      for (let i = 0; i < n; i++) { let id, v; [id, o] = readStr(d, o); [v, o] = readStr(d, o); server.push([id, v]); }
      onLog('server mods: ' + server.map(m => m.join('@')).join(', '));
      send(Buffer.from([0xff, 2]));
    } else if (disc === 3) {
      send(Buffer.from([0xff, 3]));
    } else if (disc === -1) {
      const phase = d[1];
      if (phase === 2) send(Buffer.from([0xff, 4]));
      else if (phase === 3) send(Buffer.from([0xff, 5]));
    }
  });
};
