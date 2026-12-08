"""把 dist-single 的产物内联成单个 HTML，双击即可打开，不需要任何服务。"""
import re
from pathlib import Path

root = Path(__file__).resolve().parent
src = root / "dist-single"
html = (src / "index.offline.html").read_text(encoding="utf-8")

# 1) 内联样式
def inline_css(m):
    href = m.group(1)
    css = (src / href.lstrip("./")).read_text(encoding="utf-8")
    return f"<style>\n{css}\n</style>"

html, n_css = re.subn(
    r'<link[^>]+rel="stylesheet"[^>]+href="([^"]+)"[^>]*>', inline_css, html
)

# 2) 内联脚本（注意转义 </script）
def inline_js(m):
    src_path = m.group(1)
    js = (src / src_path.lstrip("./")).read_text(encoding="utf-8")
    js = js.replace("</script", "<\\/script")
    return f"<script type=\"module\">\n{js}\n</script>"

html, n_js = re.subn(r'<script[^>]+src="([^"]+)"[^>]*></script>', inline_js, html)

# 3) 去掉不需要的 modulepreload / 空标签
html = re.sub(r'<link[^>]+rel="modulepreload"[^>]*>', "", html)

left = re.findall(r'(?:src|href)="\./static/[^"]+"', html)
out = root.parent.parent / "在线体验版" / "面鉴MockLens-在线体验.html"
out.parent.mkdir(parents=True, exist_ok=True)
out.write_text(html, encoding="utf-8")

print(f"内联样式 {n_css} 个，脚本 {n_js} 个，残留外链 {len(left)} 个")
print(f"输出 {out}  {out.stat().st_size / 1024:.0f} KB")
