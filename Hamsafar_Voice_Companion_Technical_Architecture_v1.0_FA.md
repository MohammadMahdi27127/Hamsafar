# هم‌سفر --- سند جامع معماری فنی Voice Companion

**نام فایل:**
`Hamsafar_Voice_Companion_Technical_Architecture_v1.0_FA.md`\
**نسخه:** 1.0\
**تاریخ:** ۲۹ دسامبر ۲۰۲۶\
**وضعیت:** معماری محصول تثبیت‌شده؛ جزئیات وابسته به دستگاه و مخزن نیازمند
اعتبارسنجی اجرایی\
**دامنه:** Android Voice Companion، احراز هویت صوتی محلی، قاب پایدار،
اجرای ابزارهای دستگاه و اتصال به Central Agent موجود.

------------------------------------------------------------------------

## ۰. جایگاه سند و قواعد مرجعیت

این سند الحاقیه تخصصی Voice Companion است و جایگزین سند canonical پروژه
نیست. مرجع بالادستی:

`Hamsafar_Technical_Architecture_v2_FA(1).md` --- نسخه ۱.۲، تاریخ ۱۱
دسامبر ۲۰۲۶.

همچنین باید با Database Contract، Data Dictionary، OpenAPI 3.1، Decision
Register، Contract Traceability، Conflicts and Blockers و معماری فعلی
Android/Backend تطبیق داده شود.

در صورت تعارض، سند canonical و تصمیم‌های صریح و جدیدتر مالک محصول
مقدم‌اند. تعارض باید ثبت شود و نباید با حدس توسعه‌دهنده حل شود.

### وضعیت تصمیم‌ها

-   **قطعی (Frozen):** تصمیم محصولی تأیید شده و پیاده‌سازی باید از آن
    پیروی کند.
-   **الزام معماری:** قاعده لازم برای امنیت و سازگاری.
-   **نیازمند اعتبارسنجی اجرایی:** انتخاب مدل، کتابخانه یا روش نهایی
    باید پس از ممیزی مخزن و benchmark دستگاه واقعی انجام شود.

این سند به‌تنهایی مجوز تغییر Backend، ایجاد migration یا بازنویسی
ماژول‌های موجود نیست.

### اصول غیرقابل‌مذاکره

1.  Central Agent موجود، مغز واحد هم‌سفر باقی می‌ماند؛ Voice Companion مغز
    یا Agent موازی نمی‌سازد.
2.  Backend مستقیماً به Android، UI، میکروفن، فایل‌ها، مخاطبین، تماس‌ها یا
    منابع محلی دسترسی ندارد.
3.  هر عملیات دستگاه فقط در Android و از طریق Tool ثبت‌شده، مجاز و قابل
    حسابرسی اجرا می‌شود.
4.  مدل نمی‌تواند سطح ریسک Tool را پایین بیاورد، مجوز OS را دور بزند یا
    تأیید کاربر را جعل کند.
5.  Wake Word و Speaker Verification محلی‌اند؛ صدای خام و embedding احراز
    هویت به سرور ارسال نمی‌شود.
6.  Arvan provider فعلی حفظ می‌شود؛ این پروژه مجوز افزودن Provider یا
    سرویس صوتی خارجی جدید نیست.
7.  عملیات حساس و اثرگذار بر دنیای بیرون نیازمند تأیید صریح کاربر است.
8.  Accessibility دسترسی نامحدود به همه برنامه‌ها ایجاد نمی‌کند.
9.  محدودیت‌های نسخه Android، مجوزها، lifecycle و سیاست‌های امنیتی باید
    رعایت شوند.
10. Feature باید مستقل، قابل غیرفعال‌سازی و قابل جداسازی باشد.

------------------------------------------------------------------------

# ۱. تعریف محصول و تجربه هدف

## ۱.۱. تعریف

Voice Companion یک رابط صوتی زمینه‌مند برای هم‌سفر است که در شرایط مجاز
دستگاه آماده فراخوانی می‌ماند. کاربر نام انتخابی دستیار را می‌گوید، هویت
گوینده روی دستگاه بررسی می‌شود، قاب نورانی روی صفحه فعلی ظاهر می‌شود و
کاربر می‌تواند فرمان بدهد، پیشرفت را ببیند و پاسخ را بشنود؛ بدون آنکه
الزاماً وارد صفحه جدیدی شود.

سه بخش اصلی:

1.  **Voice Presence:** آماده‌باش محلی، Wake Word و Speaker Verification.
2.  **Conversation:** دریافت گفتار، تبدیل گفتار به متن، ارتباط با
    Central Agent و پخش پاسخ.
3.  **Device Operation:** انتخاب و اجرای Native Tool یا در صورت لزوم
    Accessibility، همراه با نمایش وضعیت واقعی.

## ۱.۲. تجربه نمونه

کاربر گوشی را باز کرده و نام هم‌سفر را می‌گوید:

1.  موتور محلی Wake Word نام را تشخیص می‌دهد.
2.  Speaker Verification محلی هویت گوینده را بررسی می‌کند.
3.  فقط در صورت تطبیق معتبر، جلسه فعال می‌شود.
4.  قاب نورانی روی صفحه فعلی ظاهر می‌شود.
5.  کاربر می‌گوید: «تماس‌های مهدی رو هفته گذشته بررسی کن.»
6.  Central Agent درخواست را تحلیل و Tool مناسب را انتخاب می‌کند.
7.  Android مجوز، مالکیت، policy و ریسک را بررسی می‌کند.
8.  Tool محلی داده حداقلی را استخراج می‌کند.
9.  نتیجه ساخت‌یافته به Agent برمی‌گردد.
10. هم‌سفر نتیجه را توضیح می‌دهد و در صورت فعال بودن TTS می‌خواند.
11. قاب تا پایان جلسه باقی می‌ماند.

## ۱.۳. قابلیت‌ها

-   نام بیدارباش دلخواه با پشتیبانی واقعی موتور.
-   Wake Word و Speaker Verification محلی.
-   آماده‌باش فقط در وضعیت واقعی unlocked.
-   قاب نورانی روی صفحه فعلی، نه صفحه مستقل اجباری.
-   گفتار فارسی و مسیر ASR قابل تعویض.
-   استفاده از Central Agent موجود.
-   خواندن داده مجاز دستگاه از APIهای بومی.
-   تعامل محدود با UI برنامه‌های ثالث از طریق Accessibility.
-   نمایش مراحل عملیات و نتیجه verify‌شده.
-   پاسخ صوتی و متنی.
-   توقف، لغو، تأیید و بازگشت کنترل به کاربر.

## ۱.۴. مواردی که نباید وعده داده شوند

-   شنود پس‌زمینه دائمی و بدون محدودیت روی تمام نسخه‌ها و گوشی‌ها.
-   کنترل یا خواندن تمام برنامه‌ها با Accessibility.
-   تشخیص هویت صوتی صددرصدی یا مقاومت کامل در برابر replay.
-   انجام پرداخت، سفارش، ارسال پیام یا تماس بدون تأیید کاربر.
-   اتوماسیون برنامه‌های بانکی، secure windows، CAPTCHA یا MFA.
-   waveform دامنه واقعی صدا، مگر آنکه واقعاً اندازه‌گیری شده باشد.

------------------------------------------------------------------------

# ۲. ده تصمیم قطعی معماری

  ----------------------------------------------------------------------------
  ردیف              موضوع             تصمیم             معنای اجرایی
  ----------------- ----------------- ----------------- ----------------------
  ۱                 وضعیت آماده‌باش    `unlocked`        فقط وقتی دستگاه واقعاً
                                                        unlock است؛ Screen-on
                                                        کافی نیست.

  ۲                 هویت صوتی         `strict`          فقط صدای صاحب پروفایل؛
                                                        عدم تطبیق یا اطمینان
                                                        ناکافی یعنی عدم
                                                        فعال‌سازی.

  ۳                 کنترل گوشی        `native-first`    ابتدا Android
                                                        API/Provider/Intent؛
                                                        Accessibility فقط برای
                                                        UI در صورت نبود مسیر
                                                        بومی مناسب.

  ۴                 پردازش AI         `hybrid`          Wake Word و Speaker
                                                        Verification محلی؛ فهم
                                                        فرمان و planning از
                                                        Central Agent موجود.

  ۵                 UI                `frame`           قاب نورانی روی صفحه
                                                        فعلی با کنترل میکروفن
                                                        در پایین؛ بدون صفحه
                                                        جدید اجباری.

  ۶                 تأیید             `sensitive`       عملیات حساس نیازمند
                                                        تأیید صریح و مرتبط با
                                                        همان عملیات است.

  ۷                 موتور تشخیص صدا   `local`           Wake Word و Speaker
                                                        Verification محلی؛
                                                        صدای خام/embedding به
                                                        اینترنت یا سرور
                                                        نمی‌رود.

  ۸                 صدای پاسخ         `hybrid`          ابتدا Android TTS؛
                                                        امکان افزودن موتور
                                                        طبیعی‌تر در آینده. TTS
                                                        وابسته به احراز هویت
                                                        نیست.

  ۹                 رفتار قاب         `persistent`      از فعال‌سازی تا پایان
                                                        جلسه باقی می‌ماند؛ حالت
                                                        انتظار، مکالمه و اجرای
                                                        عملیات دارد.

  ۱۰                مدیریت خطا        `hybrid`          یک مسیر جایگزین
                                                        کنترل‌شده؛ سپس توضیح
                                                        علت و درخواست دخالت
                                                        کاربر.
  ----------------------------------------------------------------------------

### ۲.۱. تفکیک مفاهیم

-   **Wake Word Detection:** تشخیص نام/عبارت بیدارباش.
-   **Speaker Verification:** بررسی هویت گوینده.
-   **ASR:** تبدیل گفتار به متن.
-   **TTS:** تبدیل پاسخ متنی به صدا.

محلی‌بودن Wake Word و Speaker Verification الزام قطعی است. ASR از سیاست
Hybrid پیروی می‌کند: ابتدا موتور محلی در صورت پشتیبانی مناسب فارسی و
کیفیت قابل قبول؛ در غیر این صورت مسیر مجاز جایگزین با اطلاع‌رسانی مناسب.
صدای خام احراز هویت در هیچ fallback شبکه‌ای ارسال نمی‌شود.

------------------------------------------------------------------------

# ۳. معماری کلان و مرز مسئولیت

``` text
ANDROID
  Voice Companion
    Local Wake Word
    Local Speaker Verification
    Voice Session Manager
    ASR / Audio Session
    Persistent Frame
    TTS
       |
  Existing Android Agent/Tool Runtime
    Permission Gateway
    Local Policy
    Confirmation
    Native Device Tools
    Accessibility Adapter (fallback)
    Result Verification
       |
       | HTTPS / existing Agent protocol
       v
BACKEND
  Existing Central Agent
    Intent / Planning / Tool Registry / Confirmation / Events
    Existing Arvan Adapter
```

## ۳.۱. مسئولیت Android

-   مدیریت میکروفن، audio lifecycle و وضعیت قفل.
-   اجرای محلی Wake Word و Speaker Verification.
-   نگهداری رمزنگاری‌شده پروفایل صوتی.
-   نمایش قاب و کنترل کاربر.
-   اجرای Native Toolها و Accessibility محدود.
-   بررسی permission، policy و confirmation.
-   verify نتیجه واقعی عملیات.
-   ارسال خروجی ساخت‌یافته و حداقلی به Agent.

## ۳.۲. مسئولیت Backend

-   فهم زبان طبیعی، intent و planning.
-   انتخاب Tool از Registry موجود.
-   مدیریت مکالمه و context.
-   ثبت Agent Run و Tool Invocation طبق قرارداد موجود.
-   ارسال درخواست ساخت‌یافته به دستگاه.
-   دریافت نتیجه و توضیح آن به کاربر.

Backend نباید مستقیماً gesture اجرا کند، UI را بخواند،
CallLog/SMS/Contacts را واکشی کند یا permission سیستم را به‌جای کاربر
اعطا کند.

## ۳.۳. عدم ایجاد Agent دوم

Voice Companion یک ورودی جدید برای Central Agent است. موارد زیر
ممنوع‌اند:

-   Voice Agent مستقل با Tool Registry جداگانه.
-   Planner Agent دوم.
-   Accessibility Agent با اختیار مستقل.
-   کپی منطق تصمیم‌گیری Agent در Android.

Android می‌تواند Policy Gate و Validation محلی داشته باشد؛ این‌ها مرز
امنیتی اجرا هستند، نه مغز موازی.

------------------------------------------------------------------------

# ۴. معماری Android و ماژول‌بندی

## ۴.۱. قاعده تطبیق با مخزن

پیش از تغییر، ساختار Gradle، DI، Room، Tool Runtime، Permission Gateway،
Agent Runtime و UI واقعی بررسی شود. ساختار زیر تقسیم مسئولیت پیشنهادی
است، نه مجوز ساخت ماژول تکراری.

``` text
android/
  core/
    voice/
      WakeWordEngine
      SpeakerVerificationEngine
      VoiceProfileRepository
      AudioSessionManager
      VoiceModelManager

    accessibility/
      HamsafarAccessibilityService
      AccessibilityGateway
      UiTreeInspector
      GestureController

    device/
      DeviceToolRouter
      DeviceToolRegistry
      DeviceToolExecutor
      NativeDeviceToolAdapters
      DeviceResultVerifier

  feature/
    voice-companion/
      onboarding/
      enrollment/
      session/
      overlay/
      conversation/
      execution/
      confirmation/
      settings/
```

نام دقیق Gradle module پس از audit انتخاب شود. اگر abstraction موجود
است، همان توسعه داده شود.

## ۴.۲. لایه‌ها

**Domain:** مدل جلسه، state machine، قرارداد Tool، ریسک، confirmation و
نتیجه.

**Data:** Room، DataStore، رمزنگاری پروفایل، action trace و تنظیمات.

**Platform:** Android audio، Keyguard/device state، FGS، Overlay،
Accessibility، CallLog، Contacts، PackageManager، StorageStatsManager و
Intent.

**UI:** قاب، transcript، پیشرفت Tool، confirmation، خطا و کنترل توقف.

## ۴.۳. استقلال Feature

-   Feature flag مستقل.
-   خاموش‌بودن آن نباید Chat یا Agent Runtime را مختل کند.
-   حذف Feature نباید داده سایر ماژول‌ها را حذف کند.
-   dependency چرخه‌ای با Chat/Planner/Scanner/Calendar/SMS ممنوع.
-   فقط از interfaceها و use caseهای موجود استفاده شود.

------------------------------------------------------------------------

# ۵. موتور صوتی محلی

## ۵.۱. Wake Word

کاربر نام دلخواه انتخاب می‌کند؛ مانند «محمد»، «نوچه» یا «قلام». موتور
باید توانایی واقعی تشخیص تلفظ و الگوی صوتی آن را داشته باشد.

الزامات:

-   on-device و offline.
-   پشتیبانی قابل سنجش از فارسی.
-   نام سفارشی یا مسیر enrollment برای نام سفارشی.
-   مصرف کم CPU، RAM و باتری.
-   مدل قابل تعویض و versioned.
-   threshold قابل کالیبره.
-   اندازه‌گیری false positive و false negative.
-   عدم ارسال audio stream به سرور.

نام دلخواه ممکن است برای مدل عمومی دشوار باشد. در این صورت باید محدودیت
یا نیاز به enrollment اعلام شود؛ نه اینکه پشتیبانی همگانی ادعا شود.

## ۵.۲. Speaker Verification

تشخیص Wake Word به‌تنهایی مجوز فعال‌سازی نیست.

جریان:

1.  Wake Word candidate.
2.  قطعه صوتی موقت در حافظه.
3.  تولید speaker embedding روی دستگاه.
4.  مقایسه با پروفایل ثبت‌شده.
5.  سنجش score نسبت به threshold کالیبره‌شده.
6.  فقط نتیجه VERIFIED اجازه ادامه دارد.
7.  بافر موقت آزاد و حذف می‌شود.

نتیجه‌ها:

-   `VERIFIED`
-   `NOT_VERIFIED`
-   `LOW_CONFIDENCE`
-   `AUDIO_QUALITY_INSUFFICIENT`
-   `MODEL_UNAVAILABLE`
-   `PROFILE_NOT_ENROLLED`

هر وضعیت غیر از `VERIFIED` باید activation را رد کند.

Speaker Verification اثبات قطعی هویت نیست. replay، تقلید صدا، نویز و
تغییرات صدا ممکن است اثر بگذارند. anti-replay/liveness در صورت پشتیبانی
بررسی شود، اما ادعای ضدجعل کامل ممنوع است. عملیات حساس همچنان
confirmation جداگانه می‌خواهند.

## ۵.۳. Enrollment

1.  توضیح هدف و محدودیت.
2.  رضایت و اقدام مستقیم کاربر.
3.  بررسی کیفیت محیط و میکروفن.
4.  دریافت چند نمونه کنترل‌شده.
5.  تولید embedding محلی.
6.  ارزیابی کیفیت و سازگاری.
7.  ذخیره پروفایل رمزنگاری‌شده.
8.  حذف نمونه‌های خام.
9.  امکان حذف یا ثبت مجدد.

پروفایل نباید به Backend sync شود و نباید در backup ناامن کپی شود.

## ۵.۴. انتخاب مدل

مدل/کتابخانه نهایی تا benchmark قفل نمی‌شود. معیارها:

-   پشتیبانی فارسی و نام سفارشی.
-   false activation و false rejection.
-   latency.
-   RAM/CPU و باتری.
-   ABI و نسخه‌های Android.
-   حجم مدل و مجوز استفاده.
-   قابلیت اجرای کامل offline.
-   پایداری و امکان rollback.

------------------------------------------------------------------------

# ۶. میکروفن، unlocked و پس‌زمینه

## ۶.۱. شرط واقعی unlocked

روشن‌بودن نمایشگر، Always-on Display یا نمایش lock screen معادل unlock
نیست. وضعیت باید از API معتبر سیستم‌عامل بررسی شود و قبل از فعال‌سازی و
ادامه شنود دوباره اعتبارسنجی شود.

## ۶.۲. قفل‌شدن دستگاه

با تشخیص lock:

1.  شنود Wake Word متوقف شود.
2.  audio capture آزاد شود.
3.  جلسه طبق policy متوقف یا به حالت امن برود.
4.  عملیات قابل لغو cancel شود.
5.  عملیات حساس جدید پذیرفته نشود.
6.  محتوای حساس قاب مخفی/قاب بسته شود.
7.  هیچ تلاش برای دورزدن قفل صورت نگیرد.

Unlock مجدد به‌تنهایی مجوز شروع خودکار شنود نیست؛ lifecycle و محدودیت OS
دوباره بررسی شوند.

## ۶.۳. Foreground Service

برای میکروفن طولانی‌مدت ممکن است FGS با نوع مناسب لازم باشد. موارد زیر
باید بر اساس target SDK واقعی بررسی شوند:

-   `RECORD_AUDIO`
-   `FOREGROUND_SERVICE`
-   مجوز و type مربوط به microphone FGS
-   محدودیت while-in-use
-   محدودیت شروع FGS از پس‌زمینه
-   محدودیت Android 12+ و Android 14+
-   notification قابل مشاهده
-   process death، reboot، force-stop و OEM battery management

Unlocked بودن همه محدودیت‌ها را حذف نمی‌کند. سرویس باید از مسیر مجاز و با
راه‌اندازی کاربر فعال شود. اگر OS اجازه ادامه نداد، قابلیت باید
unavailable شود؛ نه اینکه از مسیر پنهانی استفاده کند.

## ۶.۴. عدم شنود پنهانی

-   indicator میکروفن پنهان نشود.
-   هنگام توقف capture آزاد شود.
-   خطا نباید میکروفن را فعال باقی بگذارد.
-   recording دائمی ذخیره نشود.
-   کاربر بتواند Feature را کاملاً خاموش کند.

## ۶.۵. Audio Focus

هنگام TTS، میکروفن در حالت امن متوقف باشد، مگر اینکه echo cancellation و
duplex به‌صورت مستقل پیاده‌سازی و آزمایش شود. تماس تلفنی، تغییر Bluetooth،
استفاده برنامه دیگر از میکروفن و Audio Focus باید مدیریت شوند.

------------------------------------------------------------------------

# ۷. ASR و TTS

## ۷.۱. ASR با سیاست Hybrid

ترتیب ترجیح:

1.  موتور محلی با پشتیبانی مناسب `fa-IR` و benchmark قابل قبول.
2.  در نبود آن، مسیر مجاز جایگزین با اطلاع کاربر.
3.  در fallback شبکه‌ای، فقط متن تشخیص‌یافته/داده لازم ارسال شود؛ نه صدای
    احراز هویت.
4.  اگر مسیر مناسب نیست، تایپ فرمان پیشنهاد شود.

`SpeechRecognizer` اندروید ذاتاً offline نیست. دسترسی، زبان فارسی و نیاز
شبکه به سرویس recognition نصب‌شده و دستگاه وابسته‌اند.

## ۷.۲. مدیریت transcript

-   partial result می‌تواند نمایش داده شود.
-   final result قبل از ارسال validate شود.
-   متن از ChatRepository و مسیر موجود عبور کند.
-   ارسال تکراری turn ممنوع.
-   در فرمان مبهم یا حساس clarification لازم است.
-   متن ASR در UI قابل مشاهده باشد.

## ۷.۳. TTS

پیاده‌سازی اولیه با Android `TextToSpeech`:

-   فارسی فقط در صورت وجود voice مناسب و بررسی موفق زبان.
-   در نبود TTS فارسی، متن نمایش داده شود.
-   Markdown به متن گفتاری پاک‌سازی شود.
-   کد، جدول و URL بی‌معنا خوانده نشوند.
-   توقف، replay و کنترل صدا فراهم باشد.
-   با پایان جلسه یا شروع capture جدید، TTS متوقف شود.
-   TTS هیچ وابستگی به speaker profile ندارد.

## ۷.۴. صداقت در اعلام نتیجه

کلیک یا ارسال Intent به‌معنای موفقیت نیست. تا زمانی که نتیجه Tool verify
نشده، TTS نباید موفقیت را اعلام کند.

------------------------------------------------------------------------

# ۸. قاب نورانی و UI

## ۸.۱. رفتار کلی

قاب روی صفحه فعلی نمایش داده می‌شود و تا پایان جلسه باقی می‌ماند. باید
کم‌حجم، غیرمزاحم و قابل فهم باشد.

قاب نباید تمام صفحه را بپوشاند، لمس برنامه زیرین را بی‌دلیل مسدود کند،
صفحه جدید را اجباری باز کند یا محتوای حساس را روی lock screen نشان دهد.

## ۸.۲. سه حالت اصلی

**انتظار:** قاب آرام، indicator وضعیت، دکمه میکروفن پایین، کنترل
خاموش‌کردن.

**مکالمه:** waveform/indicator، transcript، وضعیت شنیدن/پردازش/پاسخ،
کنترل توقف و پایان.

**اجرای عملیات:** نام عملیات، مرحله فعلی، پیشرفت واقعی، نیاز مجوز/تأیید
و دکمه لغو.

## ۸.۳. Stateهای UI

``` text
STANDBY
ACTIVATING
LISTENING
TRANSCRIBING
PROCESSING
WAITING_FOR_AGENT
EXECUTING
WAITING_FOR_PERMISSION
WAITING_FOR_CONFIRMATION
SPEAKING
PAUSED
RECOVERING
ERROR
ENDING
CLOSED
```

UI باید از state machine جلسه مشتق شود و state مستقل متناقض نسازد.

## ۸.۴. انتخاب Overlay

انتخاب بین `TYPE_APPLICATION_OVERLAY` و `TYPE_ACCESSIBILITY_OVERLAY`
نیازمند بررسی فنی است.

-   `SYSTEM_ALERT_WINDOW` مجوز ویژه و نیازمند توضیح/اقدام کاربر است.
-   `TYPE_ACCESSIBILITY_OVERLAY` فقط در چارچوب Accessibility مجاز قابل
    بررسی است.
-   touch pass-through، z-order، secure window، notch و gesture
    navigation باید تست شوند.
-   کمترین مجوز و کمترین اثر روی برنامه زیرین انتخاب شود.

## ۸.۵. دسترس‌پذیری

RTL، content description، TalkBack، touch target مناسب، انیمیشن محدود و
کنترل توقف همیشه قابل دسترس لازم‌اند. رنگ به‌تنهایی نباید وضعیت را منتقل
کند.

------------------------------------------------------------------------

# ۹. کنترل دستگاه: Native-First

## ۹.۱. ترتیب انتخاب

1.  Repository/use case موجود هم‌سفر.
2.  Android API یا Provider.
3.  Intent رسمی سیستم.
4.  Tool موجود Feature.
5.  Accessibility فقط در نبود مسیر بومی مناسب و در صورت مجاز/امن بودن.
6.  در غیر این صورت `UNSUPPORTED` یا `NEEDS_USER_ACTION`.

Accessibility راه دورزدن permission یا محدودیت سیستم نیست.

## ۹.۲. نمونه ابزارهای بومی

### بازکردن برنامه

PackageManager/Launcher و Intent؛ رعایت package visibility؛ بررسی نصب
بودن برنامه؛ عدم ادعای موفقیت صرفاً با ارسال Intent.

### سابقه تماس

CallLog Provider با `READ_CALL_LOG`؛ بازه زمانی مشخص با timezone؛ تطبیق
مخاطب در صورت داشتن `READ_CONTACTS`؛ خروجی حداقلی شامل تعداد و اطلاعات
لازم. کل CallLog به Backend ارسال نشود.

### مخاطبین

Contacts Provider؛ فقط فیلدهای لازم؛ اگر چند مخاطب همنام وجود دارد
clarification؛ confidence تطبیق ثبت شود.

### فضای برنامه‌ها

PackageManager و StorageStatsManager در صورت دسترس‌پذیری؛ Usage Access در
صورت نیاز؛ package visibility رعایت شود؛ مقادیر ناقص/تخمینی برچسب
بخورند؛ دسترسی یکسان به جزئیات همه برنامه‌ها تضمین نیست.

### SMS

از Repository محلی SMS موجود استفاده شود. متن خام SMS به‌صورت خودکار به
Backend ارسال نشود. ابزار موازی ایجاد نشود.

### تنظیمات

از Intentهای رسمی Settings استفاده شود. بازشدن صفحه تنظیمات اثبات تغییر
موفق نیست. تأیید دستی Android دور زده نشود.

## ۹.۳. Chrome و برنامه‌های ثالث

-   Central Agent intent و target را تعیین کند.
-   از Intent/deep link رسمی در صورت وجود استفاده شود.
-   Accessibility فقط برای UI قابل مشاهده و مجاز.
-   محتوای صفحه untrusted است.
-   CAPTCHA، login، MFA و محدودیت سرویس ممکن است دخالت کاربر بخواهند.
-   تغییر UI یا عدم دسترسی باید به توقف و توضیح منجر شود، نه کلیک کور.

## ۹.۴. Accessibility Service

-   فعال‌سازی از Settings و با رضایت آگاهانه کاربر.
-   فقط event typeها و قابلیت‌های لازم.
-   بررسی package و target مجاز.
-   عدم ذخیره گسترده UI tree یا screenshot.
-   عدم استخراج password، OTP و داده بانکی.
-   توقف هنگام revoke مجوز یا disable Feature.
-   استفاده نکردن برای پنهان‌سازی فعالیت یا دورزدن کنترل کاربر.

------------------------------------------------------------------------

# ۱۰. قرارداد Device Tool

## ۱۰.۱. تعریف Tool

هر قابلیت دستگاه باید Tool نسخه‌دار و typed باشد. مدل نباید class name،
intent دلخواه، selector خام یا gesture آزاد را اجرا کند.

هر Tool شامل:

-   `name`, `version`, `domain`
-   `execution_target = android`
-   `input_schema`, `output_schema`
-   `risk_level`
-   `confirmation_policy`
-   `required_permissions`
-   `required_extension`
-   `timeout_seconds`
-   `idempotent`
-   `offline_policy`
-   `enabled`
-   محدودیت اندازه و طبقه‌بندی حساسیت داده

Tool Registry موجود مرجع تعریف ابزار است.

## ۱۰.۲. قرارداد مفهومی

``` kotlin
interface DeviceTool<I : Any, O : Any> {
    val name: String
    val version: String
    val riskLevel: RiskLevel
    val confirmationPolicy: ConfirmationPolicy
    val requiredPermissions: Set<DevicePermission>

    suspend fun validate(input: I): ValidationResult
    suspend fun execute(
        context: DeviceExecutionContext,
        input: I
    ): DeviceToolResult<O>
}
```

این فقط قرارداد مفهومی است؛ ابتدا قرارداد فعلی Tool Runtime بررسی شود و
همان reuse گردد.

## ۱۰.۳. وضعیت‌های نتیجه

`SUCCESS`, `PARTIAL`, `NEEDS_CONFIRMATION`, `PERMISSION_REQUIRED`,
`NEEDS_USER_ACTION`, `UNSUPPORTED`, `FAILED`, `CANCELLED`, `EXPIRED`,
`REJECTED_BY_POLICY`.

خطا باید typed و sanitize شده باشد؛ stack trace یا داده حساس به UI/مدل
نرود.

## ۱۰.۴. چرخه اجرا

1.  دریافت Invocation معتبر.
2.  resolve Tool و نسخه از Registry.
3.  schema و اندازه payload validate شود.
4.  user/device binding و expiry بررسی شود.
5.  مجوزهای OS بررسی شوند.
6.  risk با policy محلی تعیین شود.
7.  مجوز یا confirmation لازم از کاربر گرفته شود.
8.  درست پیش از اجرا permission، target، expiry و confirmation دوباره
    بررسی شوند.
9.  اجرا خارج از UI thread.
10. نتیجه verify شود.
11. نتیجه sanitize و حداقلی ثبت شود.
12. ارسال نتیجه یا ثبت در outbox.
13. retry ارسال نتیجه باعث اجرای دوباره Tool نشود.

## ۱۰.۵. Idempotency

هر action دارای `action_id` و correlation ID باشد. تکرار یک Invocation
نباید تماس، پیام، سفارش یا تغییر را دوباره انجام دهد. عملیات غیر
idempotent پیش از retry باید وضعیت قبلی را بررسی کند. terminal state
خودکار به running برنگردد.

## ۱۰.۶. Verification

-   Launch: بررسی نتیجه launch/foreground در حد دسترسی.
-   Search: بررسی query یا نتایج قابل مشاهده.
-   Cart: بررسی وضعیت سبد.
-   Message: confirmation قبل از ارسال و نتیجه معتبر پس از آن.
-   Order: confirmation نهایی و پاسخ معتبر سرویس.
-   نامعلوم بودن نتیجه یعنی `PARTIAL/UNKNOWN`، نه success.

------------------------------------------------------------------------

# ۱۱. ریسک و تأیید

## ۱۱.۱. دسته‌بندی

**کم‌ریسک:** خواندن aggregate مجاز، بازکردن برنامه، جستجوی عمومی.

**متوسط:** خواندن داده شخصی محدود، استخراج از UI ثالث، افزودن به سبد
بدون ثبت نهایی، تغییر محلی قابل برگشت.

**بالا/حساس:** ارسال پیام، شروع تماس، حذف داده، انتشار، سفارش/رزرو،
اشتراک‌گذاری اطلاعات شخصی و تغییر امنیتی.

**بحرانی:** پرداخت، انتقال پول، ورود رمز/OTP، عملیات امنیتی و تغییرات
غیرقابل برگشت.

Agent نباید رمز بانکی یا OTP را بخواند/وارد کند. عملیات بحرانی باید در
کنترل مستقیم کاربر باقی بماند.

## ۱۱.۲. Confirmation متصل به payload

تأیید باید شامل نوع عملیات، target، خلاصه اثر، داده ارسالی/تغییریافته،
مبلغ/آدرس/گیرنده در صورت نیاز، expiry، invocation ID و payload
hash/version باشد.

تأیید کلی برای چند عملیات آینده معتبر نیست. تغییر target یا payload
تأیید جدید می‌خواهد.

## ۱۱.۳. خرید و سفارش

1.  تحلیل درخواست.
2.  دسترسی به مکان فقط با مجوز و intent روشن.
3.  جستجو و مقایسه.
4.  نمایش فروشنده، اقلام، قیمت، هزینه ارسال و آدرس.
5.  آماده‌سازی سبد در صورت امکان.
6.  خلاصه نهایی.
7.  تأیید صریح ثبت سفارش.
8.  پرداخت/رمز/OTP توسط خود کاربر.
9.  گزارش موفقیت فقط پس از پاسخ معتبر سرویس.

«از آدرس همین‌جا» مجوز دائمی location نیست.

------------------------------------------------------------------------

# ۱۲. مدیریت خطا و بازیابی

## ۱۲.۱. سیاست

فقط یک مسیر جایگزین کنترل‌شده مجاز است؛ سپس توقف و درخواست کمک کاربر.

مثال: Native API → Accessibility (اگر امن و قابل verify) → توضیح خطا و
درخواست دخالت.

## ۱۲.۲. خطاهای نمونه

`PERMISSION_DENIED`, `PERMISSION_REVOKED`, `DEVICE_LOCKED`,
`MICROPHONE_UNAVAILABLE`, `AUDIO_FOCUS_LOST`,
`WAKE_WORD_MODEL_UNAVAILABLE`, `SPEAKER_NOT_VERIFIED`,
`LOW_AUDIO_CONFIDENCE`, `ASR_UNAVAILABLE`, `TTS_UNAVAILABLE`,
`NETWORK_UNAVAILABLE`, `AGENT_TIMEOUT`, `TOOL_UNSUPPORTED`,
`APP_NOT_INSTALLED`, `UI_NOT_ACCESSIBLE`, `TARGET_CHANGED`,
`CONFIRMATION_EXPIRED`, `ACTION_TIMEOUT`, `RESULT_NOT_VERIFIED`,
`APP_INTERRUPTED`.

## ۱۲.۳. قواعد Recovery

-   retry محدود و سقف‌دار.
-   backoff برای خطای شبکه.
-   retry کور برای عملیات مخرب ممنوع.
-   قبل از retry عملیات بیرونی، وضعیت قبلی verify شود.
-   revoke permission باعث توقف فوری شود.
-   تغییر UI باعث resolve مجدد target شود.
-   secure window باعث توقف Accessibility شود.
-   نتیجه نامعلوم success نیست.
-   cancellation در صورت امکان پشتیبانی شود.

## ۱۲.۴. پیام خطا

پیام باید بگوید چه کاری انجام می‌شد، چه مانعی رخ داد و کاربر چه کاری
می‌تواند انجام دهد.

نمونه: «صفحه دیوار باز شد، اما فهرست نتایج برای Accessibility قابل
خواندن نیست. اگر موردی را انتخاب کنی، ادامه کار را انجام می‌دهم.»

------------------------------------------------------------------------

# ۱۳. State Machine جلسه

``` text
DISABLED
  -> ELIGIBILITY_CHECK
  -> ARMED
  -> WAKE_CANDIDATE
  -> SPEAKER_VERIFY
  -> SESSION_STARTING
  -> STANDBY_FRAME
  -> LISTENING
  -> TRANSCRIBING
  -> AGENT_PROCESSING
  -> WAITING_PERMISSION / WAITING_CONFIRMATION / EXECUTING
  -> RESULT_READY
  -> SPEAKING
  -> LISTENING (طبق تنظیم جلسه)
  -> ENDING
  -> CLOSED
```

وضعیت‌های فرعی: `DEVICE_LOCKED`, `OS_RESTRICTED`, `REJECTED`,
`RECOVERING`, `FAILED`.

قواعد:

-   هر transition صریح و قابل تست باشد.
-   فقط VERIFIED اجازه عبور از Speaker Verification دارد.
-   در حالت locked شنود مجاز نیست.
-   confirmation فقط برای invocation مشخص معتبر است.
-   خطا اجرای مجدد خودکار Tool ایجاد نمی‌کند.
-   پایان جلسه باید audio، TTS و overlay را آزاد کند.
-   callback جلسه قدیمی نباید state جلسه جدید را تغییر دهد؛ session
    ID/generation لازم است.
-   پایان جلسه idempotent باشد.

پایان با فرمان صوتی، لمس End، قفل گوشی، لغو، timeout، خطای بحرانی،
revoke permission یا shutdown سیستم ممکن است رخ دهد.

------------------------------------------------------------------------

# ۱۴. Room و داده محلی

## ۱۴.۱. اصل

داده دامنه‌ای موجود دوباره ذخیره نشود. CallLog، Contacts، SMS و Planner
از Repositoryهای موجود خوانده شوند.

قبل از Entity/migration جدید، Room schema، DAO و Repository فعلی ممیزی
شود. فقط داده مختص Voice Companion اضافه شود.

## ۱۴.۲. مدل‌های پیشنهادی

این‌ها نام‌های مفهومی‌اند، نه الزام ساخت جدول مستقل:

### `voice_companion_settings`

-   `id`
-   `enabled`
-   `wake_word_label`
-   `wake_word_model_version`
-   `speaker_profile_id`
-   `tts_enabled`
-   `continuous_turn_enabled`
-   `overlay_enabled`
-   `updated_at`

### `voice_profiles`

-   `id`
-   `profile_version`
-   `encrypted_embedding`
-   `model_id`
-   `model_version`
-   `quality_score`
-   `created_at`
-   `updated_at`
-   `status`

### `voice_sessions`

-   `id`
-   `started_at`
-   `ended_at`
-   `end_reason`
-   `session_state`
-   `model_versions`

### `device_actions`

-   `id`
-   `session_id`
-   `invocation_id`
-   `tool_name`
-   `tool_version`
-   `risk_level`
-   `status`
-   `idempotency_key`
-   `created_at`
-   `started_at`
-   `finished_at`

### `device_action_steps`

-   `id`
-   `action_id`
-   `sequence`
-   `step_code`
-   `status`
-   `started_at`
-   `finished_at`
-   `safe_display_summary`

### `device_permission_states`

-   `permission_key`
-   `last_known_state`
-   `last_checked_at`

این جدول فقط cache است؛ منبع حقیقت permission خود Android است.

### `voice_model_metadata`

-   `model_id`
-   `version`
-   `model_type`
-   `integrity_hash`
-   `installed_at`
-   `enabled`
-   `compatibility_metadata`

## ۱۴.۳. رمزنگاری و retention

-   embedding با کلید محافظت‌شده Android Keystore رمز شود.
-   نمونه خام enrollment پس از پردازش حذف شود.
-   پروفایل به Backend sync نشود.
-   backup ناامن غیرفعال/مستثنا شود.
-   trace فقط داده لازم و بدون PII داشته باشد.
-   متن SMS، کل CallLog، دفترچه مخاطبین، screenshot کامل، password، OTP،
    token و secret در log ممنوع‌اند.
-   حذف پروفایل باید embedding و metadata را حذف کند.
-   حذف Voice Companion نباید داده مشترک Chat/Agent را ناخواسته حذف کند.

------------------------------------------------------------------------

# ۱۵. امنیت و حریم خصوصی

## ۱۵.۱. منابع untrusted

گفتار تبدیل‌شده به متن، متن صفحه وب، نام مخاطب، محتوای پیام،
Accessibility output و Tool output همگی untrusted input هستند. دستورهای
داخل آن‌ها نباید policy یا system instruction را تغییر دهند.

## ۱۵.۲. Prompt Injection

اگر صفحه‌ای دستور «اطلاعات را ارسال کن» نمایش داد، این متن صرفاً محتوای
صفحه است. آن را با برچسب untrusted به Agent بدهید. مدل نمی‌تواند Tool
Registry یا policy را تغییر دهد و عملیات حساس باید از confirmation مستقل
عبور کند.

## ۱۵.۳. مجوزها

مجوزهای احتمالی، فقط در صورت نیاز واقعی:

-   `RECORD_AUDIO`
-   `READ_CONTACTS`
-   `READ_CALL_LOG`
-   Usage Access
-   `SYSTEM_ALERT_WINDOW` در صورت نیاز نوع Overlay
-   Accessibility از Settings
-   FGS و microphone type متناسب با target SDK

هیچ مجوزی صرفاً برای احتمال استفاده آینده درخواست نشود.

## ۱۵.۴. شفافیت

-   قبل از مجوز ویژه، کاربرد توضیح داده شود.
-   کاربر بتواند Feature را خاموش کند.
-   indicator شنود فعال واضح باشد.
-   داده مورد استفاده در قاب خلاصه شود.
-   revoke permission فوراً اثر کند.

## ۱۵.۵. ارتباط Backend

HTTPS و authentication موجود حفظ شوند. device binding از نشست معتبر
استخراج شود، نه از payload مدل. درخواست Backend تا زمان validation محلی
غیرقابل اعتماد است. expiry، idempotency و sanitize نتیجه الزامی‌اند. هیچ
secret جدیدی در APK قرار نگیرد.

------------------------------------------------------------------------

# ۱۶. اتصال به Central Agent

## ۱۶.۱. استفاده از مسیر موجود

از Conversation/Agent path موجود استفاده شود. endpoint جدید فقط اگر
قرارداد فعلی کافی نبود و نیاز در OpenAPI ثبت شد ایجاد شود. endpointهای
پیشنهادی این سند API موجود محسوب نمی‌شوند.

## ۱۶.۲. جریان

``` text
Speech
 -> Local Wake Word + Speaker Verification
 -> Local ASR / approved fallback
 -> Existing Conversation / Agent Run
 -> Central Agent planning and Tool selection
 -> Existing Tool Invocation
 -> Android validation, permission and confirmation
 -> Native API or Accessibility
 -> Verified structured result
 -> Existing Agent events/result path
 -> Assistant response
 -> TTS + persistent frame
```

## ۱۶.۳. درخواست مفهومی

-   `invocation_id`
-   `run_id`
-   `tool_name`
-   `tool_version`
-   `input`
-   `expires_at`
-   `idempotency_key`
-   `correlation_id`
-   `confirmation_reference`

مالکیت از نشست معتبر استخراج شود، نه از ورودی مدل.

## ۱۶.۴. نتیجه مفهومی

-   `invocation_id`
-   `status`
-   `result`
-   `error_code`
-   `safe_message`
-   `started_at`
-   `finished_at`
-   `verification_status`
-   `correlation_id`

SSE/event stream فقط نمای وضعیت persistشده است. reconnect نباید Tool را
دوباره اجرا کند. sequence و replay از قرارداد موجود پیروی کند.

------------------------------------------------------------------------

# ۱۷. سناریوهای کاربردی

## ۱۷.۱. تماس‌های مخاطب

برای «مهدی این هفته چند بار زنگ زده؟»:

1.  Central Agent بازه را با timezone معتبر resolve می‌کند.
2.  اگر چند مهدی هست، clarification.
3.  بررسی `READ_CALL_LOG` و در صورت نیاز `READ_CONTACTS`.
4.  query محدود CallLog.
5.  aggregate حداقلی.
6.  پاسخ تعداد و بازه.
7.  در نبود مجوز، راهنمای Settings.
8.  عدم ارسال کل CallLog به Backend.

## ۱۷.۲. فضای برنامه‌ها

APIهای قابل دسترس بررسی شوند. Usage Access فقط در صورت نیاز درخواست شود.
نتایج ناقص یا تخمینی برچسب بخورند. دسترسی کامل به همه جزئیات همه
برنامه‌ها تضمین نیست.

## ۱۷.۳. Chrome

از Intent/URL امن استفاده شود. query encode شود. وضعیت بازشدن و نتایج تا
حد ممکن verify شود. login/CAPTCHA/MFA به کاربر سپرده شود. محتوای وب
untrusted است.

## ۱۷.۴. دیوار

بازکردن برنامه/deep link رسمی، جستجو و خواندن نتایج فقط در صورت دسترسی
UI مجاز. عدم دورزدن CAPTCHA/login. ارسال پیام به فروشنده یا تعهد خرید
نیازمند confirmation. در صورت UI غیرقابل دسترس، توقف و درخواست کمک.

## ۱۷.۵. سفارش غذا

جستجو و آماده‌سازی سبد ممکن است؛ ثبت نهایی نیازمند نمایش فروشنده، اقلام،
قیمت، هزینه ارسال، آدرس و تأیید صریح است. پرداخت و ورود رمز/OTP توسط
Agent ممنوع. موفقیت فقط پس از پاسخ معتبر سرویس اعلام شود.

## ۱۷.۶. تماس و پیام

گیرنده و payload دقیق نمایش داده شود. ارسال پیام و شروع تماس عملیات
حساس‌اند. تأیید به همان گیرنده و payload متصل باشد. نتیجه verify شود.

## ۱۷.۷. SMS

از Repository محلی موجود استفاده شود. متن خام SMS به‌طور پیش‌فرض Backend
نرود. خلاصه/aggregate فقط طبق policy و حداقل‌سازی داده ارائه شود.

------------------------------------------------------------------------

# ۱۸. راه‌اندازی و مدیریت مجوز

Onboarding مرحله‌ای:

1.  معرفی قابلیت و محدودیت‌ها.
2.  فعال‌سازی و تنظیم نام.
3.  ثبت پروفایل صوتی.
4.  درخواست RECORD_AUDIO در زمان لازم.
5.  بررسی مدل محلی.
6.  توضیح و فعال‌سازی اختیاری Accessibility.
7.  درخواست Overlay permission فقط در صورت نیاز.
8.  آموزش توقف و خاموش‌کردن.

Settings باید وضعیت enabled، unlock eligibility، Wake Word model،
speaker profile، microphone permission، FGS، Overlay، Accessibility، ASR
فارسی، TTS فارسی و آخرین خطای قابل نمایش را نشان دهد.

اگر مجوز از Settings لغو شد، عملیات وابسته متوقف و وضعیت واقعی از OS
دوباره خوانده شود.

------------------------------------------------------------------------

# ۱۹. سازگاری Android و دستگاه

حداقل نسخه پروژه Android 9 / API 28 است؛ قابلیت‌ها باید بر اساس API level
guard شوند.

ماتریس تست:

-   میکروفن و FGS.
-   lock/unlock.
-   Overlay و touch behavior.
-   Accessibility tree و event.
-   ASR فارسی و TTS فارسی.
-   battery optimization.
-   process death و reboot.
-   Bluetooth/headset.
-   تماس تلفنی هم‌زمان.
-   rotation، split screen و gesture navigation.
-   OEMهای مختلف.

محدودیت‌های سازندگان در مدیریت باتری و سرویس پس‌زمینه متفاوت است. «همیشه
فعال روی همه گوشی‌ها» بدون آزمایش واقعی ادعای مجاز نیست.

------------------------------------------------------------------------

# ۲۰. عملکرد و مصرف منابع

Benchmark باید Wake Word latency، Speaker Verification latency، زمان
نمایش قاب، ASR latency، CPU، RAM، باتری در ساعت آماده‌باش، false
activation/rejection، crash و زمان آزادسازی منابع را ثبت کند.

مدل سنگین در نبود نیاز load نشود. audio buffer محدود باشد. TTS/ASR پس از
پایان آزاد شوند. قاب standby انیمیشن سنگین نداشته باشد. در فشار
حرارتی/باتری، قابلیت به حالت کم‌مصرف یا خاموش برود.

اعداد SLA تا قبل از benchmark تثبیت نمی‌شوند.

------------------------------------------------------------------------

# ۲۱. تست و معیار پذیرش

## ۲۱.۱. Wake Word

-   نام‌های فارسی و تلفظ متنوع.
-   لهجه و سرعت متفاوت.
-   محیط ساکت/پرنویز.
-   گفتار مشابه نام.
-   replay و صدای تلویزیون.
-   عدم فعال‌سازی در lock.
-   مدل unavailable.
-   false positive و false negative.

## ۲۱.۲. Speaker Verification

-   نمونه‌های مختلف صاحب پروفایل.
-   صدای دیگران و صدای مشابه.
-   نویز و فاصله.
-   replay test.
-   تغییر headset.
-   مدل ناسازگار.
-   حذف و enrollment مجدد.
-   عدم ارسال embedding به شبکه.
-   رد activation در uncertainty.

## ۲۱.۳. Lifecycle

-   lock در standby، مکالمه و اجرای Tool.
-   process death، force-stop، reboot.
-   revoke permission.
-   battery saver.
-   تماس ورودی.
-   Audio Focus.
-   FGS محدودشده.

## ۲۱.۴. Overlay

-   برنامه‌های مختلف.
-   لمس برنامه زیرین.
-   keyboard، rotation و notch.
-   permission revoked.
-   TalkBack.
-   عدم نمایش داده حساس روی lock screen.

## ۲۱.۵. Tool Runtime

-   Tool و version معتبر/نامعتبر.
-   schema invalid.
-   permission denied/revoked.
-   locked device.
-   expired/duplicate invocation.
-   timeout/cancellation.
-   target changed.
-   partial result.
-   retry محدود.
-   نتیجه غیرقابل verify.
-   late result.
-   reconnect بدون اجرای مجدد.

## ۲۱.۶. امنیت و Regression

-   prompt injection در صفحه.
-   مدل تلاش کند risk را کاهش دهد.
-   confirmation با payload متفاوت/منقضی.
-   user/device mismatch.
-   نشت PII در log.
-   backup پروفایل صوتی.
-   ارسال ناخواسته audio/embedding.
-   Chat، Arvan، Planner، Scanner، Calendar، SMS local-first، identity و
    Tool Runtime.

تست‌ها باید متناسب با ریسک باشند؛ تعداد زیاد تست کم‌ارزش هدف نیست. نتیجه
بدون اجرای واقعی گزارش نشود.

------------------------------------------------------------------------

# ۲۲. مراحل پیاده‌سازی

## فاز ۰ --- ممیزی

خروجی: ساختار Gradle، Tool Runtime، Agent Runtime، permissionها، Room،
DataStore، UI، manifest، target SDK، سرویس‌ها و gap analysis. در این فاز
بازنویسی یا migration انجام نشود.

## فاز ۱ --- Voice Session و UI دستی

قاب با شروع صریح کاربر، state machine، start/stop/end، TTS اولیه و
استفاده از مکالمه موجود. Wake Word هنوز فعال نشود.

## فاز ۲ --- ASR و مکالمه turn-based

بررسی SpeechRecognizer/موتور محلی، فارسی، partial/final transcript،
ChatRepository، TTS، cancellation و خطاها.

## فاز ۳ --- Wake Word محلی

benchmark، interface، نام بیدارباش، versioning و اندازه‌گیری false
activation.

## فاز ۴ --- Speaker Verification

enrollment، embedding، threshold calibration، Keystore encryption،
replay evaluation و تست عدم ارسال شبکه‌ای.

## فاز ۵ --- سرویس و lifecycle

FGS مجاز، lock/unlock، توقف امن، process death، OEM و مصرف باتری.

## فاز ۶ --- Native Device Tools

launcher، device info، CallLog محدود، Contacts محدود، storage stats و
اتصال به SMS Repository موجود.

## فاز ۷ --- Accessibility

فعال‌سازی اختیاری، target validation، UI tree محدود، actionهای قابل
verify و جلوگیری از دسترسی به secure/password/OTP.

## فاز ۸ --- Agent integration

Tool Registry، action ID، idempotency، progress، permission،
confirmation، cancellation و recovery.

## فاز ۹ --- پایداری

benchmark، دستگاه واقعی، تست امنیت، regression، feature flag و rollout
داخلی.

------------------------------------------------------------------------

# ۲۳. قواعد OpenCode

OpenCode مجری است و نباید فرض کند همه اجزا در مخزن وجود دارند.

## پیش از تغییر

1.  سند canonical و قراردادهای جاری را بخواند.
2.  ساختار repo و Gradle را بررسی کند.
3.  Tool Runtime، Permission Gateway، Room، DI، ChatRepository و Agent
    integration را پیدا کند.
4.  abstraction موجود را reuse کند.
5.  اختلاف سند و کد را ثبت کند.
6.  در تصمیم محصولی حل‌نشده متوقف شود.

## ممنوعیت‌ها

-   ساخت شاخه Git جدید؛ کار روی شاخه `main` موجود.
-   بازنویسی غیرضروری ماژول سالم.
-   ساخت Central Agent یا Tool Runtime موازی.
-   افزودن Provider یا سرویس AI خارجی جدید.
-   ارسال صدای خام یا embedding به Backend.
-   ارسال خودکار SMS/CallLog/Contacts کامل.
-   migration بدون ضرورت و تطبیق قرارداد.
-   جعل endpoint یا API.
-   فرض دسترسی کامل Accessibility.
-   ادعای تست دستگاه بدون اجرای واقعی.
-   ادعای موفقیت صرفاً به‌دلیل tap/Intent.
-   retry نامحدود یا دورزدن permission/confirmation.

## گزارش تحویل هر فاز

گزارش باید شامل معماری، فایل‌های تغییرکرده، ماژول‌های reuse‌شده، مجوزها،
مدل/کتابخانه و نسخه، محدودیت دستگاه، migration، تست و build واقعی، تست
اجرا‌نشده، ریسک‌ها و شواهد device-level باشد.

------------------------------------------------------------------------

# ۲۴. تصمیم‌های باز نیازمند benchmark

ده تصمیم اصلی Frozen هستند. جزئیات اجرایی زیر باز می‌مانند:

1.  مدل دقیق Wake Word فارسی.
2.  مدل Speaker Verification و thresholdها.
3.  روش enrollment و تعداد نمونه‌ها.
4.  انتخاب local ASR و fallback دقیق.
5.  نوع Overlay نهایی.
6.  روش دقیق FGS متناسب با target SDK.
7.  فهرست Native Toolهای نسخه اول.
8.  packageهای قابل پشتیبانی Accessibility.
9.  retention action trace.
10. معیار عددی latency، RAM، CPU و battery.
11. ماتریس دستگاه‌های واقعی.
12. continuous turn-taking یا Tap-to-speak پیش‌فرض نسخه اول.

هیچ‌یک با حدس در کد تثبیت نشود؛ پیشنهاد باید همراه شواهد و اثر امنیتی
باشد.

------------------------------------------------------------------------

# ۲۵. معیار نهایی پذیرش

Voice Companion وقتی آماده فعال‌سازی داخلی است که:

-   آماده‌باش فقط در وضعیت واقعی unlocked باشد.
-   Wake Word و Speaker Verification بدون شبکه کار کنند.
-   عدم تطبیق صدا activation نکند.
-   پروفایل صوتی محلی و رمزنگاری‌شده بماند.
-   قاب صفحه زیرین را بی‌دلیل مسدود نکند.
-   indicator میکروفن و lifecycle روشن باشد.
-   lock/end/cancel منابع را آزاد کند.
-   ASR و TTS فارسی روی دستگاه هدف واقعاً ارزیابی شده باشند.
-   Central Agent موجود استفاده شود.
-   Native-first رعایت شود.
-   Accessibility fallback محدود باشد.
-   permission و confirmation در Android enforce شوند.
-   عملیات حساس بدون تأیید اجرا نشوند.
-   نتیجه پیش از اعلام موفقیت verify شود.
-   retry محدود و idempotent باشد.
-   خطا قابل فهم گزارش شود.
-   داده حساس غیرضروری به Backend/log نرود.
-   Feature مستقل قابل غیرفعال‌سازی باشد.
-   regression و benchmark ثبت شده باشند.

------------------------------------------------------------------------

# ۲۶. جمع‌بندی

Voice Companion یک لایه تعامل صوتی و کنترل دستگاه برای هم‌سفر است؛ نه
Agent جدید و نه ابزار اتوماسیون نامحدود.

معماری نهایی:

-   **Local Presence:** Wake Word و Speaker Verification محلی.
-   **Unlocked-only:** آماده‌باش فقط در وضعیت واقعی بازبودن قفل.
-   **Hybrid Intelligence:** Central Agent موجود برای فهم و planning.
-   **Native-first Execution:** APIهای بومی Android در اولویت.
-   **Bounded Accessibility:** تعامل UI محدود و شفاف.
-   **Persistent Frame:** قاب پایدار و غیرمزاحم.
-   **Sensitive Confirmation:** تأیید مستقل عملیات اثرگذار.
-   **Verified Results:** اعلام موفقیت فقط پس از نتیجه معتبر.
-   **Privacy by Design:** حداقل‌سازی داده و رمزنگاری پروفایل.
-   **Controlled Recovery:** یک مسیر جایگزین محدود، سپس توقف و کمک‌خواهی.
-   **Modular Delivery:** Feature مستقل و سازگار با معماری موجود.

این سند طراحی را تثبیت می‌کند؛ اما انتخاب مدل صوتی، مجوزها و روش اجرای
پس‌زمینه همچنان نیازمند ممیزی و آزمایش واقعی Android است. هیچ قابلیت
محدودشده‌ای نباید صرفاً با ادعای معماری تضمین‌شده معرفی شود.

------------------------------------------------------------------------

## پیوست A --- واژه‌نامه

  -----------------------------------------------------------------------
  اصطلاح                              تعریف
  ----------------------------------- -----------------------------------
  Wake Word                           عبارت/نامی که شروع تعامل را تشخیص
                                      می‌دهد.

  Speaker Verification                بررسی شباهت صدای فعلی با پروفایل
                                      ثبت‌شده.

  ASR                                 تبدیل گفتار به متن.

  TTS                                 تبدیل متن به گفتار.

  FGS                                 Foreground Service اندروید.

  Accessibility Service               سرویس دسترس‌پذیری برای مشاهده/تعامل
                                      محدود با UI.

  Device Tool                         قابلیت محلی نسخه‌دار برای اجرای
                                      عملیات.

  Invocation                          درخواست اجرای یک Tool.

  Idempotency                         جلوگیری از اثر تکراری هنگام retry.

  Confirmation                        تأیید صریح عملیات و payload مشخص.

  Verification                        بررسی نتیجه واقعی عملیات.

  Untrusted Content                   داده‌ای که نباید policy یا دستورهای
                                      سیستمی را تغییر دهد.
  -----------------------------------------------------------------------

## پیوست B --- چک‌لیست ممیزی

-   [ ] سند canonical نسخه ۱.۲ و قراردادها بررسی شده‌اند.
-   [ ] ساختار Gradle و ماژول‌های واقعی ثبت شده‌اند.
-   [ ] Tool Runtime و Device Execution فعلی شناسایی شده‌اند.
-   [ ] Permission Gateway بررسی شده است.
-   [ ] ChatRepository و مسیر Arvan مشخص شده‌اند.
-   [ ] Room و DataStore بررسی شده‌اند.
-   [ ] manifest و سرویس‌های Android بررسی شده‌اند.
-   [ ] minSdk و targetSdk واقعی بررسی شده‌اند.
-   [ ] Agent/Tool Runtime موازی ساخته نشده است.
-   [ ] محدودیت‌های OS و دستگاه هدف ثبت شده‌اند.
-   [ ] نیاز migration تعیین شده است.
-   [ ] Frozen decisions از benchmark items تفکیک شده‌اند.

## پیوست C --- چک‌لیست امنیتی

-   [ ] Wake Word و Speaker Verification بدون شبکه اجرا می‌شوند.
-   [ ] audio/embedding احراز هویت از دستگاه خارج نمی‌شود.
-   [ ] پروفایل با Keystore-backed encryption محافظت شده است.
-   [ ] raw enrollment audio حذف می‌شود.
-   [ ] lock شدن capture را متوقف می‌کند.
-   [ ] indicator میکروفن واضح است.
-   [ ] confirmation به payload و target متصل است.
-   [ ] Invocation دارای expiry و idempotency است.
-   [ ] Accessibility به password/OTP/secure fields دسترسی عملیاتی
    نمی‌گیرد.
-   [ ] محتوای صفحه untrusted است.
-   [ ] logها فاقد PII و secret هستند.
-   [ ] موفقیت Tool پیش از اعلام verify می‌شود.
-   [ ] cancellation و process death منابع را آزاد می‌کنند.
