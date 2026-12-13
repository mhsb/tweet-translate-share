# tweet-translate-share (فرامرزیار)

Personal-use Android app. Share a tweet from the X/Twitter app → the app builds a tweet card image and a Persian translation → send both to the Eitaa app with Android Share, where you add your commentary and post.

## Workflow

1. In the X app, tap **Share** on a tweet and pick **فرامرزیار**.
2. The app fetches the tweet (public fxtwitter API), translates it through **your** AI provider (configured in Settings), and renders a PNG card (original text, photos, quote tweet; no translation inside the image).
3. Preview: check/edit the Persian translation, then tap **ارسال به ایتا** (the caption is also copied to the clipboard) or **کپی ترجمه**.

## Install on your phone (no GitHub login needed)

1. Open this link in your phone browser:
   https://github.com/mhsb/tweet-translate-share/releases/download/latest/tweet-translate-share.apk
2. Download the APK. If asked, allow **Install unknown apps** for that browser.
3. Install. Future updates install over the old version (the signing key is fixed).
4. Open the app, go to **Settings** (⚙), and enter your **Base URL**, **API format**, **API key**, and **model name** from your reseller. Tap **Test connection**.

### Signing key — read this

The release signing key (`app/release.jks`) and its password are **intentionally public** in this repository so that every CI build is signed identically and updates install without uninstalling. This is a **personal-use** key: do not reuse it for anything else, and **do not publish this app on Google Play** (or any store) with it.

## Configuration (all in the app, nothing hardcoded)

- The API key is typed into the app at runtime and stored with `EncryptedSharedPreferences`. It is never in the source, `BuildConfig`, logs, or this repository.
- Base URL is free text (e.g. `https://example.ir/v1`). Two formats are supported:
  - **OpenAI-compatible**: `POST {base}/chat/completions`, `Authorization: Bearer <key>`.
  - **Anthropic-compatible**: `POST {base}/messages`, `x-api-key` and `anthropic-version: 2023-06-01`.
- Optional extra header (name/value) for resellers that need one.
- The translation prompt is editable. Default: translate to natural Persian, keep @mentions, #hashtags, URLs, numbers and names, output only the translation.
- Settings also include: card theme (light/dark), preferred share package (empty = chooser), caption length limit (default 1000), "send photos separately", and "append original tweet URL to caption" (off by default).
- **Post signature** (channel signature, join link, etc.): free multi-line text added at the very end of the Eitaa caption, after the optional tweet URL. Empty = nothing is added. It counts toward the caption length limit.

## Share flow

The share target is an **invisible 1x1 window** (`ShareReceiverActivity`), so the app the tweet was shared from stays visible and usable. The main app window itself is fully opaque.

- **Three modes (Settings → حالت دریافت توییت):** quick (default), normal and reading (below).
- **Quick mode (default):** with a working key everything runs in the background. One notification is shown and **replaced at every step** (fetching, translating, rendering), and at the end only the Android share sheet for Eitaa opens (card plus caption, with your default channel signature). The app asks for the notification permission once (Android 13+); without it the flow still works, just silently. If the share sheet cannot open at that moment (you left the app), a "card is ready" notification is shown; tap it to open the share sheet.
- **Normal mode:** a full waiting page, then the preview screen where you can edit the translation, add a note and change the signature.
- **No key, or the key does not work** (empty settings, bad key, quota, network): a **bottom panel opens over the app the tweet was shared from**. It only has one button, **ارسال دستی به هوش مصنوعی**. A ready-made prompt is already on the clipboard; the button opens the Android share sheet so you can send it to any AI chat app. Copy the answer and come back: if it has the requested format it is picked up from the clipboard automatically (Android only allows reading it while the panel is in the foreground), and the flow continues (quick mode: notifications and the share sheet; otherwise the preview). A plain answer without markers is also accepted right after you pressed the button when only one part is expected.

Answer format requested from the AI (only the sections that need translation are requested):

```
[[TWEET]]
<Persian translation of the tweet>
[[QUOTE]]
<Persian translation of the quoted tweet>
```

### Reading mode (حالت توییت‌خوانی)

Sharing a tweet only **queues** it (a short toast confirms it; nothing else opens, so you stay in X). The queue is stored on the phone and worked off in the background, one tweet at a time: fetch, then translate with your key.

Open the app later to find the queue:
- **صف انتظار / بایگانی / لینک جدید** tabs. Each card shows the status, the original, the translation and a **ارسال به ایتا** button (card is built on demand, then the Eitaa share sheet opens). **ویرایش** opens the usual preview screen (translation, note, signature) for that tweet.
- **Swipe right** to archive (inside the archive: back to the queue), **swipe left** to delete. A snackbar offers **واگرد** (undo).
- Tweets that were sent keep a "ارسال‌شده" chip; archive or delete them yourself.
- **No key / key failed:** the tweet waits as "منتظر ترجمهٔ دستی". **ترجمه همه** copies one prompt with all of them as a JSON array and opens the share sheet for an AI app. The prompt says that every tweet must be translated independently of the others and asks for a JSON array back (`[{"id":1,"tweet":"…","quote":"…"}]`). Copy the answer, return to the app: it is applied automatically (or paste it in the sheet). Only complete items are applied; the rest stay waiting.
- **Reply threads:** when the shared tweet is a reply, the tweet it replies to is fetched, translated together with it, shown above it on the card (thread connector) and included in the prompts (`[[PARENT]]`, JSON key `parent`). Quote tweets are handled the same way, and every prompt names the author of each tweet.
- A tweet that is already Persian needs no translation and is ready at once. Sharing the same tweet twice is ignored.

Background work runs while the app process is alive; if Android kills the process, unfinished tweets continue the next time the app opens.

## Settings

Every change is saved immediately (there is no save button). Reading mode is the default. «عبارت پیش از توضیح» (default «پ.ن.») is put before the optional note in the post.

## Preview screen

Under the card: **ترجمه فارسی**, an optional separate **توضیح** (your own note), and **امضای کانال** (prefilled from Settings, editable for this post only). The Eitaa post is built as translation, note, optional tweet URL, signature (always last) and counted against the caption limit. In quick mode there is no preview, so no note is added and the default signature is used.

## Build

Requirements: JDK 17, Android SDK (API 35), Gradle 8.9. Or open the folder in Android Studio and let it create the Gradle wrapper.

```bash
gradle :app:assembleRelease
# APK: app/build/outputs/apk/release/app-release.apk
```

CI (`.github/workflows/build.yml`) runs on every push to `main`:
- builds the signed release APK (`versionCode` = run number, `versionName` = `1.0.<run_number>`),
- moves the `latest` tag to the commit, replaces the `latest` pre-release and its `tweet-translate-share.apk` asset (`--clobber`),
- uploads the APK also as a workflow artifact.

The workflow makes no commits, so it cannot trigger itself in a loop.

### Optional: nicer Persian font on the card

Put a TTF (e.g. Vazir) at `app/src/main/assets/fonts/card.ttf`. If it is missing, the system font is used.

### Tuning the card design

All card sizes and colors are in `app/src/main/java/ir/sheibah/tweettranslateshare/card/CardLayout.kt`. Block layout is in `CardRenderer.kt`.

## Manual test checklist

- [ ] Share a text-only tweet.
- [ ] Share a tweet with 1 photo and a tweet with 4 photos.
- [ ] Share a quote tweet (quote is boxed and its translation labeled).
- [ ] Share a video tweet (only the thumbnail is used, with a play badge).
- [ ] Share an Arabic/Persian tweet (Persian is not re-translated).
- [ ] Share a tweet with emoji and mixed RTL/LTR lines.
- [ ] Check what Eitaa does with image + EXTRA_TEXT (does the caption appear?) and with the clipboard fallback. Then fill in `preferred package` once known.
- [ ] Send a translation longer than the caption limit: the warning appears and "separate messages" works.
- [ ] Test connection with a correct key and with a wrong key.
- [ ] Install build N, then build N+1 from CI, and confirm the update installs without uninstalling.

## Assumptions

- Package name `ir.sheibah.tweettranslateshare` (change `applicationId` and `namespace` in `app/build.gradle.kts` if you prefer another).
- Eitaa's caption limit is unknown; default 1000 characters is a guess and can be changed in Settings.
- Persian detection is a heuristic: text with Persian-only letters (پ چ ژ گ ک ی) and few Latin letters is treated as already Persian.
- Video tweets: only the thumbnail is shared; the video is never downloaded.

---

## فارسی

**فرامرزیار** یک برنامه شخصی اندروید است. توییت را در برنامه ایکس «اشتراک‌گذاری» کنید و «فرامرزیار» را انتخاب کنید. برنامه تصویر کارت توییت و ترجمه فارسی را می‌سازد و با «ارسال به ایتا» به برنامه ایتا می‌فرستد؛ کپشن هم در کلیپ‌بورد کپی می‌شود.

**نصب:** لینک APK بالا را در مرورگر گوشی باز کنید، فایل را دانلود و نصب کنید (در صورت خواستن، «نصب برنامه‌های ناشناس» را برای مرورگر فعال کنید). به‌روزرسانی‌ها روی نسخه قبلی نصب می‌شوند.

**تنظیمات:** در بخش تنظیمات (⚙) آدرس پایه، فرمت API، کلید API و نام مدل فروشنده‌تان را وارد کنید و «تست اتصال» را بزنید. کلید فقط روی گوشی ذخیره می‌شود و در مخزن کد نیست.

**یادآوری:** کلید امضای این برنامه عمومی است و فقط برای استفاده شخصی است؛ آن را در گوگل‌پلی یا هیچ فروشگاه دیگری منتشر نکنید.
