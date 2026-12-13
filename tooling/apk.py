"""Writing an apk so that what did not change keeps its very bytes."""
import struct
import zipfile
import zlib

STORED, DEFLATED = 0, 8


def data_offset(handle, info):
    """Where an entry's data starts: after its local header, whose lengths are its own."""
    handle.seek(info.header_offset)
    header = handle.read(30)
    if header[:4] != b"PK\x03\x04":
        raise ValueError("no local header for " + info.filename)
    name, extra = struct.unpack("<HH", header[26:30])
    return info.header_offset + 30 + name + extra


def signature(name):
    upper = name.upper()
    return upper == "META-INF/MANIFEST.MF" or (
        upper.startswith("META-INF/") and upper.endswith((".SF", ".RSA", ".DSA", ".EC")))


def assemble(stock_path, wanted_path, replaced, out_path, deflate_many):
    """Write the files of `wanted_path`, with `replaced` over them, to `out_path`.

    An entry that the stock apk already holds is copied from it compressed, as it
    is. Everything else is deflated by `deflate_many`. Returns how many were.
    """
    with zipfile.ZipFile(stock_path) as stock, zipfile.ZipFile(wanted_path) as wanted, \
            open(stock_path, "rb") as stock_bytes:
        old = {i.filename: i for i in stock.infolist()}
        plan, fresh = [], []
        names = [i.filename for i in wanted.infolist()]
        names += [n for n in replaced if n not in set(names)]
        for name in names:
            if signature(name):
                continue
            info = wanted.getinfo(name) if name not in replaced else None
            before = old.get(name)
            if info is not None and before is not None and (before.CRC, before.file_size, before.compress_type) == (
                    info.CRC, info.file_size, info.compress_type):
                plan.append((name, before, None, None))
                continue
            data = replaced[name] if name in replaced else wanted.read(name)
            if info is not None:
                method = info.compress_type
            else:
                like = old.get(name)
                method = like.compress_type if like is not None else DEFLATED
                if name == "resources.arsc" or name.endswith((".apk", ".png")):
                    method = STORED
            plan.append((name, None, data, method))
            if method == DEFLATED:
                fresh.append(data)

        packed = iter(deflate_many(fresh))
        directory = []
        with open(out_path, "wb") as out:
            for name, before, data, method in plan:
                if before is not None:
                    stock_bytes.seek(data_offset(stock_bytes, before))
                    raw = stock_bytes.read(before.compress_size)
                    method, crc, size = before.compress_type, before.CRC, before.file_size
                else:
                    raw = next(packed) if method == DEFLATED else data
                    crc, size = zlib.crc32(data) & 0xFFFFFFFF, len(data)
                encoded = name.encode("utf-8")
                flags = 0 if name.isascii() else 0x800
                at = out.tell()
                out.write(struct.pack("<IHHHHHIIIHH", 0x04034B50, 20, flags, method, 0, 0x21,
                                      crc, len(raw), size, len(encoded), 0))
                out.write(encoded)
                out.write(raw)
                directory.append(struct.pack("<IHHHHHHIIIHHHHHII", 0x02014B50, 20, 20, flags, method, 0, 0x21,
                                             crc, len(raw), size, len(encoded), 0, 0, 0, 0, 0, at) + encoded)
            start = out.tell()
            out.write(b"".join(directory))
            if len(directory) > 0xFFFF:
                raise ValueError("too many files for a plain zip")
            out.write(struct.pack("<IHHHHIIH", 0x06054B50, 0, 0, len(directory), len(directory),
                                  out.tell() - start, start, 0))
        return sum(1 for p in plan if p[1] is None)
