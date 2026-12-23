base = "C:/Repos/Bilume/docs/audit-2026-12-23/"
parts = [
    "draft/00-overview.md",
    "draft/01-global.md.log",
    "draft/02-home-search.md.log",
    "draft/03-video.md.log",
    "draft/04-others.md.log",
    "draft/09-roadmap.md",
]
out = []
for p in parts:
    t = open(base + p, encoding="utf-8").read().replace(chr(13) + chr(10), chr(10)).strip()
    out.append(t)
doc = (chr(10) * 2 + "---" + chr(10) * 2).join(out) + chr(10)
open(base + "design-audit.md", "w", encoding="utf-8").write(doc)
print("total chars:", len(doc), "lines:", doc.count(chr(10)))
print("tail:", repr(doc[-160:]))
