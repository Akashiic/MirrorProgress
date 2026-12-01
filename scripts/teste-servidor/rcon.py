#!/usr/bin/env python3
"""Cliente RCON mínimo (sem dependências) para mandar comandos ao servidor de teste.

    python3 -I rcon.py "mv tp Hoshi hoshieky_ilhas" "give Hoshi diamond 64"
Variáveis: RCON_HOST (127.0.0.1), RCON_PORT (25598), RCON_PASS (teste123).
"""
import os
import socket
import struct
import sys


def packet(req_id, kind, body):
    data = struct.pack('<ii', req_id, kind) + body.encode('utf-8') + b'\x00\x00'
    return struct.pack('<i', len(data)) + data


def read(sock):
    head = b''
    while len(head) < 4:
        chunk = sock.recv(4 - len(head))
        if not chunk:
            raise ConnectionError('conexão fechada')
        head += chunk
    size = struct.unpack('<i', head)[0]
    data = b''
    while len(data) < size:
        data += sock.recv(size - len(data))
    req_id, kind = struct.unpack('<ii', data[:8])
    return req_id, data[8:-2].decode('utf-8', 'replace')


def run(commands):
    sock = socket.create_connection((os.environ.get('RCON_HOST', '127.0.0.1'), int(os.environ.get('RCON_PORT', '25598'))), 10)
    sock.sendall(packet(1, 3, os.environ.get('RCON_PASS', 'teste123')))
    if read(sock)[0] == -1:
        raise SystemExit('senha RCON errada')
    for i, command in enumerate(commands, start=2):
        sock.sendall(packet(i, 2, command))
        print('>', command)
        out = read(sock)[1]
        if out:
            print(out)
    sock.close()


if __name__ == '__main__':
    run(sys.argv[1:])
