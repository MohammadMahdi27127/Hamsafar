# هم‌سفر --- معماری احراز هویت با OTP و درگاه پیامکی فراز

**نوع سند:** مکمل معماری / مشخصات فنی احراز هویت و ارائه‌دهنده پیامک\
**نسخه:** 1.1\
**تاریخ:** 26 دسامبر 2026\
**تاریخ بازنگری:** 26 دسامبر 2026\
**وضعیت:** مبنای طراحی مورد توافق؛ جزئیات اجرایی و مقادیر امنیتی نیازمند
تطبیق با قراردادهای موجود و آزمون\
**سند مرجع بالادستی:** `Hamsafar_Technical_Architecture_v3_1_FA.md`\
**دامنه:** ثبت‌نام و ورود با شماره موبایل، OTP پیامکی، اتصال به نشست‌های
Backend و یکپارچه‌سازی Faraz SMS\
**محدوده خارج از این سند:** قابلیت خواندن و تحلیل SMSهای شخصی کاربر در
Android؛ این دو کاربرد نباید با یکدیگر ادغام شوند.

> این سند مکمل معماری v3.1 است و جایگزین آن، قراردادهای API،
> `DATABASE_CONTRACT.md`، `DATA_DICTIONARY.md` یا `OPENAPI.yaml` نیست.
> در صورت تعارض، معماری v3.1 و قراردادهای تأییدشده ملاک‌اند. هر تعارض
> واقعی باید با شناسه `ARCH-CONFLICT`، محل تعارض، اثر و پیشنهاد اصلاح
> ثبت شود؛ پیاده‌ساز حق انتخاب سلیقه‌ای ندارد.

------------------------------------------------------------------------

## 1. هدف و تصمیم اصلی

هم‌سفر برای حساب کاربری از احراز هویت مبتنی بر شماره موبایل و رمز
یک‌بارمصرف (OTP) استفاده می‌کند. تجربه مورد انتظار:

1.  در اولین اجرای برنامه، کاربر شماره موبایل خود را وارد می‌کند.
2.  Android درخواست OTP را به Backend احراز هویت‌شده‌نشده می‌فرستد.
3.  Backend شماره را نرمال‌سازی و اعتبارسنجی می‌کند، OTP امن تولید می‌کند و
    Challenge را با زمان انقضا و محدودیت تلاش ثبت می‌کند.
4.  Backend از طریق رابط ارائه‌دهنده پیامک، OTP را با الگوی از پیش
    ساخته‌شده در پنل **فراز اس‌ام‌اس** ارسال می‌کند.
5.  کاربر کد را در Android وارد می‌کند.
6.  Backend کد را به‌صورت اتمیک و یک‌بارمصرف بررسی می‌کند.
7.  اگر شماره قبلاً تأیید شده باشد، همان حساب قبلی بازیابی می‌شود؛ اگر
    شماره جدید باشد، حساب جدید فقط پس از تأیید موفق OTP ساخته می‌شود.
8.  Backend نشست و جفت توکن دسترسی/نوسازی را صادر می‌کند.
9.  Android توکن‌ها را در ذخیره‌ساز امن مبتنی بر Android Keystore نگه
    می‌دارد.
10. در اجراهای بعدی، برنامه نشست را بازیابی می‌کند و در صورت نیاز Refresh
    Token را به‌صورت کنترل‌شده می‌چرخاند؛ کاربر نباید در هر بار باز کردن
    برنامه دوباره OTP وارد کند.

**تصمیم معماری:** فراز فقط کانال ارسال پیامک است. مالک Identity، OTP،
حساب، نشست، Access Token و Refresh Token، Backend هم‌سفر است. هیچ منطق
امنیتی تعیین‌کننده‌ای به اپراتور پیامک واگذار نمی‌شود.

## 2. مرزبندی با قابلیت SMS محلی Android

در معماری هم‌سفر دو مفهوم مستقل با نام SMS وجود دارد:

  -----------------------------------------------------------------------
  موضوع                   OTP ورود و ثبت‌نام       قابلیت SMS محلی
  ----------------------- ----------------------- -----------------------
  هدف                     اثبات مالکیت شماره و    تحلیل انتخابی پیامک‌های
                          ورود                    دستگاه با رضایت کاربر

  محل اجرای منطق اصلی     Backend                 Android

  ارائه‌دهنده              Faraz SMS               پیامک‌های موجود در
                                                  دستگاه

  داده خام                OTP فقط در جریان احراز  SMS Raw فقط روی Android
                          هویت Backend            

  ارسال به Backend        درخواست شماره و کد      متن خام SMS هرگز ارسال
                          تأیید؛ نه Inbox کاربر   نمی‌شود

  ارتباط با AI/Memory     OTP نباید وارد AI،      OTPهای دریافتی باید از
                          Memory یا Research شود  پردازش و Sync مستثنا
                                                  شوند
  -----------------------------------------------------------------------

قواعد الزام‌آور:

-   استفاده از Faraz SMS برای ارسال OTP ورود، مجوزی برای خواندن SMSهای
    دستگاه ایجاد نمی‌کند.
-   Backend نباید به Inbox یا پیامک‌های شخصی دستگاه دسترسی داشته باشد.
-   OTPهای دریافتی روی دستگاه باید مطابق معماری SMS محلی از Message
    Intelligence، Memory، Research، Proposal و Sync خارج شوند.
-   کلید API فراز، UID الگو و شماره خط ارسال فقط در تنظیمات امن Backend
    قرار می‌گیرند؛ هرگز در APK، `BuildConfig`، `local.properties`، مخزن
    Git یا لاگ کلاینت قرار نمی‌گیرند.

## 3. معماری سطح بالا

``` text
Android App
  |
  | POST /api/v1/auth/otp/request
  | POST /api/v1/auth/otp/verify
  v
Backend API
  |
  +--> Identity / Auth Service
  |      |
  |      +--> Phone normalization & validation
  |      +--> OTP generation / challenge / verification
  |      +--> Account lookup / creation after verification
  |      +--> Session & token issuance
  |
  +--> SMS Provider Interface
           |
           +--> FarazSmsProvider
                    |
                    | HTTPS POST /ws/v1/sms/pattern
                    v
              api.iranpayamak.com

After successful verification:
Backend --> Access Token + Refresh Token + Session metadata
Android --> Keystore-backed secure token storage
Android --> SessionManager --> AuthenticatedApiTransport
                                  |
                                  v
                         Central Agent / other APIs
```

اصول:

-   احراز هویت بخشی از Modular Monolith موجود است؛ سرویس، دیتابیس،
    Worker یا Agent مستقل و موازی ساخته نمی‌شود.
-   از Identity/Session موجود، `SessionManager`،
    `AuthenticatedApiTransport`، Token Store و سازوکار Refresh فعلی
    استفاده مجدد شود.
-   Faraz یک Adapter در مرز Integration/Provider است؛ Domain و Identity
    نباید مستقیماً به HTTP یا نام تجاری فراز وابسته شوند.
-   مسیر OTP نباید از Central Agent یا AI Gateway عبور کند.
-   ارسال OTP یک عملیات احراز هویت است، نه Tool، Proposal یا Agent Run.

## 4. قرارداد ارائه‌دهنده Faraz SMS

### 4.1 الگوی ارسال

برای OTP از Pattern-Based SMS استفاده می‌شود؛ متن پیام از پیش در پنل فراز
تعریف می‌شود و Backend فقط UID الگو و مقادیر متغیرها را ارسال می‌کند.

مستندات مرجع ارائه‌شده برای این اتصال:

-   [مستند ارسال پیامک الگومحور
    فراز](https://docs.iranpayamak.com/send-pattern-based-sms-13925177e0)

جزئیات API زیر بر اساس اطلاعات همین مستند و خلاصه ارائه‌شده در تصمیم
پروژه درج شده‌اند؛ پیش از فعال‌سازی Production باید با مستندات زنده پنل و
یک تست کنترل‌شده تطبیق داده شوند.

### 4.2 Endpoint و درخواست

  -------------------------------------------------------------------------------
  مؤلفه                         مقدار
  ----------------------------- -------------------------------------------------
  Method                        `POST`

  URL                           `https://api.iranpayamak.com/ws/v1/sms/pattern`

  Authentication Header         `Api-Key: <FARAZ_API_KEY>`

  Content Type                  `application/json`

  `code`                        UID الگوی ساخته‌شده در پنل فراز

  `attributes`                  مقادیر متغیرهای الگو؛ نام کلیدها دقیقاً مطابق
                                متغیرهای تعریف‌شده در پنل

  `recipient`                   شماره گیرنده به شکل رشته

  `line_number`                 شماره خط ارسال فعال در پنل

  `number_format`               `english`

  `schedule`                    اختیاری؛ برای OTP فوری ارسال نشود
  -------------------------------------------------------------------------------

نمونه ساختار Payload (مقادیر نمونه‌اند و نباید به‌عنوان تنظیم واقعی
Production استفاده شوند):

``` json
{
  "code": "<FARAZ_PATTERN_CODE>",
  "attributes": {
    "code": "123456"
  },
  "recipient": "09120000000",
  "line_number": "<FARAZ_ORIGINATOR>",
  "number_format": "english"
}
```

Headerها:

``` http
Accept: application/json
Content-Type: application/json
Api-Key: <secret>
```

طبق قرارداد ارائه‌شده، موفقیت مورد انتظار HTTP `201` و پاسخ JSON با
`status` برابر `success` است؛ نمونه شکل پاسخ:

``` json
{
  "status": "success",
  "data": 0,
  "messages": "string"
}
```

Backend فقط زمانی ارسال را موفق تلقی کند که هم Status Code مورد انتظار و
هم ساختار/وضعیت موفق پاسخ تأیید شده باشد. پاسخ ناقص، JSON نامعتبر،
Status غیرمنتظره یا `status` غیرموفق نباید موفقیت تلقی شود.

### 4.3 ساخت الگوی OTP در پنل

پیش‌نیاز عملیاتی فعال‌سازی:

1.  در پنل فراز یک Pattern مخصوص OTP ساخته و تأیید شود.
2.  متن الگو کوتاه و روشن باشد و فقط متغیر ضروری OTP را داشته باشد.
3.  نام متغیر در پنل و `attributes` دقیقاً یکسان باشد؛ در نمونه این نام
    `code` است.
4.  UID الگو دریافت و در Secret/Environment سرور ثبت شود.
5.  خط ارسال فعال و مجاز انتخاب و مقدار آن در تنظیمات سرور ثبت شود.
6.  یک ارسال آزمایشی به شماره تحت کنترل مالک پروژه انجام و رسیدن پیام،
    قالب اعداد و تأخیر بررسی شود.

متن نهایی پیامک در این سند hard-code نمی‌شود؛ متن باید در پنل فراز مدیریت
شود و کد Backend فقط مقدار متغیر را تأمین کند.

### 4.4 تنظیمات و Secrets

تنظیمات پیشنهادی:

  -----------------------------------------------------------------------
  Environment Variable      کاربرد                 محرمانه؟
  ------------------------- ---------------------- ----------------------
  `FARAZ_API_KEY`           کلید API پنل           بله

  `FARAZ_ORIGINATOR`        شماره خط ارسال         مقدار عملیاتی؛ در لاگ
                                                   عمومی نمایش داده نشود

  `FARAZ_PATTERN_CODE`      UID الگوی OTP          محرمانه مانند API Key
                                                   نیست، اما فقط سمت سرور
                                                   نگهداری شود

  `FARAZ_BASE_URL`          مبنای URL API؛ مقدار   خیر
                            Production پیش‌فرض ثابت 
                            و allowlisted          

  `FARAZ_TIMEOUT_SECONDS`   Timeout درخواست HTTP   خیر
  -----------------------------------------------------------------------

قواعد:

-   مقادیر از تنظیمات Backend خوانده شوند؛ Secretها در محیط امن
    سرور/Secret Manager نگهداری شوند.
-   کلید API نباید در سورس، فایل نمونه با مقدار واقعی، Android، پاسخ
    API، Exception یا Log ظاهر شود.
-   مقدار `FARAZ_BASE_URL` نباید از ورودی کاربر یا مدل AI گرفته شود؛
    مقصد شبکه باید ثابت/allowlisted باشد تا SSRF ایجاد نشود.
-   در Production اگر هر یک از تنظیمات الزامی موجود یا معتبر نیست،
    Provider باید Fail Closed کند و هیچ پیامکی با تنظیم ناقص ارسال نشود.
-   در محیط Test از Fake/Stub قابل تزریق استفاده شود؛ Fake SMS در
    Production ممنوع است.

## 5. طراحی لایه‌های Backend

### 5.1 تنظیمات

Settings باید تنظیمات Faraz را با اعتبارسنجی نوع، مقدار خالی، URL مجاز و
رفتار محیطی بارگذاری کند. ساخت Provider از طریق Composition/Dependency
Injection موجود انجام شود.

### 5.2 نرمال‌سازی و اعتبارسنجی شماره

تابع دامنه‌ای مانند `normalize_phone_number` باید:

-   ورودی را از فاصله، خط تیره و جداکننده‌های مجاز پاک کند.
-   ارقام فارسی و عربی را به ارقام ASCII تبدیل کند.
-   قالب‌های متعارف شماره ایران مانند `+98...`، `0098...`، `98...` و
    `09...` را فقط در صورت اعتبارسنجی دقیق به یک نمایش canonical تبدیل
    کند.
-   شماره نامعتبر، کوتاه، بلند یا غیرموبایل را رد کند.
-   از حذف ساده چند کاراکتر ابتدایی بدون اعتبارسنجی خودداری کند.
-   شماره canonical را برای Identity و Unique Constraint به کار ببرد.
-   قالب گیرنده مورد انتظار Faraz را در Adapter تبدیل کند؛ طبق نمونه
    مستند ارائه‌شده، شماره ایران به شکل ملی `09...` ارسال می‌شود.
-   از تبدیل همه شماره‌های بین‌المللی به `09...` خودداری کند. پشتیبانی از
    کشورها باید صریح و مطابق قابلیت واقعی پنل باشد.

شماره تلفن باید رشته باقی بماند، نه عدد؛ صفر ابتدایی نباید حذف شود.

### 5.3 رابط Provider و پیاده‌سازی Faraz

لایه دامنه/Identity فقط یک قرارداد عمومی async برای ارسال OTP ببیند؛
برای نمونه:

``` python
class SmsProvider(Protocol):
    async def send_otp(
        self,
        *,
        recipient: str,
        code: str,
    ) -> SmsSendResult:
        ...
```

`FarazSmsProvider` مسئول تبدیل ورودی دامنه به Payload خاص فراز و تفسیر
پاسخ آن است. خروجی بهتر است نتیجه ساختاریافته‌ای مانند `success`,
`provider_message_id` در صورت وجود، `failure_category` و `retryable`
داشته باشد؛ صرفاً `True/False` اطلاعات عملیاتی لازم را از بین می‌برد.

**I/O باید واقعاً async باشد.** در FastAPI استفاده از `requests.post`
داخل `async def` ممنوع است، چون Event Loop را مسدود می‌کند. پیاده‌سازی
ترجیحی `httpx.AsyncClient` با Timeoutهای مشخص و Client lifecycle
مدیریت‌شده توسط DI/Application lifespan است. راه‌حل `asyncio.to_thread`
فقط در صورت وجود محدودیت فنی موجه و به‌عنوان راه‌حل موقت قابل قبول است.

قواعد HTTP Client:

-   Timeout اتصال، خواندن و کل درخواست مشخص باشد.
-   TLS verification خاموش نشود.
-   Redirect ناخواسته دنبال نشود؛ مقصد API باید ثابت باشد.
-   اندازه پاسخ محدود و JSON با خطای کنترل‌شده Parse شود.
-   Header حاوی API Key هرگز Log نشود.
-   متن کامل پاسخ Provider در Production Log نشود؛ ممکن است PII یا
    جزئیات عملیاتی داشته باشد.
-   خطاها به دسته‌های امن مانند `provider_auth_error`،
    `provider_rejected`، `provider_timeout`، `provider_unavailable` و
    `provider_invalid_response` نگاشت شوند.
-   پیام خام خطا و Stack Trace فقط در Log داخلی امن و با Redaction قرار
    گیرد.

### 5.4 Retry و ابهام در تحویل

Timeout پس از ارسال درخواست الزاماً به معنی عدم ارسال پیامک نیست؛ ممکن
است فراز پیام را پذیرفته باشد اما پاسخ به Backend نرسیده باشد.

-   Retry کورکورانه می‌تواند باعث دریافت چند OTP یا هزینه اضافی شود.
-   فقط خطاهای قابل Retry و با سیاست محدود، Backoff و سقف تلاش مشخص
    Retry شوند.
-   در وضعیت مبهم، Challenge می‌تواند `delivery_unknown` بگیرد؛ کاربر از
    طریق درخواست مجدد کنترل‌شده اقدام کند.
-   اگر Provider قابلیت Idempotency رسمی ارائه نکرده، Backend نباید وجود
    آن را فرض کند.
-   درخواست مجدد OTP باید Challenge قبلی را طبق Policy باطل یا جایگزین
    کند؛ چند کد هم‌زمان معتبر برای یک شماره مجاز نیست.
-   هیچ Retry نباید موجب تمدید نامحدود TTL یا دور زدن Rate Limit شود.

## 6. چرخه عمر OTP

### 6.1 تولید کد

OTP شش‌رقمی با مولد تصادفی رمزنگارانه تولید شود. نمونه:

``` python
import secrets

def generate_otp() -> str:
    return str(secrets.randbelow(900_000) + 100_000)
```

کد به شکل String نگهداری و ارسال شود تا صفر ابتدایی در صورت تغییر سیاست
طول کد از بین نرود. استفاده از `random`, زمان سیستم، UUID معمولی یا
شمارنده ممنوع است.

### 6.2 ذخیره امن Challenge

OTP خام نباید در دیتابیس، Redis، Cache، Log، Analytics، Crash Report یا
Event ذخیره شود.

از آنجا که OTP شش‌رقمی فضای جست‌وجوی کوچکی دارد، Hash ساده SHA-256
به‌تنهایی در صورت افشای دیتابیس در برابر حدس آفلاین کافی نیست. پیشنهاد:

-   ذخیره HMAC با کلید محرمانه سمت سرور و شناسه/دامنه Challenge؛ یا
    سازوکار معادل تأییدشده امنیتی.
-   کلید HMAC در Secret Manager/Environment امن و مستقل از دیتابیس باشد.
-   مقایسه Digest با روش Constant-Time انجام شود.
-   Secretهای HMAC قابل Rotation و دارای سیاست مدیریت نسخه باشند.
-   OTP خام فقط در حافظه کوتاه‌مدت مسیر ارسال باقی بماند و پس از استفاده
    آزاد شود.

Challenge حداقل باید شناسه، شماره canonical یا مرجع امن آن، Digest، زمان
ایجاد، زمان انقضا، تعداد تلاش، وضعیت، زمان ارسال/آخرین ارسال، شناسه
کاربر در صورت وجود، و Metadata حداقلی ضدسوءاستفاده را داشته باشد. طرح
نهایی باید با `DATABASE_CONTRACT.md` و `DATA_DICTIONARY.md` منطبق شود.

### 6.3 TTL، تلاش‌ها و محدودیت نرخ

مبنای پیشنهادی اولیه برای بررسی و تثبیت در Security Review:

  ---------------------------------------------------------------------
  کنترل                       مقدار پیشنهادی اولیه توضیح
  -------------------- --------------------------- --------------------
  طول OTP                                    6 رقم ثابت در نسخه اول

  اعتبار OTP                          حدود 2 دقیقه مطابق پیشنهاد اولیه؛
                                                   قابل تنظیم سمت سرور

  حداکثر تلاش اشتباه                         5 بار پس از آن Challenge
                                                   باطل شود

  فاصله درخواست مجدد                حداقل 60 ثانیه قابل تنظیم

  سقف درخواست           محدودیت ترکیبی شماره، IP و اعداد نهایی با آزمون
                               Device/Installation Abuse تعیین شوند
  ---------------------------------------------------------------------

این مقادیر baseline طراحی‌اند، نه اعداد قطعی استاندارد یا مجوز hard-code.
باید در Settings قابل پیکربندی باشند و در تست‌ها مرزهای دقیق بررسی شود.

Rate Limit باید حداقل در این ابعاد اعمال شود:

-   شماره canonical (با ذخیره/کلیدسازی مناسب برای جلوگیری از افشای شماره
    در کلیدهای عمومی).
-   IP مبدأ با در نظر گرفتن Proxy مورد اعتماد و عدم اعتماد به Headerهای
    دلخواه کلاینت.
-   Device/Installation شناخته‌شده در صورت وجود.
-   محدودیت سراسری برای حفاظت از اعتبار و هزینه پنل پیامک.

کنترل‌های تکمیلی:

-   پاسخ عمومی endpoint درخواست OTP نباید وجود یا عدم وجود حساب را افشا
    کند.
-   ارسال مکرر به یک شماره نباید با تغییر IP به‌سادگی دور زده شود.
-   در تعداد درخواست مشکوک، Cooldown/Block موقت و Audit Metadata حداقلی
    اعمال شود.
-   خطای Rate Limit باید پیام قابل فهم و بدون افشای سیاست داخلی داشته
    باشد.
-   محدودیت‌ها باید در چند Instance نیز مؤثر باشند؛ از سازوکار مشترک
    موجود پروژه استفاده شود، نه Counter حافظه‌ای محلی هر Process.

### 6.4 ارسال و وضعیت Challenge

ترتیب منطقی:

1.  ورودی و شماره اعتبارسنجی شوند.
2.  Rate Limit و Policy بررسی شوند.
3.  Challenge و Digest تولید و ثبت شوند.
4.  تراکنش DB Commit شود.
5.  تماس شبکه‌ای با Faraz خارج از تراکنش DB انجام شود.
6.  نتیجه ارسال در وضعیت Challenge ثبت شود.
7.  پاسخ عمومی API به Android برگردد.

هیچ تراکنش دیتابیس نباید هنگام انتظار شبکه‌ای Provider باز بماند. اگر
ارسال قطعاً ناموفق بود، Challenge قابل استفاده نباشد یا به وضعیت
Failed/Invalidated برود. اگر نتیجه مبهم بود، وضعیت مناسب ثبت شود تا کد
احتمالی ارسال‌شده بدون کنترل پذیرفته نشود.

وضعیت‌های پیشنهادی Challenge:

``` text
created -> sending -> sent
                    -> failed
                    -> delivery_unknown

sent -> verified
sent -> expired
sent -> locked
sent -> superseded
```

نام‌ها و State Machine نهایی باید با قراردادهای فعلی هم‌راستا شود؛ این
نمودار مجوز ایجاد جدول یا State Machine موازی نیست.

### 6.5 تأیید اتمیک و یک‌بارمصرف

هنگام Verify:

-   Challenge با شناسه معتبر پیدا شود.
-   شماره/Challenge به درخواست جاری تعلق داشته باشد.
-   Challenge منقضی، مصرف‌شده، قفل‌شده یا جایگزین‌شده نباشد.
-   تلاش اشتباه به‌شکل اتمیک افزایش یابد.
-   در رسیدن به سقف تلاش، Challenge قفل/باطل شود.
-   Digest ورودی محاسبه و با Constant-Time Compare بررسی شود.
-   در موفقیت، Challenge در همان تراکنش به `verified/consumed` تغییر
    کند.
-   دو درخواست هم‌زمان Verify نباید هر دو موفق شوند.
-   Replay همان OTP یا Challenge پس از موفقیت باید رد شود.
-   ایجاد حساب/بازیابی حساب و صدور نشست فقط پس از تأیید موفق انجام شود.

## 7. ثبت‌نام، ورود و حساب کاربری

### 7.1 شماره جدید

-   قبل از Verify موفق، حساب فعال و قابل استفاده ساخته نشود.
-   پس از Verify، کاربر با شماره canonical ایجاد و شماره به‌عنوان
    Verified ثبت شود.
-   Unique Constraint دیتابیس باید از ساخت دو حساب برای یک شماره در Race
    جلوگیری کند.
-   اگر دو Verify/ثبت‌نام هم‌زمان رخ داد، تراکنش و Unique Constraint مرجع
    نهایی باشند؛ خطای Unique به بازیابی امن همان حساب منتهی شود، نه حساب
    تکراری.

### 7.2 شماره موجود

-   پس از Verify موفق، همان User ID قبلی بازیابی شود.
-   حساب جدید با همان شماره ساخته نشود.
-   وضعیت حساب، محدودیت‌ها، مسدودی یا حذف منطقی باید طبق Policy فعلی
    اعمال شود.
-   پاسخ عمومی درخواست OTP نباید امکان Enumeration فراهم کند.

### 7.3 حریم خصوصی شماره

-   شماره تلفن داده شخصی است.
-   در Log و Analytics از نمایش کامل شماره خودداری شود؛ در صورت نیاز از
    Masking یا HMAC/Pseudonymous Identifier استفاده شود.
-   دسترسی به شماره کامل فقط برای اجزایی باشد که واقعاً به آن نیاز دارند.
-   شماره در URL، نام فایل، Metric Label یا پیام خطای عمومی قرار نگیرد.

## 8. قرارداد API احراز هویت

مسیرهای زیر با طرح Auth سند معماری هم‌راستا هستند و Prefix نهایی باید با
`OPENAPI.yaml` فعلی تطبیق داده شود:

  --------------------------------------------------------------------------------
  Method              Path                                   کاربرد
  ------------------- -------------------------------------- ---------------------
  POST                `/api/v1/auth/otp/request`             درخواست ارسال OTP

  POST                `/api/v1/auth/otp/verify`              تأیید OTP و
                                                             ایجاد/بازیابی حساب و
                                                             نشست

  POST                `/api/v1/auth/token/refresh`           چرخش Refresh Token

  POST                `/api/v1/auth/logout`                  لغو نشست جاری

  POST                `/api/v1/auth/logout-all`              لغو نشست‌های کاربر

  GET                 `/api/v1/auth/sessions`                فهرست نشست‌های کاربر

  DELETE              `/api/v1/auth/sessions/{session_id}`   لغو نشست دیگر

  POST                `/api/v1/devices/register`             ثبت
                                                             Installation/Device
                                                             طبق قرارداد موجود
  --------------------------------------------------------------------------------

**نکته سازگاری:** مسیر واقعی Refresh در کد فعلی ممکن است هنوز
`/auth/refresh` باشد. پیاده‌ساز باید مسیر واقعی موجود و OpenAPI را بررسی
کند و فقط با تصمیم ثبت‌شده آن را تغییر دهد؛ این جدول نباید بهانه‌ای برای
شکستن Clientهای موجود باشد.

### 8.1 Request OTP

ورودی حداقلی:

``` json
{
  "phone_number": "09120000000"
}
```

پاسخ عمومی باید برای شماره موجود و جدید از نظر شکل و پیام یکسان باشد؛
نمونه:

``` json
{
  "status": "accepted",
  "message": "اگر شماره معتبر باشد، کد تأیید ارسال خواهد شد.",
  "challenge_id": "opaque-challenge-id",
  "expires_in": 120,
  "resend_after": 60
}
```

فیلدهای زمان باید از تنظیمات واقعی Backend تولید شوند. `challenge_id`
باید opaque و غیرقابل حدس باشد. پاسخ نباید OTP، API Key، Provider
response خام یا وضعیت وجود حساب را افشا کند.

### 8.2 Verify OTP

ورودی نمونه:

``` json
{
  "challenge_id": "opaque-challenge-id",
  "phone_number": "09120000000",
  "code": "123456",
  "device": {
    "installation_id": "opaque-installation-id"
  }
}
```

در صورت موفقیت، پاسخ شامل اطلاعات لازم برای ایجاد نشست و جفت توکن مطابق
قرارداد Auth فعلی است. شکل دقیق Token Response باید از OpenAPI و DTOهای
فعلی پیروی کند؛ قرارداد جدید موازی ساخته نشود.

### 8.3 خطاها

Error Envelope استاندارد پروژه حفظ شود؛ حداقل Error Codeهای دامنه‌ای لازم
می‌توانند شامل موارد زیر باشند:

-   `OTP_INVALID`
-   `OTP_EXPIRED`
-   `OTP_ATTEMPTS_EXCEEDED`
-   `OTP_CHALLENGE_NOT_FOUND`
-   `OTP_RESEND_COOLDOWN`
-   `OTP_RATE_LIMITED`
-   `SMS_PROVIDER_UNAVAILABLE`
-   `SMS_PROVIDER_REJECTED`
-   `AUTHENTICATION_REQUIRED`
-   `SESSION_REVOKED`

پیام کاربرپسند باید امن باشد؛ جزئیات Provider، Stack Trace، کلیدها و
وجود/عدم وجود حساب به Client نشت نکند.

## 9. نشست و Token Lifecycle

این بخش ادامه مستقیم معماری Session موجود است؛ سیستم جدید یا Token Store
موازی ایجاد نشود.

### 9.1 صدور توکن

-   Access Token کوتاه‌عمر باشد؛ بازه پیشنهادی معماری موجود 10 تا 15
    دقیقه است.
-   Refresh Token برای نشست هدف تا حدود 30 روز با Idle/Absolute Expiry و
    امکان Revoke طراحی شده؛ مقدار نهایی تابع تصمیم تثبیت‌شده و قرارداد
    موجود است.
-   Refresh Token باید تصادفی و غیرقابل حدس باشد؛ فقط Hash امن آن در DB
    ذخیره شود.
-   Session به User و Device/Installation ثبت‌شده متصل باشد.
-   توکن‌ها فقط توسط Backend صادر و اعتبارسنجی شوند.

### 9.2 Refresh و Replay

-   هر Refresh موفق باید Refresh Token قبلی را با توکن جدید جایگزین کند.
-   استفاده مجدد از Refresh Token قبلی باید به‌عنوان Replay/Reuse شناسایی
    شود و طبق سیاست، Token Family/Session مربوط را Revoke کند.
-   Race هم‌زمان چند Refresh با Lock/Single-flight و کنترل اتمیک سمت سرور
    مدیریت شود.
-   Android نیز Refresh را با Single-flight انجام دهد تا چند درخواست
    هم‌زمان چند Refresh موازی نسازند.
-   در صورت Revoke، Expiry یا تشخیص Reuse، Android باید به حالت نیازمند
    ورود برگردد و داده‌های توکن محلی پاک شوند.

### 9.3 بازیابی نشست در Android

-   پس از ورود موفق، Token Pair در Token Store رمزنگاری‌شده با Android
    Keystore ذخیره شود.
-   `SessionManager` در Startup نشست را بررسی و در صورت نیاز Refresh
    می‌کند.
-   `AuthenticatedApiTransport` نباید صرفاً به‌خاطر Race میان Startup و
    Session Initialization درخواست را با `UNAUTHENTICATED` محلی رد کند؛
    باید منتظر نتیجه آماده‌سازی نشست طبق قرارداد فعلی بماند.
-   درخواست‌های احراز هویت‌نشده مانند OTP Request/Verify نباید از
    Transportی عبور کنند که وجود Access Token را پیش‌شرط می‌داند.
-   درخواست‌های محافظت‌شده فقط پس از آماده‌شدن نشست ارسال شوند.
-   قطع اینترنت نباید به معنی Logout یا حذف Token معتبر باشد؛ وضعیت
    Offline از Unauthenticated تفکیک شود.
-   ورود مجدد فقط در حالت نبود Refresh Token معتبر، Revoke/Expiry قطعی،
    Logout صریح یا نیاز امنیتی انجام شود.

### 9.4 Logout

-   Logout باید در Backend نشست جاری را Revoke کند.
-   Android پس از پاسخ مناسب یا طبق سیاست امن در خطای شبکه، توکن‌های محلی
    را پاک کند؛ رفتار Offline Logout باید با قرارداد Session موجود
    سازگار باشد.
-   Logout All همه نشست‌های کاربر را Revoke کند.
-   Revoke نشست دیگر باید از کنترل دسترسی User/Session پیروی کند.

## 10. Android UI و جریان تجربه کاربر

UI با Kotlin و Jetpack Compose Native پیاده‌سازی شود؛ HTML/WebView برای
صفحه ورود ساخته نشود.

صفحات/حالت‌ها:

1.  **Phone Entry:** فیلد شماره موبایل، انتخاب/نمایش کد کشور در صورت
    پشتیبانی، توضیح کوتاه و دکمه ارسال کد.
2.  **OTP Verification:** ورودی 6 رقمی، تایمر انقضا، زمان مجاز ارسال
    مجدد، امکان اصلاح شماره، دکمه تأیید.
3.  **Loading:** وضعیت درخواست/تأیید با جلوگیری از Submit تکراری.
4.  **Error:** شماره نامعتبر، کد اشتباه، انقضا، Rate Limit، خطای شبکه،
    اختلال سرویس پیامک.
5.  **Authenticated App:** پس از صدور توکن، ورود به تجربه اصلی هم‌سفر.
6.  **Session Expired/Revoked:** بازگشت روشن و قابل فهم به صفحه ورود.

قواعد UX:

-   شماره و OTP در UI به‌درستی با RTL و ارقام فارسی/انگلیسی مدیریت شوند؛
    قبل از ارسال به API، ارقام به ASCII تبدیل شوند.
-   OTP به‌صورت String مدیریت شود.
-   Clipboard یا Log نباید کد را ناخواسته افشا کند.
-   در خطای شبکه، پیام «اینترنت در دسترس نیست» از «کد اشتباه است» جدا
    باشد.
-   ارسال مجدد تا پایان Cooldown غیرفعال باشد.
-   دکمه‌ها در زمان درخواست چندبار قابل Submit نباشند.
-   در صورت استفاده از Android SMS Retriever/User Consent API، فقط
    به‌عنوان بهبود UX و با رعایت محدودیت‌های سیستم‌عامل؛ واردکردن دستی OTP
    همیشه باید ممکن باشد.
-   Permission خواندن همه SMSها برای تکمیل OTP Login درخواست نشود.

## 11. امنیت، حریم خصوصی و Abuse Prevention

الزامات غیرقابل مذاکره:

1.  OTP فقط در Backend تولید و تأیید شود.
2.  OTP خام در DB، Redis، Log، Analytics، Event، Crash Report یا Prompt
    ذخیره نشود.
3.  کلید API فراز فقط در Secret سمت سرور باشد.
4.  Endpoint درخواست OTP بدون Access Token قابل استفاده باشد، اما با
    Rate Limit و Anti-Abuse سخت‌گیرانه.
5.  Endpoint Verify نیز عمومی از نظر Authentication است، اما Challenge،
    TTL، تلاش محدود و کنترل نرخ الزامی است.
6.  پاسخ Request OTP نباید Account Enumeration را ممکن کند.
7.  Verify باید اتمیک و یک‌بارمصرف باشد.
8.  شماره canonical باید Unique Constraint معتبر داشته باشد.
9.  Refresh Token Rotation، Reuse Detection و Revoke باید حفظ شود.
10. PII و Provider response در لاگ Redact شوند.
11. TLS verification فعال بماند.
12. مقصد HTTP فقط Host ثابت/مجاز Faraz باشد.
13. در Production، Fake Provider، Dev Auth و مسیرهای توسعه‌ای نباید فعال
    شوند.
14. هیچ Secret در Android یا Git قرار نگیرد.
15. پیامک OTP نباید به‌عنوان محتوای ورودی AI یا Memory تلقی شود.

## 12. Failure Handling و رفتار عملیاتی

  -----------------------------------------------------------------------
  وضعیت                   رفتار Backend           رفتار Android
  ----------------------- ----------------------- -----------------------
  اینترنت دستگاه قطع است  درخواست به سرور نمی‌رسد  Offline قابل فهم؛ امکان
                                                  Retry

  تنظیمات Faraz ناقص است  Fail Closed؛ ثبت خطای   پیام عمومی اختلال ارسال
                          امن                     

  کلید Faraz نامعتبر است  Provider Auth Error؛    امکان تلاش مجدد بعد از
                          بدون افشای جزئیات       رفع مشکل

  شماره/الگوی گیرنده رد   Challenge               پیام عمومی عدم امکان
  شده                     نامعتبر/Failed طبق      ارسال
                          Policy                  

  Timeout با نتیجه        `delivery_unknown`؛ عدم راهنمای درخواست مجدد پس
  نامعلوم                 Retry کور               از Cooldown

  OTP اشتباه              افزایش اتمیک تلاش       شمارش/پیام خطای مناسب

  OTP منقضی               رد Verify               درخواست کد جدید

  OTP قبلاً مصرف شده       رد Replay               پیام درخواست کد جدید

  Refresh منقضی یا Revoke رد با Error استاندارد   ورود مجدد
  شده                                             

  Backend در دسترس نیست   هیچ توکن/حساب جعلی صادر Retry کنترل‌شده؛ حفظ
                          نشود                    وضعیت ورودی غیرحساس
  -----------------------------------------------------------------------

Audit باید حداقلی باشد: شناسه Challenge/Correlation، دسته خطا، زمان،
وضعیت و Metadata ضدسوءاستفاده. OTP، API Key، شماره کامل و متن خام
Provider Response در Audit ثبت نشوند.

## 13. دیتابیس و Migration

پیش از هر تغییر Schema:

1.  `DATABASE_CONTRACT.md`، `DATA_DICTIONARY.md`،
    `CONTRACT_TRACEABILITY.md` و Migrationهای موجود بررسی شوند.
2.  جداول فعلی `users`, `sessions`, `devices` و هر مدل/جدول Identity
    موجود شناسایی شوند.
3.  مشخص شود آیا جدول OTP Challenge از قبل وجود دارد یا خیر.
4.  از ایجاد جدول موازی برای User، Session، Device یا OTP خودداری شود.
5.  مالکیت Tenant و FKهای مرکب شامل `user_id` مطابق قرارداد رعایت شوند.
6.  Unique Constraint شماره canonical و Indexهای Expiry/Status با نیاز
    واقعی Queryها طراحی شوند.
7.  پاک‌سازی Challengeهای منقضی با سازوکار موجود Scheduler/Worker انجام
    شود؛ Scheduler موازی ساخته نشود.
8.  Migration باید forward، قابل آزمون و دارای برنامه rollback عملیاتی
    باشد؛ اجرای Migration روی Production بدون Backup تأییدشده ممنوع است.

طرح مفهومی Challenge صرفاً برای بحث طراحی:

  ---------------------------------------------------------------------
  فیلد مفهومی                        هدف
  ---------------------------------- ----------------------------------
  `id`                               شناسه opaque Challenge

  `phone_fingerprint` یا مرجع امن    جلوگیری از افشای غیرضروری شماره
  شماره                              

  `otp_digest`                       HMAC/Digest کد

  `created_at`, `expires_at`         زمان‌بندی

  `attempt_count`, `max_attempts`    محدودیت تلاش

  `status`                           State Challenge

  `sent_at`, `resend_after`          کنترل ارسال مجدد

  `provider_status`                  نتیجه دسته‌بندی‌شده ارسال

  `user_id` nullable                 اتصال به User موجود، در صورت نیاز
                                     و پس از بررسی قرارداد

  `correlation_id`                   رهگیری امن درخواست
  ---------------------------------------------------------------------

این جدول DDL نهایی نیست و نباید بدون تطبیق با قرارداد فعلی عیناً
پیاده‌سازی شود.

### 13.1 تطبیق با مدل داده فعلی هم‌سفر

طبق معماری فنی v3.1، دامنه Identity موجود شامل `users`، `devices` و
`sessions` است و PostgreSQL منبع اصلی حقیقت داده‌های Backend محسوب می‌شود.
در نسخه‌های قرارداد دیتابیس که باید با Workspace جاری تطبیق داده شوند،
ساختار مفهومی زیر برای حساب و نشست تعریف شده است:

-   `users.phone_e164` با قید Unique؛ شماره canonical باید فقط پس از
    اثبات مالکیت به حساب متصل شود.
-   `devices` با شناسه تصادفی نصب و قید یکتایی ترکیبی
    `(user_id, installation_id)`.
-   `sessions.refresh_token_hash`؛ Refresh Token خام نباید در DB ذخیره
    شود.

این سند مجوز تغییر مستقیم DDL یا فرض وجود/عدم وجود ستون‌ها نیست. OpenCode
باید وضعیت واقعی `DATABASE_CONTRACT.md`، `DATA_DICTIONARY.md`، ORM
Models و Alembic revisions را بررسی کند و جدول‌های موجود را دوباره نسازد.

### 13.2 جدول OTP Challenge --- طرح پیشنهادی مشروط

اگر در Schema و Migrationهای فعلی جدول معادل OTP Challenge وجود ندارد،
پیشنهاد می‌شود یک جدول دامنه‌ای در همان ماژول Identity ایجاد شود؛ نام
پیشنهادی `auth_otp_challenges` است. این نام و DDL تا زمان تطبیق با
قرارداد فعلی قطعی نیست.

  ------------------------------------------------------------------------
  فیلد پیشنهادی              نوع مفهومی             الزام / کاربرد
  -------------------------- ---------------------- ----------------------
  `id`                       UUID PK                شناسه opaque و غیرقابل
                                                    حدس Challenge

  `phone_e164`               VARCHAR(20)            شماره canonical؛ داده
                                                    شخصی با دسترسی محدود و
                                                    retention کوتاه

  `phone_fingerprint`        CHAR(64)               HMAC شماره با Secret
                                                    سرور برای lookup/rate
                                                    limit بدون قراردادن
                                                    شماره در کلیدهای Redis
                                                    یا Metric

  `otp_digest`               BYTEA / VARCHAR        HMAC کد با کلید مستقل
                                                    سمت سرور و وابسته به
                                                    Challenge

  `digest_key_version`       VARCHAR                نسخه کلید HMAC برای
                                                    Rotation

  `status`                   VARCHAR / ENUM         مانند `created`,
                                                    `sending`, `sent`,
                                                    `delivery_unknown`,
                                                    `failed`, `verified`,
                                                    `expired`, `locked`,
                                                    `superseded`؛ نام
                                                    نهایی تابع State
                                                    Machine موجود

  `attempt_count`            INTEGER                تعداد تلاش‌های Verify

  `max_attempts`             INTEGER                سقف تلاش ثبت‌شده برای
                                                    Challenge

  `created_at`               TIMESTAMPTZ            زمان ایجاد در UTC

  `expires_at`               TIMESTAMPTZ            انقضای Challenge بر
                                                    مبنای ساعت سرور

  `sent_at`                  TIMESTAMPTZ NULL       زمان پذیرش موفق
                                                    Provider

  `resend_after`             TIMESTAMPTZ NULL       زمان مجاز درخواست مجدد

  `consumed_at`              TIMESTAMPTZ NULL       زمان مصرف موفق و
                                                    یک‌باره

  `provider_status`          VARCHAR NULL           فقط دسته‌بندی امن نتیجه
                                                    ارسال

  `provider_reference`       VARCHAR NULL           شناسه پیام Provider،
                                                    فقط اگر واقعاً در پاسخ
                                                    رسمی وجود داشته باشد

  `installation_id`          UUID NULL              شناسه نصب اعلام‌شده؛
                                                    فقط اگر با قرارداد
                                                    Device موجود سازگار
                                                    باشد

  `request_ip_fingerprint`   VARCHAR NULL           شناسه HMAC‌شده IP برای
                                                    تحلیل Abuse؛ IP خام در
                                                    صورت عدم نیاز ذخیره
                                                    نشود

  `correlation_id`           UUID NULL              اتصال امن لاگ‌ها و
                                                    رخدادها
  ------------------------------------------------------------------------

قواعد Schema و Index:

1.  `phone_e164` برای Challenge لازم است تا Backend بتواند پیامک را
    ارسال و Verify را به همان شماره مقید کند؛ این مقدار باید فقط در
    مسیرهای لازم قابل دسترسی باشد و پس از پایان پنجره نگهداری Challenge
    پاک/ناشناس شود.
2.  `phone_fingerprint` باید با HMAC و Secret سمت سرور ساخته شود؛ Hash
    ساده شماره تلفن برای این منظور کافی نیست.
3.  `otp_digest` باید HMAC کد به‌همراه `challenge_id` و Purpose/Domain
    باشد. کد خام ذخیره نشود.
4.  روی `(phone_fingerprint, created_at DESC)` برای بررسی سابقه و
    محدودیت‌ها Index مناسب بررسی شود.
5.  روی `expires_at` و وضعیت‌های قابل پاک‌سازی Index ایجاد شود تا Cleanup
    کارآمد باشد.
6.  Unique/Partial Index برای جلوگیری از چند Challenge معتبر هم‌زمان برای
    یک شماره فقط پس از تعیین دقیق Stateهای فعال و بررسی رفتار Resend
    طراحی شود.
7.  قیدهای `attempt_count >= 0`، `max_attempts > 0` و ترتیب زمانی معتبر
    در DB یا Service enforce شوند.
8.  چون کاربر جدید تا Verify موفق نباید ساخته شود، Challenge الزاماً به
    `users.id` وابسته نیست. افزودن `user_id` nullable فقط در صورتی مجاز
    است که نیاز واقعی و قرارداد موجود آن را توجیه کند.
9.  برای حساب موجود، User فقط بعد از Verify موفق با جست‌وجوی `phone_e164`
    بازیابی می‌شود؛ برای شماره جدید، ساخت User و صدور Session در تراکنش
    امن پس از Verify انجام می‌شود.
10. Challenge منقضی/مصرف‌شده باید طبق Retention کوتاه پاک یا ناشناس شود؛
    تاریخچه امنیتی لازم باید از طریق Audit امن و بدون OTP/شماره کامل ثبت
    شود.

**نکته مهم:** این جدول یک پیشنهاد طراحی برای Gap احتمالی است، نه اعلام
قطعی اینکه باید Migration جدید ساخته شود. اگر Schema فعلی معادل آن را
دارد، همان باید توسعه یابد.

### 13.3 Rate Limit و ذخیره‌سازی موقت

-   Challenge و وضعیت قطعی Verify در PostgreSQL نگهداری شوند تا پس از
    Restart سرویس از بین نروند.
-   شمارنده‌های پرتکرار Rate Limit و Cooldown در Redis موجود پروژه با TTL
    و عملیات اتمیک نگهداری شوند؛ Redis جایگزین رکورد Challenge و منبع
    حقیقت Verify نیست.
-   برای Rate Limit از کلیدهای مبتنی بر HMAC شماره، IP و Installation
    استفاده شود؛ شماره یا IP خام در نام کلید Redis قرار نگیرد.
-   محدودیت‌ها باید بین همه Processها/Workerها مشترک باشند. Counter
    حافظه‌ای محلی هر Uvicorn Worker کافی نیست.
-   اگر Redis یا سازوکار مشترک Rate Limit در دسترس نیست، Endpoint عمومی
    OTP باید Fail Closed یا با سیاست محافظه‌کارانه مصوب عمل کند؛ نباید
    محدودیت را بی‌صدا حذف کند.
-   پاک‌سازی Challengeهای منقضی با Scheduler/Worker موجود و Batch محدود
    انجام شود. برای OTP سرویس زمان‌بندی یا صف مستقل ایجاد نشود.

### 13.4 مرز تراکنش Request و Verify

**Request OTP:**

1.  اعتبارسنجی و canonicalization شماره.
2.  بررسی Rate Limit/Cooldown.
3.  ایجاد Challenge و ذخیره HMAC در یک تراکنش کوتاه.
4.  Commit تراکنش.
5.  ارسال پیامک با Faraz خارج از تراکنش DB.
6.  ثبت نتیجه Provider با تراکنش کوتاه دوم.
7.  پاسخ عمومی و بدون افشای وضعیت حساب یا پاسخ خام Provider.

اگر ساختار موجود Outbox برای این کار مناسب است، از همان استفاده شود؛ اما
OTP نباید وارد صف عمومی Agent/Research یا Toolهای AI شود. اگر ارسال
مستقیم انتخاب شد، باید وضعیت `delivery_unknown` و عدم Retry کور پوشش
داده شود.

**Verify OTP:**

1.  Challenge با قفل/UPDATE شرطی اتمیک خوانده شود.
2.  وضعیت، TTL، تعداد تلاش و شماره/هدف Challenge بررسی شود.
3.  Digest ورودی با Constant-Time Compare بررسی شود.
4.  تلاش اشتباه و قفل‌شدن Challenge به‌شکل اتمیک ثبت شود.
5.  در موفقیت، Challenge در همان تراکنش مصرف شود.
6.  در همان مرز تراکنش دامنه‌ای، User موجود بازیابی یا برای شماره جدید
    ایجاد شود و Session/Device طبق قرارداد فعلی ایجاد شود.
7.  صدور پاسخ Token فقط پس از Commit موفق انجام شود؛ شکست تراکنش نباید
    Token یا User نیمه‌کاره ایجاد کند.

برای جلوگیری از ساخت دو حساب هم‌زمان، Unique Constraint روی
`users.phone_e164` مرجع نهایی است و خطای Unique باید به بازیابی امن همان
User منتهی شود.

### 13.5 تغییرات احتمالی در جداول موجود

  -----------------------------------------------------------------------
  موجودیت                 تغییر احتمالی           شرط انجام
  ----------------------- ----------------------- -----------------------
  `users`                 اطمینان از `phone_e164` بررسی قرارداد و داده‌های
                          canonical و Unique؛     فعلی؛ شماره فقط پس از
                          احتمالاً افزودن          OTP معتبر به حساب متصل
                          `phone_verified_at` فقط شود
                          اگر مدل فعلی وضعیت      
                          Verified را صریحاً نگه   
                          نمی‌دارد                 

  `devices`               استفاده مجدد از         فقط از مدل و endpoint
                          Installation ID و ثبت   فعلی استفاده شود؛ جدول
                          Device در زمان صدور     جدید نسازید
                          Session                 

  `sessions`              استفاده مجدد از Refresh هیچ جدول Session موازی
                          Hash، Rotation، Expiry، ساخته نشود
                          Revoke و Device FK      
                          موجود                   

  `auth_otp_challenges`   ایجاد یا توسعه          فقط اگر معادل آن در DB
                          Challenge persistence   فعلی وجود ندارد

  Audit/Security Events   ثبت دسته‌بندی رخدادهای   ابتدا از جدول/سامانه
                          OTP و Abuse             رخداد موجود استفاده
                                                  شود؛ جدول تازه بدون
                                                  نیاز اثبات‌شده ممنوع
  -----------------------------------------------------------------------

`phone_verified_at` یک پیشنهاد مشروط است، نه الزام قطعی. اگر قرارداد
فعلی تضمین می‌کند `phone_e164` فقط از مسیر Verify موفق مقداردهی می‌شود و
وضعیت حساب‌های قدیمی نیز روشن است، ممکن است افزودن این ستون ضرورتی نداشته
باشد. در غیر این صورت، معنای دقیق آن باید در Data Dictionary و Migration
ثبت شود.

------------------------------------------------------------------------

## 14. پیاده‌سازی Backend --- اجزای لازم و مرز مسئولیت

Backend باید از ساختار Modular Monolith و Composition موجود پیروی کند.
نام پوشه‌ها و کلاس‌ها نمونه‌اند و باید با الگوی واقعی Repository هماهنگ
شوند.

  ---------------------------------------------------------------------
  جزء                                مسئولیت
  ---------------------------------- ----------------------------------
  `PhoneNumberNormalizer`            تبدیل ارقام فارسی/عربی، اعتبارسنجی
                                     و canonicalization شماره

  `OtpService`                       تولید OTP، HMAC، TTL، تلاش‌ها، مصرف
                                     یک‌باره و State Machine

  `OtpChallengeRepository`           Persistence و عملیات اتمیک
                                     Challenge در PostgreSQL

  `SmsProvider`                      قرارداد عمومی ارسال async

  `FarazSmsProvider`                 Adapter اختصاصی Pattern API فراز

  `Auth/IdentityService` موجود       بازیابی/ساخت User و ایجاد Session
                                     با منطق فعلی

  Settings/Composition موجود         ساخت Provider و تزریق Secretها و
                                     HTTP Client

  Redis Rate Limiter موجود           محدودیت مشترک
                                     شماره/IP/Installation

  Scheduler/Worker موجود             پاک‌سازی Challengeهای منقضی، در
                                     صورت نیاز
  ---------------------------------------------------------------------

الزامات:

-   Endpointهای Request و Verify عمومی از نظر Bearer Auth هستند؛ اما
    باید Rate Limit، Validation و Anti-Abuse داشته باشند.
-   هیچ‌یک از مسیرهای OTP نباید از `AuthenticatedApiTransport` سمت
    Android یا Middlewareای عبور کنند که Access Token را پیش‌شرط می‌داند.
-   مسیرهای محافظت‌شده پس از ورود باید همان Session/Token فعلی را مصرف
    کنند.
-   `Auth/IdentityService` موجود باید مرجع صدور Session بماند؛ OTP نباید
    Token format یا Session lifecycle جداگانه بسازد.
-   تماس با Faraz فقط از طریق Adapter و HTTP Client async مدیریت‌شده
    انجام شود.
-   خطاهای Provider به Error Codeهای عمومی نگاشت شوند؛ جزئیات Provider
    فقط در Log امن Redacted باقی بماند.
-   هیچ OTP، متن کامل پیامک، API Key یا شماره کامل در
    Log/Trace/Metric/Crash Report ثبت نشود.

### 14.1 تنظیمات محیطی Backend

نام‌های پیشنهادی تنظیمات؛ قبل از افزودن باید با Settings موجود و الگوی
نام‌گذاری ENV تطبیق داده شوند:

  Environment Variable            کاربرد
  ------------------------------- --------------------------------------------
  `FARAZ_API_KEY`                 کلید API فراز؛ Secret
  `FARAZ_ORIGINATOR`              شماره خط ارسال تأییدشده
  `FARAZ_PATTERN_CODE`            UID الگوی OTP
  `FARAZ_TIMEOUT_SECONDS`         Timeout درخواست
  `OTP_TTL_SECONDS`               مدت اعتبار OTP
  `OTP_MAX_ATTEMPTS`              سقف تلاش Verify
  `OTP_RESEND_COOLDOWN_SECONDS`   فاصله درخواست مجدد
  `OTP_RATE_LIMIT_*`              سقف‌های Rate Limit طبق الگوی Settings موجود
  `OTP_HMAC_SECRET`               Secret مستقل برای HMAC OTP و Fingerprintها
  `OTP_HMAC_KEY_VERSION`          نسخه کلید HMAC

Endpoint فراز در نسخه فعلی ثابت است:
`https://api.iranpayamak.com/ws/v1/sms/pattern`. اگر `FARAZ_BASE_URL`
قابل تنظیم باقی می‌ماند، باید فقط Host و Path مجاز را بپذیرد و تغییر آن
از ورودی کاربر، مدل یا دیتابیس ممنوع باشد. Secretهای Production باید فقط
در Secret Store/Environment امن سرور تنظیم شوند؛ هرگز در Git، APK،
`BuildConfig` یا `local.properties` قرار نگیرند.

### 14.2 API Contract و OpenAPI

-   `POST /api/v1/auth/otp/request` و `POST /api/v1/auth/otp/verify`
    باید در OpenAPI رسمی ثبت شوند.
-   Schemaهای Request/Response باید با Pydantic DTOهای Backend و Kotlin
    DTOهای Android تطبیق داده شوند.
-   Request OTP و Verify نباید Bearer Token لازم داشته باشند؛ اما
    مسیرهای Refresh/Logout مطابق قرارداد Auth فعلی باقی بمانند.
-   برای Request OTP، Idempotency و Resend باید طوری طراحی شوند که Retry
    شبکه باعث ارسال ناخواسته چند پیامک نشود.
-   Error Envelope استاندارد پروژه حفظ شود؛ Error Codeهای جدید باید در
    OpenAPI، Android mapping و Traceability ثبت شوند.
-   اگر مسیر یا نام Endpoint در کد فعلی متفاوت است، قبل از تغییر مسیر
    باید Clientهای موجود و تصمیم‌های ثبت‌شده بررسی شوند.

## 15. تست‌ها و معیار پذیرش

### 14.1 Unit Tests --- OTP و Identity

-   تولید OTP دقیقاً 6 رقمی و با منبع تصادفی امن.
-   نرمال‌سازی شماره ایران با قالب‌های `09`، `+98`، `98` و `0098`.
-   رد شماره نامعتبر و حفظ صفر ابتدایی.
-   HMAC/Digest متفاوت برای Challengeهای متفاوت و عدم ذخیره OTP خام.
-   Expiry در مرز زمان.
-   سقف تلاش اشتباه و قفل Challenge.
-   مصرف یک‌باره و رد Replay.
-   Verify هم‌زمان فقط یک موفقیت.
-   ساخت فقط یک حساب برای شماره جدید در Race.
-   ورود شماره موجود به همان User ID.
-   Anti-enumeration در پاسخ Request.

### 14.2 Unit/Contract Tests --- Faraz Adapter

-   URL و HTTP Method دقیق.
-   Header `Api-Key` و عدم نشت آن در Log.
-   تطبیق UID الگو و کلیدهای Attributes.
-   شماره گیرنده رشته‌ای با قالب درست.
-   `number_format=english`.
-   موفقیت فقط با HTTP `201` و `status=success`.
-   Status غیرمنتظره، JSON خراب، پاسخ غیرموفق و Timeout.
-   Timeout مبهم و جلوگیری از Retry کور.
-   Timeoutهای HTTP و Async واقعی؛ Event Loop مسدود نشود.
-   عدم ارسال `schedule` برای OTP فوری.
-   Fake Provider فقط در Test/Development.

### 14.3 Integration Tests --- API/DB/Session

-   Request OTP و ثبت Challenge.
-   Verify موفق و صدور نشست.
-   Verify ناموفق بدون ساخت User/Session.
-   شماره جدید و موجود.
-   Unique Constraint و Race ثبت‌نام.
-   Refresh Rotation و Reuse Detection.
-   Logout و Logout All.
-   Multi-device sessions.
-   Tenant isolation و جلوگیری از دسترسی User A به داده User B.
-   درخواست OTP بدون Access Token و مسیرهای محافظت‌شده با Access Token.
-   عدم فعال بودن Dev Auth در Production.

### 15.4 Android Tests و Device Acceptance

-   اولین اجرا → صفحه ورود.
-   ورود شماره → ارسال OTP → صفحه تأیید.
-   Verify موفق → ورود به برنامه و ذخیره امن Token Pair.
-   بستن و بازکردن برنامه → بازیابی نشست بدون OTP مجدد.
-   Expired Access Token → Refresh خودکار و ادامه درخواست.
-   Revoke/Expired Refresh → بازگشت به Login.
-   Offline Startup → حفظ توکن و نمایش Offline، نه Logout کاذب.
-   Transport عمومی OTP به Access Token وابسته نباشد.
-   Transport محافظت‌شده قبل از Session readiness درخواست را زودهنگام رد
    نکند.
-   Chat پس از ورود واقعی بتواند به `POST /api/v1/agent/runs` برسد.
-   هیچ Logcat شامل OTP، Token، API Key یا شماره کامل نباشد.

### 15.5 Production Acceptance

Production فقط پس از این موارد قابل فعال‌سازی است:

-   الگوی OTP در پنل فراز ساخته و تأیید شده باشد.
-   UID الگو، شماره خط و API Key در Secretهای سرور تنظیم شده باشند.
-   ارسال و دریافت واقعی به شماره تحت کنترل مالک پروژه تست شده باشد.
-   Rate Limit و Abuse Protection در چند Process/Instance آزموده شده
    باشد.
-   Migration و Backup/Restore طبق رویه عملیاتی تأیید شده باشند.
-   Dev Auth در Production خاموش بماند.
-   HTTPS معتبر و مسیر API سالم باشد.
-   گزارش تست بدون افشای Secret/PII ثبت شود.

## 16. تصمیم‌ها، مقادیر باز و وضعیت

  ---------------------------------------------------------------------
  موضوع                              وضعیت این سند
  ---------------------------------- ----------------------------------
  استفاده از Faraz SMS برای OTP      تصمیم مورد توافق مالک پروژه

  Pattern-Based SMS                  روش منتخب برای OTP

  مالکیت تولید/تأیید OTP             Backend

  ساخت حساب فقط پس از Verify         الزام

  ورود مجدد در هر بار اجرای برنامه   ممنوع؛ Session Restore/Refresh
                                     لازم است

  جداسازی OTP Login از SMS محلی      الزام معماری

  OTP شش‌رقمی                         مبنای طراحی

  TTL حدود 2 دقیقه                   پیشنهاد اولیه؛ قابل تثبیت در
                                     Security Review

  حداکثر 5 تلاش و Cooldown حدود 60   پیشنهاد اولیه؛ قابل تثبیت
  ثانیه                              

  کشور/قالب شماره                    مثال‌های ارائه‌شده مربوط به شماره
                                     ایران‌اند؛ پشتیبانی بین‌المللی
                                     نیازمند تصمیم/تست

  UID Pattern و Originator واقعی     نیازمند تنظیم مالک پروژه در
                                     پنل/Secret سرور

  مقدار API Key                      محرمانه؛ فقط توسط مالک در Secret
                                     سرور تنظیم می‌شود

  جزئیات دقیق Response/Rate Limit    باید پیش از Production با مستند
  فراز                               رسمی و تست واقعی تأیید شود

  TTL نهایی Access/Refresh و سقف     مطابق تصمیم/قرارداد Auth موجود؛
  نشست‌ها                             تغییر بدون ADR ممنوع
  ---------------------------------------------------------------------

## 17. دستورالعمل اجرایی برای OpenCode

پیش از پیاده‌سازی، OpenCode باید:

1.  سند `Hamsafar_Technical_Architecture_v3_1_FA.md` را کامل و با
    پیوست‌های مرتبط مطالعه کند.
2.  قراردادهای واقعی `DATABASE_CONTRACT.md`، `DATA_DICTIONARY.md`،
    `OPENAPI.yaml`، `DECISION_REGISTER.md`، `CONTRACT_TRACEABILITY.md` و
    `CONFLICTS_AND_BLOCKERS.md` را بررسی کند.
3.  کد فعلی Identity، Auth endpoints، User/Session/Device models،
    migrations، Settings، DI/Composition، `SessionManager`،
    `AuthenticatedApiTransport`، Token Store و Android Login/Chat را از
    روی Workspace واقعی ممیزی کند.
4.  تفاوت این سند با کد و قرارداد را در گزارش `ARCH-CONFLICT` یا Gap
    List ثبت کند.
5.  هیچ جدول، Endpoint، Provider abstraction، Worker، Queue، Token Store
    یا Session Manager موازی نسازد.
6.  برای Faraz از Async HTTP Client موجود پروژه استفاده کند؛ کتابخانه
    HTTP دوم بدون دلیل معماری اضافه نکند.
7.  تست‌های Unit، Contract، Integration و Android را متناسب با تغییرات
    اضافه کند.
8.  هیچ Secret یا OTP واقعی درخواست، چاپ یا Commit نکند.
9.  Dev Auth را در Production فعال نکند و برای دور زدن احراز هویت، Token
    ساختگی نسازد.
10. به Production متصل نشود، Migration اجرا نکند، پیامک واقعی ارسال
    نکند، Deploy نکند و Commit/Push/Merge انجام ندهد مگر مالک پروژه
    جداگانه و صریحاً دستور دهد.
11. تغییرات فایل‌ها، Migrationها، تست‌ها، تصمیم‌های باز و هر مورد
    مسدودکننده را گزارش کند.

**ترتیب اولویت پیاده‌سازی پس از تأیید طراحی:** ممیزی قرارداد و کد
Identity موجود → نهایی‌سازی قرارداد OTP → پیاده‌سازی Faraz Adapter و تست
Contract → Backend OTP Request/Verify → اتصال به Session/Token فعلی →
Android Login UI و Session Restore → تست End-to-End در محیط غیر
Production → آماده‌سازی امن Production.

------------------------------------------------------------------------

## پیوست A --- نمونه مفهومی Adapter فراز

این نمونه صرفاً برای روشن‌کردن قرارداد فنی است؛ کد Production نهایی باید
با ساختار فعلی پروژه، DI، تنظیمات، Error Envelope، Logging و HTTP Client
موجود یکپارچه شود.

``` python
import httpx

class FarazSmsProvider:
    BASE_URL = "https://api.iranpayamak.com/ws/v1/sms/pattern"

    def __init__(
        self,
        *,
        api_key: str,
        originator: str,
        pattern_code: str,
        client: httpx.AsyncClient,
    ) -> None:
        self._api_key = api_key
        self._originator = originator
        self._pattern_code = pattern_code
        self._client = client

    async def send_otp(self, *, recipient: str, code: str):
        payload = {
            "code": self._pattern_code,
            "attributes": {"code": code},
            "recipient": recipient,
            "line_number": self._originator,
            "number_format": "english",
        }
        headers = {
            "Accept": "application/json",
            "Content-Type": "application/json",
            "Api-Key": self._api_key,
        }

        try:
            response = await self._client.post(
                self.BASE_URL,
                headers=headers,
                json=payload,
                follow_redirects=False,
            )
            if response.status_code != 201:
                return SmsSendResult.failure("provider_rejected")

            body = response.json()
            if not isinstance(body, dict) or body.get("status") != "success":
                return SmsSendResult.failure("provider_invalid_response")

            return SmsSendResult.success()
        except httpx.TimeoutException:
            return SmsSendResult.unknown("provider_timeout")
        except (httpx.HTTPError, ValueError):
            return SmsSendResult.failure("provider_unavailable")
```

`SmsSendResult` در نمونه، نوع نتیجه مفهومی است و باید در پروژه با نوع
خطا/Result استاندارد موجود جایگزین شود. در هیچ حالت `api_key`، `code` یا
Payload کامل نباید Log شود.

## پیوست B --- چک‌لیست مالک پنل فراز

-   [ ] الگوی OTP در پنل ساخته شده است.
-   [ ] نام متغیر الگو با `attributes` یکسان است.
-   [ ] UID الگو ثبت شده است.
-   [ ] خط ارسال فعال انتخاب شده است.
-   [ ] دسترسی API برای Pattern SMS فعال است.
-   [ ] API Key فقط در Secret سرور قرار گرفته است.
-   [ ] ارسال آزمایشی به شماره تحت کنترل مالک موفق بوده است.
-   [ ] متن، ارقام، زمان تحویل و محدودیت‌های پنل بررسی شده‌اند.
-   [ ] هیچ Secret یا OTP در Git/Android/Log قرار نگرفته است.

------------------------------------------------------------------------

## پیوست C --- طبقه‌بندی نتیجه تحویل (DELIVERED / REJECTED / UNKNOWN)

این پیوست رفتار عملیاتی پیاده‌سازی‌شده برای تفسیر پاسخ ارائه‌دهنده و
وضعیت Challenge را تثبیت می‌کند تا «ارسال موفق اما نمایش خطا در اپ» تکرار
نشود.

### C.1 سه‌گانه نتیجه

`FarazSmsProvider.send_otp` یک نتیجه ساختاریافته
(`SmsSendResult`) با یکی از سه وضعیت زیر برمی‌گرداند:

  -----------------------------------------------------------------------
  وضعیت            شرط تشخیص                          رفتار Backend
  ---------------- ---------------------------------- --------------------
  `DELIVERED`      پاسخ 2xx با نشانه موفقیت مستند      Challenge در وضعیت
                   (`status == "success"`؛ کد مستند   `sent`؛ پاسخ عادی
                   201، اما بدنه موفق روی هر 2xx       `delivery_status =
                   دیگر نیز پذیرفته می‌شود)            "delivered"`
                                                     
  `REJECTED`       رد صریح: HTTP 4xx، یا بدنه 2xx با  Challenge در وضعیت
                   نشانه شکست صریح                    `failed`؛ خطای 503
                                                     با کد
                                                     `SMS_PROVIDER_REJECTED`
                                                     (بدون افشای جزئیات
                                                     ارائه‌دهنده)
                                                     
  `UNKNOWN`        Timeout، قطع اتصال، 5xx،          Challenge در وضعیت
                   Redirect، JSON نامعتبر، یا 2xx      `sent` باقی می‌ماند
                   بدون نشانه موفقیت                   و قابل Verify است؛
                                                     پاسخ 200 با
                                                     `delivery_status =
                                                     "unknown"`
  -----------------------------------------------------------------------

### C.2 قواعد الزام‌آور

1.  Timeout پس از ارسال درخواست، «عدم ارسال» تلقی نمی‌شود؛ در نتیجه
    `UNKNOWN` هرگز به‌عنوان شکست قطعی به کاربر نمایش داده نمی‌شود.
2.  در `UNKNOWN` هیچ Retry خودکار انجام نمی‌شود تا پیامک تکراری ساخته
    نشود؛ کاربر پس از پایان Cooldown می‌تواند دوباره درخواست کند.
3.  در `UNKNOWN` Challenge معتبر می‌ماند تا اگر پیامک واقعاً رسیده باشد،
    همان کد قابل تأیید باشد.
4.  در `REJECTED` هیچ حساب/نشستی ساخته نمی‌شود و Challenge باطل می‌شود.
5.  هیچ‌گاه بدنه خام پاسخ ارائه‌دهنده، API Key، شماره کامل یا OTP در
    Log/پاسخ API ثبت نمی‌شود.
6.  تفسیر پاسخ فقط بر پایه نشانه‌های مستند (`status`) انجام می‌شود؛ هر
    2xx دلخواه بدون نشانه موفقیت، `DELIVERED` تلقی نمی‌شود.

### C.3 قرارداد API

پاسخ `POST /api/v1/auth/otp/request` شامل فیلد `delivery_status` با مقادیر
`delivered` یا `unknown` است. کد خطای `SMS_PROVIDER_REJECTED` (HTTP 503)
نشان‌دهنده رد صریح ارائه‌دهنده است و Retry برای کاربر ایمن است.

### C.4 وضعیت پیاده‌سازی

-   `DELIVERED` و `REJECTED` و `UNKNOWN`: پیاده‌سازی‌شده و Unit-tested با
    `httpx.MockTransport` بدون هیچ تماس شبکه‌ای واقعی.
-   تأیید زنده Faraz: در این مرحله انجام نشده است (نیازمند مجوز صریح
    مالک و شماره تحت کنترل).

