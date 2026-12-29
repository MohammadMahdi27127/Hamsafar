# سند محصول و معماری فنی ماژول «هم‌سفر صوتی»
## Personal Wake Word, Voice Authentication & Android Device Companion

- **پروژه:** Hamsafar
- **مخزن بررسی‌شده:** `MohammadMahdi27127/Hamsafar`
- **شاخه مبنا:** `main`
- **تاریخ تهیه:** ۲۸ دسامبر ۲۰۲۶
- **وضعیت:** پیشنهاد معماری؛ هنوز پیاده‌سازی یا تأیید نهایی نشده است.

# 1. خلاصه اجرایی

هدف، اضافه‌کردن قابلیتی است که کاربر با یک عبارت بیدارباش اختصاصی مانند «نوچه» دستیار را فعال کند. کاربر عبارت را خودش انتخاب می‌کند و نمونه‌های صوتی آن را با صدای خودش ثبت می‌کند. پس از تشخیص عبارت، رابط هم‌سفر ظاهر می‌شود، فرمان را دریافت می‌کند و درخواست را به Central Agent فعلی می‌سپارد تا با ابزارهای مجاز Android یا Backend اجرا شود.

سه بخش این قابلیت سطح امکان‌پذیری متفاوت دارند:

1. **تشخیص عبارت با صدای ثبت‌شده کاربر:** از نظر فنی شدنی است؛ با Keyword Spotting محلی و مرحله دوم Speaker Verification. این «کلون‌کردن صدای کاربر» نیست.
2. **فعال‌ماندن هنگام خاموشی صفحه یا پس‌زمینه:** با معماری درست Android و ترجیحاً انتخاب هم‌سفر به‌عنوان دستیار پیش‌فرض قابل اتکاتر است. سرویس میکروفن عادی را نمی‌توان آزادانه از پس‌زمینه یا پس از Boot شروع کرد.
3. **کنترل هر اپلیکیشن و انجام هر کار در UI آن:** نامحدود شدنی نیست. اولویت باید API رسمی، Intent، Deep Link، ابزارهای خود هم‌سفر و تأیید کاربر باشد. Accessibility API نیز برای Agent خودمختار محدودیت جدی دارد.

**تصمیم معماری:** این قابلیت نباید Agent مستقل جدید بسازد. باید لایه صوتی و اجرای محلی به Central Agent فعلی متصل شود. Central Agent همچنان مالک Policy، ثبت Run، انتخاب Tool، تأیید و اجرای امن باقی می‌ماند.

## 1.1 تعریف محصول

«هم‌سفر صوتی» رابط hands-free و همیشه‌در‌دسترس دستیار است که:
- نام و عبارت بیدارباش آن را کاربر تعیین می‌کند.
- عبارت را با نمونه‌های صدای همان کاربر ثبت می‌کند.
- در محدوده مجاز Android، عبارت را روی دستگاه تشخیص می‌دهد.
- صدای خام را برای Wake Word به‌طور پیش‌فرض به سرور نمی‌فرستد.
- پس از بیدارباش، درخواست طبیعی کاربر را دریافت می‌کند.
- درخواست را به قابلیت‌های فعلی و ابزارهای مجاز دستگاه مسیریابی می‌کند.
- عملیات حساس را بدون تأیید لازم انجام نمی‌دهد.
- وضعیت میکروفن و اجرا را شفاف نشان می‌دهد.

## 1.2 اصطلاحات

| اصطلاح | معنی |
|---|---|
| Wake Word / Phrase | عبارت بیدارباش مانند «نوچه» |
| KWS | تشخیص محلی عبارت مشخص |
| Speaker Verification | بررسی تطابق گوینده با صدای ثبت‌شده |
| Voice Enrollment | ثبت نمونه‌های صوتی کاربر |
| VoiceInteractionService | API سیستمی Android برای دستیار منتخب و Hotwording |
| Foreground Service | سرویس قابل‌مشاهده با اعلان و محدودیت‌های نوع سرویس |
| Overlay | رابط شناور روی سایر صفحه‌ها |
| AccessibilityService | API دسترس‌پذیری؛ نه مجوز عمومی دورزدن محدودیت‌های Android |
| Central Agent | عامل مرکزی فعلی هم‌سفر |

# 2. بررسی وضعیت فعلی مخزن هم‌سفر

این بررسی بر اساس ساختار و فایل‌های قابل‌خواندن شاخه `main` است. وجود کلاس به‌تنهایی اثبات نمی‌کند قابلیت در دستگاه واقعی یا Production کار می‌کند.

## 2.1 بخش‌های مرتبط موجود

- `android/app/`
- `android/core/permissions/`
- `android/core/tool-api/`
- `android/core/tool-runtime/`
- `android/feature/chat/`
- `android/feature/sms/`
- `android/feature/calendar/`
- `android/feature/scanner/`
- `android/feature/search/`
- `backend/app/agent/`
- `backend/app/feature/research/`
- `backend/app/db/models/`
- `backend/migrations/`

درخت مخزن در زمان بررسی ۶۰۹ فایل در ۲۷۳ مسیر پوشه‌ای داشت.

## 2.2 قابلیت‌هایی که باید دوباره استفاده شوند

### Chat و Voice Mode

فایل‌های مرتبط:
- `android/feature/chat/src/main/kotlin/app/hamsafar/android/feature/chat/VoiceMode.kt`
- `android/feature/chat/src/main/kotlin/app/hamsafar/android/feature/chat/VoiceModeUi.kt`

Voice Mode فعلی چرخه نوبتی دارد:

`IDLE → LISTENING → TRANSCRIBING → SENDING → WAITING_FOR_AI → SPEAKING → READY_FOR_NEXT_TURN`

این برای مکالمه‌ای که کاربر آغاز می‌کند مناسب است، اما به‌تنهایی Wake Word همیشه‌فعال، تشخیص گوینده، سرویس پس‌زمینه یا Overlay را فراهم نمی‌کند.

**تصمیم:** Voice Mode حفظ و برای دریافت فرمان پس از بیدارباش استفاده شود؛ موتور Wake Word جداگانه ساخته شود.

### Permission Gateway

فایل: `android/core/permissions/src/main/kotlin/PermissionGateway.kt`

این لایه مرز مرکزی وضعیت و درخواست مجوزهاست. درخواست مجوز باید از UI باشد، نه از اجرای Tool پس‌زمینه. نبود مجوز باید به نتیجه نامعلوم/ممنوع منجر شود، نه موفقیت فرضی.

**تصمیم:** مجوزهای جدید Voice از Permission Gateway و UI راه‌اندازی عبور کنند.

### Central Agent و Tool Runtime

فایل‌های مهم:
- `backend/app/agent/orchestrator.py`
- `backend/app/agent/tool_registry.py`
- `backend/app/agent/tool_dispatcher.py`
- `backend/app/agent/policy_engine.py`
- `backend/app/agent/composition.py`
- `backend/app/agent/confirmation_service.py`

معماری فعلی یک Central Agent دارد. Toolها نسخه‌دار و allowlist هستند. Policy مستقل از مدل، مجوز، مقصد اجرا، ریسک و تأیید را بررسی می‌کند.

**تصمیم:** ماژول صوتی Agent موازی نسازد. فرمان صوتی پس از تبدیل به متن از مسیر موجود Agent وارد شود.

### SMS

SMS در Android ابزارها، ذخیره‌سازی محلی، دریافت رویداد و پردازش پس‌زمینه دارد. `SmsTools.kt` ابزارهای محلی را به Central Agent وصل می‌کند.

**تصمیم:** «پیام‌های جدیدم را بخوان» از همین قابلیت‌ها استفاده کند؛ مسیر دوم برای خواندن پیامک ساخته نشود. دسترسی SMS همچنان تابع محدودیت Default Assistant/Default SMS و سیاست Google Play است.

### Scanner

Scanner از MediaStore، Usage Access و Package Visibility استفاده می‌کند. `PACKAGE_USAGE_STATS` برای زمان/الگوی استفاده است، نه اندازه Storage. برای اندازه بسته نصب‌شده می‌توان از PackageManager در محدوده مجاز استفاده کرد؛ داده و Cache خصوصی سایر اپ‌ها قابل‌خواندن عمومی نیست.

**تصمیم:** خروجی Scanner باید نوع داده را دقیق مشخص کند؛ Usage Stats به‌عنوان فضای مصرفی گزارش نشود.

### Search / Research

Android Search از `SearchRepository` به `/api/v1/research/jobs` وصل می‌شود. Backend نیز Research Engine، Provider، Parser، Safe Fetcher و Evidence دارد.

**تصمیم:** «قیمت را در دیوار جست‌وجو کن» ابتدا از Research Engine فعلی استفاده کند. بازکردن Chrome یک انتخاب UX است، نه پیش‌نیاز جست‌وجو. اتوماسیون آزاد کلیک/خرید در سایت ثالث تضمین‌شده نیست.

## 2.3 شکاف‌های مشاهده‌شده

| قابلیت | وضعیت در فایل‌های بررسی‌شده | اقدام |
|---|---|---|
| Voice Mode نوبتی | موجود | استفاده مجدد |
| Wake Word محلی دائمی | مشاهده نشد | ماژول جدید |
| ثبت صدای اختصاصی | مشاهده نشد | Enrollment محلی |
| Speaker Verification | مشاهده نشد | مدل محلی |
| VoiceInteractionService | در Manifest فعلی مشاهده نشد | پیاده‌سازی و Role |
| Assistant Overlay/Session | در Manifest فعلی دیده نشد | طراحی Session UI |
| Microphone FGS | در Manifest فعلی تعریف نشده | فقط در مسیر مجاز |
| ورودی صوتی به Agent | اجزای Agent موجودند | Voice Adapter |
| کنترل عمومی اپ ثالث | تضمین‌شده نیست | API/Intent/Deep Link |

این جدول «عدم مشاهده در فایل‌های بررسی‌شده» را نشان می‌دهد، نه اثبات قطعی نبود هر پیاده‌سازی در تمام فایل‌ها.

## 2.4 فایل‌هایی که احتمالاً تغییر می‌کنند

| مسیر | تغییر |
|---|---|
| `android/settings.gradle.kts` | افزودن `:feature:voice-companion` |
| `android/app/build.gradle.kts` | اتصال Feature و DI |
| `android/app/src/main/AndroidManifest.xml` | سرویس دستیار، مجوزها و metadata |
| `android/app/src/main/kotlin/MainActivity.kt` | صفحات Setup و Settings |
| `android/core/permissions/` | شناسه مجوزهای Voice/Assistant/Overlay |
| `android/feature/chat/` | اتصال به VoiceMode موجود |
| `android/feature/sms/` | استفاده از ابزارهای پیامک موجود |
| `android/feature/scanner/` | ابزارهای اطلاعات دستگاه |
| `android/feature/search/` | اتصال به SearchController |
| `backend/app/agent/composition.py` | ثبت Toolهای موردنیاز |
| `backend/app/api/v1/router.py` | Router تنظیمات Voice |
| `backend/app/db/models/` | مدل‌های تنظیمات و پروفایل |
| `backend/migrations/versions/` | Migration جدید |
| `docs/architecture/contracts/OPENAPI.yaml` | قرارداد API |

# 3. امکان‌پذیری واقعی Android

## 3.1 دستیار پیش‌فرض

برای تجربه نزدیک به دستیارهای سیستمی، مسیر اصلی باید `VoiceInteractionService` باشد. Android مستند می‌کند که VoiceInteractionService منتخب سیستم برای قابلیت‌هایی مانند Hotwording در پس‌زمینه زنده نگه داشته می‌شود.

کاربر باید آگاهانه هم‌سفر را به‌عنوان دستیار دیجیتال پیش‌فرض انتخاب کند. اپلیکیشن نمی‌تواند بی‌اجازه خودش این نقش را تصاحب کند.

جریان پیشنهادی:
1. کاربر قابلیت را فعال می‌کند.
2. هم‌سفر توضیح می‌دهد که برای Hotword پس‌زمینه باید دستیار پیش‌فرض شود.
3. هم‌سفر درخواست رسمی انتخاب Role را نمایش می‌دهد.
4. کاربر در UI سیستمی انتخاب را تأیید می‌کند.
5. VoiceInteractionService و Session فعال می‌شوند.
6. اگر نقش لغو یا به دستیار دیگری واگذار شود، Hotword متوقف و وضعیت اصلاح می‌شود.

انتخاب دستیار پیش‌فرض به معنی دسترسی نامحدود به همه داده‌ها یا اپ‌ها نیست.

## 3.2 محدودیت میکروفن و Foreground Service

`RECORD_AUDIO` در Manifest فعلی وجود دارد، اما این مجوز اجازه ضبط نامحدود پس‌زمینه نیست.

برای Target Android 12 به بالا، شروع Foreground Service از پس‌زمینه محدود است. از Android 14 به بعد، سرویس نوع `microphone` پیش‌نیازهای while-in-use دارد و در حالت عادی نمی‌توان آن را از پس‌زمینه یا `BOOT_COMPLETED` شروع کرد.

بنابراین:
- راه‌حل «یک Service بسازیم و بعد از روشن‌شدن گوشی میکروفن را دائماً روشن کنیم» قابل اتکا نیست.
- `BOOT_COMPLETED` نباید برای دورزدن محدودیت میکروفن استفاده شود.
- مسیر VoiceInteractionService منتخب سیستم باید مبنای Hotword باشد.
- اگر Role در دستگاه موجود نباشد، حالت جایگزین محدود باشد: شروع از اپ، اعلان دائمی یا ویجت؛ نه Hotword تضمینی.
- Battery Saver، محدودیت OEM، Force Stop و قطع سرویس ممکن است تجربه را مختل کنند.

## 3.3 صفحه خاموش و قفل

سه حالت متفاوت‌اند:

1. **صفحه روشن و اپ دیگر:** Session یا رابط شناور در محدوده APIها ممکن است.
2. **صفحه قفل و نمایشگر روشن:** نمایش محتوای مجاز باید با سیاست امنیتی Lock Screen آزمایش شود؛ پیام خصوصی نباید ناخواسته آشکار شود.
3. **نمایشگر خاموش:** Overlay روی صفحه خاموش کاربردی ندارد. سیستم ممکن است Hotword را تشخیص دهد و Session را آغاز کند، اما روشن‌کردن نمایشگر و بازکردن قفل تابع سیستم است. هم‌سفر نباید قفل امن را دور بزند.

## 3.4 Overlay یا Assistant Session؟

اولویت با Session رسمی دستیار Android است. `SYSTEM_ALERT_WINDOW` فقط در صورت ضرورت واقعی و UX قابل دفاع بررسی شود. Overlay مجوز ویژه و حساس دارد و نباید روی صفحه پرداخت یا مجوزهای سیستم به شکل گمراه‌کننده قرار گیرد.

## 3.5 Accessibility و Google Play

Accessibility API مجوز آزاد برای کلیک و خواندن عمومی همه اپ‌ها نیست. سیاست Google Play استفاده از آن را برای Agentهایی که خودمختارانه برنامه‌ریزی و اجرا می‌کنند محدود/ممنوع می‌کند. اپ عمومی نیز نباید خود را به‌اشتباه ابزار دسترس‌پذیری معرفی کند.

معماری هم‌سفر نباید به AccessibilityService به‌عنوان موتور اصلی «هر کاری در هر اپی» وابسته شود. هر استفاده محدود احتمالی نیازمند هدف روشن، disclosure، رضایت، declaration لازم و رعایت محدودیت‌هاست.

# 4. تشخیص عبارت با صدای خود کاربر

## 4.1 دو مسئله مستقل

- تشخیص عبارت مشخص‌شده؛
- تشخیص اینکه گوینده همان فرد ثبت‌نام‌شده است.

KWS ممکن است «نوچه» را از صدای هر فردی تشخیص دهد. برای محدودکردن فعال‌سازی به صاحب پروفایل، Speaker Verification لازم است.

این سامانه صدای کاربر را Clone نمی‌کند؛ نمونه‌های صوتی برای تشخیص عبارت و مقایسه ویژگی‌های گوینده استفاده می‌شوند.

## 4.2 Pipeline

`Microphone PCM → VAD/Noise Gate → Wake Phrase KWS → Speaker Verification → Confidence Gate → Assistant Session`

1. دریافت فریم صوتی از منبع مجاز Android.
2. تشخیص گفتار و حذف سکوت.
3. تشخیص عبارت اختصاصی.
4. استخراج embedding و مقایسه با پروفایل.
5. پذیرش فقط در صورت عبور هر دو امتیاز از آستانه.
6. توقف/تغییر حالت Wake Listener و آغاز Session.
7. نمایش موج صوتی و وضعیت شنیدن.

## 4.3 Enrollment

صفحه Setup باید:
- رضایت و کاربرد میکروفن را توضیح دهد.
- نام نمایشی و عبارت را بگیرد.
- چند نمونه در لحن و فاصله طبیعی ضبط کند.
- نمونه نویزی یا تلفظ نامشخص را رد کند.
- کیفیت و نتیجه تست را نمایش دهد.
- امکان حذف و ثبت مجدد بدهد.

پیشنهاد اولیه ۸ تا ۱۵ نمونه باکیفیت است؛ تعداد نهایی باید بر اساس مدل و آزمون میدانی تعیین شود و تضمین دقت نیست.

## 4.4 عبارت کوتاه

«نوچه» کوتاه است و ممکن است با واژه‌های روزمره اشتباه شود. عبارت یک‌کلمه‌ای احتمال خطای بیشتری دارد.

- عبارت دلخواه با اعتبارسنجی کیفیت پذیرفته شود.
- برای عبارت‌های کوتاه/پرتکرار هشدار داده شود.
- امکان «نام + کلمه بیدارباش» وجود داشته باشد.
- حساسیت قابل تنظیم باشد؛ اما تنظیمات نباید باعث False Accept زیاد شود.

## 4.5 امنیت صدا

- KWS و Speaker Verification محلی باشند.
- صدای خام به Backend ارسال نشود.
- Bufferها پس از پردازش حذف شوند.
- embedding داده بیومتریک حساس است؛ رمزگذاری با Android Keystore و حذف با حذف پروفایل لازم است.
- صدا برای تبلیغات یا آموزش مدل عمومی استفاده نشود.
- نشانگر سیستمی میکروفن و کنترل خاموشی روشن باشد.
- Speaker Verification احراز هویت قطعی پرداخت نیست؛ عملیات حساس نیازمند تأیید سیستمی است.
- Replay صدای ضبط‌شده ممکن است مدل را فریب دهد؛ liveness و anti-replay باید جداگانه سنجیده شود.

# 5. معماری کلان

## 5.1 اصل

Voice Companion مسئول بیدارباش، ورودی صوتی، تجربه تعاملی و تحویل فرمان است. فهم نیت، انتخاب ابزار، Policy، تأیید، اجرای Tool و ذخیره وضعیت بر عهده Central Agent فعلی می‌ماند.

```mermaid
flowchart TD
    A[VoiceInteractionService] --> B[Local Audio Pipeline]
    B --> C[Wake Phrase KWS]
    C --> D[Speaker Verification]
    D --> E[Assistant Session UI]
    E --> F[Speech Recognition]
    F --> G[Voice Command Adapter]
    G --> H[Existing Central Agent API]
    H --> I[Intent and Planning]
    I --> J[Policy Engine]
    J --> K{Permission and Risk}
    K -->|Allowed| L[Tool Dispatcher]
    K -->|Needs approval| M[Confirmation UI]
    M --> L
    L --> N[Android Local Tools]
    L --> O[Backend Tools]
    N --> P[Structured Result]
    O --> P
    P --> Q[Text, TTS and UI]
```

## 5.2 Android Feature

مسیر:

`android/feature/voice-companion/`

Namespace:

`app.hamsafar.android.feature.voicecompanion`

اجزا:
| جزء | مسئولیت |
|---|---|
| `WakePhraseEngine` | KWS محلی |
| `SpeakerVerifier` | تأیید گوینده |
| `VoiceEnrollmentManager` | ثبت/حذف پروفایل |
| `AudioCaptureCoordinator` | مدیریت lifecycle میکروفن |
| `VoiceInteractionServiceImpl` | اتصال به API دستیار |
| `VoiceSessionController` | مدیریت مکالمه |
| `SpeechRecognitionAdapter` | گفتار به متن |
| `VoiceCommandAdapter` | اتصال متن به Agent Run |
| `AssistantOverlayController` | UI شناور در حالت مجاز |
| `VoiceSettingsRepository` | تنظیمات |
| `VoicePrivacyController` | رضایت، خاموشی و حذف |
| `VoiceTelemetry` | رویدادهای غیرحساس |

وابستگی‌ها از طریق `core/permissions`، `core/tool-api`، `core/tool-runtime` و Featureهای موجود باشد؛ وابستگی دوری بین Featureها ایجاد نشود.

## 5.3 Backend

Backend در مسیر دائمی صوت قرار نمی‌گیرد. فقط تنظیمات حساب، رضایت، همگام‌سازی Metadata و اجرای Agent را مدیریت می‌کند.

- Voice Settings API
- Device Profile Service
- Consent/Audit Service
- اتصال فرمان متنی‌شده به Agent Run
- Metadata حداقلی Session
- Retention مشخص

Endpoint استریم دائمی میکروفن در MVP ساخته نشود.

## 5.4 جریان فرمان

1. KWS محلی عبارت را تشخیص می‌دهد.
2. Speaker Verification گوینده را بررسی می‌کند.
3. Assistant Session باز می‌شود.
4. گفتار به متن تبدیل می‌شود.
5. متن فرمان نمایش داده می‌شود.
6. فرمان با `conversation_id`، `device_id` و idempotency به Agent فعلی می‌رود.
7. Agent Tool را پیشنهاد می‌کند.
8. Registry و Policy مجوز، مالکیت، ریسک و تأیید را بررسی می‌کنند.
9. Tool محلی یا Backend اجرا می‌شود.
10. نتیجه ساختاریافته برمی‌گردد.
11. TTS و UI پاسخ را ارائه می‌کنند.
12. Session بسته یا برای فرمان بعدی آماده می‌شود.

# 6. طراحی UX و UI

## 6.1 Setup

صفحه «فعال‌سازی هم‌سفر صوتی» شامل:
- معرفی قابلیت و محدودیت Android؛
- انتخاب نام نمایشی؛
- تعیین عبارت بیدارباش؛
- تست تلفظ؛
- ثبت نمونه صدا؛
- سنجش کیفیت؛
- توضیح پردازش محلی؛
- انتخاب دستیار پیش‌فرض؛
- درخواست مجوزها هنگام نیاز.

## 6.2 رابط شناور

- Orb یا نشان اختصاصی هم‌سفر؛
- موج صوتی هنگام شنیدن؛
- وضعیت «در حال شنیدن»، «در حال فکرکردن»، «در حال اجرا»، «نیازمند تأیید»؛
- متن زنده گفتار؛
- دکمه قطع میکروفن؛
- دکمه بستن Session؛
- کارت تأیید برای عملیات حساس.

| وضعیت | نمایش |
|---|---|
| Hotword armed | نشان کم‌مزاحمت و وضعیت فعال |
| Wake detected | انیمیشن کوتاه |
| Listening | موج و نشانگر میکروفن |
| Processing | متن فرمان و پردازش |
| Executing | نام عملیات |
| Confirmation | کارت تأیید/رد |
| Speaking | موج خروجی و متن پاسخ |
| Error | پیام و راه بازیابی |
| Mic disabled | وضعیت خاموش و علت |

## 6.3 تنظیمات

- فعال/غیرفعال Hotword؛
- نام و عبارت بیدارباش؛
- ثبت مجدد صدا؛
- وضعیت Speaker Verification؛
- حالت فعال‌سازی؛
- رفتار Lock Screen؛
- زبان تشخیص گفتار؛
- پاسخ صوتی و سطح صدا؛
- مکالمه پیوسته؛
- Timeout؛
- تاریخچه فرمان‌ها؛
- حذف داده و پروفایل.

## 6.4 مکالمه پیوسته

MVP می‌تواند پس از بیدارباش یک فرمان بگیرد و سپس با Timeout، فرمان پایان یا دکمه پایان بسته شود. در Session فعال، KWS و مکالمه نباید هم‌زمان و بدون هماهنگی یک میکروفن را تصاحب کنند؛ Audio Coordinator باید مالک واحد باشد.

# 7. ماتریس سناریوها

| درخواست | مسیر مناسب | امکان‌پذیری/محدودیت |
|---|---|---|
| پیام‌های جدید را بخوان | SMS/Gmail موجود + TTS | SMS تابع مجوز و سیاست؛ Gmail تابع OAuth |
| محمد این هفته چند بار زنگ زده؟ | Call Log Tool | `READ_CALL_LOG` حساس و مشروط |
| کدام اپ فضای زیادی گرفته؟ | PackageManager/Scanner | APK قابل‌بررسی؛ داده خصوصی سایر اپ‌ها نه |
| Chrome و جست‌وجوی دیوار | Research Engine و در صورت نیاز Intent | جست‌وجو شدنی؛ اتوماسیون UI تضمین‌شده نیست |
| بهترین محصول را پیدا کن | Research + معیار + Evidence | شدنی با داده‌های قابل‌دسترسی؛ معیار «بهترین» باید مشخص شود |
| از اپ غذا سفارش بده | API رسمی یا Deep Link | بدون API سرویس، خودکارسازی کامل تضمین نیست؛ تأیید نهایی لازم |
| اپ بعدی را باز کن | Intent/PackageManager | بازکردن اپ ممکن؛ صفحه داخلی ممکن است محدود باشد |
| تنظیمات را باز کن | Intent به صفحه مشخص | بازکردن ممکن؛ تغییر تنظیمات تابع API و رضایت |

## 7.1 پیام‌ها

- از SMS Feature و Gmail Connector موجود استفاده شود.
- Notification Listener جایگزین عمومی تاریخچه پیام‌ها نیست.
- محتوای خصوصی روی Lock Screen فقط با تنظیم صریح کاربر خوانده شود.
- فیلتر فرستنده، بازه زمانی و پیام‌های خوانده‌نشده پشتیبانی شود.

## 7.2 سابقه تماس

- شمارش تماس‌ها به Call Log نیاز دارد.
- `READ_CALL_LOG` محدود است و Google Play دسترسی را برای نقش‌های Default Phone/Assistant و قابلیت اصلیِ واجد شرایط بررسی می‌کند.
- دورزدن محدودیت با استخراج غیرمجاز از Dialer ممنوع است.
- تطبیق نام مخاطب مجوز Contacts جداگانه می‌خواهد.
- پاسخ تعداد، بازه و منبع را نشان دهد.

## 7.3 فضای اپ‌ها

باید بین اندازه APK، داده و Cache، فضای قابل‌گزارش سیستم و زمان استفاده تفاوت گذاشت. `PACKAGE_USAGE_STATS` زمان استفاده است نه فضای ذخیره‌سازی. داده خصوصی سایر اپ‌ها قابل‌خواندن عمومی نیست. در صورت نیاز، صفحه App Info سیستم باز شود تا کاربر خودش بررسی کند.

## 7.4 جست‌وجو و خرید

- Research Engine موجود اولویت دارد.
- Safe Fetcher و محدودیت URL حفظ شوند.
- Chrome فقط به درخواست کاربر یا برای مشاهده صفحه باز شود.
- قیمت/موجودی همراه زمان مشاهده و URL منبع باشد.
- افزودن به سبد، سفارش و پرداخت نیازمند خلاصه و تأیید صریح است.
- اگر API رسمی وجود ندارد، مرحله نهایی به کاربر واگذار شود؛ موفقیت جعلی گزارش نشود.

# 8. ابزارهای Android پیشنهادی

Toolها باید نسخه‌دار، allowlist، دارای JSON Schema و بدون اجرای shell یا کد دلخواه باشند.

| Tool | Target | Permission | Risk | وظیفه |
|---|---|---|---|---|
| `device.launch_app.v1` | Android | Package visibility | low/medium | بازکردن اپ مجاز |
| `device.open_settings_page.v1` | Android | Intent مشخص | low | بازکردن صفحه تنظیمات |
| `device.list_installed_apps.v1` | Android | Package visibility | low | فهرست محدود اپ‌ها |
| `device.get_app_storage_summary.v1` | Android | APIهای مجاز | medium | اطلاعات Storage قابل‌دسترسی |
| `device.query_call_log.v1` | Android | READ_CALL_LOG | high | شمارش/فیلتر تماس |
| `device.search_contacts.v1` | Android | READ_CONTACTS | medium | تطبیق مخاطب |
| `device.read_recent_sms.v1` | Android | مجوز SMS مجاز | high | خواندن پیامک مجاز |
| `device.get_notifications.v1` | Android | Notification Listener | high | اعلان‌های مجاز |
| `research.search_web.v1` | Backend | Research policy | low/medium | جست‌وجوی وب |
| `research.search_domain.v1` | Backend | Research constraints | low/medium | جست‌وجوی دامنه |
| `device.open_url.v1` | Android | Intent | low | بازکردن URL |
| `commerce.prepare_order.v1` | Backend/API رسمی | حساب سرویس | high | آماده‌سازی سفارش |
| `commerce.confirm_order.v1` | Backend/API رسمی | تأیید صریح | critical | ثبت سفارش پس از تأیید |

برای هر Tool نام/نسخه، Schema، target، permission، risk، confirmation، timeout، idempotency، مالکیت user/device، خطا، Audit و تست تعریف شود.

# 9. Policy و تأیید

فرمان صوتی نباید محدودیت تأیید را حذف کند.

| سطح | نمونه | رفتار |
|---|---|---|
| Low | بازکردن اپ، جست‌وجوی عمومی | ممکن است بدون تأیید |
| Medium | خواندن داده شخصی | مجوز معتبر و disclosure |
| High | ارسال پیام، تماس، اشتراک فایل | تأیید صریح |
| Critical | پرداخت، سفارش نهایی، حذف گسترده | تأیید جداگانه و احراز هویت سیستم |

تأیید صوتی به‌تنهایی برای پرداخت کافی نیست. خلاصه مبلغ/آیتم/مقصد/آدرس نشان داده شود؛ دکمه تأیید و در صورت نیاز BiometricPrompt استفاده شود. تأیید یک‌بارمصرف و منقضی‌شونده باشد.

محتوای وب، پیامک، ایمیل و اعلان داده غیرقابل‌اعتماد است و نباید فرمان سیستمی تلقی شود. مدل نمی‌تواند مجوز بسازد؛ Tool فقط از Registry اجرا می‌شود و Policy مستقل باقی می‌ماند.

# 10. دیتابیس

## 10.1 اصل ذخیره‌سازی

اطلاعات تشخیص بیدارباش روی دستگاه بماند. Backend فقط تنظیمات و Metadata ضروری را نگه دارد. فایل صوتی خام و embedding به‌طور پیش‌فرض Sync نشوند.

Backend فعلی SQLAlchemy/Alembic است؛ Migration جدید باید سازگار و افزایشی باشد.

## 10.2 جداول Backend پیشنهادی

### `voice_companion_settings`

| ستون | نوع | شرح |
|---|---|---|
| `id` | UUID PK | شناسه |
| `user_id` | UUID FK | مالک |
| `enabled` | Boolean | فعال |
| `assistant_display_name` | VARCHAR(64) | نام نمایشی |
| `wake_phrase_label` | VARCHAR(128) | متن عبارت، نه صوت |
| `wake_mode` | VARCHAR(32) | assistant_role/foreground_only/manual |
| `response_voice_enabled` | Boolean | TTS |
| `continuous_session_enabled` | Boolean | چندنوبتی |
| `session_timeout_seconds` | Integer | Timeout |
| `created_at`, `updated_at` | timestamptz | زمان |
| `resource_version` | Integer | کنترل هم‌زمانی |

### `voice_device_profiles`

| ستون | نوع | شرح |
|---|---|---|
| `id` | UUID PK | شناسه |
| `user_id` | UUID FK | مالک |
| `device_id` | UUID FK | دستگاه |
| `enrollment_version` | Integer | نسخه ثبت |
| `model_id` | VARCHAR(100) | مدل |
| `profile_status` | VARCHAR(24) | pending/active/revoked |
| `threshold_config` | JSONB | پارامترهای نسخه‌دار |
| `last_verified_at` | timestamptz nullable | آخرین اعتبارسنجی |
| `created_at`, `revoked_at` | timestamptz | زمان |

Embedding صوتی در این جدول ذخیره نشود. اگر Sync بین دستگاه‌ها لازم شد، threat model جداگانه و رمزگذاری سمت کاربر طراحی شود؛ MVP هر دستگاه جداگانه Enrollment شود.

### `voice_consent_records`

- `id` UUID PK
- `user_id` UUID FK
- `device_id` UUID FK
- `consent_type` مثل hotword/audio_processing/notification
- `policy_version`
- `granted_at`
- `revoked_at`
- `source`

### `voice_session_events`

- `id` UUID PK
- `user_id` و `device_id`
- `session_id`
- `event_type`
- `agent_run_id` nullable
- `created_at`
- `metadata` JSONB حداقلی

Transcript کامل در این جدول ذخیره نشود؛ تاریخچه باید از سیاست موجود Conversation/Memory پیروی کند.

## 10.3 داده محلی Room

### `voice_local_profiles`
`profile_id`, `owner_key`, `device_id`, `wake_phrase_text`, `model_id`, `model_version`, `encrypted_embedding_blob` (فقط در صورت نیاز)، `enrollment_status`, `created_at`, `updated_at`.

### `voice_local_settings`
`owner_key`, `hotword_enabled`, `assistant_role_state`, `wake_sensitivity`, `speaker_verification_enabled`, `tts_enabled`, `continuous_session_enabled`, `session_timeout_seconds`, `lock_screen_behavior`, `updated_at`.

### `voice_local_audit`
`event_id`, `owner_key`, `session_id`, `event_type`, `tool_name`, `risk_level`, `approval_state`, `timestamp`, `safe_metadata`.

هیچ ستون دائمی برای PCM یا فایل صوتی خام ایجاد نشود.

## 10.4 Index و قید

- Unique مناسب برای `(user_id, device_id)` در پروفایل فعال.
- Index روی `(user_id, updated_at)` و `(device_id, created_at)`.
- FK و سیاست حذف روشن.
- Tenant isolation بر اساس user احراز‌شده، نه user_id بدنه درخواست.
- ETag/resource_version برای تغییرات.
- حذف داده محلی با Sign-out، لغو رضایت یا حذف پروفایل.

# 11. API پیشنهادی

Base path: `/api/v1`. این‌ها پیشنهادند، نه Endpointهای موجود.

| Method | Path | هدف |
|---|---|---|
| GET | `/voice/settings` | تنظیمات |
| PUT | `/voice/settings` | به‌روزرسانی با Version/ETag |
| POST | `/voice/devices/{device_id}/enrollment` | آغاز Enrollment |
| POST | `/voice/devices/{device_id}/enrollment/complete` | ثبت نتیجه/نسخه مدل بدون صوت |
| DELETE | `/voice/devices/{device_id}/profile` | حذف پروفایل |
| POST | `/voice/consents` | ثبت رضایت |
| DELETE | `/voice/consents/{consent_id}` | لغو رضایت |
| GET | `/voice/sessions` | تاریخچه Metadata در صورت فعال‌بودن |
| POST | `/agent/runs` | استفاده مجدد از مسیر Agent برای متن فرمان |

قواعد:
- Bearer auth موجود حفظ شود.
- مالک از Token استخراج شود.
- Idempotency برای عملیات تکرارپذیر.
- Error Envelope و request_id فعلی.
- Endpoint استریم دائمی میکروفن در MVP وجود نداشته باشد.
- Endpoint آپلود صوت خام وجود نداشته باشد.

# 12. امنیت و حریم خصوصی

- نشانگر سیستمی میکروفن و وضعیت سرویس آشکار باشد.
- کنترل توقف از UI و Notification در دسترس باشد.
- Buffer صوتی پس از پردازش حذف شود.
- صوت خام وارد Logcat، Crash Report یا Analytics نشود.
- Transcript فقط با تنظیم تاریخچه مکالمه ذخیره شود.
- داده پیام/تماس فقط برای همان فرمان و تحت سیاست روشن پردازش شود.
- حذف پروفایل باید embedding و داده وابسته را پاک کند.

| تهدید | کنترل |
|---|---|
| فعال‌شدن با صدای فرد دیگر | KWS + Speaker Verification |
| Replay صدای ضبط‌شده | anti-replay/liveness؛ عدم اتکا برای تراکنش |
| ضبط پنهانی | نشانگر، اعلان، Consent و توقف |
| Prompt Injection | مرزبندی داده غیرقابل‌اعتماد |
| اجرای دوباره پیام/سفارش | Idempotency و Confirmation |
| حساب دیگر روی دستگاه مشترک | owner_key و پاک‌سازی Sign-out |
| سرقت embedding | Keystore و عدم Sync پیش‌فرض |
| سوءاستفاده Overlay | حداقل مجوز و UI واضح |
| دسترسی بیش از حد به اپ ثالث | API رسمی و Tool allowlist |

# 13. خطا و بازیابی

کدهای خطا:
- `MIC_PERMISSION_DENIED`
- `ASSISTANT_ROLE_NOT_GRANTED`
- `WAKE_ENGINE_UNAVAILABLE`
- `MODEL_LOAD_FAILED`
- `ENROLLMENT_REQUIRED`
- `SPEAKER_MISMATCH`
- `LOW_WAKE_CONFIDENCE`
- `MICROPHONE_BUSY`
- `AUDIO_FOCUS_LOST`
- `DEVICE_RESTRICTED_BACKGROUND_START`
- `SESSION_TIMEOUT`
- `NETWORK_UNAVAILABLE`
- `AGENT_RUN_FAILED`
- `TOOL_PERMISSION_DENIED`
- `CONFIRMATION_EXPIRED`
- `DEVICE_TOOL_UNAVAILABLE`

در خطای Wake Engine، Hotword خاموش و وضعیت نشان داده شود. در قطع اینترنت فقط فرمان محلی امن اجرا شود. موفقیت Tool حدس زده نشود. پس از Process Death، Session حساس از وسط کار خودکار تکرار نشود. پس از Reboot فقط مسیر سیستمی مجاز استفاده شود؛ Microphone FGS از Boot Receiver شروع نشود.

# 14. تست و پذیرش

## 14.1 تست صوت

- صدای کاربر در سکوت و نویز؛
- فاصله و بلندی متفاوت؛
- سرعت و لحن متفاوت؛
- افراد دیگر با عبارت یکسان؛
- پخش صدای ضبط‌شده کاربر؛
- تلویزیون/پادکست و واژه مشابه؛
- خیابان، خودرو و باد؛
- زبان و لهجه هدف؛
- چند پروفایل روی یک دستگاه.

معیارها: FAR، FRR، latency، CPU، RAM، باتری، دقت در نویز. تا پیش از بنچمارک واقعی عدد تضمینی اعلام نشود.

## 14.2 تست Android

API 28 حداقل پروژه و نسخه‌های هدف انتشار؛ صفحه روشن، اپ دیگر، Lock Screen، نمایشگر خاموش، Reboot، Force Stop، Battery Saver، OEMهای مختلف، Role فعال/غیرفعال، میکروفن اشغال، مجوز لغوشده و تعویض حساب.

## 14.3 تست Agent

- Tool ناشناخته/نسخه اشتباه رد شود.
- مجوز نامعلوم مجاز تلقی نشود.
- Tool دستگاه فقط روی دستگاه مالک اجرا شود.
- High/Critical تأیید بخواهد.
- تأیید منقضی‌شده رد شود.
- Idempotency جلوی اجرای دوباره را بگیرد.
- خروجی مدل موفقیت Tool را جعل نکند.
- محتوای وب نتواند Tool جدید بسازد.

## 14.4 معیار پذیرش MVP

1. تنظیم نام و عبارت بیدارباش.
2. Enrollment محلی و حذف پروفایل.
3. اجرای KWS و Speaker Verification روی دستگاه هدف.
4. انتخاب رسمی دستیار یا نمایش محدودیت حالت جایگزین.
5. نمایش Session در حالت‌های پشتیبانی‌شده.
6. اتصال فرمان صوتی به Central Agent موجود.
7. اجرای سه سناریوی کم‌خطر: بازکردن اپ، جست‌وجوی وب، خواندن داده مجاز.
8. تأیید عملیات حساس.
9. توقف شنود و حذف داده.
10. گزارش مصرف باتری و FAR/FRR.
11. عدم ارسال صوت خام بدون رضایت و ضرورت.
12. مستندسازی محدودیت Play و مجوزها.

# 15. نقشه راه

## Phase 0 — Proof of Concept
- نمونه VoiceInteractionService؛
- بررسی Role Assistant روی دستگاه‌های هدف؛
- تست Hotword در Lock Screen و Reboot؛
- انتخاب مدل KWS و Verifier؛
- بررسی Play policy و مجوزها.

**خروجی:** PoC و ماتریس محدودیت دستگاه‌ها.

## Phase 1 — Enrollment و Wake Word
- Feature جدید؛
- Setup؛
- ثبت نمونه؛
- KWS محلی؛
- Speaker Verification؛
- ذخیره امن؛
- تست FAR/FRR.

## Phase 2 — Session و UI
- Session UI؛
- Listening/Thinking/Executing/Speaking؛
- Speech Recognition؛
- استفاده از VoiceMode موجود؛
- TTS؛
- Focus و Timeout؛
- اعلان توقف.

## Phase 3 — Central Agent و Tools
- VoiceCommandAdapter؛
- اتصال به Agent Run؛
- Tool Registry و Policy؛
- Launch App، Search، SMS و Scanner؛
- Confirmation UI و Audit.

## Phase 4 — داده حساس و اپ ثالث
- بررسی Default Assistant و Call Log/SMS؛
- Contacts/Notifications؛
- API رسمی و Deep Link؛
- آماده‌سازی سفارش؛
- تأیید نهایی و احراز هویت سیستم؛
- بررسی Play policy.

## Phase 5 — انتشار
- بهینه‌سازی باتری؛
- تست OEM؛
- تست امنیت و Replay؛
- End-to-End؛
- Privacy Policy و disclosure؛
- Play Console declaration و راهنمای کاربر.

# 16. پیش‌نیازها

## Android
- VoiceInteractionService و Session؛
- Role انتخاب دستیار؛
- RECORD_AUDIO؛
- Speech Recognition و TTS؛
- Foreground Service فقط در مسیر مجاز؛
- Notification؛
- مدل KWS و Speaker Verification؛
- Room و Keystore؛
- Compose UI.

## Backend
- Central Agent؛
- Auth و Device identity؛
- Tool Registry و Policy؛
- Confirmation؛
- Alembic؛
- API قراردادشده؛
- Audit؛
- Research Engine موجود.

## انتشار
- تصمیم Default Assistant؛
- کانال انتشار؛
- Consent و Privacy Policy؛
- ماتریس مجوزها؛
- زبان‌ها و دستگاه‌های هدف؛
- سیاست حذف داده.

# 17. تصمیم‌های نیازمند تأیید

1. **دستیار پیش‌فرض Android؟** پیشنهاد: بله، برای تجربه واقعی Hotword.
2. **کارکرد با صفحه خاموش؟** هدف بله، مشروط به پشتیبانی واقعی VoiceInteractionService روی دستگاه.
3. **ارسال صوت خام به سرور؟** پیشنهاد: خیر.
4. **عبارت دلخواه؟** بله، با اعتبارسنجی و هشدار.
5. **Speaker Verification؟** بله برای محدودکردن بیدارباش، نه به‌عنوان احراز هویت تراکنش.
6. **صدای خروجی هم‌سفر صدای کاربر باشد؟** این با تشخیص صدای کاربر متفاوت است. پیشنهاد فعلی: TTS قابل انتخاب؛ Voice Cloning خارج از دامنه این ماژول.
7. **مکالمه چندنوبتی؟** بله، با Timeout و فرمان پایان.
8. **خرید/پرداخت بدون تأیید؟** خیر؛ تأیید صریح نهایی اجباری.
9. **Accessibility موتور عمومی اپ‌ها باشد؟** خیر.
10. **Sync پروفایل صوتی بین دستگاه‌ها؟** MVP خیر؛ هر دستگاه جداگانه ثبت شود.

# 18. ریسک‌ها و Blockerها

| شناسه | ریسک | شدت | اقدام |
|---|---|---|---|
| VC-B01 | محدودیت Microphone FGS از پس‌زمینه/Boot | بحرانی | VoiceInteractionService |
| VC-B02 | انتخاب‌نشدن Default Assistant | بالا | UX نقش و fallback |
| VC-B03 | تفاوت OEMها در Hotword | بالا | ماتریس دستگاه |
| VC-B04 | خطای عبارت کوتاه/صدای مشابه | بالا | KWS + Verifier |
| VC-B05 | سیاست Accessibility | بحرانی | عدم اتکا به اتوماسیون عمومی |
| VC-B06 | سیاست SMS/Call Log | بحرانی | بررسی نقش و declaration |
| VC-B07 | عدم دسترسی به داده خصوصی اپ ثالث | بالا | API رسمی |
| VC-B08 | مصرف باتری | بالا | مدل کم‌مصرف و benchmark |
| VC-B09 | Replay | بالا | anti-replay و تأیید تراکنش |
| VC-B10 | افشای صوت/embedding | بحرانی | پردازش محلی و Keystore |
| VC-B11 | محدودیت Lock Screen | متوسط/بالا | تست و UX شفاف |
| VC-B12 | نبود API سفارش | بالا | Deep Link و واگذاری مرحله نهایی |

# 19. منابع رسمی

1. Android `VoiceInteractionService`:  
   https://developer.android.com/reference/android/service/voice/VoiceInteractionService
2. Android محدودیت شروع Foreground Service از پس‌زمینه:  
   https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start
3. Android انواع Foreground Service:  
   https://developer.android.com/develop/background-work/services/fgs/service-types
4. Google Play Accessibility API:  
   https://support.google.com/googleplay/android-developer/answer/10964491
5. Google Play مجوزهای حساس:  
   https://support.google.com/googleplay/android-developer/answer/16909972
6. Google Play SMS و Call Log:  
   https://support.google.com/googleplay/android-developer/answer/10208820

نکات مراجع:
- VoiceInteractionService منتخب سیستم برای Hotwording در پس‌زمینه زنده نگه داشته می‌شود.
- Microphone FGS تابع while-in-use است و شروع آن از پس‌زمینه/Boot در حالت عادی مجاز نیست.
- Accessibility API ابزار عمومی برای Agent خودمختار نیست.
- SMS و Call Log محدودشده‌اند و دسترسی Default Assistant نیز مشروط به واجد شرایط بودن و بررسی Play است.

# 20. جمع‌بندی

این قابلیت ارزش اضافه‌شدن دارد، اما باید لایه صوتی سیستم‌عامل‌محور باشد، نه اسکریپت شنود دائمی.

**معماری توصیه‌شده:**
- Android: `VoiceInteractionService` + KWS محلی + Speaker Verification + Session UI.
- Feature: `:feature:voice-companion`.
- Backend: استفاده مجدد از Central Agent، Tool Registry، Policy، Confirmation و Agent Run.
- Data: پروفایل محلی رمزگذاری‌شده؛ Backend فقط Metadata و Consent ضروری.
- Tools: ابزارهای محدود و نسخه‌دار برای قابلیت‌هایی که Android اجازه می‌دهد.
- UX: وضعیت واضح میکروفن، توقف، متن فرمان، تأیید عملیات حساس و پاسخ صوتی.
- انتشار: ارزیابی Default Assistant، SMS/Call Log و Accessibility پیش از وعده قابلیت‌ها.

اگر هدف این باشد که هم‌سفر در همه گوشی‌ها، با صفحه خاموش، بدون انتخاب دستیار پیش‌فرض، بدون اعلان و با کنترل خودکار هر اپلیکیشن کار کند، چنین تضمینی با Android عمومی و سیاست‌های انتشار قابل ارائه نیست. اما با VoiceInteractionService، APIهای مجاز و تأیید کاربر می‌توان تجربه‌ای نزدیک به دستیار صوتی سیستمی ساخت.

**وضعیت سند:** پیشنهاد معماری برای بررسی؛ پیش از کدنویسی، تصمیم‌های بخش ۱۷ و PoC مرحله صفر باید تأیید شوند.
