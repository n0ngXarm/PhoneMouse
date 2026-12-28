#!/usr/bin/env python3
"""
Generate a crisp multi-size Windows .ico (16, 32, 48, 256) matching the BT Touchpad
Android icon, plus a valid x86_64 COFF .syso resource object so `go build` embeds
the icon natively into BT-Touchpad-Windows.exe without needing windres.
"""

import io
import os
import struct
from PIL import Image, ImageDraw

OUT_DIR = os.path.dirname(os.path.abspath(__file__))


def render_icon(size: int) -> Image.Image:
    # Render at 4x for crisp supersampled anti-aliasing
    s = size * 4
    img = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)

    # Rounded dark navy background
    pad = int(s * 0.04)
    rad = int(s * 0.22)
    d.rounded_rectangle([pad, pad, s - pad, s - pad], radius=rad, fill=(13, 17, 26, 255))

    # Inner touchpad card
    tp_l, tp_t = int(s * 0.16), int(s * 0.24)
    tp_r, tp_b = int(s * 0.84), int(s * 0.76)
    tp_rad = int(s * 0.09)
    stroke_w = max(2, int(s * 0.032))
    d.rounded_rectangle(
        [tp_l, tp_t, tp_r, tp_b],
        radius=tp_rad,
        fill=(22, 28, 44, 255),
        outline=(59, 130, 246, 255),
        width=stroke_w,
    )

    # Bottom button divider lines
    div_y = int(s * 0.64)
    div_w = max(1, int(s * 0.015))
    d.line([tp_l + stroke_w, div_y, tp_r - stroke_w, div_y], fill=(44, 58, 87, 255), width=div_w)
    d.line([s // 2, div_y, s // 2, tp_b - stroke_w], fill=(44, 58, 87, 255), width=div_w)

    # Wireless arcs top-right (cyan)
    arc_w = max(2, int(s * 0.024))
    c_x, c_y = int(s * 0.64), int(s * 0.44)
    for r_frac in (0.075, 0.135):
        r = int(s * r_frac)
        d.arc([c_x - r, c_y - r, c_x + r, c_y + r], start=275, end=355, fill=(34, 211, 238, 255), width=arc_w)

    # Crisp white mouse cursor arrow
    pts = [
        (0.36, 0.32),
        (0.36, 0.56),
        (0.425, 0.505),
        (0.475, 0.595),
        (0.52, 0.57),
        (0.47, 0.48),
        (0.55, 0.48),
    ]
    poly = [(int(px * s), int(py * s)) for px, py in pts]
    d.polygon(poly, fill=(248, 250, 252, 255), outline=(13, 17, 26, 255))

    return img.resize((size, size), Image.LANCZOS)


def build_ico(sizes=(16, 32, 48, 256)) -> tuple[bytes, list[tuple[int, bytes]]]:
    entries = []
    for sz in sizes:
        im = render_icon(sz)
        buf = io.BytesIO()
        im.save(buf, format="PNG")
        entries.append((sz, buf.getvalue()))

    # ICONDIR header
    ico = bytearray(struct.pack("<HHH", 0, 1, len(entries)))
    offset = 6 + 16 * len(entries)
    for sz, png_bytes in entries:
        dim = 0 if sz >= 256 else sz
        ico += struct.pack("<BBBBHHII", dim, dim, 0, 0, 1, 32, len(png_bytes), offset)
        offset += len(png_bytes)
    for _, png_bytes in entries:
        ico += png_bytes
    return bytes(ico), entries


def build_rsrc_syso(entries: list[tuple[int, bytes]]) -> bytes:
    """
    Build a minimal valid x86_64 PE/COFF .syso containing:
      - RT_ICON (3) entries with IDs 1..N
      - RT_GROUP_ICON (14) entry with ID 1
    """
    # Build GRPICONDIR data
    grp = bytearray(struct.pack("<HHH", 0, 1, len(entries)))
    for idx, (sz, png_bytes) in enumerate(entries, start=1):
        dim = 0 if sz >= 256 else sz
        grp += struct.pack("<BBBBHHIH", dim, dim, 0, 0, 1, 32, len(png_bytes), idx)
    grp_bytes = bytes(grp)

    # Resource tree:
    # Root (2 types: RT_ICON=3, RT_GROUP_ICON=14)
    #   Type 3 -> N IDs (1..N) -> Lang 1033 -> DataEntry
    #   Type 14 -> 1 ID (1) -> Lang 1033 -> DataEntry
    n_icons = len(entries)

    def dir_hdr(n_id: int) -> bytes:
        return struct.pack("<IIHHHH", 0, 0, 0, 0, 0, n_id)

    def dir_entry(ident: int, off: int, is_dir: bool) -> bytes:
        return struct.pack("<II", ident, off | (0x80000000 if is_dir else 0))

    # Layout offsets inside .rsrc section
    off = 0
    root_off = off
    off += 16 + 2 * 8

    type3_off = off
    off += 16 + n_icons * 8

    type14_off = off
    off += 16 + 1 * 8

    icon_lang_offs = []
    for _ in range(n_icons):
        icon_lang_offs.append(off)
        off += 16 + 1 * 8

    grp_lang_off = off
    off += 16 + 1 * 8

    icon_data_entry_offs = []
    for _ in range(n_icons):
        icon_data_entry_offs.append(off)
        off += 16

    grp_data_entry_off = off
    off += 16

    # Align raw data to 8 bytes
    if off % 8:
        off += 8 - (off % 8)

    icon_raw_offs = []
    for _, png_bytes in entries:
        icon_raw_offs.append(off)
        off += len(png_bytes)
        if off % 4:
            off += 4 - (off % 4)

    grp_raw_off = off
    off += len(grp_bytes)
    if off % 4:
        off += 4 - (off % 4)

    rsrc = bytearray()
    # Root dir
    rsrc += dir_hdr(2)
    rsrc += dir_entry(3, type3_off, True)
    rsrc += dir_entry(14, type14_off, True)

    # Type 3 dir (RT_ICON)
    rsrc += dir_hdr(n_icons)
    for i in range(n_icons):
        rsrc += dir_entry(i + 1, icon_lang_offs[i], True)

    # Type 14 dir (RT_GROUP_ICON)
    rsrc += dir_hdr(1)
    rsrc += dir_entry(1, grp_lang_off, True)

    # Lang dirs
    for i in range(n_icons):
        rsrc += dir_hdr(1)
        rsrc += dir_entry(0x0409, icon_data_entry_offs[i], False)

    rsrc += dir_hdr(1)
    rsrc += dir_entry(0x0409, grp_data_entry_off, False)

    # Data entries (RVA patched via COFF relocations against .rsrc symbol)
    relocs = []
    for i, (_, png_bytes) in enumerate(entries):
        relocs.append((len(rsrc), 0, 3))  # IMAGE_REL_AMD64_ADDR32NB (3)
        rsrc += struct.pack("<IIII", icon_raw_offs[i], len(png_bytes), 0, 0)

    relocs.append((len(rsrc), 0, 3))
    rsrc += struct.pack("<IIII", grp_raw_off, len(grp_bytes), 0, 0)

    # Pad to first raw offset
    while len(rsrc) < icon_raw_offs[0]:
        rsrc.append(0)

    for i, (_, png_bytes) in enumerate(entries):
        assert len(rsrc) == icon_raw_offs[i]
        rsrc += png_bytes
        while len(rsrc) % 4:
            rsrc.append(0)

    assert len(rsrc) == grp_raw_off
    rsrc += grp_bytes
    while len(rsrc) % 4:
        rsrc.append(0)

    rsrc_bytes = bytes(rsrc)

    # Build COFF object (AMD64, 1 section ".rsrc", 1 symbol ".rsrc")
    coff_hdr_size = 20
    sec_hdr_size = 40
    raw_ptr = coff_hdr_size + sec_hdr_size
    reloc_ptr = raw_ptr + len(rsrc_bytes)
    sym_ptr = reloc_ptr + len(relocs) * 10

    coff_hdr = struct.pack(
        "<HHIIIHH",
        0x8664,      # IMAGE_FILE_MACHINE_AMD64
        1,           # NumberOfSections
        0,           # TimeDateStamp
        sym_ptr,     # PointerToSymbolTable
        1,           # NumberOfSymbols
        0,           # SizeOfOptionalHeader
        0,           # Characteristics
    )
    sec_hdr = struct.pack(
        "<8sIIIIIIHHI",
        b".rsrc\x00\x00\x00",
        0,                      # VirtualSize
        0,                      # VirtualAddress
        len(rsrc_bytes),        # SizeOfRawData
        raw_ptr,                # PointerToRawData
        reloc_ptr,              # PointerToRelocations
        0,                      # PointerToLinenumbers
        len(relocs),            # NumberOfRelocations
        0,                      # NumberOfLinenumbers
        0x40000040,             # CNT_INITIALIZED_DATA | MEM_READ
    )
    reloc_bytes = b"".join(struct.pack("<IIH", va, sym_idx, rtype) for va, sym_idx, rtype in relocs)
    sym_bytes = struct.pack("<8sIHHBB", b".rsrc\x00\x00\x00", 0, 1, 0, 3, 0)  # IMAGE_SYM_CLASS_STATIC
    strtab = struct.pack("<I", 4)

    return coff_hdr + sec_hdr + rsrc_bytes + reloc_bytes + sym_bytes + strtab


def main():
    ico_bytes, entries = build_ico()
    ico_path = os.path.join(OUT_DIR, "app.ico")
    syso_path = os.path.join(OUT_DIR, "rsrc_windows_amd64.syso")
    with open(ico_path, "wb") as f:
        f.write(ico_bytes)
    with open(syso_path, "wb") as f:
        f.write(build_rsrc_syso(entries))
    print(f"Generated {ico_path} ({len(ico_bytes)} bytes) & {syso_path}")


if __name__ == "__main__":
    main()
