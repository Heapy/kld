"""Check GitHub project-page relative URLs and same-site anchors without a network."""
from html.parser import HTMLParser
from pathlib import Path
import re
from urllib.parse import urlsplit


class Page(HTMLParser):
    def __init__(self, path):
        super().__init__()
        self.ids, self.links, self.targets = set(), [], set()
        self.feed(path.read_text())
        assert self.targets <= self.ids, (path, self.targets - self.ids)

    def handle_starttag(self, tag, attrs):
        attributes = dict(attrs)
        if tag == "img":
            assert {"alt", "src", "width", "height"} <= attributes.keys(), attributes
        if tag == "meta" and attributes.get("property") == "og:image":
            self.links.append(attributes["content"].removeprefix("https://heapy.github.io/kld/"))
        for name, value in attrs:
            if name in ("for", "aria-labelledby"):
                self.targets.update(value.split())
            if name == "id":
                assert value not in self.ids
                self.ids.add(value)
            if name in ("href", "src"):
                self.links.append(value)


root = Path("docs")
pages = {path: Page(path) for path in root.glob("*.html")}
for path, page in pages.items():
    for url in page.links:
        link = urlsplit(url)
        if link.scheme:
            assert link.scheme == "https"
            continue
        target = path.parent / link.path if link.path else path
        if target.is_dir():
            target /= "index.html"
        assert not link.path.startswith("/") and target.is_file(), (path, url)
        if link.fragment:
            assert link.fragment in pages[target].ids, (path, url)
for css in root.rglob("*.css"):
    for url in re.findall(r"url\(['\"]?([^'\")]+)", css.read_text()):
        assert (css.parent / url).is_file(), (css, url)
print(f"Verified {sum(len(p.links) for p in pages.values())} links across {len(pages)} pages")
