# Third-party notices

NightForge FAST's own code is Apache-2.0-licensed (see `LICENSE` and `NOTICE`),
with portions derived from Audiobook NightForge (MIT). It builds on these open-source projects:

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

The full Apache License 2.0 text that covers the Apache-2.0 components above is
included in [`licenses/APACHE-2.0.txt`](licenses/APACHE-2.0.txt). The bundled
Paradee model is redistributed unmodified as published by its author
(`onnx/paradee_int8.onnx`, the int8 quantization shipped on Hugging Face).
