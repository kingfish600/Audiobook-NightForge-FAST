#!/usr/bin/env python3
"""Validate the app's G2P against misaki on a book-like corpus.

Reference: misaki 0.9.4 `en.G2P` with Paradee's English fallback (the intended
production path: misaki lexicon + Paradee OOV model instead of eSpeak).
Hypothesis: `mirror_g2p.py`, the Python transliteration of the Kotlin G2P.

Metrics (per word token that contains at least one letter, aligned by text):
  exact  - fraction of words whose phoneme string is identical
  PER    - phoneme error rate: total Levenshtein edits / total reference phonemes
  meanER - mean per-word edit distance / reference length
and the same restricted to words that are in misaki's own lexicon (the
in-lexicon target).

Usage:
  /tmp/g2pvenv/bin/python scripts/g2p/validate.py [--corpus corpus.txt] [--limit N] [--no-oov]
"""
import argparse
import difflib
import importlib.util
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

import mirror_g2p  # noqa: E402

APP = os.path.normpath(os.path.join(HERE, '..', '..'))
ASSETS = os.path.join(APP, 'app', 'src', 'main', 'assets', 'g2p')
PARADEE = '/tmp/paradee'


def load_paradee_g2p():
    spec = importlib.util.spec_from_file_location('paradee_g2p', os.path.join(PARADEE, 'paradee', 'g2p.py'))
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod.G2P()


def levenshtein(a, b):
    if a == b:
        return 0
    if not a:
        return len(b)
    if not b:
        return len(a)
    prev = list(range(len(b) + 1))
    for i, ca in enumerate(a, 1):
        cur = [i]
        for j, cb in enumerate(b, 1):
            cur.append(min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (ca != cb)))
        prev = cur
    return prev[-1]


class Stats:
    def __init__(self):
        self.n = 0
        self.exact = 0
        self.edits = 0
        self.ref_len = 0
        self.err_sum = 0.0
        self.worst = []

    def add(self, ref, hyp, text=''):
        self.n += 1
        if ref == hyp:
            self.exact += 1
        d = levenshtein(ref, hyp)
        self.edits += d
        self.ref_len += len(ref)
        self.err_sum += d / len(ref) if ref else 0.0
        self.worst.append((d, ref, hyp, text))

    @property
    def exact_rate(self):
        return self.exact / self.n if self.n else 0.0

    @property
    def per(self):
        return self.edits / self.ref_len if self.ref_len else 0.0

    @property
    def mean_er(self):
        return self.err_sum / self.n if self.n else 0.0

    def report(self, label):
        print(f'{label:<22} n={self.n:6d} exact={self.exact_rate:7.2%} '
              f'PER={self.per:7.2%} meanER={self.mean_er:7.2%}')


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--corpus', default=os.path.join(HERE, 'corpus.txt'))
    ap.add_argument('--limit', type=int, default=0, help='max lines to read')
    ap.add_argument('--no-oov', action='store_true', help='disable the ONNX OOV model')
    ap.add_argument('--worst', type=int, default=12)
    args = ap.parse_args()

    from misaki import en

    paradee = load_paradee_g2p()
    ref = en.G2P(trf=False, british=False, fallback=paradee.english_fallback(False), unk='')
    hyp = mirror_g2p.make_g2p(
        ASSETS,
        onnx_path=None if args.no_oov else os.path.join(PARADEE, 'paradee', 'data', 'g2p.onnx'),
        with_oov=not args.no_oov,
    )

    lines = [ln.strip() for ln in open(args.corpus, encoding='utf-8') if ln.strip()]
    if args.limit:
        lines = lines[:args.limit]

    golds, silvers = ref.lexicon.golds, ref.lexicon.silvers
    all_words, in_lex, oov_words = Stats(), Stats(), Stats()
    line_exact = line_n = 0
    unmatched = 0
    for line in lines:
        if not any(c.isalpha() for c in line):
            continue
        r_tokens = ref(line)[1]
        h_tokens = hyp.phonemize_tokens(line)
        line_n += 1
        if [t.phonemes for t in r_tokens] == [t.phonemes for t in h_tokens]:
            line_exact += 1
        r_texts = [t.text for t in r_tokens]
        h_texts = [t.text for t in h_tokens]
        matcher = difflib.SequenceMatcher(None, r_texts, h_texts, autojunk=False)
        for block in matcher.get_matching_blocks():
            for k in range(block.size):
                rt, ht = r_tokens[block.a + k], h_tokens[block.b + k]
                if not any(c.isalpha() for c in rt.text):
                    continue
                rp = rt.phonemes or ''
                hp = ht.phonemes or ''
                all_words.add(rp, hp, rt.text)
                word = mirror_g2p.Tokenizer().normalize_word(rt.text.lower())
                if word in golds or word in silvers or rt.text in golds or rt.text in silvers:
                    in_lex.add(rp, hp, rt.text)
                else:
                    oov_words.add(rp, hp, rt.text)
        matched_ref_words = 0
        for block in matcher.get_matching_blocks():
            matched_ref_words += sum(1 for k in range(block.size)
                                     if any(c.isalpha() for c in r_tokens[block.a + k].text))
        unmatched += sum(1 for t in r_tokens if any(c.isalpha() for c in t.text)) - matched_ref_words

    print(f'corpus: {args.corpus} ({line_n} lines)')
    print(f'line exact: {line_exact}/{line_n} = {line_exact / max(line_n, 1):.2%}   unmatched ref tokens: {unmatched}')
    all_words.report('all words')
    in_lex.report('in-lexicon words')
    oov_words.report('OOV words')
    print()
    print(f'worst {args.worst} words (all):')
    for d, r, h, w in sorted(all_words.worst, key=lambda x: -x[0])[:args.worst]:
        print(f'  d={d:2d} word={w!r} ref={r!r} hyp={h!r}')


if __name__ == '__main__':
    main()
