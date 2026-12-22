"""Set the public GitHub repository used by both apps before building."""
import re
import sys
from pathlib import Path

if len(sys.argv) != 2 or not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", sys.argv[1]):
    raise SystemExit("Usage: python tools/configure-releases.py OWNER/REPOSITORY")
root = Path(__file__).resolve().parents[1]
for path in (root / "launcher/app/src/app/winstonpub/tv/ReleaseUpdater.java",
             root / "companion/app/src/app/winstonpub/companion/ReleaseUpdater.java"):
    text = path.read_text(encoding="utf-8")
    text, count = re.subn(r'(?<=static final String REPOSITORY = ")[^"]*(?=")', sys.argv[1], text)
    if count != 1:
        raise SystemExit(f"Repository constant not found in {path}")
    path.write_text(text, encoding="utf-8")
