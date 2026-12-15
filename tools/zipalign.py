# Minimal zipalign: rewrite zip so STORED entries' data are 4-byte aligned (resources.arsc etc.)
import sys, zipfile, struct
src, dst = sys.argv[1], sys.argv[2]
zin = zipfile.ZipFile(src)
with open(dst, 'wb') as f:
    entries = []
    for info in zin.infolist():
        data = zin.read(info.filename)
        comp = info.compress_type
        if comp == zipfile.ZIP_DEFLATED:
            import zlib
            c = zlib.compressobj(9, zlib.DEFLATED, -15); payload = c.compress(data) + c.flush()
        else:
            payload = data
        name = info.filename.encode('utf-8')
        off = f.tell()
        hdr_len = 30 + len(name)
        extra = b''
        if comp == zipfile.ZIP_STORED:
            pad = (4 - (off + hdr_len) % 4) % 4
            extra = b'\x00' * pad
        crc = zipfile.crc32(data) & 0xffffffff
        dt = (0, 33)  # fixed DOS time/date
        f.write(struct.pack('<IHHHHHIIIHH', 0x04034b50, 20, 0, comp, dt[0], dt[1], crc, len(payload), len(data), len(name), len(extra)))
        f.write(name); f.write(extra); f.write(payload)
        entries.append((name, comp, crc, len(payload), len(data), off, dt))
    cd = f.tell()
    for name, comp, crc, csz, usz, off, dt in entries:
        f.write(struct.pack('<IHHHHHHIIIHHHHHII', 0x02014b50, 20, 20, 0, comp, dt[0], dt[1], crc, csz, usz, len(name), 0, 0, 0, 0, 0, off))
        f.write(name)
    end = f.tell()
    f.write(struct.pack('<IHHHHIIH', 0x06054b50, 0, 0, len(entries), len(entries), end - cd, cd, 0))
