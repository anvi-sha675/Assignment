"""Converts a Markdown document to a print-ready HTML page; ```mermaid blocks become <pre class="mermaid">.
Usage: python md2html.py <input.md> <output.html> <title>
"""
import re
import sys

import markdown

src, dst, title = sys.argv[1], sys.argv[2], sys.argv[3]
text = open(src, encoding="utf-8").read()
blocks = []


def keep(m):
    blocks.append(m.group(1))
    return f"\n\nMERMAIDBLOCK{len(blocks) - 1}\n\n"


text = re.sub(r"```mermaid\n(.*?)```", keep, text, flags=re.S)
html = markdown.markdown(text, extensions=["tables", "fenced_code", "toc"])
for i, b in enumerate(blocks):
    esc = b.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    html = html.replace(f"<p>MERMAIDBLOCK{i}</p>", f'<pre class="mermaid">{esc}</pre>')

page = f"""<!doctype html><html lang="en"><head><meta charset="utf-8"><title>{title}</title>
<style>
@page {{ size: A4; margin: 16mm 14mm; }}
body {{ font: 10.5pt/1.5 'IBM Plex Sans','Segoe UI',system-ui,sans-serif; color:#0E1A2B; max-width: 820px; margin: 0 auto; }}
h1 {{ font-family: Georgia,'Source Serif 4',serif; font-size: 24pt; border-bottom: 3px solid #B7862C; padding-bottom: 6px; }}
h2 {{ font-family: Georgia,'Source Serif 4',serif; font-size: 15pt; margin-top: 22px; page-break-after: avoid; }}
h3 {{ font-size: 11.5pt; page-break-after: avoid; }}
table {{ border-collapse: collapse; width: 100%; margin: 8px 0; font-size: 9pt; page-break-inside: auto; }}
th, td {{ border-bottom: 1px solid #E3DED3; padding: 4px 6px; text-align: left; vertical-align: top; }}
th {{ background: #F6F4EF; }}
tr {{ page-break-inside: avoid; }}
code {{ font-family: Consolas,'IBM Plex Mono',monospace; font-size: 9pt; background: #F6F4EF; padding: 0 3px; }}
pre {{ background: #F6F4EF; padding: 8px; font-size: 8.5pt; white-space: pre-wrap; }}
pre.mermaid {{ background: none; text-align: center; page-break-inside: avoid; }}
</style></head><body>{html}</body></html>"""
open(dst, "w", encoding="utf-8").write(page)
