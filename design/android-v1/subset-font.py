"""Build the offline preview subset from a supplied Noto Sans SC variable TTF.

Usage: python subset-font.py /path/to/NotoSansSC[wght].ttf
Requires fonttools and brotli. No font tools are needed to view the prototype.
"""
from pathlib import Path
import hashlib
import json
import sys
from fontTools import subset
from fontTools.ttLib import TTFont

root = Path(__file__).resolve().parent
source = Path(sys.argv[1])
text = "".join((root / name).read_text(encoding="utf-8") for name in ("index.html", "app.js", "style.css"))
unicodes = set(map(ord, text)) | set(range(0x20, 0x7F)) | set(range(0x3000, 0x3040)) | set(range(0xFF00, 0xFFF0))
font = TTFont(source)
source_version = font['name'].getDebugName(5)
source_family = font['name'].getDebugName(1)
options = subset.Options()
options.flavor = "woff2"
options.name_IDs = ["*"]
options.name_languages = ["*"]
options.layout_features = ["*"]
subsetter = subset.Subsetter(options=options)
subsetter.populate(unicodes=unicodes)
subsetter.subset(font)
font.flavor = "woff2"
output = root / "fonts/campus-sans-preview.woff2"
font.save(output)
metadata = {
    "sourceOrigin": "Locally installed font supplied to subset-font.py; not verified against an upstream checksum",
    "upstreamReference": "https://github.com/google/fonts/tree/main/ofl/notosanssc",
    "sourceFile": source.name,
    "sourceFamily": source_family,
    "sourceVersion": source_version,
    "sourceSHA256": hashlib.sha256(source.read_bytes()).hexdigest(),
    "license": "OFL-1.1 (see OFL.txt)",
    "modification": "WOFF2 subset for prototype text, Latin and punctuation; weight axis retained",
    "glyphs": len(font.getGlyphOrder()),
    "bytes": output.stat().st_size,
    "outputSHA256": hashlib.sha256(output.read_bytes()).hexdigest(),
}
(root / "fonts/source.json").write_text(json.dumps(metadata, indent=2) + "\n", encoding="utf-8")
print(json.dumps(metadata, indent=2))
