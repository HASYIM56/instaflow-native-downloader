[← Back to Root README.md](../README.md) · [Documentation Hub](./README.md)

# Third-Party License Attribution: TinyASR

This application integrates optional support for **TinyASR Lightweight** as an additional local, offline Automatic Speech Recognition (ASR) engine alongside the existing Whisper.cpp engine.

## Source & Attribution

- **Project:** TinyASR (`dkaraush/tinyasr`)
- **Pinned Commit SHA:** `c2e03f26442ab2e4b9e14c3919a85eede2f86d84`
- **Author / Maintainer:** Dmytro Karaush and TinyASR contributors (originally released via Telegram)
- **Source Code Repository:** https://github.com/dkaraush/tinyasr
- **Native C API Headers:** https://github.com/dkaraush/tinyasr/tree/main/include
- **Official Model Weights (Hugging Face):** https://huggingface.co/TelegramMessenger/TinyASR
- **Benchmarks:** https://dkaraush.github.io/tinyasr/benchmark.html

### Model Packs Used (Downloaded On-Demand by User)

- `models/id-ms.tzf.gz` — Indonesian (`id`) and Malay (`ms`) quantized INT4 Zipformer pack (`31,307,736` bytes gzipped, SHA-256 `5f4dc3a9a59b4ffbac3dfcef3cbd487c1859cb3967f38c1400e7a85230ae7eac`)
- `models/en-es-it-pt.tzf.gz` — English (`en`), Spanish (`es`), Italian (`it`), and Portuguese (`pt`) quantized INT4 Zipformer pack (`32,201,841` bytes gzipped, SHA-256 `7f2dcfcf16abd076769291aff538afa48ae08697c1ec69b90c7b9896f28b2e20`)
- `models/silero_vad.onnx.gz` — Silero Voice Activity Detection (ONNX) pack (`1,936,861` bytes gzipped, SHA-256 `4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13`)
- Optional `models/tinylid.bin.gz` — TinyLID spoken language identification model (78 languages, `3,877,996` bytes gzipped, SHA-256 `40237963d6012b31ac8a62a3efe887f0a1a1a07ed6dd99bf0b3e48b739029876`)

---

## License: Apache License 2.0 (`Apache-2.0`)

Per upstream `dkaraush/tinyasr` (`Cargo.toml` and `README.md` at commit `c2e03f26442ab2e4b9e14c3919a85eede2f86d84`), **tinyasr, including its model files in `models/`, is licensed under the Apache License, Version 2.0 (`Apache-2.0`)**.

Full text of the Apache License 2.0:
https://www.apache.org/licenses/LICENSE-2.0

## Auxiliary Component & Dataset Attribution

- **Silero VAD (`silero_vad.onnx`):** Licensed under the **MIT License** (distributed inside `TelegramMessenger/TinyASR`).
- **YODAS v3 training corpus:** Licensed under **CC BY 3.0**.

## Compliance Notes for Distribution

When distributing an APK or binary build that links against `libtinyasr.a` / `libinstaflow_tinyasr.so` or downloads TinyASR model weights:

1. Preserve this attribution notice and make the Apache-2.0 license reference accessible to users.
2. Preserve MIT attribution for `silero_vad.onnx` and CC BY 3.0 attribution for the YODAS v3 training corpus where applicable.
