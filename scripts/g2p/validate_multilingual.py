#!/usr/bin/env python3
"""Validate the multilingual G2P (hi/fr/es) against Paradee's own Python G2P.

Reference: `paradee/g2p.py` `G2P.__call__(text, lang)` from /tmp/paradee.
Hypothesis: `mirror_g2p.ParadeeG2P`, the Python transliteration of the Kotlin
`ParadeeG2P`.

Metrics per language, over the lines of the corpus:
  line exact - identical full phoneme string
  token exact - fraction of whitespace tokens (aligned with difflib) that match
  PER        - total Levenshtein edits / total reference phoneme characters

Usage:
  /tmp/g2pvenv/bin/python scripts/g2p/validate_multilingual.py [--limit N]
"""
import argparse
import difflib
import importlib.util
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

import mirror_g2p  # noqa: E402
from validate import levenshtein  # noqa: E402

APP = os.path.normpath(os.path.join(HERE, '..', '..'))
ASSETS = os.path.join(APP, 'app', 'src', 'main', 'assets', 'g2p')
PARADEE = '/tmp/paradee'

CORPORA = {
    'hi': 'corpus_hi.txt',
    'fr': 'corpus_fr.txt',
    'es': 'corpus_es.txt',
}


def load_paradee_g2p():
    spec = importlib.util.spec_from_file_location('paradee_g2p', os.path.join(PARADEE, 'paradee', 'g2p.py'))
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod.G2P()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--limit', type=int, default=0)
    ap.add_argument('--languages', default='hi,fr,es')
    args = ap.parse_args()

    paradee = load_paradee_g2p()
    mirror = mirror_g2p.make_multilingual_g2p(
        ASSETS, onnx_path=os.path.join(PARADEE, 'paradee', 'data', 'g2p.onnx'))

    for lang in args.languages.split(','):
        path = os.path.join(HERE, CORPORA[lang])
        lines = [ln.strip() for ln in open(path, encoding='utf-8') if ln.strip()]
        if args.limit:
            lines = lines[:args.limit]
        line_exact = 0
        token_n = token_exact = 0
        edits = ref_len = 0
        worst = []
        for line in lines:
            ref = paradee(line, lang)
            hyp = mirror.phonemize(line, lang)
            if ref == hyp:
                line_exact += 1
            edits += levenshtein(ref, hyp)
            ref_len += len(ref)
            r_toks, h_toks = ref.split(), hyp.split()
            matcher = difflib.SequenceMatcher(None, r_toks, h_toks, autojunk=False)
            for tag, i1, i2, j1, j2 in matcher.get_opcodes():
                for k in range(max(i2 - i1, j2 - j1)):
                    rt = r_toks[i1 + k] if i1 + k < i2 else None
                    ht = h_toks[j1 + k] if j1 + k < j2 else None
                    token_n += 1
                    if rt is not None and rt == ht:
                        token_exact += 1
            if ref != hyp:
                worst.append((levenshtein(ref, hyp), ref, hyp))
        print(f'{lang}: lines={len(lines):4d} lineExact={line_exact / max(len(lines), 1):7.2%} '
              f'tokenExact={token_exact / max(token_n, 1):7.2%} (n={token_n}) PER={edits / max(ref_len, 1):7.2%}')
        for d, r, h in sorted(worst, key=lambda x: -x[0])[:3]:
            print(f'   d={d} ref={r[:160]!r}')
            print(f'        hyp={h[:160]!r}')


if __name__ == '__main__':
    main()
