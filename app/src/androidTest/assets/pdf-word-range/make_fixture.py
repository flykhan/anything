"""Build a four-page synthetic PDF to verify selected-page DOCX export."""
import io
from pathlib import Path
import fitz

base = Path(__file__).resolve().parent
font_dir = "/usr/share/fonts/truetype/noto"
archive = fitz.Archive(font_dir)
box = fitz.paper_rect("a4")
doc = fitz.open()
css = """@font-face {font-family: Bangla; src: url(NotoSansBengali-Regular.ttf);}
body {font-family: sans-serif; font-size: 14pt;}
h1 {font-size: 22pt;} .bn {font-family: Bangla; font-size: 18pt;}"""
def new_story(html):
    stream = io.BytesIO()
    writer = fitz.DocumentWriter(stream)
    page = writer.begin_page(box)
    story = fitz.Story(html, css, archive=archive)
    more, _ = story.place(box + (48, 48, -48, -48))
    assert not more
    story.draw(page)
    writer.end_page()
    writer.close()
    with fitz.open(stream=stream.getvalue(), filetype="pdf") as source:
        doc.insert_pdf(source)
new_story("<h1>EXCLUDED COVER Q179</h1><p>This page must not be exported.</p>")
new_story('<h1>SELECTED LANGUAGE Q248</h1><p>The book is on the table.</p><p class="bn" lang="bn">বাবা বাংলা গান গায়।</p>')
p = doc.new_page(width=box.width,height=box.height)
def line(x, y, value, size=14):
    p.insert_text((x,y),value,fontname="helv",fontsize=size)
line(48,72,"SELECTED LAYOUT Q356",22)
# Content order is deliberately different from row-major visual order.
for x, y, value in [(48,134,"LEFT ONE Q361"),(48,180,"LEFT TWO Q362"),
                    (48,224,"LEFT THREE Q363"),(230,134,"RIGHT ONE Q371"),
                    (230,180,"RIGHT TWO Q372"),(230,224,"RIGHT THREE Q373"),
                    (436,155,"SIDEBAR Q381")]:
    line(x,y,value)
for rect in [(42,109,203,248),(224,109,416,248),(430,128,551,184)]:
    p.draw_rect(rect,color=(0.5,0.55,0.62),width=.6)
new_story("<h1>EXCLUDED END Q487</h1><p>This page must not be exported.</p>")
doc.set_metadata({"title":"Anything QA PDF-to-Word selected-range fixture"})
doc.save(base/"Anything-PDF-Word-Selected-Range.pdf", garbage=4, deflate=True, no_new_id=True)
