"""Writes community.json: games.json plus everything in games/, for when GitHub's file list cannot be reached."""
import hashlib, json, os, re, sys
from urllib.parse import quote
base = "https://raw.githubusercontent.com/%s/%s/games/" % (sys.argv[1], sys.argv[2])
try: out = [g for g in json.load(open("games.json", encoding="utf-8")) if isinstance(g, dict)]
except (OSError, ValueError) as e:
    print("::warning::games.json has a mistake in it, so its games are skipped: %s" % e)
    out = []
names = sorted(os.listdir("games")) if os.path.isdir("games") else []
art = {os.path.splitext(n)[0]: n for n in names if re.search(r"\.(png|jpe?g|webp)$", n, re.I)}
def sha(n):
    b = open(os.path.join("games", n), "rb").read()
    return hashlib.sha1(b"blob %d\0" % len(b) + b).hexdigest()  # the same id GitHub gives the file
for n in names:
    stem = os.path.splitext(n)[0]
    if re.search(r"\.(html?|zip)$", n, re.I):
        p = art.get(stem)
        out.append({"title": re.sub(r"[_-]+", " ", stem).strip(), "url": base + quote(n), "image": base + quote(p) if p else "", "sha": sha(p) if p else ""})
json.dump(out, open("community.json", "w", encoding="utf-8"), ensure_ascii=False)
print("community.json: %d games" % len(out))
