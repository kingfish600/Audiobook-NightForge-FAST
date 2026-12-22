# G2P for Paradee

Kotlin grapheme-to-phoneme for English, producing the phoneme alphabet misaki
(Kokoro's G2P) produces, because Paradee was distilled from Kokoro and
only understands that alphabet. No eSpeak, no sherpa.

```
scripts/g2p/
  build_assets.py   regenerate app/src/main/assets/g2p/ from misaki + Paradee
  mirror_g2p.py     Python transliteration of the Kotlin logic (for validation)
  validate.py       compare the mirror against real misaki on a book corpus
  corpus.txt        ~68 KB of public-domain prose (Pride and Prejudice)
  NOTICE            provenance / licenses
app/src/main/assets/g2p/
  lexicon.tsv       misaki US gold+silver + Paradee English words (209,562 entries)
  oov.json          OOV model input/output vocabularies
  g2p.onnx          Paradee OOV G2P model
app/src/main/java/com/forge/nightforgefast/g2p/
  MisakiG2P.kt      public Phonemizer: Context ctor, lazy load, cached ONNX session
  EnglishG2P.kt     the pipeline (tokenize -> retokenize -> resolve right-to-left)
  MjTokenizer.kt    preprocess/subtokenize + heuristic POS tags
  MisakiLexicon.kt  lexicon lookup, special cases, -s/-ed/-ing morphology
  Numbers.kt        num2words-equivalent English number names + misaki get_number
  MjToken.kt        token model and merge_tokens
  OovG2P.kt         Paradee ONNX model + CTC decoder
  PhonemeSet.kt     phoneme inventory and stress rules
  G2PAssets.kt      reads assets/g2p/
app/src/test/java/com/forge/nightforgefast/g2p/
  StressTest, TokenizerTest, LexiconTest, NumbersTest, PipelineTest, CtcDecoderTest
```

## Regenerating the assets

```sh
/tmp/g2pvenv/bin/python scripts/g2p/build_assets.py \
    --misaki-data /tmp/g2pvenv/lib/python3.12/site-packages/misaki/data \
    --paradee /tmp/paradee \
    --out app/src/main/assets/g2p
```

The lexicon is shipped as plain TSV on purpose: the Android asset merger
decompresses `.gz` assets, so a gzipped file would not exist at runtime under
its original name. The APK's zip compression handles the size.

## Validating

```sh
/tmp/g2pvenv/bin/python scripts/g2p/validate.py
```

Reference = misaki `en.G2P` with Paradee's English fallback; hypothesis =
`mirror_g2p.py` (a line-by-line transliteration of the Kotlin). Per word, after
aligning token streams by text: exact phoneme match, and phoneme error rate
(Levenshtein edits / reference phoneme count).

Result on corpus.txt (10,496 in-lexicon words): 99.58 % exact, PER 0.19 %;
all 11,016 words: 99.40 % exact, PER 0.29 %; 520 OOV words: 95.77 % exact,
PER 1.40 %.

## Design decisions

Ported faithfully from misaki `en.py`:

- `preprocess` link markup (`[word](0.5)`, `[word](/phonemes/)`, `[word](#flags#)`),
- the `SUPTOKEN_REGEX` sub-tokenizer and the `retokenize` rules (currency,
  `2` -> `to`, punctuation phonemes, no-whitespace grouping),
- lexicon order (gold -> silver), `grow_dictionary` capitalization variants,
- `get_special_case` for a/an/the/to/am/in/by/I/used/symbols/abbreviations,
- `apply_stress`/`restress` and the final `ɾ`->`T`, `ʔ`->`t` substitution,
- `stem_s`/`stem_ed`/`stem_ing` morphology and `get_number` (ordinals, years,
  decimals, currency, digit-by-digit reading).

Approximated (documented gaps):

- **No spaCy.** The POS tag that changes a few phonemes is replaced by
  `MjTokenizer.tagOf` heuristics (article/pronoun/to/in contexts, a
  determiner/verb-complement heuristic for noun/verb ambiguity, all-caps
  handling). POS-dependent lexicon entries are the main source of mismatch.
- **Fallback is the Paradee model, not eSpeak.** Unknown words go through
  `g2p.onnx`; digits inside mixed tokens are read by the number expander.
- **Unknown words become empty** (`unk = ""`) instead of misaki's `❓`, since
  the model has no `❓`.
- A third, lowest-priority lexicon tier holds Paradee's English word list,
  which misaki only consults inside its fallback.
- The OOV model gets no left/right context letters (`#`), exactly like
  Paradee's English fallback.
