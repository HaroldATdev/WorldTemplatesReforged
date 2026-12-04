"""Limpia la plantilla de Trilcera: quita monstruos, monturas y objetos tirados de entities/*.mca.

Uso:
  python clean_template.py <carpeta_plantilla> <zip_salida> <version>   genera el zip limpio
  python clean_template.py --count <carpeta_o_zip>                      solo cuenta entidades
  python clean_template.py --blend <zip_entrada> <zip_salida> <version> marca los chunks para fundir el terreno

Sin librerias externas. El zip lleva la plantilla dentro de una carpeta con el nombre de la
carpeta de origen (igual que el zip anterior) y un archivo template.version.
"""
import collections
import io
import os
import struct
import sys
import tempfile
import zipfile
import zlib

# --- Listas (spec 7.1.5) ---------------------------------------------------------------------
REMOVE = {
    'minecraft:item', 'minecraft:zombie', 'minecraft:creeper', 'minecraft:skeleton', 'minecraft:spider',
    'minecraft:enderman', 'minecraft:witch', 'minecraft:slime', 'minecraft:drowned',
    'minecraft:zombie_villager', 'minecraft:bat', 'graveyard:skeleton_creeper', 'wom:hollow',
    'wom:lycanth', 'monsterexpansion:kobeko', 'mowziesmobs:ferrous_wroughtnaut',
}
REMOVE_PREFIXES = ('mythicmounts:',)
KEEP = {
    'minecraft:villager', 'minecraft:iron_golem', 'minecraft:armor_stand', 'minecraft:painting',
    'minecraft:item_frame', 'supplementaries:hat_stand', 'lootr:lootr_minecart',
    'block_factorys_bosses:crate_pile', 'minecraft:chicken', 'minecraft:sheep', 'minecraft:pig',
    'minecraft:cow', 'minecraft:rabbit', 'minecraft:bee', 'minecraft:axolotl', 'minecraft:squid',
    'minecraft:glow_squid', 'minecraft:horse', 'quark:shiba',
}
KEEP_PREFIXES = ('easy_npc:',)
SKIP_TOP = ('playerdata', 'advancements', 'stats', 'session.lock', 'trilcera-template.generated')


def classify(eid):
    if eid in REMOVE or eid.startswith(REMOVE_PREFIXES):
        return 'quitar'
    if eid in KEEP or eid.startswith(KEEP_PREFIXES):
        return 'conservar'
    return 'sin clasificar'


# --- NBT (con tipos, para poder reescribir) --------------------------------------------------
def rd(b, i, t):
    if t == 1: return struct.unpack('>b', b[i:i+1])[0], i + 1
    if t == 2: return struct.unpack('>h', b[i:i+2])[0], i + 2
    if t == 3: return struct.unpack('>i', b[i:i+4])[0], i + 4
    if t == 4: return struct.unpack('>q', b[i:i+8])[0], i + 8
    if t == 5: return struct.unpack('>f', b[i:i+4])[0], i + 4
    if t == 6: return struct.unpack('>d', b[i:i+8])[0], i + 8
    if t == 7:
        n = struct.unpack('>i', b[i:i+4])[0]; return b[i+4:i+4+n], i + 4 + n
    if t == 8:
        n = struct.unpack('>H', b[i:i+2])[0]; return b[i+2:i+2+n], i + 2 + n  # bytes (MUTF-8 tal cual)
    if t == 9:
        et = b[i]; n = struct.unpack('>i', b[i+1:i+5])[0]; i += 5; out = []
        for _ in range(n):
            v, i = rd(b, i, et); out.append(v)
        return (et, out), i
    if t == 10:
        d = []
        while True:
            tt = b[i]; i += 1
            if tt == 0: return d, i
            n = struct.unpack('>H', b[i:i+2])[0]; name = b[i+2:i+2+n]; i += 2 + n
            v, i = rd(b, i, tt); d.append((tt, name, v))
    if t == 11:
        n = struct.unpack('>i', b[i:i+4])[0]; return list(struct.unpack('>%di' % n, b[i+4:i+4+4*n])), i + 4 + 4 * n
    if t == 12:
        n = struct.unpack('>i', b[i:i+4])[0]; return list(struct.unpack('>%dq' % n, b[i+4:i+4+8*n])), i + 4 + 8 * n
    raise ValueError('tipo NBT %r' % t)


def wr(out, t, v):
    if t == 1: out.write(struct.pack('>b', v))
    elif t == 2: out.write(struct.pack('>h', v))
    elif t == 3: out.write(struct.pack('>i', v))
    elif t == 4: out.write(struct.pack('>q', v))
    elif t == 5: out.write(struct.pack('>f', v))
    elif t == 6: out.write(struct.pack('>d', v))
    elif t == 7: out.write(struct.pack('>i', len(v))); out.write(v)
    elif t == 8: out.write(struct.pack('>H', len(v))); out.write(v)
    elif t == 9:
        et, items = v
        out.write(bytes([et if items else (et or 0)])); out.write(struct.pack('>i', len(items)))
        for it in items: wr(out, et, it)
    elif t == 10:
        for tt, name, val in v:
            out.write(bytes([tt])); out.write(struct.pack('>H', len(name))); out.write(name); wr(out, tt, val)
        out.write(b'\x00')
    elif t == 11: out.write(struct.pack('>i', len(v))); out.write(struct.pack('>%di' % len(v), *v))
    elif t == 12: out.write(struct.pack('>i', len(v))); out.write(struct.pack('>%dq' % len(v), *v))
    else: raise ValueError(t)


def read_root(raw):
    assert raw[0] == 10
    n = struct.unpack('>H', raw[1:3])[0]
    name = raw[3:3+n]
    v, _ = rd(raw, 3 + n, 10)
    return name, v


def write_root(name, v):
    out = io.BytesIO()
    out.write(b'\x0a'); out.write(struct.pack('>H', len(name))); out.write(name); wr(out, 10, v)
    return out.getvalue()


def get(comp, key):
    for tt, name, val in comp:
        if name == key.encode():
            return tt, val
    return None, None


def entity_id(ent):
    _, v = get(ent, 'id')
    return v.decode('utf-8', 'replace') if v is not None else '?'


# --- Regiones ----------------------------------------------------------------------------------
def read_region(data):
    chunks = {}
    for k in range(1024):
        off = int.from_bytes(data[k*4:k*4+3], 'big')
        if off == 0: continue
        p = off * 4096
        ln = struct.unpack('>i', data[p:p+4])[0]; comp = data[p+4]
        raw = data[p+5:p+4+ln]
        ts = data[4096 + k*4:4096 + k*4 + 4]
        chunks[k] = (comp, raw, ts)
    return chunks


def write_region(chunks):
    header = bytearray(8192)
    body = bytearray()
    sector = 2
    for k in sorted(chunks):
        comp, raw, ts = chunks[k]
        payload = struct.pack('>i', len(raw) + 1) + bytes([comp]) + raw
        pad = (-len(payload)) % 4096
        payload += b'\x00' * pad
        n = len(payload) // 4096
        header[k*4:k*4+3] = sector.to_bytes(3, 'big'); header[k*4+3] = n
        header[4096 + k*4:4096 + k*4 + 4] = ts
        body += payload; sector += n
    return bytes(header) + bytes(body)


def decompress(comp, raw):
    if comp == 2: return zlib.decompress(raw)
    if comp == 1:
        import gzip; return gzip.decompress(raw)
    if comp == 3: return raw
    raise ValueError('compresion %d' % comp)


def clean_entities_region(data, stats):
    chunks = read_region(data)
    for k, (comp, raw, ts) in list(chunks.items()):
        name, root = read_root(decompress(comp, raw))
        idx = None
        for j, (tt, nm, val) in enumerate(root):
            if nm == b'Entities': idx = j
        if idx is None: continue
        tt, nm, (et, ents) = root[idx]
        kept = []
        for e in ents:
            eid = entity_id(e); c = classify(eid)
            stats[c][eid] += 1
            if c != 'quitar': kept.append(e)
        if len(kept) != len(ents):
            root[idx] = (tt, nm, (et if kept else 10, kept))
            chunks[k] = (2, zlib.compress(write_root(name, root)), ts)
    return write_region(chunks)


# --- Fundido con el terreno nuevo ---------------------------------------------------------------
# Con otra semilla, el terreno generado junto a la plantilla no encaja. Minecraft (1.18+) funde el terreno
# nuevo con los chunks que llevan "blending_data" (lo que usa para los mundos antiguos actualizados):
# los chunks de al lado se generan acercandose a la altura y los biomas de la plantilla.
BLENDING = [(3, b'min_section', -4), (3, b'max_section', 20)]


def mark_blending_region(data):
    chunks = read_region(data)
    for k, (comp, raw, ts) in list(chunks.items()):
        name, root = read_root(decompress(comp, raw))
        root = [e for e in root if e[1] != b'blending_data'] + [(10, b'blending_data', list(BLENDING))]
        chunks[k] = (2, zlib.compress(write_root(name, root)), ts)
    return write_region(chunks), len(chunks)


def chunk_coords(region_name, data):
    rx, rz = map(int, region_name.split('/')[-1].split('.')[1:3])
    return [(rx * 32 + k % 32, rz * 32 + k // 32) for k in read_region(data)]


def blend(zip_in, zip_out, version):
    """Marca los chunks para el fundido, escribe template.bounds (rectangulo de chunks del Overworld) y la version."""
    marked = 0
    coords = []
    tmp = zip_out + '.tmp'
    with zipfile.ZipFile(zip_in) as src, zipfile.ZipFile(tmp, 'w', zipfile.ZIP_DEFLATED) as dst:
        top = None
        for info in src.infolist():
            data = src.read(info.filename)
            top = top or info.filename.split('/')[0]
            if '/region/' in info.filename and info.filename.endswith('.mca') and info.filename.count('/') == 2:
                coords += chunk_coords(info.filename, data)
                data, n = mark_blending_region(data); marked += n
            elif info.filename.endswith('/template.version'):
                data = str(version).encode()
            elif info.filename.endswith('/template.bounds'):
                continue
            dst.writestr(info, data)
        xs = [c[0] for c in coords]; zs = [c[1] for c in coords]
        bounds = 'minChunkX=%d\nminChunkZ=%d\nmaxChunkX=%d\nmaxChunkZ=%d\n' % (min(xs), min(zs), max(xs), max(zs))
        dst.writestr(top + '/template.bounds', bounds)
    os.replace(tmp, zip_out)
    print('chunks marcados:', marked, '| limites:', bounds.replace(chr(10), ' '))


def count_entities_region(data, stats):
    for comp, raw, ts in read_region(data).values():
        _, root = read_root(decompress(comp, raw))
        _, val = get(root, 'Entities')
        for e in (val[1] if val else []):
            eid = entity_id(e); stats[classify(eid)][eid] += 1


def report(stats):
    for c in ('quitar', 'conservar', 'sin clasificar'):
        total = sum(stats[c].values())
        print('%s: %d' % (c.upper(), total))
        for eid, n in stats[c].most_common():
            print('  %5d  %s' % (n, eid))


def new_stats():
    return {c: collections.Counter() for c in ('quitar', 'conservar', 'sin clasificar')}


def build(src, out_zip, version):
    src = os.path.abspath(src)
    top = os.path.basename(src)
    stats = new_stats()
    tmp = out_zip + '.tmp'
    with zipfile.ZipFile(tmp, 'w', zipfile.ZIP_DEFLATED) as z:
        for root, dirs, files in os.walk(src):
            rel_root = os.path.relpath(root, src)
            first = rel_root.split(os.sep)[0]
            if rel_root != '.' and (first in SKIP_TOP or first.startswith('DIM')):
                dirs[:] = []; continue
            dirs[:] = [d for d in dirs if not (rel_root == '.' and (d in SKIP_TOP or d.startswith('DIM')))]
            for f in files:
                if rel_root == '.' and (f in SKIP_TOP or f == 'template.version' or f.endswith('.bak')):
                    continue
                path = os.path.join(root, f)
                arc = '/'.join([top] + ([] if rel_root == '.' else rel_root.split(os.sep)) + [f])
                data = open(path, 'rb').read()
                if first == 'entities' and f.endswith('.mca'):
                    data = clean_entities_region(data, stats)
                z.writestr(arc, data)
        z.writestr(top + '/template.version', str(version))
    os.replace(tmp, out_zip)
    report(stats)


def count(path):
    stats = new_stats()
    if zipfile.is_zipfile(path):
        with zipfile.ZipFile(path) as z:
            names = z.namelist()
            for n in names:
                if '/entities/' in n and n.endswith('.mca'):
                    count_entities_region(z.read(n), stats)
            print('region/:', sum(1 for n in names if '/region/' in n and n.endswith('.mca')),
                  ' entities/:', sum(1 for n in names if '/entities/' in n and n.endswith('.mca')),
                  ' template.version:', [z.read(n).decode() for n in names if n.endswith('/template.version')])
    else:
        d = os.path.join(path, 'entities')
        for f in sorted(os.listdir(d)):
            count_entities_region(open(os.path.join(d, f), 'rb').read(), stats)
    report(stats)


if __name__ == '__main__':
    if sys.argv[1] == '--blend':
        blend(sys.argv[2], sys.argv[3], int(sys.argv[4]))
    elif sys.argv[1] == '--count':
        count(sys.argv[2])
    else:
        build(sys.argv[1], sys.argv[2], int(sys.argv[3]))
