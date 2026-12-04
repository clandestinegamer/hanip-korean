"""Build web/index.html from src/app.html + src/data.js. Run: python3 tools/build_web.py"""
import json, pathlib
root = pathlib.Path(__file__).resolve().parent.parent
ver = json.loads((root / "web/version.json").read_text())["version"]
data = (root / "src/data.js").read_text().replace("</", "<\\/")
html = (root / "src/app.html").read_text().replace("/*DATA*/", data).replace("__WEBV__", str(ver))
(root / "web/index.html").write_text(html)
print("built web/index.html, content version", ver)
