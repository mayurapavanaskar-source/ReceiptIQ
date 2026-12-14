# ReceiptIQ — Native Android App & Optimized Multilingual OCR Backend

ReceiptIQ is a production-quality native Android application (Kotlin + Jetpack Compose) paired with Firebase Cloud Firestore, Firebase AI Logic (Gemini multimodal OCR), and an optimized FastAPI backend for Kannada, English, and mixed Kannada-English receipt analysis.

## Highlights

- **Warm Gold & Espresso Material 3 Identity**: Preserves ReceiptIQ's signature gold (`#C0A24A`), warm bronze (`#8C7350`), deep espresso (`#3B2F20`), and parchment (`#F8F1E9`) theme with bundled `Plus Jakarta Sans`, `Inter`, and `Noto Sans Kannada` fonts.
- **Controlled Parallel Multi-Receipt OCR**:
  - Upload via **Camera** (consecutive shots), **Gallery** (`PickMultipleVisualMedia`, zero storage permissions), or **Multi-PDF** (`OpenMultipleDocuments`).
  - Processes receipts concurrently with configurable worker limits (`Semaphore` 1–4 workers), SHA-256 duplicate caching, adaptive image preprocessing (EXIF orientation fix, smart downscaling, contrast enhancement only when needed), and live **8-stage progress tracking**.
  - Powered by **Firebase AI Logic** (`gemini-4-hydrogen` with automatic failover to `gemini-3.5-flash-lite`) — no client-side Gemini API keys embedded in the APK.
- **Kannada & English Extraction & Reconciliation**:
  - Preserves exact Kannada Unicode matras/ottaksharas and English text across temple, donation, and retail receipts.
  - Parses both Kannada and English amount-in-words (`ಐನೂರು ಒಂದು ರೂಪಾಯಿ ಮಾತ್ರ`, `Two Thousand Five Hundred Only`, Lakhs/Crores) and flags digit-vs-word mismatches for review.
- **Indian Financial Year (Apr–Mar) & Fuzzy Entity Hierarchy**:
  - Organizes receipts by `FY YYYY/YY → Category → Entity Group` with PIN-code & token-similarity fuzzy matching, `Unknown Entity` review flags, and inline entity editing.
- **On-Device Consolidated PDF & Excel (`.xlsx`) Reports**:
  - Renders crisp Kannada + English PDFs using bundled `Noto Sans Kannada` fonts (supporting both Consolidated Financial Reports and Grouped Temple Donation Reports).
  - Generates 5-sheet UTF-8 `.xlsx` workbooks (`Consolidated Report`, `Receipt Summary`, `Category Summary`, `Item Details`, `Other Extracted Text`) with `₹#,##0.00` formatting.
- **Optimized FastAPI Backend (`/backend/`)**:
  - Quality-adaptive OpenCV preprocessing + mild skew correction + high-confidence single-pass short-circuiting + thread-safe SHA-256 LRU OCR caching.
  - Configurable `OCR_MAX_WORKERS` with isolated per-receipt error handling and bundled `NotoSansKannada.ttf` PDF font priority.

## Building & Testing

```bash
# Run Android JVM unit tests (FY logic, Kannada amount-in-words, fuzzy matching, Excel UTF-8)
./gradlew :app:testDebugUnitTest

# Build Debug APK (outputs to app/build/outputs/apk/debug/app-debug.apk)
./gradlew :app:assembleDebug

# Run Firestore security rules tests against local emulator
FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js
```

## Optional Backend Configuration

In the Android app's **Settings** dialog, you can optionally enter your self-hosted FastAPI backend URL (e.g. `https://your-receiptiq-api.example.com`) and verify connectivity with `/health`. Backend secrets (`DATABASE_URL`, `JWT_SECRET_KEY`, `OCR_MAX_WORKERS`, etc.) should be configured via server environment variables rather than hardcoded in source files.
