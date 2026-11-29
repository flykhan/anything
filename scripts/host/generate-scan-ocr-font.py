"""Generate Anything's tiny OCR metrics font; no external glyphs or assets."""
import base64
import io
from fontTools.fontBuilder import FontBuilder
from fontTools.pens.ttGlyphPen import TTGlyphPen

font = FontBuilder(1000, isTTF=True)
font.setupGlyphOrder([".notdef", "ocr"])
font.setupCharacterMap({65: "ocr"})
none = TTGlyphPen(None)
glyph = TTGlyphPen(None)
glyph.moveTo((0, 0))
glyph.lineTo((1000, 0))
glyph.lineTo((1000, 1000))
glyph.lineTo((0, 1000))
glyph.closePath()
font.setupGlyf({".notdef": none.glyph(), "ocr": glyph.glyph()})
font.setupHorizontalMetrics({".notdef": (1000, 0), "ocr": (1000, 0)})
font.setupHorizontalHeader(ascent=1000, descent=-1)
font.setupNameTable({
    "familyName": "Anything OCR Metrics", "styleName": "Regular",
    "uniqueFontIdentifier": "AnythingOCRMetrics1", "fullName": "Anything OCR Metrics",
    "psName": "AnythingOCRMetrics",
})
font.setupOS2(sTypoAscender=1000, sTypoDescender=-1, usWinAscent=1000, usWinDescent=1)
font.setupPost()
font.setupMaxp()
font.font["head"].created = font.font["head"].modified = 3660681600
font.font.recalcTimestamp = False
sink = io.BytesIO()
font.save(sink)
print(base64.b64encode(sink.getvalue()).decode())
