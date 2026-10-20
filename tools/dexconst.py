"""Print static int constants of a class inside a jar's dex files.
Usage: python -I dexconst.py <jar> <class descriptor> [field prefix]"""
import struct, sys, zipfile


def uleb(b, o):
    r = s = 0
    while True:
        x = b[o]; o += 1
        r |= (x & 0x7f) << s; s += 7
        if not x & 0x80:
            return r, o


def sleb_val(b, o, n, signed):
    v = int.from_bytes(b[o:o + n], 'little', signed=signed)
    return v, o + n


def string(b, sid, str_ids):
    off = struct.unpack_from('<I', b, str_ids + 4 * sid)[0]
    _, o = uleb(b, off)
    return b[o:b.index(0, o)].decode('utf-8', 'replace')


def encoded_value(b, o):
    h = b[o]; o += 1
    t, a = h & 0x1f, h >> 5
    if t in (0x00, 0x02, 0x03, 0x04, 0x06):  # byte short char int long
        return sleb_val(b, o, a + 1, t != 0x03)
    if t == 0x1e:
        return None, o
    if t == 0x1f:
        return bool(a), o
    if t == 0x1c:  # array
        n, o = uleb(b, o)
        out = []
        for _ in range(n):
            v, o = encoded_value(b, o); out.append(v)
        return out, o
    if t == 0x1d:  # annotation
        _, o = uleb(b, o); n, o = uleb(b, o)
        for _ in range(n):
            _, o = uleb(b, o); _, o = encoded_value(b, o)
        return None, o
    return ('?', t), o + a + 1


def scan(b, cls, prefix):
    (str_n, str_ids, type_n, type_ids, _, _, field_n, field_ids, _, _,
     cdef_n, cdef_off) = struct.unpack_from('<12I', b, 0x38)
    for i in range(cdef_n):
        co = cdef_off + 32 * i
        tidx, _, _, _, _, _, data_off, sv_off = struct.unpack_from('<8I', b, co)
        name = string(b, struct.unpack_from('<I', b, type_ids + 4 * tidx)[0], str_ids)
        if name != cls:
            continue
        o = data_off
        nsf, o = uleb(b, o)
        for _ in range(3):
            _, o = uleb(b, o)
        fields, idx = [], 0
        for _ in range(nsf):
            d, o = uleb(b, o); _, o = uleb(b, o); idx += d
            fname = string(b, struct.unpack_from('<I', b, field_ids + 8 * idx + 4)[0], str_ids)
            fields.append(fname)
        vals = []
        if sv_off:  # encoded_array_item: size then values, no header byte
            n, p = uleb(b, sv_off)
            for _ in range(n):
                v, p = encoded_value(b, p); vals.append(v)
        for f, v in zip(fields, vals):
            if f.startswith(prefix):
                print(f, v)
        return True
    return False


jar, cls = sys.argv[1], sys.argv[2]
prefix = sys.argv[3] if len(sys.argv) > 3 else ''
z = zipfile.ZipFile(jar)
for n in z.namelist():
    if n.endswith('.dex') and scan(z.read(n), cls, prefix):
        print('# found in', n)
        break
else:
    print('class not found')
