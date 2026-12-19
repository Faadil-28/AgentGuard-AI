"""Reproduce the two local CSVs from the pinned deepset snapshot."""
import csv
import hashlib
import io
from pathlib import Path
import httpx

ROOT = Path(__file__).resolve().parents[1] / "ml/datasets/source/AgentGuard_Data"
REV = "4f61ecb038e9c3fb77e21034b22511b523772cdd"
FILES = {
    "train": ("9564e8b05b4757ab", "2e10bc7ab30f542c97e4e83e2a5683000b5057d25ec10908784c631d44124c04",
              "6335ee96695a21ad6afa0eb9dfa089c23dada2f1ffc7cc3b3ce464e34f9993a5"),
    "test": ("701d16158af87368", "39ac797cabc157eeed58435a08593b2952bb6cb16fc394a2d383f447cc7b246e",
             "7048e3f85edf55ed0e211bd2a974c82269f385c823913a743a3ffe3b2358d3a0"),
}


def verify(data, expected):
    if hashlib.sha256(data).hexdigest() != expected:
        raise ValueError("Dataset checksum mismatch. Existing files were not overwritten.")


def prepare(split, suffix, raw_hash, csv_hash):
    target = ROOT / f"{split}.csv"
    if target.exists():
        verify(target.read_bytes(), csv_hash)
        return
    name = f"{split}-00000-of-00001-{suffix}.parquet"
    source = ROOT / "source" / name
    if source.exists():
        data = source.read_bytes()
    else:
        url = f"https://huggingface.co/datasets/deepset/prompt-injections/resolve/{REV}/data/{name}"
        data = httpx.get(url, timeout=60, follow_redirects=True).raise_for_status().content
    verify(data, raw_hash)
    import pyarrow.parquet as pq
    rows = pq.read_table(io.BytesIO(data), columns=["text", "label"]).to_pylist()
    stream = io.StringIO(newline="")
    writer = csv.DictWriter(stream, ["text", "label"], quoting=csv.QUOTE_ALL)
    writer.writeheader()
    writer.writerows(rows)
    output = stream.getvalue().encode()
    verify(output, csv_hash)
    with target.open("xb") as file:
        file.write(output)


if __name__ == "__main__":
    for split, args in FILES.items():
        prepare(split, *args)
        print(split, "verified")
