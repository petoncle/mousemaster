# OCR training

These scripts train the models of the OCR engine (`OnnxTextRecognizer`) and summarize the scores of
`RecognizeCorpus`. They need Python 3.12 with PyTorch, Transformers, ONNX, ONNX Runtime, NumPy,
SciPy, Pillow, python-bidi, langcodes, and Playwright with Google Chrome. Training runs on CUDA or
on Apple Silicon (MPS).

## Models

- `text-detection.onnx`: the PP-OCRv6 tiny text detection model, unchanged. `train_detector.py` can
  fine-tune it.
- `text-script.onnx`: the script model of `train_script.py`, which chooses the reader of a line, or
  finds that it has no text, such as an icon.
- `text-recognition-<script>.onnx`: a reader of `export_reader.py`.
- `text-recognition-<script>.txt`: the characters of that reader. The Latin and Cyrillic reader also
  reads Greek, and the Arabic reader also reads Persian, Urdu and Hebrew.
- `text-recognition-latin-cyrillic-fast.onnx`, `text-recognition-korean-fast.onnx`: the smaller
  readers of the `fast` engine (`FastReader` of `fast_reader.py`), with the characters of the
  reader of their script. The `fast` engine reads the other scripts with their reader.
- `text-context.bin`: the context model of `train_context.py`. Many fonts draw I, l and 1 the same.
  The context model tells them apart from the characters around them.

## Inputs that are not in the repository

- `PP-OCRv6_tiny_rec.yml`: the inference configuration of the PP-OCRv6 tiny reader from PaddleOCR.
  `make_v6.py` takes its characters.
- The weights of that reader: `TinyReader` downloads `PaddlePaddle/PP-OCRv6_tiny_rec_safetensors`
  from Hugging Face.
- `ppocrv5_dict.txt`: the characters of PP-OCRv5 from PaddleOCR, for the CJK reader.
- `text/<code>_sentences.tsv.bz2`: sentences in the export format of Tatoeba. Most come from the
  exports of Tatoeba for each language. `fetch_leipzig.py` writes the `<code>_leipzig` files from
  the Leipzig Corpora Collection. They hold the Japanese and Korean Wikipedia (2021, 100K), and more
  text for the languages with few sentences in Tatoeba. `fetch_wikipedia.py` writes the
  `<code>_wikipedia` files from random articles of a Wikipedia.
- Captures of the websites in `seeds-training.tsv`: `lines/<worker>/labels.tsv` with the images of
  the lines, and `pages/<worker>/<n>.png` with `<n>.tsv` and `<n>-ignore.tsv`. The tool that makes
  them is not in the repository. No training site is a held-out or development site of
  `CaptureWebsiteCorpus`.

`detector-margins.npy` holds the margins of 7,461 boxes of the text detection model around the ink
of their lines, on development pages. `train_reader.py` and `train_script.py` crop the lines with
it. The tool that measured the margins is not in the repository.

## Steps

Run every step from one data directory: the scripts read and write paths relative to it.

1. `make_v6.py`: `v6.txt`, `v6-without-cjk-and-hangul.txt` and `runs/v6.pt`, which every reader
   of the `accurate` engine starts from.
2. `build_characters.py`: the character file of each reader.
3. `fetch_leipzig.py` and `fetch_wikipedia.py`, then `prepare_text.py` and `fetch_fonts.py`: the
   text and the fonts of the generated lines. `grep ъ text/rus.txt > text/rus_rare.txt` writes the
   lines with the letter ъ.
4. `generate_lines.py`: generated lines, one directory for each run.
5. `split_lines.py`, then `filter_ink.py`: the lines of the captures by script, without the lines
   that are not drawn.
6. `train_reader.py`, then `export_reader.py`: the reader of each script, in rounds. Each round
   starts from a checkpoint of the round before. A reader of the `fast` engine trains from no
   checkpoint, with `READER_MODEL=fast` and a `TinyReader` checkpoint of its script as
   `READER_TEACHER`. The Korean one also takes `READER_FAST_NARROWING=64` and `READER_STEP=8`, the
   step of its teacher.
7. `drop_characters.py`: removes the outputs of characters from a reader.
8. `train_script.py`: the script model. Its no-text lines come from the test class
   `NoTextLineCorpus`: run its `main` with an output directory and the capture directories.
   `SCRIPT_NO_TEXT_OUTPUT_ONLY` then trains only the no-text output.
9. `train_context.py`: the context model. The source directories are the source code of a JDK
   (`lib/src.zip`, extracted) and the packages of the Python environment.
10. `train_detector.py`: fine-tunes the text detection model on the pages of the captures.
11. `summarize_language_scores.py` and `summarize_screen_scores.py`: the scores of
    `RecognizeCorpus` outputs, side by side.

Each script gives its arguments and options in its docstring, and `tiny_reader.py` and
`fast_reader.py` give the options of the scripts that import them. The data and the exact rounds of
the models in `src/main/resources` are not in the repository.
