"""Writes text/<code>_leipzig_sentences.tsv.bz2: the sentences of a corpus of the Leipzig Corpora
Collection, such as mlt_wikipedia_2021_30K, in the export format of Tatoeba. prepare_text.py reads
it. A corpus is one download, with no rate limit to meet.

fetch_leipzig.py <corpus> <code>
"""

import bz2
import io
import sys
import tarfile
import urllib.request

corpus, code = sys.argv[1], sys.argv[2]
url = f"https://downloads.wortschatz-leipzig.de/corpora/{corpus}.tar.gz"
request = urllib.request.Request(url, headers={"User-Agent": "ocr-training/1.0"})
with urllib.request.urlopen(request, timeout=300) as response:
    archive = tarfile.open(fileobj=io.BytesIO(response.read()))
member = next(member for member in archive.getmembers() if member.name.endswith("-sentences.txt"))
rows = archive.extractfile(member).read().decode("utf-8").splitlines()
with bz2.open(
    f"text/{code}_leipzig_sentences.tsv.bz2", "wt", encoding="utf-8", newline="\n"
) as file:
    for row in rows:
        number, sentence = row.split("\t", 1)
        file.write(f"{number}\t{code}\t{sentence}\n")
print(corpus, len(rows), "sentences")
