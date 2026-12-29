"""DEX reader and isolated D8 input helpers, from the 3.3.3 merge."""
import argparse
import hashlib
from pathlib import Path
import re
import struct
import subprocess
import tempfile
import zipfile
import zlib

SIG = re.compile(r'META-INF/[^/]+\.(?:SF|MF|RSA|DSA|EC)', re.I)

def require(condition, message):
    if not condition:
        raise ValueError(message)

def number(data, pos):
    return struct.unpack_from('<I', data, pos)[0]

def classes(data):
    require(data[:8] in [b'dex\n035\0', b'dex\n039\0'], 'Unexpected input DEX format')
    strings, types, count, offset = [number(data, p) for p in (60, 68, 96, 100)]
    for p in range(offset, offset + 32*count, 32):
        string_id = number(data, types + number(data, p)*4)
        start = number(data, strings + string_id*4)
        while data[start] & 128:
            start += 1
        start += 1
        yield data[start:data.index(b'\0',start)].decode('utf-8'), data[p:p+32]

def select(data, names, include=True):
    # Produce a temporary D8 input with only the requested class definitions.
    # D8 rewrites reachable code, IDs and data sections into a new clean DEX.
    table = dict(classes(data))
    require(names <= table.keys(), f'Missing classes: {names-table.keys()}')
    rows = b''.join(v for k,v in table.items() if (k in names)==include)
    selected = len(rows)//32
    result = bytearray(data)
    old_count, offset = struct.unpack_from('<II',data,96)
    result[offset:offset+32*old_count] = rows.ljust(old_count*32, b'\0')
    struct.pack_into('<I',result,96,selected)
    m = number(data,52)
    maps = [p for p in range(m+4,m+4+12*number(data,m),12) if number(data,p)==6]
    require(len(maps)==1 and number(data,maps[0]+8)==offset, 'Invalid class map')
    struct.pack_into('<I',result,maps[0]+4,selected)
    result[12:32] = hashlib.sha1(result[32:]).digest()
    struct.pack_into('<I',result,8,zlib.adler32(result[12:]))
    return bytes(result)

def compile_dex(work, parts):
    work.mkdir()
    args = []
    for i, part in enumerate(parts):
        path = work / f'part{i}.dex'
        path.write_bytes(part)
        args.append(str(path))
    out = work/'output'
    out.mkdir()
    subprocess.run(['d8','--debug','--no-desugaring','--min-api','28','--output',str(out),*args],check=True)
    require(len(list(out.glob('*.dex')))==1, 'Unexpected D8 multidex output')
    return (out/'classes.dex').read_bytes()

def checked(path, expected):
    require(hashlib.sha256(path.read_bytes()).hexdigest()==expected, f'Wrong input: {path}')
    subprocess.run(['apksigner','verify',str(path)],check=True)
    return zipfile.ZipFile(path)

def inventory(z):
    seen = set()
    for name in z.namelist():
        if re.fullmatch(r'classes\d*\.dex', name):
            blob = z.read(name)
            names = [entry for entry,_ in classes(blob)]
            require(not (set(names) & seen) and len(names)==len(set(names)), f'Duplicate definitions: {name}')
            seen.update(names)
    return seen

