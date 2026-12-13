"""The .kpatch format, written from its description (see docs/kpatch.md).

A patch is a recipe that turns one apk into another: ranges copied from the
original, literal bytes, and files that were unpacked, changed by bsdiff and
packed again.
"""
import hashlib
import io
import json
import lzma
import struct
import zipfile
import zlib
from concurrent.futures import ProcessPoolExecutor

from apk import data_offset

COPY, LITERAL, PATCH = 0, 1, 2
FORMAT = 1
COMPRESSOR = {"with": "jzlib-1.1.3", "level": 6}
PATCH_RECORD = "<BIQQBQBQQI"


def digest(path):
    total = hashlib.sha256()
    with open(path, "rb") as handle:
        for block in iter(lambda: handle.read(1 << 20), b""):
            total.update(block)
    return total.hexdigest()


def size_of(path):
    with open(path, "rb") as handle:
        return handle.seek(0, 2)


def inflate(raw, method):
    return raw if method == 0 else zlib.decompress(raw, -15)


def xz(data):
    return lzma.compress(data, format=lzma.FORMAT_XZ, preset=6)


def difference(pair):
    """bsdiff of one file as the three streams of a patch."""
    from bsdiff4 import core

    control, diff, extra = core.diff(*pair)
    # bsdiff4 writes its control numbers as sign and magnitude; the patch holds int64
    numbers = [core.decode_int64(control[i:i + 8]) for i in range(0, len(control), 8)]
    return xz(struct.pack("<%dq" % len(numbers), *numbers)), xz(diff), xz(extra)


def rebuild(old, size, control, diff, extra):
    new = bytearray()
    source = used_diff = used_extra = 0
    for add, take, seek in struct.iter_unpack("<qqq", control):
        if add < 0 or take < 0 or len(new) + add + take > size:
            raise ValueError("control numbers out of range")
        piece = bytearray(diff[used_diff:used_diff + add])
        for i in range(max(0, -source), min(add, len(old) - source)):
            piece[i] = (piece[i] + old[source + i]) & 0xFF
        new += piece
        new += extra[used_extra:used_extra + take]
        used_diff += add
        used_extra += take
        source += add + seek
    if len(new) != size:
        raise ValueError("a patched file came out at the wrong size")
    return bytes(new)


def make(base_path, result_path, patch_path, deflate_many):
    with zipfile.ZipFile(base_path) as base, zipfile.ZipFile(result_path) as result, \
            open(base_path, "rb") as old, open(result_path, "rb") as new:
        before = {i.filename: i for i in base.infolist()}

        def raw(handle, info):
            handle.seek(data_offset(handle, info))
            return handle.read(info.compress_size)

        ranges, changed = [], []
        for info in result.infolist():
            theirs = before.get(info.filename)
            if theirs is None or info.compress_size == 0 or theirs.compress_size == 0:
                continue
            start = data_offset(new, info)
            if (theirs.CRC, theirs.compress_type, theirs.compress_size) == (
                    info.CRC, info.compress_type, info.compress_size) and raw(old, theirs) == raw(new, info):
                ranges.append((start, info.compress_size, (COPY, data_offset(old, theirs), info.compress_size)))
            else:
                changed.append((theirs, info, start))

        # only a file that deflates back to the very same bytes can travel as a difference
        packed = [(info, inflate(raw(new, info), info.compress_type)) for _, info, _ in changed]
        again = iter(deflate_many([plain for info, plain in packed if info.compress_type == 8]))
        pairs, patched = [], []
        for (theirs, info, start), (_, plain) in zip(changed, packed):
            if info.compress_type == 8 and next(again) != raw(new, info):
                continue
            pairs.append((inflate(raw(old, theirs), theirs.compress_type), plain))
            patched.append((theirs, info, start))
        with ProcessPoolExecutor(max_workers=4) as pool:
            streams = list(pool.map(difference, pairs))
        for index, (theirs, info, start) in enumerate(patched):
            ranges.append((start, info.compress_size, (
                PATCH, index, data_offset(old, theirs), theirs.compress_size, theirs.compress_type,
                theirs.file_size, info.compress_type, info.file_size, info.compress_size, info.CRC)))

        ranges.sort()
        operations, literal = [], io.BytesIO()

        def keep(start, end):
            if end > start:
                new.seek(start)
                literal.write(new.read(end - start))
                if operations and operations[-1][0] == LITERAL:
                    operations[-1] = (LITERAL, operations[-1][1] + end - start)
                else:
                    operations.append((LITERAL, end - start))

        done = 0
        for start, length, operation in ranges:
            if start < done:
                raise ValueError("two files overlap")
            keep(done, start)
            last = operations[-1] if operations else None
            if operation[0] == COPY and last and last[0] == COPY and last[1] + last[2] == operation[1]:
                operations[-1] = (COPY, last[1], last[2] + operation[2])
            else:
                operations.append(operation)
            done = start + length
        keep(done, size_of(result_path))

    layouts = {COPY: "<BQQ", LITERAL: "<BQ", PATCH: PATCH_RECORD}
    recipe = struct.pack("<I", len(operations)) + b"".join(
        struct.pack(layouts[o[0]], *o) for o in operations)
    about = {
        "format": FORMAT,
        "deflate": COMPRESSOR,
        "base": {"sha256": digest(base_path), "size": size_of(base_path)},
        "result": {"sha256": digest(result_path), "size": size_of(result_path)},
        "patched": len(patched),
    }
    with zipfile.ZipFile(patch_path, "w", zipfile.ZIP_STORED) as out:
        out.writestr("patch.json", json.dumps(about, indent=1))
        out.writestr("ops.xz", xz(recipe))
        out.writestr("literal.xz", xz(literal.getvalue()))
        for index, parts in enumerate(streams):
            for letter, part in zip("cde", parts):
                out.writestr("d/%d.%s.xz" % (index, letter), part)
    about["patch"] = {"sha256": digest(patch_path), "size": size_of(patch_path)}
    return about


def apply(base_path, patch_path, out_path, deflate_many):
    with zipfile.ZipFile(patch_path) as patch:
        about = json.loads(patch.read("patch.json"))
        if about["format"] != FORMAT or about["deflate"] != COMPRESSOR:
            raise ValueError("this patch is of a kind this program does not know")
        if size_of(base_path) != about["base"]["size"] or digest(base_path) != about["base"]["sha256"]:
            raise ValueError("this is not the apk the patch was made for")
        recipe = lzma.decompress(patch.read("ops.xz"))
        literal = io.BytesIO(lzma.decompress(patch.read("literal.xz")))
        (count,), at = struct.unpack_from("<I", recipe), 4
        with open(base_path, "rb") as old, open(out_path, "wb") as out:
            for _ in range(count):
                if recipe[at] == COPY:
                    _, source, length = struct.unpack_from("<BQQ", recipe, at)
                    at += 17
                    old.seek(source)
                    out.write(old.read(length))
                elif recipe[at] == LITERAL:
                    _, length = struct.unpack_from("<BQ", recipe, at)
                    at += 9
                    out.write(literal.read(length))
                else:
                    _, index, source, length, method, plain, to_method, to_plain, to_length, crc = \
                        struct.unpack_from(PATCH_RECORD, recipe, at)
                    at += struct.calcsize(PATCH_RECORD)
                    old.seek(source)
                    made = rebuild(inflate(old.read(length), method), to_plain,
                                   *[lzma.decompress(patch.read("d/%d.%s.xz" % (index, k))) for k in "cde"])
                    if zlib.crc32(made) != crc:
                        raise ValueError("a patched file does not check out")
                    packed = made if to_method == 0 else deflate_many([made])[0]
                    if len(packed) != to_length:
                        raise ValueError("a patched file packed to another size")
                    out.write(packed)
    if digest(out_path) != about["result"]["sha256"]:
        raise ValueError("the apk that came out is not the release")


if __name__ == "__main__":
    import os
    import sys

    sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
    from build import deflate_many

    if len(sys.argv) != 5 or sys.argv[1] not in ("make", "apply"):
        sys.exit("usage: kpatch.py make BASE.apk RESULT.apk OUT.kpatch\n"
                 "       kpatch.py apply BASE.apk PATCH.kpatch OUT.apk")
    if sys.argv[1] == "make":
        print(json.dumps(make(sys.argv[2], sys.argv[3], sys.argv[4], deflate_many), indent=1))
    else:
        apply(sys.argv[2], sys.argv[3], sys.argv[4], deflate_many)
        print("done: " + sys.argv[4])
