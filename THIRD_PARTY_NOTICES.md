# Third-party notices

NightForge FAST Alpha's own code is MIT-licensed (see `LICENSE`), derived from
Audiobook NightForge. It builds on these open-source projects:

| Component | License | Use |
|---|---|---|
| [Paradee-8M-v1.3](https://huggingface.co/sahilmahendrakar/Paradee-8M-v1.3) | Apache-2.0 | Neural TTS model bundled in the APK (`assets/paradee/`) |
| [Paradee G2P](https://github.com/sahilmahendrakar/paradee) | Apache-2.0 | OOV grapheme-to-phoneme ONNX model (`assets/g2p/g2p.onnx`, word lists) |
| [Kokoro-82M](https://huggingface.co/hexgrad/Kokoro-82M) | Apache-2.0 | Paradee's teacher model (not redistributed) |
| [misaki](https://github.com/hexgrad/misaki) | Apache-2.0 | English G2P pipeline design and US English lexicon (`assets/g2p/lexicon.tsv`) |
| [ONNX Runtime](https://github.com/microsoft/onnxruntime) | MIT | On-device inference (`com.microsoft.onnxruntime:onnxruntime-android`) |
| [pdfbox-android](https://github.com/TomRoush/PdfBox-Android) | Apache-2.0 | PDF text extraction |
| AndroidX / Jetpack Compose / Media3 / WorkManager | Apache-2.0 | App framework |
| kotlinx.serialization / coroutines | Apache-2.0 | Serialization & concurrency |
| commons-compress | Apache-2.0 | EPUB archive handling |
| JUnit | EPL-1.0 | Unit tests only |

No GPL-licensed component (eSpeak NG, sherpa-onnx) is used or shipped.
Validation-time-only tools (spaCy, misaki, num2words) are listed in
`scripts/g2p/NOTICE`.
