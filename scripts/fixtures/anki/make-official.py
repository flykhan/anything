"""Generate synthetic fixture packages with the official anki==25.9.2 backend."""
from pathlib import Path
from tempfile import TemporaryDirectory
from anki import lang
from anki.collection import Collection, ExportAnkiPackageOptions

out = Path(__file__).resolve().parents[3] / "app/src/androidTest/assets/anki-package"
out.mkdir(parents=True, exist_ok=True)
lang.set_lang("en_US")
with TemporaryDirectory() as temp:
    col = Collection(str(Path(temp) / "collection.anki2"))
    model = col.models.by_name("Basic")
    deck = col.decks.id("Anything synthetic acceptance")
    for front, back in [("English prompt","English answer"),("বাংলা প্রশ্ন","বাংলা উত্তর")]:
        note = col.new_note(model)
        note["Front"], note["Back"] = front, back
        col.add_note(note, deck)
        if front.startswith("English"):
            card = note.cards()[0]
            card.start_timer()
            answer = col.sched.build_answer(card=card, states=col._backend.get_scheduling_states(card.id), rating=3)
            col.sched.answer_card(answer)
    for name, legacy in [("official-compat.apkg", True), ("official-modern.apkg", False)]:
        assert col.export_anki_package(
            out_path=str(out / name),
            options=ExportAnkiPackageOptions(legacy=legacy, with_media=False, with_scheduling=True),
            limit=None,
        ) == 2
    col.close()
