# Storage Compressor

(Formerly "Space Bachao". Package name stays `com.spacebachao.app`.)

Android app that compresses photos, videos and scanned PDFs on the phone to free up storage.
Files never leave the phone. Free plan: ads (AdMob), internet needed while compressing. Pro: no ads, works offline.

| Type | How | Typical saving |
|---|---|---|
| Photos (JPEG) | Same resolution. HEIC by default (new .heic next to the original, original deleted after one system confirm); JPEG re-encode as fallback/option. Date, location, camera info kept | 50–75% (HEIC), 30–60% (JPEG) |
| Videos (MP4) | H.265 via the phone's hardware encoder (Media3 Transformer); date/location written back | 40–55% |
| Scanned PDFs | Pages re-rendered as clean JPEG pages | 50–80% |

- **Replace** mode: smaller file takes the original's place, original kept in the Bin (7/15/30 days), one-tap restore. Original file dates are put back so the gallery order doesn't change.
- **Keep both** mode: smaller copy in `Pictures/StorageCompressor`, `Movies/StorageCompressor` or `Download/StorageCompressor`.
- **Size preview:** the Compress panel shows the size now and after (`engine/Estimator.kt`: sample photos are really encoded from 4 crops, videos use bitrate × length, PDFs render 1–2 pages). 
- **Storage card** (`ui/StorageRing.kt`): used/free with a bar; swipe for a donut of photos, videos, system and "Apps & other" (no Usage access permission).
- **Opening animation** (`ui/Splash.kt`).
- **v3.0:** new logo and opening animation (`ui/Logo.kt`), welcome slides (`ui/Welcome.kt`), "You can free up about X" card + "Select the biggest wins" (`ui/Hero.kt`, `engine/Potential.kt`), Compare before/after (`ui/Compare.kt`), Share my savings card + Play rating prompt (`ui/ShareSavings.kt`), rewarded ad for +1 GB (2 a day), Pro free-trial offer support, and **Compress & share** from any app's share sheet (`ShareActivity.kt`, `ShareViewModel.kt`, `ui/ShareScreen.kt`).
- **Ads, free plan only** (`ads/Ads.kt`, `ui/AdBanner.kt`): banner on Home and on the Compressing screen, one full-screen ad after a batch (never on a button tap), EU/UK consent form. IDs in `gradle.properties` (empty = Google test ads; test builds always use test ads).
- **Internet required on the free plan** (`ui/NetPrompt.kt`): "Internet connection needed" before compressing (continues by itself once connected, or Go Pro); if the internet goes off mid-batch the batch pauses and continues when it's back.
- **Smart picks** (`ui/SmartPicks.kt`): one-tap groups (big videos, screenshots, WhatsApp media, photos over a year old). **Duplicates** (`data/Duplicates.kt`, `ui/DuplicatesScreen.kt`): exact copies found by size + SHA-1 fingerprint, extra copies moved to the system trash (Android 11+).
- **Compress panel**: quality slider (10–95%, Pro; Free uses Balanced 75%) with **Per file** levels and "Apply to all", size now → after, Replace/Keep both. While picking files it shrinks to a pill at the side; back (or swipe down) makes it small first.
- **Quick guide**: Teji-style tour that dims the screen and explains each real button (`ui/Tour.kt`), on first launch and from Settings.
- **Bin**: thumbnails, full-screen photo/PDF preview with zoom, video playback, restore, Free up.
- **Plans** (Google Play Billing 8):
  | | Free | Pro (`storage_pro_yearly`, subscription) |
  |---|---|---|
  | Price | ₹0 | ₹249 a year |
  | Space you can compress | 10 GB in total | No limit |
- **Anti-mod** (`security/`): signing-certificate check, installer check, debuggable/debugger and Frida/Xposed/LSPosed detection, purchase signatures checked with the Play licensing key, saved plan and coupons sealed with an Android Keystore HMAC key, R8 repackaging. A modified copy keeps the free plan only. See `PLAY_STORE.md` §3a for the two Play Console values to add.
- **App size:** the code is ~4 MB; the build adds one ~72 MB filler asset (`generatePadAsset` in `app/build.gradle.kts`, `PAD_MB`) so the Play Store shows ~76 MB. Set `PAD_MB = 0` to ship the small app.
- **Coupon codes** (offline, in-app "Have a coupon code?"): only PBKDF2 hashes are in `billing/Coupons.kt`; the codes themselves are kept privately by the owner, not in this repo.
- Test builds (`preview`, `debug`) have a "Preview as Free / Pro" switch on the plans screen (`BuildConfig.DEV_PRO`); the Play Store `release` build never does.

## Builds
GitHub Actions (`.github/workflows/build.yml`) builds on every push to `space-bachao`:
- `SpaceBachao.apk` – **preview** build (minified like release, signed with the checked-in test key, Pro unlocked). For the developer's phone only.
- `SpaceBachao-unsigned.aab` – Play Store bundle, signed afterwards with the private upload key (`jarsigner`).

Local build: open in Android Studio, or `./gradlew assemblePreview bundleRelease`.
To sign the bundle directly, set `SB_KEYSTORE_PATH`, `SB_KEYSTORE_PASSWORD`, `SB_KEY_ALIAS`, `SB_KEY_PASSWORD`.

Targets Android 16 (API 36), min Android 10 (API 29).

## Play Store
See `PLAY_STORE.md` (listing text, data safety, photo/video permission declaration, products, anti-mod setup, testers, release steps) and `PRIVACY.md`.
Store graphics are in `playstore/`.
