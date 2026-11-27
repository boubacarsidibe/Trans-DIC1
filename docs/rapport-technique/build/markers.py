"""Outils PDF du rapport.

markers.py CORPS.pdf            -> JSON {marqueur: numéro de page (1 = première page du corps)}
markers.py --merge A.pdf B.pdf SORTIE.pdf  -> fusionne la garde et le corps, écrit les métadonnées
"""
import json
import re
import sys

from pypdf import PdfReader, PdfWriter

MARKER = re.compile(r"QQMK\d{3}QQ")


def find_markers(path):
    found = {}
    for index, page in enumerate(PdfReader(path).pages, start=1):
        text = (page.extract_text() or "").replace(" ", "").replace("\n", "")
        for marker in MARKER.findall(text):
            found.setdefault(marker, index)
    return found


def merge(cover, body, out):
    writer = PdfWriter()
    for source in (cover, body):
        for page in PdfReader(source).pages:
            writer.add_page(page)
    writer.add_metadata(
        {
            "/Title": "Trans-DIC1 - Rapport technique du projet",
            "/Subject": "Plateforme de supervision des infrastructures de l'EPT",
            "/Author": "Boubacar Sidibe, Khadija Dieng",
        }
    )
    with open(out, "wb") as handle:
        writer.write(handle)
    return len(writer.pages)


if __name__ == "__main__":
    if sys.argv[1] == "--merge":
        total = merge(sys.argv[2], sys.argv[3], sys.argv[4])
        print(f"PDF écrit : {sys.argv[4]} ({total} pages)")
    else:
        print(json.dumps(find_markers(sys.argv[1])))
