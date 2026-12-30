#!/usr/bin/env python3
"""
Embeds windows-bridge/web/* assets into a clean C++ header (src/web_app_bundle.h)
as static unsigned char arrays so MinGW-w64 compiles everything into ONE portable
Windows 7 32-bit EXE with zero external files or string-literal size limits.
"""
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
WEB_DIR = os.path.join(ROOT, "web")
OUT_FILE = os.path.join(ROOT, "src", "web_app_bundle.h")

ASSETS = [
    ("index.html", "WEB_INDEX_HTML"),
    ("styles.css", "WEB_APP_CSS"),
    ("erp_engine.js", "WEB_ERP_ENGINE_JS"),
    ("qr_barcode.js", "WEB_QR_BARCODE_JS"),
    ("app_ui.js", "WEB_APP_UI_JS"),
]


def emit_array(symbol: str, data: bytes) -> str:
    lines = [f"inline const unsigned char {symbol}_DATA[] = {{"]
    for i in range(0, len(data), 16):
        chunk = data[i : i + 16]
        hexes = ", ".join(f"0x{b:02x}" for b in chunk)
        lines.append(f"    {hexes},")
    lines.append("    0x00")
    lines.append("};")
    lines.append(f"inline const size_t {symbol}_LEN = {len(data)};")
    lines.append(
        f"inline std::string get_{symbol}() {{ return std::string(reinterpret_cast<const char*>({symbol}_DATA), {symbol}_LEN); }}"
    )
    return "\n".join(lines)


def main() -> int:
    parts = [
        "#pragma once",
        "#include <cstddef>",
        "#include <string>",
        "",
        "namespace almizan {",
        "",
    ]
    total_bytes = 0
    for fname, sym in ASSETS:
        path = os.path.join(WEB_DIR, fname)
        with open(path, "rb") as f:
            raw = f.read()
        total_bytes += len(raw)
        parts.append(f"// Bundled from web/{fname} ({len(raw)} bytes)")
        parts.append(emit_array(sym, raw))
        parts.append("")
    parts.append("} // namespace almizan")
    parts.append("")

    with open(OUT_FILE, "w", encoding="utf-8", newline="\n") as out:
        out.write("\n".join(parts))
    print(f"Bundled {len(ASSETS)} web assets ({total_bytes} bytes) -> {OUT_FILE}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
