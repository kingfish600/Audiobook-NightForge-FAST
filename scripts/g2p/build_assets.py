#!/usr/bin/env python3
"""Build the runtime G2P assets for the app's assets/g2p/ directory.

Sources
-------
* misaki 0.9.4 (Apache-2.0) US English lexicon: us_gold.json / us_silver.json
* Paradee (Apache-2.0) English word list inside paradee/data/g2p.json.gz
* Paradee (Apache-2.0) OOV G2P model paradee/data/g2p.onnx + its vocab

The lexicon is stored as one TSV, one entry per line (plain text on purpose:
the Android asset merger decompresses `.gz` assets, so a gzipped file would
not be found at runtime; the APK's zip compression does the size work):

    <tier>\t<word>\t<value>

tier is ``g`` (misaki gold), ``s`` (misaki silver) or ``p`` (Paradee words).
value is the phoneme string, ``~`` for an explicit JSON null, or for a
tag-dependent entry ``!TAG=ps|TAG=ps`` (an empty ps is a JSON null).
Capitalisation variants are NOT stored: the app expands them at load time with
the same ``grow_dictionary`` rule misaki uses, which keeps the asset small.

The OOV model's vocabulary is dumped to oov.json and g2p.onnx is copied
verbatim, so the app needs no Python at runtime.

The non-English lexicons and number tables of the same Paradee data file go to
multilingual.tsv, four/six columns per line:

    w\t<lang>\t<word>\t<phonemes>
    c\t<lang>\t<word>\t<letter before>\t<letter after>\t<phonemes>
    n\t<lang>\t<number key>\t<phonemes>

lang is Paradee's model code (hi, fr, es). Context entries implement liaison
(fr) and similar sandhi, and the number tables feed the per-language number
readers.

Usage:
    /tmp/g2pvenv/bin/python scripts/g2p/build_assets.py \
        --misaki-data /tmp/g2pvenv/lib/python3.12/site-packages/misaki/data \
        --paradee /tmp/paradee \
        --out app/src/main/assets/g2p
"""
import argparse
import gzip
import json
import os
import shutil

# misaki's US phoneme inventory (en.US_VOCAB); Paradee words outside it are junk
US_VOCAB = frozenset('AIOWYbdfhijklmnpstuvwzæðŋɑɔəɛɜɡɪɹɾʃʊʌʒʤʧˈˌθᵊᵻʔ')


def encode_value(value):
    if value is None:
        return '~'
    if isinstance(value, str):
        return value
    assert isinstance(value, dict), value
    parts = []
    for tag, ps in value.items():
        assert '|' not in tag and '=' not in tag, tag
        assert ps is None or ('|' not in ps), ps
        parts.append(f'{tag}={ps if ps is not None else ""}')
    return '!' + '|'.join(parts)


def load_json(path):
    with open(path, encoding='utf-8') as f:
        return json.load(f)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--misaki-data', default='/tmp/g2pvenv/lib/python3.12/site-packages/misaki/data')
    ap.add_argument('--paradee', default='/tmp/paradee')
    ap.add_argument('--out', default='app/src/main/assets/g2p')
    args = ap.parse_args()

    os.makedirs(args.out, exist_ok=True)

    gold = load_json(os.path.join(args.misaki_data, 'us_gold.json'))
    silver = load_json(os.path.join(args.misaki_data, 'us_silver.json'))

    with gzip.open(os.path.join(args.paradee, 'paradee', 'data', 'g2p.json.gz'), 'rt', encoding='utf-8') as f:
        paradee = json.load(f)
    en_words = paradee['lexicon']['en-us']['w']

    lines = []
    for tier, words in (('g', gold), ('s', silver)):
        for word, value in words.items():
            lines.append(f'{tier}\t{word}\t{encode_value(value)}')

    kept = dropped = 0
    for word, ps in en_words.items():
        if not ps or any(c not in US_VOCAB for c in ps):
            dropped += 1
            continue
        kept += 1
        lines.append(f'p\t{word}\t{ps}')

    lines.sort()
    lex_path = os.path.join(args.out, 'lexicon.tsv')
    with open(lex_path, 'w', encoding='utf-8', newline='\n') as f:
        f.write('\n'.join(lines) + '\n')

    oov = {'in': paradee['vocab']['in'], 'out': paradee['vocab']['out']}
    oov_path = os.path.join(args.out, 'oov.json')
    with open(oov_path, 'w', encoding='utf-8') as f:
        json.dump(oov, f, ensure_ascii=False, separators=(',', ':'))

    ml_lines = []
    for lang in ('hi', 'fr', 'es'):
        lex = paradee['lexicon'][lang]
        for word, ps in lex['w'].items():
            ml_lines.append(f'w\t{lang}\t{word}\t{ps}')
        for key, ps in lex['c'].items():
            word, before, after = key.split('\t')
            assert len(before) == 1 and len(after) == 1, key
            ml_lines.append(f'c\t{lang}\t{word}\t{before}\t{after}\t{ps}')
        for key, ps in paradee['numbers'][lang].items():
            ml_lines.append(f'n\t{lang}\t{key}\t{ps}')
    ml_lines.sort()
    ml_path = os.path.join(args.out, 'multilingual.tsv')
    with open(ml_path, 'w', encoding='utf-8', newline='\n') as f:
        f.write('\n'.join(ml_lines) + '\n')

    onnx_dst = os.path.join(args.out, 'g2p.onnx')
    shutil.copyfile(os.path.join(args.paradee, 'paradee', 'data', 'g2p.onnx'), onnx_dst)

    print(f'lexicon entries: {len(lines)} (gold {len(gold)}, silver {len(silver)}, '
          f'paradee kept {kept} / dropped {dropped})')
    print(f'multilingual entries: {len(ml_lines)}')
    for p in (lex_path, oov_path, ml_path, onnx_dst):
        print(f'{p}: {os.path.getsize(p):,} bytes')


if __name__ == '__main__':
    main()
