#!/usr/bin/env python3
"""Python mirror of the Kotlin G2P in app/src/main/java/com/forge/nightforgefast/g2p/.

This file is a line-by-line transliteration of the Kotlin classes
(`MjTokenizer`, `MisakiLexicon`, `NumberExpander`, `EnglishG2P`, `ParadeeOovModel`)
so that `validate.py` can compare the *algorithm* against real misaki without
an Android build. It loads the same shipped assets (`lexicon.tsv.gz`, `oov.json`,
`g2p.onnx`) and runs the OOV model with onnxruntime.

Keep this and the Kotlin in sync: any behavioural change must be made in both.
"""
import json
import math
import re
import unicodedata
from dataclasses import dataclass, replace
from typing import Dict, List, Optional, Tuple

import numpy as np
import onnxruntime as ort
import regex

# ---------------------------------------------------------------------------
# PhonemeSet.kt
# ---------------------------------------------------------------------------
DIPHTHONGS = frozenset('AIOQWYʤʧ')
CONSONANTS = frozenset('bdfhjklmnpstvwzðŋɡɹɾʃʒʤʧθ')
US_TAUS = frozenset('AIOWYiuæɑəɛɪɹʊʌ')
PRIMARY_STRESS = 'ˈ'
SECONDARY_STRESS = 'ˌ'
STRESSES = frozenset('ˌˈ')
VOWELS = frozenset('AIOQWYaiuæɑɒɔəɛɜɪʊʌᵻ')
PUNCTS = frozenset(';:,.!?—…"“”')
NON_QUOTE_PUNCTS = PUNCTS - frozenset('"“”')
LEXICON_ORDS = frozenset([39, 45] + list(range(65, 91)) + list(range(97, 123)))
CAP_STRESSES = (0.5, 2)
SUBTOKEN_JUNKS = frozenset("',-._‘’/")
PUNCT_TAGS = frozenset([".", ",", "-LRB-", "-RRB-", "``", '""', "''", ":", "$", "#", "NFP"])


def stress_weight(ps):
    return sum(2 if c in DIPHTHONGS else 1 for c in ps) if ps else 0


def _restress(ps):
    ips = list(enumerate(ps))
    stresses = {}
    for i, p in ips:
        if p in STRESSES:
            for j, v in ips[i:]:
                if v in VOWELS:
                    stresses[i] = j
                    break
    for i, j in stresses.items():
        _, s = ips[i]
        ips[i] = (j - 0.5, s)
    return ''.join(p for _, p in sorted(ips))


def apply_stress(ps, stress):
    if stress is None:
        return ps
    if stress < -1:
        return ps.replace(PRIMARY_STRESS, '').replace(SECONDARY_STRESS, '')
    if stress == -1 or (stress in (0, -0.5) and PRIMARY_STRESS in ps):
        return ps.replace(SECONDARY_STRESS, '').replace(PRIMARY_STRESS, SECONDARY_STRESS)
    if stress in (0, 0.5, 1) and all(s not in ps for s in STRESSES):
        if all(v not in ps for v in VOWELS):
            return ps
        return _restress(SECONDARY_STRESS + ps)
    if stress >= 1 and PRIMARY_STRESS not in ps and SECONDARY_STRESS in ps:
        return ps.replace(SECONDARY_STRESS, PRIMARY_STRESS)
    if stress > 1 and all(s not in ps for s in STRESSES):
        if all(v not in ps for v in VOWELS):
            return ps
        return _restress(PRIMARY_STRESS + ps)
    return ps


# ---------------------------------------------------------------------------
# MjToken.kt
# ---------------------------------------------------------------------------
@dataclass
class Token:
    text: str
    tag: str = ''
    whitespace: str = ''
    phonemes: Optional[str] = None
    is_head: bool = True
    stress: Optional[float] = None
    currency: Optional[str] = None
    num_flags: str = ''
    prespace: bool = False
    alias: Optional[str] = None
    rating: Optional[int] = None


@dataclass
class Ctx:
    future_vowel: Optional[bool] = None
    future_to: bool = False


def merge_tokens(tokens, unk=None):
    stresses = {t.stress for t in tokens if t.stress is not None}
    currencies = [t.currency for t in tokens if t.currency is not None]
    ratings = [t.rating for t in tokens if t.rating is not None]
    if unk is None:
        phonemes = None
    else:
        phonemes = ''
        for tk in tokens:
            if tk.prespace and phonemes and not phonemes[-1].isspace() and tk.phonemes:
                phonemes += ' '
            phonemes += unk if tk.phonemes is None else tk.phonemes
    tag = max(tokens, key=lambda tk: sum(1 if c == c.lower() else 2 for c in tk.text)).tag
    return Token(
        text=''.join(tk.text + tk.whitespace for tk in tokens[:-1]) + tokens[-1].text,
        tag=tag,
        whitespace=tokens[-1].whitespace,
        phonemes=phonemes,
        is_head=tokens[0].is_head,
        stress=list(stresses)[0] if len(stresses) == 1 else None,
        currency=max(currencies) if currencies else None,
        num_flags=''.join(sorted({c for tk in tokens for c in tk.num_flags})),
        prespace=tokens[0].prespace,
        rating=min(ratings) if ratings and len(ratings) == len(tokens) else None,
    )


# ---------------------------------------------------------------------------
# MjTokenizer.kt
# ---------------------------------------------------------------------------
LINK_REGEX = re.compile(r'\[([^\]]+)\]\(([^)]*)\)')
# `regex` (not `re`) because \p{...} is not in the standard library, mirroring Java's regex on the Kotlin side.
SUPTOKEN_REGEX = regex.compile(
    r"^['‘’]+|\p{Lu}(?=\p{Lu}\p{Ll})|(?:^-)?(?:\d?[,.]?\d)+|[-_]+|['‘’]{2,}|"
    r"\p{L}*?(?:['‘’]\p{L})*?\p{Ll}(?=\p{Lu})|\p{L}+(?:['‘’]\p{L})*|[^-_\p{L}'‘’\d]|['‘’]+$")


def is_digit(text):
    return bool(re.match(r'^[0-9]+$', text))


@dataclass
class Preprocessed:
    text: str
    tokens: List[str]
    features: Dict[int, object]


class Tokenizer:
    def preprocess(self, text):
        source = text.lstrip()
        out = ''
        tokens = []
        features = {}
        last_end = 0
        for m in LINK_REGEX.finditer(source):
            before = source[last_end:m.start()]
            out += before
            tokens.extend(before.split())
            raw = m.group(2)
            sign = 1 if raw[:1] in ('-', '+') else 0
            if is_digit(raw[sign:]):
                f = int(raw)
            elif raw in ('0.5', '+0.5'):
                f = 0.5
            elif raw == '-0.5':
                f = -0.5
            elif len(raw) > 1 and raw[0] == '/' and raw[-1] == '/':
                f = raw[0] + raw[1:].rstrip('/')
            elif len(raw) > 1 and raw[0] == '#' and raw[-1] == '#':
                f = raw[0] + raw[1:].rstrip('#')
            else:
                f = None
            if f is not None:
                features[len(tokens)] = f
            out += m.group(1)
            tokens.append(m.group(1))
            last_end = m.end()
        if last_end < len(source):
            rest = source[last_end:]
            out += rest
            tokens.extend(rest.split())
        return Preprocessed(out, tokens, features)

    def subtokenize(self, word):
        return SUPTOKEN_REGEX.findall(word)

    def tokenize(self, pre):
        chunks = re.findall(r'(\S+)(\s*)', pre.text)
        out = []
        for i, (text, ws) in enumerate(chunks):
            f = pre.features.get(i)
            out.append(Token(
                text=text, tag='', whitespace=ws,
                phonemes=f if isinstance(f, str) and f.startswith('/') else None,
                is_head=not (isinstance(f, str) and f.startswith('/')),
                stress=f if isinstance(f, (int, float)) else None,
                num_flags=f.lstrip('#') if isinstance(f, str) and f.startswith('#') else '',
            ))
        return out

    def normalize_word(self, word):
        w = word.replace('‘', "'").replace('’', "'")
        w = unicodedata.normalize('NFKC', w)
        return ''.join(self._numeric_if_needed(c) for c in w)

    @staticmethod
    def _numeric_if_needed(c):
        if not c.isdigit():
            return c
        try:
            n = unicodedata.numeric(c)
        except ValueError:
            return c
        return str(int(n)) if n == int(n) else c

    def tag_of(self, text, prev_text, next_text):
        if not text:
            return 'NN'
        if self.is_number_chunk(text):
            return 'CD'
        if text == '$':
            return '$'
        if text == '–':
            return ':'
        if text == '-':
            return 'HYPH'
        if not any(c.isalpha() for c in text):
            return self._punct_tag(text)
        lower = text.lstrip("'‘’").lower()
        next_lower = next_text.lower() if next_text else None
        next_is_word = next_text is not None and (next_text[0].isalnum())
        prev_is_boundary = prev_text is None or not any(c.isalnum() for c in prev_text)
        if text == 'A':
            return 'DT' if next_is_word and (next_text[0].islower() or prev_is_boundary) else 'NNP'
        if text == 'An':
            return 'DT' if next_is_word and (next_text[0].islower() or prev_is_boundary) else 'NNP'
        if lower in ('a', 'an', 'the'):
            return 'DT'
        if text == 'I':
            return 'PRP'
        if lower == 'to':
            return 'TO'
        if lower == 'in':
            return 'IN'
        if lower == 'by':
            return 'ADP'
        if lower == 'am':
            return 'VB' if text == 'am' else 'NNP'
        if lower == 'used':
            return 'VBD' if next_lower == 'to' else 'VBN'
        if len(text) > 1 and text == text.upper() and any(c.isalpha() for c in text):
            return 'NNP'
        if (prev_text.lower() if prev_text else None) not in DETERMINERS and next_lower in VERB_FOLLOWERS:
            return 'VB'
        return 'NN'

    @staticmethod
    def _punct_tag(text):
        if all(c == '.' for c in text):
            return '.'
        if all(c == ',' for c in text):
            return ','
        if all(c == ':' for c in text):
            return ':'
        if all(c == ';' for c in text):
            return ':'
        if all(c == '#' for c in text):
            return '#'
        if all(c == '$' for c in text):
            return '$'
        if text[0] in '([{':
            return '-LRB-'
        if text[0] in ')]}':
            return '-RRB-'
        if text[0] in '“`':
            return '``'
        if text == '"':
            return '""'
        if text[0] in '”\'':
            return "''"
        return 'NFP'

    @staticmethod
    def is_number_like(text):
        t = text
        if t[:1] in ('-', '+'):
            t = t[1:]
        if not t:
            return False
        digits = 0
        for i, c in enumerate(t):
            if c.isdigit():
                digits += 1
            elif c in ',.:/':
                if i == 0 or i == len(t) - 1 or not t[i - 1].isdigit() or not t[i + 1].isdigit():
                    return False
            else:
                return False
        return digits > 0

    @classmethod
    def is_number_chunk(cls, text):
        t = text.lstrip('$£€').rstrip('.,;:!?…"”–')
        return bool(t) and cls.is_number_like(t)

    @staticmethod
    def is_abbreviation_chunk(text):
        if not text.endswith('.'):
            return False
        core = text[:-1]
        if not core or not all(c.isalpha() or c == '.' for c in core):
            return False
        return '.' in core or (len(core) <= 3 and core[0].isupper()) or core.lower() in ABBREVIATIONS


ABBREVIATIONS = {'etc', 'approx', 'fig', 'dept', 'est', 'inc', 'ltd', 'prof', 'rev', 'hon', 'no', 'vol', 'cf',
                 'al', 'ed', 'eds', 'trans', 'ch', 'sec', 'pp', 'pt', 'sq', 'ave', 'blvd', 'rd', 'mt', 'ft'}
DETERMINERS = {'the', 'a', 'an', 'his', 'her', 'their', 'our', 'your', 'my', 'its', 'this', 'that', 'these',
               'those', 'no', 'some', 'any', 'every', 'each', 'another'}
VERB_FOLLOWERS = {'the', 'a', 'an', 'his', 'her', 'their', 'our', 'your', 'my', 'it', 'them', 'him', 'us', 'me',
                  'you', 'in', 'on', 'at', 'with', 'by', 'for', 'from', 'of', 'to', 'that', 'this', 'not', 'as',
                  'is', 'was', 'were', 'are', 'has', 'had', 'will', 'would', 'could', 'should', 'can', 'may',
                  'might', 'must', 'do', 'does', 'did'}


# ---------------------------------------------------------------------------
# MisakiLexicon.kt
# ---------------------------------------------------------------------------
class ByTag(dict):
    """Marker for a POS-dependent lexicon value."""


class Lexicon:
    CURRENCIES = {'$': ('dollar', 'cent'), '£': ('pound', 'pence'), '€': ('euro', 'cent')}
    ADD_SYMBOLS = {'.': 'dot', '/': 'slash'}
    SYMBOLS = {'%': 'percent', '&': 'and', '+': 'plus', '@': 'at'}
    AM_WORDS = {'am', 'Am', 'AM'}
    AN_WORDS = {'an', 'An', 'AN'}
    BY_WORDS = {'by', 'By', 'BY'}
    USED_WORDS = {'used', 'Used', 'USED'}
    VERSUS = re.compile(r'(?i)vs\.?$')

    def __init__(self, golds, silvers, paradee):
        self.golds = self.grow_dictionary(golds)
        self.silvers = self.grow_dictionary(silvers)
        self.paradee = self.grow_dictionary(paradee)

    def _has(self, word):
        return word in self.golds or word in self.silvers or word in self.paradee

    @staticmethod
    def _lookup_value(d, word):
        v = d.get(word)
        if v is None or (isinstance(v, str) and v == ''):
            return None
        return v

    @staticmethod
    def default_ps(v):
        if v is None:
            return None
        if isinstance(v, ByTag):
            return v.get('DEFAULT')
        return v

    def get_nnp(self, word):
        ps = []
        for c in word:
            if not c.isalpha():
                continue
            v = self._lookup_value(self.golds, c.upper())
            if v is None:
                return None, None
            ps.append(self.default_ps(v))
            if ps[-1] is None:
                return None, None
        if not ps:
            return None, None
        ps = apply_stress(''.join(ps), 0)
        if SECONDARY_STRESS in ps:
            head, tail = ps.rsplit(SECONDARY_STRESS, 1)
            ps = head + PRIMARY_STRESS + tail
        return ps, 3

    def get_special_case(self, word, tag, stress, ctx):
        def look(w, t, s):
            return self.lookup(w, t, s, ctx)

        if tag == 'ADD' and word in self.ADD_SYMBOLS:
            return look(self.ADD_SYMBOLS[word], None, -0.5)
        elif word in self.SYMBOLS:
            return look(self.SYMBOLS[word], None, None)
        elif '.' in word.strip('.') and word.replace('.', '').isalpha() and len(max(word.split('.'), key=len)) < 3:
            return self.get_nnp(word)
        elif word in ('a', 'A'):
            return ('ɐ' if tag == 'DT' else 'ˈA'), 4
        elif word in self.AM_WORDS:
            if tag.startswith('NN'):
                return self.get_nnp(word)
            elif ctx is None or ctx.future_vowel is None or word != 'am' or (stress and stress > 0):
                return self.default_ps(self.golds.get('am')), 4
            return 'ɐm', 4
        elif word in self.AN_WORDS:
            return self.get_nnp(word) if word == 'AN' and tag.startswith('NN') else ('ɐn', 4)
        elif word == 'I' and tag == 'PRP':
            return SECONDARY_STRESS + 'I', 4
        elif word in self.BY_WORDS and self.get_parent_tag(tag) == 'ADV':
            return 'bˈI', 4
        elif word in ('to', 'To') or (word == 'TO' and tag in ('TO', 'IN')):
            fv = None if ctx is None else ctx.future_vowel
            if fv is None:
                return self.default_ps(self.golds.get('to')), 4
            return ('tə' if fv is False else 'tʊ'), 4
        elif word in ('in', 'In') or (word == 'IN' and tag != 'NNP'):
            s = PRIMARY_STRESS if (ctx is None or ctx.future_vowel is None or tag != 'IN') else ''
            return s + 'ɪn', 4
        elif word in ('the', 'The') or (word == 'THE' and tag == 'DT'):
            return ('ði' if (ctx is not None and ctx.future_vowel is True) else 'ðə'), 4
        elif tag == 'IN' and self.VERSUS.match(word):
            return look('versus', None, None)
        elif word in self.USED_WORDS:
            used = self.golds.get('used')
            if (tag in ('VBD', 'JJ')) and ctx is not None and ctx.future_to:
                return (used.get('VBD') if isinstance(used, ByTag) else None), 4
            return (used.get('DEFAULT') if isinstance(used, ByTag) else self.default_ps(used)), 4
        return None, None

    @staticmethod
    def get_parent_tag(tag):
        if tag is None:
            return tag
        if tag.startswith('VB'):
            return 'VERB'
        if tag.startswith('NN'):
            return 'NOUN'
        if tag.startswith('ADV') or tag.startswith('RB'):
            return 'ADV'
        if tag.startswith('ADJ') or tag.startswith('JJ'):
            return 'ADJ'
        return tag

    @staticmethod
    def grow_dictionary(d):
        e = {}
        for k, v in d.items():
            if len(k) < 2:
                continue
            if k == k.lower():
                if k != k.capitalize():
                    e[k.capitalize()] = v
            elif k == k.lower().capitalize():
                e[k.lower()] = v
        return {**e, **d}

    def is_known(self, word, tag):
        if not word:
            return False
        if self._has(word) or word in self.SYMBOLS:
            return True
        if not word.isalpha() or not all(ord(c) in LEXICON_ORDS for c in word):
            return False
        if len(word) == 1:
            return True
        if word == word.upper() and word.lower() in self.golds:
            return True
        return word[1:] == word[1:].upper()

    def lookup(self, word, tag, stress, ctx):
        is_nnp = None
        if word == word.upper() and word not in self.golds:
            word = word.lower()
            is_nnp = tag == 'NNP'
        ps = self._lookup_value(self.golds, word)
        rating = 4
        if ps is None and not is_nnp:
            ps = self._lookup_value(self.silvers, word)
            rating = 3
        if ps is None and not is_nnp:
            ps = self._lookup_value(self.paradee, word)
            rating = 2
        if isinstance(ps, ByTag):
            if ctx is not None and ctx.future_vowel is None and 'None' in ps:
                tag = 'None'
            elif tag not in ps:
                tag = self.get_parent_tag(tag)
            ps = ps.get(tag, ps['DEFAULT'])
        if ps is None or (is_nnp and PRIMARY_STRESS not in ps):
            ps, rating = self.get_nnp(word)
            if ps is not None:
                return ps, rating
        return (apply_stress(ps, stress) if ps is not None else None), rating

    def _s(self, stem):
        if not stem:
            return None
        if stem[-1] in 'ptkfθ':
            return stem + 's'
        if stem[-1] in 'szʃʒʧʤ':
            return stem + 'ᵻz'
        return stem + 'z'

    def stem_s(self, word, tag, stress, ctx):
        if len(word) < 3 or not word.endswith('s'):
            return None, None
        if not word.endswith('ss') and self.is_known(word[:-1], tag):
            stem = word[:-1]
        elif (word.endswith("'s") or (len(word) > 4 and word.endswith('es') and not word.endswith('ies'))) and self.is_known(word[:-2], tag):
            stem = word[:-2]
        elif len(word) > 4 and word.endswith('ies') and self.is_known(word[:-3] + 'y', tag):
            stem = word[:-3] + 'y'
        else:
            return None, None
        stem, rating = self.lookup(stem, tag, stress, ctx)
        return self._s(stem), rating

    def _ed(self, stem):
        if not stem:
            return None
        if stem[-1] in 'pkfθʃsʧ':
            return stem + 't'
        if stem[-1] == 'd':
            return stem + 'ᵻd'
        if stem[-1] != 't':
            return stem + 'd'
        if len(stem) < 2:
            return stem + 'ɪd'
        if stem[-2] in US_TAUS:
            return stem[:-1] + 'ɾᵻd'
        return stem + 'ᵻd'

    def stem_ed(self, word, tag, stress, ctx):
        if len(word) < 4 or not word.endswith('d'):
            return None, None
        if not word.endswith('dd') and self.is_known(word[:-1], tag):
            stem = word[:-1]
        elif len(word) > 4 and word.endswith('ed') and not word.endswith('eed') and self.is_known(word[:-2], tag):
            stem = word[:-2]
        else:
            return None, None
        stem, rating = self.lookup(stem, tag, stress, ctx)
        return self._ed(stem), rating

    def _ing(self, stem):
        if not stem:
            return None
        if len(stem) > 1 and stem[-1] == 't' and stem[-2] in US_TAUS:
            return stem[:-1] + 'ɾɪŋ'
        return stem + 'ɪŋ'

    def stem_ing(self, word, tag, stress, ctx):
        if len(word) < 5 or not word.endswith('ing'):
            return None, None
        repeated = bool(re.search(r'([bcdgklmnprstvxz])\1ing$', word)) or word.endswith('cking')
        if len(word) > 5 and self.is_known(word[:-3], tag):
            stem = word[:-3]
        elif self.is_known(word[:-3] + 'e', tag):
            stem = word[:-3] + 'e'
        elif len(word) > 5 and repeated and self.is_known(word[:-4], tag):
            stem = word[:-4]
        else:
            return None, None
        stem, rating = self.lookup(stem, tag, stress, ctx)
        return self._ing(stem), rating

    def get_word(self, word, tag, stress, ctx):
        ps, rating = self.get_special_case(word, tag or '', stress, ctx)
        if ps is not None:
            return ps, rating
        wl = word.lower()
        if (len(word) > 1 and word.replace("'", '').isalpha() and word != wl
                and (tag != 'NNP' or len(word) > 7) and not self._has(word)
                and (word == word.upper() or word[1:] == word[1:].lower())
                and (self._has(wl) or any(fn(wl, tag, stress, ctx)[0] for fn in (self.stem_s, self.stem_ed, self.stem_ing)))):
            word = wl
        if self.is_known(word, tag):
            return self.lookup(word, tag, stress, ctx)
        elif word.endswith("s'") and self.is_known(word[:-2] + "'s", tag):
            return self.lookup(word[:-2] + "'s", tag, stress, ctx)
        elif word.endswith("'") and self.is_known(word[:-1], tag):
            return self.lookup(word[:-1], tag, stress, ctx)
        ps, rating = self.stem_s(word, tag, stress, ctx)
        if ps is not None:
            return ps, rating
        ps, rating = self.stem_ed(word, tag, stress, ctx)
        if ps is not None:
            return ps, rating
        ps, rating = self.stem_ing(word, tag, 0.5 if stress is None else stress, ctx)
        if ps is not None:
            return ps, rating
        return None, None

    @staticmethod
    def is_currency(word):
        if '.' not in word:
            return True
        if word.count('.') > 1:
            return False
        cents = word.split('.')[1]
        return len(cents) < 3 or set(cents) == {'0'}


# ---------------------------------------------------------------------------
# Numbers.kt (NumToWords + NumberExpander)
# ---------------------------------------------------------------------------
LOW = ['zero', 'one', 'two', 'three', 'four', 'five', 'six', 'seven', 'eight', 'nine', 'ten',
       'eleven', 'twelve', 'thirteen', 'fourteen', 'fifteen', 'sixteen', 'seventeen', 'eighteen', 'nineteen', 'twenty']
TENS = [(90, 'ninety'), (80, 'eighty'), (70, 'seventy'), (60, 'sixty'), (50, 'fifty'), (40, 'forty'),
        (30, 'thirty'), (20, 'twenty')]
SCALES = [(10 ** 18, 'quintillion'), (10 ** 15, 'quadrillion'), (10 ** 12, 'trillion'),
          (10 ** 9, 'billion'), (10 ** 6, 'million'), (1000, 'thousand')]
ORDS = {'one': 'first', 'two': 'second', 'three': 'third', 'four': 'fourth', 'five': 'fifth', 'six': 'sixth',
        'seven': 'seventh', 'eight': 'eighth', 'nine': 'ninth', 'ten': 'tenth', 'eleven': 'eleventh', 'twelve': 'twelfth'}


class NumToWords:
    @staticmethod
    def _cards():
        cards = list(SCALES)
        cards.append((100, 'hundred'))
        cards += TENS
        for n in range(20, 0, -1):
            cards.append((n, LOW[n]))
        cards.append((0, 'zero'))
        return cards

    @classmethod
    def _splitnum(cls, value):
        for card, text in cls._cards():
            if card > value:
                continue
            out = []
            if value == 0:
                div, mod = 1, 0
            else:
                div, mod = divmod(value, card)
            if div == 1:
                out.append(('one', 1))
            else:
                out.append(cls._splitnum(div))
            out.append((text, card))
            if mod:
                out.append(cls._splitnum(mod))
            return out
        return [('zero', 0)]

    @staticmethod
    def _merge(l, r):
        ltext, lnum = l
        rtext, rnum = r
        if lnum == 1 and rnum < 100:
            return rtext, rnum
        if 100 > lnum > rnum:
            return f'{ltext}-{rtext}', lnum + rnum
        if lnum >= 100 > rnum:
            return f'{ltext} and {rtext}', lnum + rnum
        if rnum > lnum:
            return f'{ltext} {rtext}', lnum * rnum
        return f'{ltext}, {rtext}', lnum + rnum

    @classmethod
    def _clean(cls, nodes):
        val = nodes
        while len(val) != 1:
            out = []
            left, right = val[0], val[1] if len(val) > 1 else None
            if isinstance(left, tuple) and isinstance(right, tuple):
                out.append(cls._merge(left, right))
                if val[2:]:
                    out.append(val[2:])
            else:
                for elem in val:
                    if isinstance(elem, list):
                        out.append(elem[0] if len(elem) == 1 else cls._clean(elem))
                    else:
                        out.append(elem)
            val = out
        return val[0]

    @classmethod
    def cardinal(cls, value):
        if value < 0:
            return 'minus ' + cls.cardinal(-value)
        if value >= 10 ** 18:
            return str(value)
        return cls._clean(cls._splitnum(value))[0]

    @classmethod
    def cardinal_float(cls, value):
        pre = int(value)
        s = repr(value)
        if 'e' in s or 'E' in s:
            s = f'{value:.17f}'.rstrip('0')
        dec = s.split('.')[1] if '.' in s else ''
        precision = len(dec)
        post = abs(value - pre) * 10 ** precision
        post = int(round(post)) if abs(round(post) - post) < 0.01 else int(math.floor(post))
        post_str = str(post).rjust(precision, '0') if precision else ''
        out = [cls.cardinal(pre)]
        if precision:
            out.append('point')
        out += [cls.cardinal(int(c)) for c in post_str]
        return ' '.join(out)

    @classmethod
    def ordinal(cls, value):
        words = cls.cardinal(value).split(' ')
        last_words = words[-1].split('-')
        last = last_words[-1].lower()
        if last in ORDS:
            last = ORDS[last]
        elif last.endswith('y'):
            last = last[:-1] + 'ieth'
        else:
            last += 'th'
        last_words[-1] = last
        words[-1] = '-'.join(last_words)
        return ' '.join(words)

    @classmethod
    def year(cls, value):
        v = abs(value)
        high, low = divmod(v, 100)
        if high == 0 or (high % 10 == 0 and low < 10) or high >= 100:
            return cls.cardinal(v)
        high_text = cls.cardinal(high)
        if low == 0:
            low_text = 'hundred'
        elif low < 10:
            low_text = 'oh-' + cls.cardinal(low)
        else:
            low_text = cls.cardinal(low)
        return f'{high_text} {low_text}'


class NumberExpander:
    def __init__(self, lexicon):
        self.lexicon = lexicon

    def _lookup(self, w, stress=None):
        return self.lexicon.lookup(w, None, stress, None)

    def is_number(self, word, is_head):
        if not any(c.isdigit() for c in word):
            return False
        w = word
        for s in ('ing', "'d", 'ed', "'s", 'st', 'nd', 'rd', 'th', 's'):
            if w.endswith(s):
                w = w[:-len(s)]
                break
        return all(c.isdigit() or c in ',.' or (is_head and i == 0 and c == '-') for i, c in enumerate(w))

    def expand(self, word, currency, is_head, num_flags):
        m = re.search(r"[a-z']+$", word)
        suffix = m.group() if m else None
        if suffix:
            word = word[:-len(suffix)]
        result = []

        def extend(num, first=True, escape=False):
            text = num if escape else NumToWords.cardinal(int(num))
            splits = [w for w in re.split(r'[^a-z]+', text) if w]
            for i, w in enumerate(splits):
                if w != 'and' or '&' in num_flags:
                    if first and i == 0 and len(splits) > 1 and w == 'one' and 'a' in num_flags:
                        result.append(('ə', 4))
                    else:
                        ps, r = self._lookup(w, -2 if w == 'point' else None)
                        result.append((ps or '', r or 4))
                elif w == 'and' and 'n' in num_flags and result:
                    result[-1] = (result[-1][0] + 'ən', result[-1][1])

        if word.startswith('-'):
            ps, r = self._lookup('minus')
            result.append((ps or '', r or 4))
            word = word[1:]
        ordinal = suffix is not None and suffix.lower() in ('st', 'nd', 'rd', 'th')
        if word.isdigit() and ordinal:
            extend(NumToWords.ordinal(int(word)), escape=True)
        elif not result and len(word) == 4 and currency not in Lexicon.CURRENCIES and word.isdigit():
            extend(NumToWords.year(int(word)), escape=True)
        elif not is_head and '.' not in word:
            num = word.replace(',', '')
            if num[0] == '0' or len(num) > 3:
                for n in num:
                    extend(n, first=False)
            elif len(num) == 3 and not num.endswith('00'):
                extend(num[0])
                if num[1] == '0':
                    ps, r = self._lookup('O', -2)
                    result.append((ps or '', r or 4))
                    extend(num[2], first=False)
                else:
                    extend(num[1:], first=False)
            else:
                extend(num)
        elif word.count('.') > 1 or not is_head:
            first = True
            for num in word.replace(',', '').split('.'):
                if not num:
                    pass
                elif num[0] == '0' or (len(num) != 2 and any(n != '0' for n in num[1:])):
                    for n in num:
                        extend(n, first=False)
                else:
                    extend(num, first=first)
                first = False
        elif currency in Lexicon.CURRENCIES and Lexicon.is_currency(word):
            units = Lexicon.CURRENCIES[currency]
            pairs = [(int(num) if num else 0, unit) for num, unit in zip(word.replace(',', '').split('.'), units)]
            if len(pairs) > 1:
                if pairs[1][0] == 0:
                    pairs = pairs[:1]
                elif pairs[0][0] == 0:
                    pairs = pairs[1:]
            for i, (num, unit) in enumerate(pairs):
                if i > 0:
                    ps, r = self._lookup('and')
                    result.append((ps or '', r or 4))
                extend(str(num), first=(i == 0))
                if abs(num) != 1 and unit != 'pence':
                    ps, r = self.lexicon.stem_s(unit + 's', None, None, None)
                else:
                    ps, r = self._lookup(unit)
                result.append((ps or '', r or 4))
        else:
            if word.isdigit():
                word = NumToWords.cardinal(int(word))
            elif '.' not in word:
                word = NumToWords.ordinal(int(word.replace(',', ''))) if ordinal else NumToWords.cardinal(int(word.replace(',', '')))
            else:
                w = word.replace(',', '')
                if w[0] == '.':
                    word = 'point ' + ' '.join(NumToWords.cardinal(int(n)) for n in w[1:])
                else:
                    word = NumToWords.cardinal_float(float(w))
            extend(word, escape=True)
        if not result:
            return None, None
        ps = ' '.join(p for p, _ in result)
        rating = min(r for _, r in result)
        if suffix in ('s', "'s"):
            return self.lexicon.stem_s(ps, None, None, None)[0], rating
        if suffix in ('ed', "'d"):
            return self.lexicon.stem_ed(ps, None, None, None)[0], rating
        if suffix == 'ing':
            return self.lexicon.stem_ing(ps, None, None, None)[0], rating
        return ps, rating

    def append_currency(self, ps, currency):
        if currency not in Lexicon.CURRENCIES:
            return ps
        unit = Lexicon.CURRENCIES[currency][0]
        currency_ps = self.lexicon.stem_s(unit + 's', None, None, None)[0]
        if currency_ps is None:
            return ps
        return f'{ps} {currency_ps}'


# ---------------------------------------------------------------------------
# OovG2P.kt
# ---------------------------------------------------------------------------
class OovModel:
    MAX_WORD = 60

    def __init__(self, ins, outs, onnx_path):
        self.ins, self.outs = ins, outs
        self.index = {c: i for i, c in enumerate(ins)}
        self.unk = self.index['<unk>']
        self.s1, self.s2 = self.index['<s1>'], self.index['<s2>']
        so = ort.SessionOptions()
        so.intra_op_num_threads = 1
        self.session = ort.InferenceSession(onnx_path, so, providers=['CPUExecutionProvider'])

    def _model(self, items, language='en-us'):
        """items: (word, letter before, letter after)."""
        if not items:
            return []
        lang_token = self.index.get(f'<{language}>', self.index['<en-us>'])
        rows = []
        for w, before, after in items:
            chars = [self.index.get(c, self.unk) for c in w.lower()[:self.MAX_WORD]]
            rows.append([lang_token, self.index.get(before, self.unk), self.s1] + chars
                        + [self.s2, self.index.get(after, self.unk)])
        t = max(len(r) for r in rows)
        chars = np.zeros((len(rows), t), dtype=np.int64)
        pad = np.ones((len(rows), t), dtype=bool)
        for i, r in enumerate(rows):
            chars[i, :len(r)] = r
            pad[i, :len(r)] = False
        best = self.session.run(None, {'chars': chars, 'pad': pad})[0]
        res = []
        for i, row in enumerate(rows):
            out, prev = [], 0
            for k in best[i][:3 * len(row)]:
                k = int(k)
                if k != prev and k != 0:
                    out.append(self.outs[k])
                prev = k
            res.append(''.join(out))
        return res

    @staticmethod
    def _is_edge(c):
        return c.isspace() or (not c.isalnum() and c != "'")

    def phonemize(self, word, language='en-us', before='#', after='#'):
        out = []
        for piece in word.split():
            start, end = 0, len(piece)
            while start < end and self._is_edge(piece[start]):
                start += 1
            while end > start and self._is_edge(piece[end - 1]):
                end -= 1
            core = piece[start:end]
            if not any(c.isalnum() for c in core):
                continue
            said = (self._model([(core, before, after)], language) or [''])[0]
            out.append(piece[:start] + said + piece[end:])
        return ' '.join(out) if out else None

    def phonemize_batch(self, items, language='en-us'):
        return self._model(items, language)


# ---------------------------------------------------------------------------
# EnglishG2P.kt
# ---------------------------------------------------------------------------
class WordUnit:
    __slots__ = ('tk', 'tks')

    def __init__(self, tk=None, tks=None):
        self.tk, self.tks = tk, tks


class EnglishG2P:
    def __init__(self, lexicon, tokenizer, oov, unk='', version=None):
        self.lexicon, self.tokenizer, self.oov = lexicon, tokenizer, oov
        self.unk, self.version = unk, version
        self.numbers = NumberExpander(lexicon)

    def phonemize(self, text):
        return ''.join((tk.phonemes if tk.phonemes is not None else self.unk) + tk.whitespace
                       for tk in self.phonemize_tokens(text))

    def phonemize_tokens(self, text):
        pre = self.tokenizer.preprocess(text)
        units = self.retokenize(self.tokenizer.tokenize(pre))
        ctx = Ctx()
        for i in range(len(units) - 1, -1, -1):
            unit = units[i]
            if unit.tk is not None:
                tk = unit.tk
                if tk.phonemes is None:
                    ps, rating = self.lexicon_call(tk, ctx)
                    tk = replace(tk, phonemes=ps, rating=rating)
                if tk.phonemes is None and self.oov is not None:
                    tk = replace(tk, phonemes=self._fallback_text(tk.text), rating=2)
                units[i] = WordUnit(tk=tk)
                ctx = self.token_context(ctx, tk.phonemes, tk)
            else:
                ctx = self._resolve_group(unit.tks, ctx)
        tokens = [u.tk if u.tk is not None else merge_tokens(u.tks, self.unk) for u in units]
        if self.version != '2.0':
            tokens = [replace(tk, phonemes=tk.phonemes.replace('ɾ', 'T').replace('ʔ', 't')) if tk.phonemes else tk
                      for tk in tokens]
        return tokens

    @staticmethod
    def token_context(ctx, ps, token):
        vowel = ctx.future_vowel
        if ps:
            for c in ps:
                if c in VOWELS or c in CONSONANTS or c in NON_QUOTE_PUNCTS:
                    vowel = None if c in NON_QUOTE_PUNCTS else (c in VOWELS)
                    break
        future_to = token.text in ('to', 'To') or (token.text == 'TO' and token.tag in ('TO', 'IN'))
        return Ctx(future_vowel=vowel, future_to=future_to)

    def lexicon_call(self, tk, ctx):
        word = (tk.alias if tk.alias is not None else tk.text).replace('‘', "'").replace('’', "'")
        word = self.tokenizer.normalize_word(word)
        stress = None if word == word.lower() else CAP_STRESSES[1 if word == word.upper() else 0]
        ps, rating = self.lexicon.get_word(word, tk.tag, stress, ctx)
        if ps is not None:
            return self.numbers.append_currency(ps, tk.currency), rating
        if self.numbers.is_number(word, tk.is_head):
            ps, rating = self.numbers.expand(word, tk.currency, tk.is_head, tk.num_flags)
            if ps is None:
                return None, rating
            return apply_stress(ps, tk.stress), rating
        if not all(ord(c) in LEXICON_ORDS for c in word):
            return None, None
        return None, None

    def _resolve_group(self, w, ctx):
        left, right = 0, len(w)
        should_fallback = False
        while left < right:
            rng = w[left:right]
            tk = None if any(x.alias is not None or x.phonemes is not None for x in rng) else merge_tokens(rng)
            ps, rating = (None, None) if tk is None else self.lexicon_call(tk, ctx)
            if ps is not None:
                w[left] = replace(w[left], phonemes=ps, rating=rating)
                for x in range(left + 1, right):
                    w[x] = replace(w[x], phonemes='', rating=rating)
                ctx = self.token_context(ctx, ps, tk)
                right = left
                left = 0
            elif left + 1 < right:
                left += 1
            else:
                right -= 1
                t = w[right]
                if t.phonemes is None:
                    if all(c in SUBTOKEN_JUNKS for c in t.text):
                        w[right] = replace(t, phonemes='', rating=3)
                    elif self.oov is not None:
                        should_fallback = True
                        break
                left = 0
        if should_fallback:
            tk = merge_tokens(w)
            ps = self._fallback_text(tk.text)
            w[0] = replace(w[0], phonemes=ps, rating=2)
            for j in range(1, len(w)):
                w[j] = replace(w[j], phonemes='', rating=2)
        else:
            self.resolve_tokens(w)
        return ctx

    def resolve_tokens(self, tokens):
        text = ''.join(tk.text + tk.whitespace for tk in tokens[:-1]) + tokens[-1].text
        prespace = (' ' in text or '/' in text or
                    len({0 if c.isalpha() else (1 if is_digit(c) else 2) for c in text if c not in SUBTOKEN_JUNKS}) > 1)
        for i, tk in enumerate(tokens):
            if tk.phonemes is None:
                if i == len(tokens) - 1 and tk.text in NON_QUOTE_PUNCTS:
                    tokens[i] = replace(tk, phonemes=tk.text, rating=3)
                elif all(c in SUBTOKEN_JUNKS for c in tk.text):
                    tokens[i] = replace(tk, phonemes='', rating=3)
            elif i > 0:
                tokens[i] = replace(tk, prespace=prespace)
        if prespace:
            return
        indices = [(PRIMARY_STRESS in tk.phonemes, stress_weight(tk.phonemes), i)
                   for i, tk in enumerate(tokens) if tk.phonemes]
        if len(indices) == 2 and len(tokens[indices[0][2]].text) == 1:
            i = indices[1][2]
            tokens[i] = replace(tokens[i], phonemes=apply_stress(tokens[i].phonemes, -0.5))
            return
        if len(indices) < 2 or sum(b for b, _, _ in indices) <= (len(indices) + 1) // 2:
            return
        for _, _, i in sorted(indices)[:len(indices) // 2]:
            tokens[i] = replace(tokens[i], phonemes=apply_stress(tokens[i].phonemes, -0.5))

    def retokenize(self, tokens):
        words = []
        currency = None
        for i, token in enumerate(tokens):
            if token.alias is None and token.phonemes is None:
                subs = self.tokenizer.subtokenize(token.text) or [token.text]
                tks = [replace(token, text=t, whitespace='', is_head=True, prespace=False) for t in subs]
            else:
                tks = [token]
            tks[-1] = replace(tks[-1], whitespace=token.whitespace)
            chunk_tag = self.tokenizer.tag_of(token.text,
                                              tokens[i - 1].text if i > 0 else None,
                                              tokens[i + 1].text if i + 1 < len(tokens) else None)
            for j in range(len(tks)):
                tk = tks[j]
                prev_text = tks[j - 1].text if j > 0 else (tokens[i - 1].text if i > 0 else None)
                next_text = tks[j + 1].text if j + 1 < len(tks) else (tokens[i + 1].text if i + 1 < len(tokens) else None)
                tk = replace(tk, tag=self._tag_for(tk.text, chunk_tag, token.text, prev_text, next_text))
                if tk.alias is not None or tk.phonemes is not None:
                    pass
                elif tk.tag == '$' and tk.text in Lexicon.CURRENCIES:
                    currency = tk.text
                    tk = replace(tk, phonemes='', rating=4)
                elif tk.tag == ':' and tk.text in ('-', '–'):
                    tk = replace(tk, phonemes='—', rating=3)
                elif tk.tag in PUNCT_TAGS and not all(97 <= ord(c.lower()) <= 122 for c in tk.text):
                    tk = replace(tk, phonemes=self._punct_phonemes(tk), rating=4)
                elif currency is not None:
                    if tk.tag != 'CD':
                        currency = None
                    elif j + 1 == len(tks) and (i + 1 == len(tokens) or tokens[i + 1].tag != 'CD'):
                        tk = replace(tk, currency=currency)
                elif 0 < j < len(tks) - 1 and tk.text == '2' and (tks[j - 1].text[-1] + tks[j + 1].text[0]).isalpha():
                    tk = replace(tk, alias='to')
                tks[j] = tk
                if tk.alias is not None or tk.phonemes is not None:
                    words.append(WordUnit(tk=tk))
                elif words and words[-1].tks is not None and not words[-1].tks[-1].whitespace:
                    words[-1].tks.append(replace(tk, is_head=False))
                else:
                    words.append(WordUnit(tks=[tk]) if not tk.whitespace else WordUnit(tk=tk))
        return [WordUnit(tk=w.tks[0]) if w.tks is not None and len(w.tks) == 1 else w for w in words]

    def _tag_for(self, text, chunk_tag, chunk_text, prev_text, next_text):
        if text in Lexicon.CURRENCIES:
            return '$'
        is_punct = not any(c.isalnum() for c in text)
        if is_punct:
            if prev_text is not None and next_text is not None and \
                    any(c.isdigit() for c in prev_text) and any(c.isdigit() for c in next_text):
                return 'CD'
            if text == '.' and self.tokenizer.is_abbreviation_chunk(chunk_text):
                return chunk_tag
        tag = self.tokenizer.tag_of(text, prev_text, next_text)
        if tag == 'NNP' and len(text) > 1 and text == text.upper() and self.lexicon.is_known(text.lower(), None):
            return 'NN'
        return tag

    @staticmethod
    def _punct_phonemes(tk):
        if tk.tag == '-LRB-':
            return '('
        if tk.tag == '-RRB-':
            return ')'
        if tk.tag == '``':
            return '“'
        if tk.tag in ('""', "''"):
            return '”'
        return ''.join(c for c in tk.text if c in PUNCTS)

    def _fallback_text(self, text):
        if self.oov is None:
            return None
        out = []
        for piece in re.split(r'\s+', text):
            if not piece:
                continue
            start, end = 0, len(piece)
            while start < end and _is_edge(piece[start]):
                start += 1
            while end > start and _is_edge(piece[end - 1]):
                end -= 1
            core = piece[start:end]
            if not any(c.isalnum() for c in core):
                continue
            said = []
            for part in re.findall(r'\d+|\D+', core):
                if part.isdigit():
                    ps, _ = self.numbers.expand(part, None, True, '')
                    if ps:
                        said.append(ps)
                else:
                    cleaned = part.strip("-.,/:'")
                    if any(c.isalnum() for c in cleaned):
                        p = self.oov.phonemize(cleaned)
                        if p:
                            said.append(p)
            out.append(piece[:start] + ' '.join(said) + piece[end:])
        return ' '.join(out) if out else None


def _is_edge(c):
    return c.isspace() or (not c.isalnum() and c != "'")


# ---------------------------------------------------------------------------
# Asset loading (G2PAssets.kt)
# ---------------------------------------------------------------------------
def decode_value(raw):
    if raw == '~':
        return None
    if raw.startswith('!'):
        out = ByTag()
        for entry in raw[1:].split('|'):
            tag, _, ps = entry.partition('=')
            out[tag] = ps if ps else None
        return out
    return raw


def load_lexicon(lexicon_path):
    gold, silver, paradee = {}, {}, {}
    with open(lexicon_path, encoding='utf-8') as f:
        for line in f:
            line = line.rstrip('\n')
            if not line:
                continue
            tier, word, raw = line.split('\t', 2)
            value = decode_value(raw)
            {'g': gold, 's': silver, 'p': paradee}[tier][word] = value
    return Lexicon(gold, silver, paradee)


def load_oov_vocab(oov_json_path):
    with open(oov_json_path, encoding='utf-8') as f:
        d = json.load(f)
    return d['in'], d['out']


def make_g2p(assets_dir, onnx_path=None, with_oov=True):
    lexicon = load_lexicon(f'{assets_dir}/lexicon.tsv')
    oov = None
    if with_oov:
        ins, outs = load_oov_vocab(f'{assets_dir}/oov.json')
        oov = OovModel(ins, outs, onnx_path or f'{assets_dir}/g2p.onnx')
    return EnglishG2P(lexicon, Tokenizer(), oov)


# ---------------------------------------------------------------------------
# ParadeeG2P.kt (multilingual: Hindi, French, Spanish)
# ---------------------------------------------------------------------------
PERCENT_WORDS = {'hi': 'प्रतिशत', 'fr': 'pour cent', 'es': 'por ciento'}
DEVANAGARI_DIGITS = str.maketrans('०१२३४५६७८९', '0123456789')
MULTI_ZERO_WIDTH = '\u200b\u200c\u200d\ufeff'


class MultiLexicon:
    def __init__(self, words, context, numbers):
        self.words, self.context, self.numbers = words, context, numbers


def _is_edge_multi(c):
    """Paradee's _is_edge: Unicode category P/S/Z, or a zero-width character."""
    return unicodedata.category(c)[0] in 'PSZ' or c in MULTI_ZERO_WIDTH


class ParadeeG2P:
    """Mirror of ParadeeG2P.kt (a port of paradee/g2p.py for hi/fr/es)."""

    def __init__(self, oov, lexicons):
        self.oov, self.lexicons = oov, lexicons

    def phonemize(self, text, language):
        lang = language
        t = text.translate(DEVANAGARI_DIGITS)
        t = t.replace('«', '“').replace('»', '”')
        t = re.sub(f'[{MULTI_ZERO_WIDTH}]', '', t)
        t = re.sub(r'([।॥])(?=\S)', r'\1 ', t)
        if lang == 'fr':
            t = re.sub(r'(?<=\d)[\u00a0\u202f ](?=\d{3}\b)', '', t)
        t = re.sub(r'(\d)\s?%', lambda m: m.group(1) + ' ' + PERCENT_WORDS.get(lang, 'percent'), t)

        raw_pieces = t.split()
        pieces = [self._piece(r) for r in raw_pieces]
        contexts = self._contexts(pieces)

        plans, jobs = [], []
        for raw, piece, ctx in zip(raw_pieces, pieces, contexts):
            core = piece[0]
            if core is None:
                plans.append((raw, None, ''))
                continue
            i = raw.find(core)
            parts = []
            for p in re.findall(r'\d+|[^\d]+', core):
                if p.isdigit():
                    parts.append((True, p))
                else:
                    p2 = p.strip('-.,/:')
                    if any(c.isalnum() for c in p2):
                        parts.append((False, p2))
            ids = []
            for is_num, p in parts:
                first, last = p == parts[0][1], p == parts[-1][1]
                if is_num:
                    if len(p) < 10:
                        ids.append(('text', self.number(int(p), lang, ctx[0] if first else '#')))
                    else:
                        ids.append(('text', ' '.join(self.number(int(d), lang) for d in p)))
                else:
                    jobs.append((p, ctx[0] if first else '#', ctx[1] if last else '#'))
                    ids.append(('job', len(jobs) - 1))
            plans.append((raw[:i], ids, raw[i + len(core):]))

        resolved = self._resolve_words(lang, jobs)
        out = []
        for lead, ids, trail in plans:
            if ids is None:
                out.append(lead)
            else:
                out.append(lead + ' '.join(
                    x if kind == 'text' else (resolved[x] or '') for kind, x in ids) + trail)
        return ' '.join(out).replace('-', '')

    @staticmethod
    def _piece(raw):
        start, end = 0, len(raw)
        while start < end and _is_edge_multi(raw[start]):
            start += 1
        while end > start and _is_edge_multi(raw[end - 1]):
            end -= 1
        core = raw[start:end]
        if not core or not any(c.isalnum() for c in core):
            return (None, True, True)
        return (core, start > 0, end < len(raw))

    @staticmethod
    def _contexts(pieces):
        out = []
        for i, p in enumerate(pieces):
            if p[0] is None:
                out.append(None)
                continue
            if i == 0 or p[1] or pieces[i - 1][0] is None or pieces[i - 1][2]:
                before = '#'
            else:
                before = pieces[i - 1][0][-1].lower()[:1]
            if i == len(pieces) - 1 or p[2] or pieces[i + 1][0] is None or pieces[i + 1][1]:
                after = '#'
            else:
                after = pieces[i + 1][0][0].lower()[:1]
            out.append((before, after))
        return out

    def _resolve_words(self, lang, items):
        lex = self.lexicons.get(lang)
        if lex is None:
            return [None] * len(items)
        out = []
        for w, a, b in items:
            c = lex.context.get((w, a, b))
            out.append(c if c else lex.words.get(w))
        todo = [i for i, p in enumerate(out) if p is None]
        if todo:
            for i, p in zip(todo, self.oov.phonemize_batch([items[j] for j in todo], lang)):
                out[i] = p
        return out

    # ---- numbers ---------------------------------------------------------
    def number(self, n, lang, before='#'):
        table = self.lexicons[lang].numbers if lang in self.lexicons else {}
        if lang == 'hi':
            parts = self._hi_num(n, table)
        elif lang == 'fr':
            parts = self._fr_num(n, table)
        elif lang == 'es':
            parts = self._es_num(n, table)
        else:
            parts = [str(n)]
        if lang == 'es':
            soft = []
            for k, p in enumerate(parts):
                soft.append(self._soften(p, before if k == 0 else (soft[-1][-1] if soft[-1] else '#')))
            parts = soft
        return ' '.join(parts)

    def _hi_num(self, n, t):
        if n < 100:
            return [t.get(str(n), '')]
        out = []
        for div, name in [(10 ** 7, 'crore'), (10 ** 5, 'lakh'), (1000, 'thousand')]:
            if n >= div:
                out += self._hi_num(n // div, t) + [t.get(name, '')]
                n %= div
        if n >= 100:
            out.append(t.get(str(n // 100 * 100), ''))
            n %= 100
        if n:
            out.append(t.get(str(n), ''))
        return out

    def _fr_num(self, n, t, top=True):
        out = []
        for div, one, many in [(10 ** 9, 'milliard', 'milliards'), (10 ** 6, 'million', 'millions')]:
            if n >= div:
                q = n // div
                out += (['œ̃'] if q == 1 else self._fr_num(q, t, False)) + [t.get(one if q == 1 else many, '')]
                n %= div
        if n >= 1000:
            q = n // 1000
            if q != 1:
                out += self._fr_num(q, t, False)
            out.append(t.get('thousand', ''))
            n %= 1000
        if n >= 100:
            out.append(t.get(str(n // 100 * 100), ''))
            n %= 100
        if n or not out:
            out.append(t.get(str(n), ''))
        if top:
            out = [self._unstress(x) for x in out[:-1]] + out[-1:]
        return out

    def _es_num(self, n, t):
        out = []
        if n >= 10 ** 6:
            q = n // 10 ** 6
            if q == 1:
                out.append(t.get('millón', ''))
            else:
                out += self._es_num(q, t) + [t.get('millones', '')]
            n %= 10 ** 6
        if n >= 1000:
            q = n // 1000
            if q == 1:
                out.append(t.get('thousand', ''))
            else:
                p = self._es_num(q, t)
                if q % 10 == 1 and q % 100 != 11 and p[-1].endswith('o'):
                    p[-1] = p[-1][:-1]
                out += p + [t.get('thousand', '')]
            n %= 1000
        if n >= 100:
            h = n // 100 * 100
            n %= 100
            out.append(t.get('100+' if h == 100 and n else str(h), ''))
        if n or not out:
            out.append(t.get(str(n), ''))
        return out

    @staticmethod
    def _soften(p, before):
        i = 0
        while i < len(p) and p[i] in 'ˈˌ':
            i += 1
        if i >= len(p):
            return p
        c = p[i]
        soft = {'b': 'β', 'd': 'ð', 'ɡ': 'ɣ'}.get(c)
        if soft is None or before in '#nmɲŋ' or (c == 'd' and before == 'l'):
            return p
        return p[:i] + soft + p[i + 1:]

    @staticmethod
    def _unstress(s):
        return s.replace('ˈ', '').replace('ˌ', '')


def load_multilingual(path):
    words, context, numbers = {}, {}, {}
    with open(path, encoding='utf-8') as f:
        for line in f:
            line = line.rstrip('\n')
            if not line:
                continue
            parts = line.split('\t')
            if parts[0] == 'w':
                words.setdefault(parts[1], {})[parts[2]] = parts[3]
            elif parts[0] == 'c':
                context.setdefault(parts[1], {})[(parts[2], parts[3], parts[4])] = parts[5]
            elif parts[0] == 'n':
                numbers.setdefault(parts[1], {})[parts[2]] = parts[3]
    return {lang: MultiLexicon(words.get(lang, {}), context.get(lang, {}), numbers.get(lang, {}))
            for lang in set(words) | set(context) | set(numbers)}


def make_multilingual_g2p(assets_dir, onnx_path=None, with_oov=True):
    oov = None
    if with_oov:
        ins, outs = load_oov_vocab(f'{assets_dir}/oov.json')
        oov = OovModel(ins, outs, onnx_path or f'{assets_dir}/g2p.onnx')
    return ParadeeG2P(oov, load_multilingual(f'{assets_dir}/multilingual.tsv'))
