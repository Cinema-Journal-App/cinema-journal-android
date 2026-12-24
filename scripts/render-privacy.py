"""Render the offline Android policy for the Cinema Journal website."""
from html import escape
import json
from pathlib import Path
import sys

root = Path(__file__).resolve().parents[1]
policy = json.loads((root / "app/src/main/assets/privacy.json").read_text(encoding="utf-8"))


def article(lang):
    copy = policy[lang]
    items = []
    sections = []
    for i, section in enumerate(copy["sections"], 1):
        anchor = f"{lang}-{i}"
        title = escape(section["heading"])
        items.append(f'<a href="#{anchor}"><span>{i:02}</span>{title}</a>')
        body = "".join(f"<p>{escape(p)}</p>" for p in section["paragraphs"])
        sections.append(f'<section id="{anchor}"><h2><span>{i:02}</span>{title}</h2>{body}</section>')
    links = "".join(f'<a href="{escape(policy[key])}" rel="noreferrer">{escape(copy[key])} ↗</a>'
                    for key in ("contact", "mlKit"))
    nav = "目录" if lang == "zh" else "On this page"
    back = "回到顶部" if lang == "zh" else "Back to top"
    return f"""
    <article lang="{'zh-Hans' if lang == 'zh' else 'en'}" id="{lang}">
      <aside>
        <h1>{escape(copy['title'])}</h1>
        <div class="meta">Android · {escape(copy['date'])}</div>
        <nav aria-label="{nav}">{''.join(items)}</nav>
      </aside>
      <div class="paper">
        <div class="intro">
          <p>{escape(copy['summary'])}</p>
          <p>{escape(copy['scope'])}</p>
          <code>app.yingjian.android</code>
        </div>
        {''.join(sections)}
        <footer>{links}<a href="#top">{back} ↑</a></footer>
      </div>
    </article>"""


template = (root / "scripts/privacy.html").read_text(encoding="utf-8")
page = template.replace("{{canonical}}", escape(policy["url"])).replace("{{articles}}", article("zh") + article("en"))
sys.stdout.buffer.write(page.encode("utf-8"))
