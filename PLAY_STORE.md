# Storage Compressor – Play Store launch kit

Everything you need to copy-paste into Play Console.

---

## 1. Upload file
- **File:** `StorageCompressor-3.4.0-signed.aab` (signed with your upload key)
- This file still shows **Google's test ads**: fine for internal and closed testing. For **production**, send your 4 AdMob IDs (section 4) and use the build made with them.
- When Play Console asks about app signing, choose **"Use Google-generated key" (Play App Signing)**. Your `spacebachao-upload.jks` stays as the *upload* key.
- **Package name:** `com.spacebachao.app` (can never change, users never see it)
- **Version:** 3.4.0 (versionCode 36). Every new upload needs a higher versionCode.

---

## 2. Store listing

**App name (max 30):**
Storage Compressor: Free Space

**Short description (max 80):**
Shrink photos & videos on your phone. Same quality, gigabytes of space back.

**Full description:**
Phone full again? Storage Compressor shrinks your photos, videos and scanned PDFs right on your phone, so you get gigabytes back without deleting a single memory.

★ FREE UP GIGABYTES IN ONE TAP
The app shows how much space your photos and videos can give back. Tap "Select the biggest wins" and compress the files that free the most space first.

★ SMART QUALITY: SAME LOOK, MUCH LESS SPACE
Smart quality tests every photo with your phone's own encoder and picks the smallest size at which it still looks exactly the same, even when you zoom in.
• Photos: saved as modern HEIC, the format new phones use
• Videos: H.265 with your phone's own hardware encoder, at a size made for their resolution
• Scanned PDFs: rebuilt as clean, much smaller pages
See the size before and after, before anything changes. With Pro, choose the quality yourself, even per file.

★ ENHANCE TO 4K HDR
Pick any photo and get a sharp, bright 4K HDR version, made right on your phone. Your original stays as it is.

★ SEE THE QUALITY FOR YOURSELF
After compressing, tap Compare on any photo: drag the line between before and after, and zoom in up to 12x to see every pixel.

★ COMPRESS & SHARE
Sending a big video on WhatsApp or by email? Share it to "Compress & share" from any app and send a small copy instead. Your original stays untouched, and the location can be removed from the copy.

★ 100% ON YOUR PHONE
Everything is compressed on your phone. Your photos and videos are never uploaded, no cloud, no account.

★ YOUR GALLERY STAYS IN ORDER
Each photo's date, place and camera details stay the same as the original, so every photo stays in the same place in your gallery.

★ SAFE BY DESIGN
• Originals wait in the Bin: preview, restore in one tap, or free up the space
• Files that wouldn't save much are left untouched
• Motion, portrait and HDR photos are skipped so their effects and HDR never break
• Nothing is compressed twice

★ SMART PICKS & DUPLICATES
One tap selects big videos, screenshots, WhatsApp media or old photos. The duplicate finder spots exact copies.

★ SEE WHAT FILLS YOUR PHONE
Used and free space at a glance, with photos, videos, system and apps.

★ PLANS
FREE: compress up to 10 GB, with ads (internet needed while compressing). Watch a short ad to get 1 GB more, up to twice a day.
PRO (₹249 a year, about ₹21 a month): no limit, no ads, choose the quality yourself. Cancel any time in Google Play.

**Category:** Tools
**Tags:** Storage, File management, Photo compressor
**Contact email:** your email
**Privacy policy URL:**
https://github.com/XyronVoid/DSA/blob/space-bachao/PRIVACY.md

**Graphics:**
- App icon 512×512: `play-icon-512.png` (the dark logo, sent with v3.2)
- Feature graphic **1024×500** (PNG or JPG, no transparency): you are making it
- Phone screenshots: **at least 2** (up to 8), PNG or JPG, 16:9 or 9:16, each side 320–3840 px. Good order: Home · size before compressing · Compare · Results · Enhance · Plans

---

## 3. Pro (one yearly subscription)
There is one paid plan. Plans differ only in space: Free compresses up to 10 GB in total; Pro has no limit.

Play Console → **Monetize with Play → Products → Subscriptions** → Create subscription:
- Product ID (exact): `storage_pro_yearly`, name "Pro"
- Add a **base plan**: Auto-renewing, billing period **1 year**, price **₹249**. Activate it. (If you already made it at ₹149, edit the base plan's price to ₹249.)
- When someone cancels, Pro stays until the end of the paid year, then the app goes back to Free by itself.

- The app reads prices from Google Play automatically; the ₹ prices above are only shown when Play isn't available.
- Don't create other products. If you created `storage_pro_monthly`, `storage_pro_lifetime`, `storage_pro_plus_lifetime`, `storage_pro_plus_upgrade` or any other product earlier, deactivate them (anyone who already owns one of them still gets Pro).
- UPI payments that are still pending unlock the plan only after they complete. Purchases are acknowledged by the app (otherwise Google refunds them after 3 days).
- Refunded purchases are removed automatically the next time the app checks with Google Play.

> You need a **payments profile** (Merchant account) set up in Play Console to sell. Products can only be created after you upload the first AAB to any testing track.

### 3a. Anti-mod protection (do this once the app is in Play Console)
The app already switches off paid plans and coupons in a modified copy (re-signed APK, debuggable flag, Frida/Xposed/LSPosed hooks), seals the saved plan with a key in the phone's secure chip, and is obfuscated by R8. Two values from Play Console make it much stronger. Both are public (safe in the repo); put them in `gradle.properties` and build again:
1. `playLicenseKey=` → **Monetize with Play → Monetization setup → Licensing**: copy the "Base64-encoded RSA public key". Fake purchases from patching tools are then rejected.
2. `playCertSha256=` → **Test and release → App integrity → App signing**: copy the **App signing key certificate** SHA-256 fingerprint. Any re-signed copy then loses paid plans, even if it pretends to be installed from Play.
3. If Play Console offers **App integrity → Automatic protection**, turn it on as well (Google adds its own anti-tamper checks to the copy it serves).

---

## 3b. Free access for testers
Two ways, use both:

1. **Coupon code (in the app):** Plans → "Have a coupon code?" (also in Settings). Only **one** code works: it gives Pro until **31 January 2027, 11:59 pm India time**, then stops working and its Pro ends on every phone. Phones that entered it before get the new date automatically (from version 3.4.0). The code is in `storage-compressor-coupons.txt` (kept by you, **not** in the GitHub repo). Older codes were removed, so they no longer work. For a new code or a new end date, ask for one and ship an update.
2. **License testing (tests the real Google Play payment):** Play Console → **Settings → License testing** → add the testers' Gmail addresses. They pay with Google's test card and are never charged.

> Google Play promo codes also work (Monetize → Promotions), but they are limited per quarter. The in-app coupon above is simpler for testers.

---

## 4. App content (Policy) answers

**Privacy policy:** the URL above.

**Ads:** **Yes, my app contains ads** (free plan: AdMob banner, one full-screen ad after a batch, and an optional rewarded ad for +1 GB).

**Before publishing, put your real AdMob IDs in `gradle.properties`** (empty = Google's test ads, which earn nothing):
1. admob.google.com › Apps › Add app › Android › "Yes, it's listed on Google Play" (or add it before listing) › copy the **App ID** (`ca-app-pub-…~…`) into `admobAppId`.
2. Ad units › Add › **Banner** › copy its ID into `admobBannerId`.
3. Ad units › Add › **Interstitial** › copy its ID into `admobInterstitialId`.
4. Ad units › Add › **Rewarded** › copy its ID into `admobRewardedId`.
   (Or just send these 4 IDs in the chat and the production build is made with them. They are not secret: every app contains them.)
5. Privacy & messaging › **GDPR** message › create and publish it (the consent form for EU/UK users; the app already shows it when needed).
6. Add an `app-ads.txt` file on your developer website (AdMob › Apps › app-ads.txt shows the exact line) and put that website in Play Console › Store settings. (Recommended; ads can be limited without it.)
7. Test builds always use Google's test ads. Never tap your own real ads.

**App access:** All functionality is available without login. (Reviewers can test Pro with the coupon code until 31 January 2027: put it in the "App access" instructions. After that, add a license tester account instead.)

**Content rating questionnaire:** Category "Utility, Productivity, Communication, or Other". Answer **No** to everything (no violence, no user content, no gambling...). Result should be "Everyone / 3+".

**Target audience:** 18+ (or 13+). Not designed for children.

**Data safety:**
- Does your app collect or share any of the required user data types? → **Yes** (only through the Google Mobile Ads SDK on the free plan)
- Is all collected data encrypted in transit? → **Yes**
- Can users request deletion? → They can reset/delete the advertising ID in Android Settings.
- Data types (Collected **and** Shared, purpose **Advertising or marketing**, **Analytics** and **Fraud prevention, security, and compliance**, processed ephemerally: No, required: No for Pro users):
  - **Location › Approximate location** (from IP address)
  - **Device or other IDs** (advertising ID, app set ID)
  - **App activity › App interactions** (ad taps and views)
  - **App info and performance › Crash logs, Diagnostics**
- Photos, videos and files: **not collected** (all compression and Enhance work happen on-device; nothing is uploaded).
- Reference: Google's own guide, developers.google.com/admob/android/privacy/play-data-disclosure

**Photo and Video Permissions declaration** (READ_MEDIA_IMAGES / READ_MEDIA_VIDEO):
- Core use case: **Device storage management / compression of the user's photos and videos**
- Text to paste:

> Storage Compressor is a storage-saving app. Its core function is to scan the user's photo and video library, show the largest files, and compress them in place to free storage space, keeping the original in an in-app Bin for restore. This requires persistent, broad access to all photos and videos on the device: the app needs to list and sort the whole library by size, find duplicates, read each file to re-encode it, and write the smaller version back to the same file (with the user's confirmation through MediaStore.createWriteRequest). The Android Photo Picker is not sufficient because it gives temporary, read-only copies of user-selected items: the app could neither find the largest files across the library nor replace the original files to actually free up space. Where one photo is enough (the Enhance feature), the app already uses the Android Photo Picker. All processing happens on-device; photos and videos are never uploaded (the only network use is ads on the free plan).

- Attach a short screen recording (30–60 s): open app → Photos list sorted by size → select → Compress → Result → gallery shows same photo.

**Location permission (ACCESS_MEDIA_LOCATION):** used only to preserve the existing location metadata inside photos/videos during compression. No location is collected.

**Media management (MANAGE_MEDIA):** optional; the user can turn it on in Android Settings so the app can replace files without a confirmation popup each time. If Play Console asks about it, explain exactly that.

---

## 5. Release steps (in order)
1. Play Console → Create app → name, language English, App, Free → accept.
2. Fill **App content** (section 4) and **Store listing** (section 2). Set up the **payments profile** and create the **Pro subscription** (section 3) after the first upload.
3. **Testing → Internal testing** → Create release → upload `StorageCompressor-3.4.0-signed.aab` → add your own email as tester → roll out. Install it from the test link and try everything once, including buying Pro as a license tester.
4. **Testing → Closed testing** (needed for personal developer accounts made after 13 Nov 2023): create a track, add **at least 12 testers** (their Gmail addresses), upload the same AAB, roll out, and send them the opt-in link. They must **stay opted in for 14 days in a row**. Give them the coupon code so they can use Pro. Try not to upload new builds during these 14 days.
5. After 14 days: **Dashboard → Apply for production access** and answer the questions about your test (what testers did, what you fixed, why the app is ready).
6. Once approved: send your 4 AdMob IDs, get the production AAB (higher versionCode, real ads), then **Production → Create release** → upload it → submit for review.

---

## 6. Every future update
1. Increase `versionCode` (and `versionName`) in `app/build.gradle.kts`.
2. Build the release bundle and sign it with **the same** `spacebachao-upload.jks`.
3. Upload to Play Console.
