# Elspot DK2 — Android app (on-device ONNX Timestral)

Capacitor WebView app wrapping the `elspot-dk2/` page. Everything runs **on the phone**:
the Timestral model runs via `onnxruntime-web` (WASM, single-threaded — works in a plain
Android WebView, no NNAPI/CoreML needed) as an ONNX graph on the CPU — no API key, no server.
The forecast runs **automatically**: at launch once prices load, and whenever you change the zone
or horizon in the SETTINGS card (no RUN button). Both **5M** (raw zero-shot) and **28M** (fine-tuned
"ft1k") models are bundled in the APK — fully offline, no download needed. A plain browser has no
ONNX runtime — changing a setting there just shows a hint.

## What's inside

- `www/` — built by `tools/sync-www.sh` from `elspot-dk2/index.html` (the ORT loader
  `vendor/ort/ort.min.js` is injected before the app script) + `vendor/ort/` (wasm
  runtime) + `assets/timestral-5m.onnx` (bundled fp32 model, ~22 MB) + `assets/timestral-28m.part{0..3}`
  (bundled fine-tuned "ft1k" fp32 model, 4 × ~28 MB parts, reassembled in memory at runtime) +
  `assets/prices-{dk1,dk2,neighbors}.json` (bundled price snapshots, refreshed by
  `tools/fetch_prices_snapshot.py` — the app's last-resort price source when Energinet rate-limits) +
  `icon.svg` (pixel lightning-bolt icon, also the Android launcher icon via `mipmap-*/ic_launcher*.png`
  generated from the same 8×8 grid).
- `models/timestral-28m.part{0..3}` — the **fine-tuned ("ft1k") 28M** fp32 ONNX (~113 MB, exactly
  113,709,640 bytes) split into 4 × 28,427,410-byte parts (each under GitHub's 100MB file limit).
  The parts are copied to `www/assets/` by `sync-www.sh` and bundled in the APK; the app reads and
  reassembles them in memory at runtime — fully offline, no download or CacheStorage needed.
  ft1k = `mistralai/Timestral-28M` fine-tuned 1000 steps (AdamW lr 1e-5, pinball over 21 quantiles)
  on a trailing 3.4 y walk-forward set (2023-07→2025-12, energy-charts prices + Open-Meteo weather),
  strict train/val/test selected — full provenance, numbers and refresh recipe in
  `elspot-dk2/README.md` ("Fine-tuning"). The 5M bundled in the APK remains the raw zero-shot checkpoint.
- `export_onnx.py` — exports `mistralai/Timestral-{5M,28M}` to ONNX (fixed shapes:
  context T=768 hourly steps = 24 patches of 32, horizon **H=168** = 7 days; the app left-pads
  shorter history with NaN and slices the 168-step output to 24–168h). Input `known_covariates`
  is (1,**13**,936) with rows [wind, temp, solar, DE, SE3, 6× N-German weather, enc_hour, enc_weekday];
  output `quantiles` (1,1,168,21). The graph is the full `forecast()` with the clampsym mirrored pass
  but **no non-negative clip** (`clip_nonnegative=False` — negative prices are real). Categorical
  covariates (hour-of-day, weekday) are target-encoded **outside** the graph —
  `buildOnnxInputs`/`targetEncode` in `elspot-dk2/index.html` replicate
  `timestral.covariate_encoding.target_encode` exactly. Export-time patches rewrite
  ops ONNX opset-18 can't express (asinh/sinh, cummax, unique, bool-where, eye,
  repeat_interleave, index_put) into equivalent supported ops.
- `test/ort-wasm-test.js` — runs the exported model under onnxruntime-web WASM in
  Node against a PyTorch reference (`test/reference-*.json`).
- WebView fix: ORT 1.23 loads its glue via dynamic `import()`, so `wasmPaths` must be
  **absolute URLs** (`new URL("vendor/ort/", location.href)`) and pinned to the plain
  threaded build via `{ mjs, wasm }` (the default would be the jsep variant we don't ship).
- No remote execution: the UI has no API-key/server mode — RUN TIMESTRAL always runs the ONNX
  model on-device (the `dk2-elspot-forecast` workflow in `../elspot-dk2-workflows/` remains for
  server-side use). Price loading fallback chain: live Energinet (retries, Retry-After aware)
  → Pages snapshot (CI-refreshed every 30 min) → `localStorage` cache → bundled
  `assets/prices-*.json` snapshot in the APK.

## Verified

- ft1k 28M export: ONNX vs PyTorch max rel diff 2.3e-6 (median MAE 0.0004 DKK/MWh).
- onnxruntime-web **WASM** vs the PyTorch reference (`test/reference-28m.json`, regenerated for the
  ft1k weights): **PASS**, max abs diff 0.0081 DKK/MWh, median MAE 0.0010
  (load ~1.2 s, run ~1.9 s on a server CPU). fp16 models are NOT used: the wasm build has no fp16
  kernels. int8 dynamic quant was inaccurate.
- `./gradlew assembleDebug` → `android/app/build/outputs/apk/debug/app-debug.apk`
  with `assets/public/` = page + wasm + bundled 5M model + bundled 28M parts; verified
  (zipfile markers + `aapt dump badging` → label `elspot`).

## Download (auto-built APKs)

Every push to the working branch auto-builds a **signed** APK (`.github/workflows/release-apk.yml`):

👉 **https://github.com/elpollodiablo2nd/el-forecast/releases/download/dev/elspot-dev.apk**

(append `?v=<commit-sha>` to bypass caches; the commit comment and workflow summary carry the exact link).
Tagged releases land at `releases/download/vX.Y.Z/elspot-vX.Y.Z.apk`. Dev APKs are signed with a
repo-cached dev key (stable across builds, so updates install) — the official F-Droid build is
signed by F-Droid itself, so uninstall the dev APK before installing from F-Droid.

## Build

The Capacitor `android/` project is committed (with the synced web assets in
`android/app/src/main/assets/public`), so a plain Gradle build works without npm —
this is what the F-Droid build server uses (see `FDROID.md`):

```
cd android && ./gradlew assembleDebug      # JDK 21 + Android SDK 36
./gradlew assembleRelease                   # unsigned APK, F-Droid signs it
```

Full rebuild from the web source (needs npm):

```
npm install
./tools/sync-www.sh                          # build www/ from ../elspot-dk2 + vendor runtime + price snapshots
CI=true npx cap sync android
./tools/apply-launcher.sh                    # launcher icon + app_name=elspot
cd android && JAVA_HOME=<jdk21> ANDROID_HOME=<sdk> ./gradlew assembleDebug   # JDK 21 + Android SDK 36
cp app/build/outputs/apk/debug/app-debug.apk ../app-debug.apk
```

Re-export the model (needs the workflows venv):
`../elspot-dk2-workflows/.venv/bin/python export_onnx.py --size 28M` (writes
`www/assets/timestral-28m.onnx` + `test/reference-28m.json`). To ship **fine-tuned** weights
(current = ft1k): fine-tune on the trailing 3.4 y (recipe in `elspot-dk2/README.md`),
export that checkpoint with the same wrapper/patches, re-split into `models/timestral-28m.part0..3`
(4 × 28,427,410 bytes), regenerate `test/reference-28m.json`, then run `./tools/sync-www.sh`
to copy the parts into `www/assets/`.

## Notes

- On-device context is capped at 768 h (the export shape); history beyond that is dropped.
- Prices/weather still come from Energinet/Open-Meteo (keyless); cached prices work offline.
- Both 5M (raw zero-shot) and 28M (fine-tuned ft1k) are bundled in the APK — fully offline.
  123M/209M were removed from the UI (too big for a phone).
