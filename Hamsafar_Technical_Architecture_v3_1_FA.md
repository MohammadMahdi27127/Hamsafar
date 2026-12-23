# هم‌سفر --- سند مرجع جامع محصول، معماری، قراردادها و نقشه اجرای پروژه

**نام انگلیسی:** Hamsafar --- Master Product & Technical Architecture\
**نسخه سند:** 3.1 (نسخه جامع ادغام‌شده و تکمیل‌شده)\
**تاریخ مبنا:** 23 دسامبر 2026\
**وضعیت:** نسخه جامع بازسازی‌شده؛ مبنای Master Architecture پس از تأیید مالک پروژه\
**سند قبلی:** `Hamsafar_Technical_Architecture_v2_FA.md`\
**Workspace:** `C:\Users\moham\Desktop\Hamsafar`\
**Repository:** `MohammadMahdi27127/Hamsafar`\
**آخرین CI مشاهده‌شده:** `Phase 6 Final CI Recovery`، commit کوتاه
`71eb5b2`؛ تمام Required Jobs در تصویر ارائه‌شده سبز هستند.

> سبز بودن CI فقط موفقیت Jobها و تست‌های تعریف‌شده در همان Run را اثبات
> می‌کند. این موضوع به‌تنهایی اثبات‌کننده اتصال زنده Gmail/Google Calendar،
> مجوزهای Google Cloud، اجرای SMS روی دستگاه واقعی، استقرار Production
> یا آمادگی عرضه عمومی نیست.

## فهرست مطالب

1.  هدف، دامنه و اعتبار سند
2.  واژه‌نامه و وضعیت تصمیم‌ها
3.  چشم‌انداز و تعریف محصول
4.  اصول غیرقابل مذاکره
5.  معماری کلان سیستم
6.  مرز Android و Backend
7.  Central Agent و اجرای ابزار
8.  قراردادهای امنیت، Policy و Approval
9.  معماری Backend و Domainها
10. معماری Android و ماژول‌ها
11. مدل داده، مالکیت و PostgreSQL
12. Sync، Offline-first و Idempotency
13. Worker، Scheduler، Outbox و عملیات پایدار
14. AI Provider Gateway و Arvan
15. Chat و Conversation
16. Planner، Task، Reminder و Life Planning
17. Google Calendar
18. Google Integration Core و OAuth
19. Gmail Connector و Sync
20. SMS Connector بومی Android
21. Message Intelligence مشترک
22. اتصال Message Intelligence به Planner
23. Memory و Learning Memory
24. Scanner
25. Object Storage و فایل‌ها
26. Privacy، Consent، Retention و Deletion
27. Search & Research Engine
28. API، OpenAPI و SSE
29. UI، UX و Design System
30. امنیت، تهدیدها و Hardening
31. Observability و عملیات
32. استقرار و محیط‌ها
33. تست، CI و معیارهای پذیرش
34. وضعیت واقعی پروژه
35. نقشه راه اجرایی از وضعیت فعلی
36. Governance و مدیریت اسناد
37. قواعد کار OpenCode
38. Definition of Ready / Done
39. Blockerها و ورودی‌های خارجی
40. پیوست‌ها و چک‌لیست‌ها

------------------------------------------------------------------------

# 1. هدف، دامنه و اعتبار سند

## 1.1 هدف

این سند مرجع اصلی محصول و معماری هم‌سفر است. تمام تصمیم‌های مهم محصولی،
مرزهای معماری، مسئولیت Domainها، جریان داده، امنیت، قراردادهای عملیاتی و
نقشه راه باید با آن سازگار باشند. این سند برای تصمیم‌گیری معماری، طراحی
دیتابیس، API، مرز ماژول‌ها، مجوز و رضایت، Worker، تست، دستورهای اجرایی
OpenCode و ارزیابی تکمیل واقعی قابلیت‌ها استفاده می‌شود.

## 1.2 جایگاه سند

پس از تصویب این نسخه، فایل حاضر جایگزین
`Hamsafar_Technical_Architecture_v2_FA.md` در نقش مرجع اصلی معماری
می‌شود. نسخه قبلی باید در تاریخچه Git باقی بماند؛ حذف تاریخچه یا بازنویسی
Git برای جایگزینی سند لازم نیست.

نام پیشنهادی فایل جدید: `Hamsafar_Technical_Architecture_v3_FA.md`. اگر
مالک پروژه بخواهد نام قدیمی حفظ شود، محتوای نسخه 3.0 در همان مسیر قرار
می‌گیرد. در هر دو حالت فقط یک فایل باید Master Architecture فعال باشد.

## 1.3 ترتیب اعتبار اسناد

پس از تصویب: 1. تصمیم جدید و صریح مالک پروژه؛ 2. همین Master
Architecture؛ 3. قراردادهای جاری مانند `DATABASE_CONTRACT.md`،
`DATA_DICTIONARY.md`، `OPENAPI.yaml`، `DECISION_REGISTER.md` و
`CONTRACT_TRACEABILITY.md`؛ 4. گزارش‌های فاز و تست‌های واقعی؛ 5. اسناد
تکمیلی قدیمی‌تر، فقط در قسمت‌های بدون تعارض؛ 6. توضیحات قدیمی و پیشنهادهای
تأییدنشده.

هیچ سند تکمیلی نباید بدون ثبت تصمیم، معماری مستقلی موازی با این سند
تعریف کند.

## 1.4 اسناد تکمیلی شناسایی‌شده

-   `Hamsafar_Complete_Product_Architecture_v1_1_FA.md`
-   `Hamsafar_Google_Integration_Gmail_Calendar_FA.md`
-   `Hamsafar_Messenger_Local_SMS_Architecture_FA.md`
-   `Hamsafar_Search_Research_Architecture_v1_0_FA.md`
-   `DATABASE_CONTRACT.md`
-   `DATA_DICTIONARY.md`
-   `OPENAPI.yaml`
-   `DECISION_REGISTER.md`
-   `CONTRACT_TRACEABILITY.md`
-   `CONFLICTS_AND_BLOCKERS.md`
-   `PHASE6_FINAL_REPORT.md`

پس از تصویب، اسناد تکمیلی Gmail، SMS و Search یا به‌عنوان جزئیات فنی
هم‌راستا حفظ می‌شوند یا در صورت تکرار/تعارض اصلاح و ادغام می‌شوند.

## 1.5 وضعیت تصمیم‌ها

  -----------------------------------------------------------------------
  وضعیت                               معنی
  ----------------------------------- -----------------------------------
  LOCKED                              تصمیم صریح و تثبیت‌شده؛ تغییر فقط با
                                      تصمیم جدید ثبت‌شده

  CURRENT                             رفتار یا فناوری فعلی پروژه که باید
                                      حفظ شود مگر نقص واقعی اثبات شود

  REQUIRED                            الزام محصول یا فنی برای تکمیل

  PROPOSED                            پیشنهاد معماری نیازمند تأیید

  OPEN                                تصمیم باز؛ نباید با فرض پنهان پر
                                      شود

  BLOCKED                             وابسته به ورودی خارجی یا تصمیم
                                      موجودنبودن

  DEFERRED                            عمداً به مرحله بعد موکول شده

  DEPRECATED                          تصمیم یا مسیر قدیمی که دیگر نباید
                                      مبنای توسعه باشد
  -----------------------------------------------------------------------


## 1.6 اصل تکمیل‌بودن و حفظ جزئیات نسخه پیشین

این نسخه با هدف خلاصه‌سازی نسخه ۲ تهیه نشده است. نسخه ۲ شامل جزئیات طراحی،
DDL مفهومی، مدل داده، ERD، قراردادهای Agent و Tool، API/SSE، Android،
Room/Sync، امنیت، تست و قواعد تحویل بوده است. در نسخه ۳.۱، متن کامل نسخه ۲
در انتهای همین فایل به‌صورت پیوست تاریخی حفظ شده تا هیچ جزئیات فنی صرفاً
به‌دلیل بازآرایی سند از بین نرود.

**قاعده مهم برای هر مدل هوش مصنوعی، OpenCode و توسعه‌دهنده:** بخش‌های ۱ تا ۴۰
این سند، مشخصات جاری و مرجع هستند. پیوست «متن کامل نسخه ۲ ـ مرجع تاریخی
غیرعملیاتی» فقط برای بازیابی جزئیات و ردیابی منشأ طراحی است؛ هر عبارت آن که
با تصمیم‌ها، قراردادها یا وضعیت جاری نسخه ۳.۱ تعارض دارد، منسوخ است و نباید
اجرا یا به‌عنوان تصمیم فعلی تفسیر شود. در صورت ابهام واقعی، مورد باید در
`CONFLICTS_AND_BLOCKERS.md` ثبت شود و مدل حق انتخاب سلیقه‌ای ندارد.

نسخه ۳.۱ عمداً از نسخه ۲ کوتاه‌تر نیست: متن تاریخی آن کامل نگهداری می‌شود و
تمام قابلیت‌ها و تصمیم‌های جدید در بخش جاری نسخه ۳ آمده‌اند. کوتاه یا بلند
بودن سند معیار کیفیت نیست؛ کامل‌بودن، بدون‌تعارض‌بودن و قابلیت ردیابی معیارند.

## 1.7 ماتریس تغییرات کلیدی نسبت به نسخه ۲

| موضوع | متن/وضعیت قبلی نسخه ۲ | مرجع جاری نسخه ۳.۱ |
|---|---|---|
| AI Provider | Arvan به‌عنوان Provider فعلی با جزئیات اولیه | Provider-neutral Gateway؛ Arvan فقط Adapter فعلی؛ تغییر Provider بدون تغییر Domainها و قرارداد داخلی |
| Storage | سهمیه ثابت ۵ GiB برای هر کاربر | ذخیره‌سازی Elastic/On-demand؛ شروع مصرف و رزرو از صفر؛ بدون پیش‌اختصاص فیزیکی؛ quota منطقی از ظرفیت فیزیکی جدا |
| Central Agent | یک هسته مرکزی | حفظ و تکمیل؛ هیچ Agent مستقل برای Planner/Gmail/SMS/Research ساخته نمی‌شود |
| Worker | زیرساخت و زمان‌بندی مشروط/در حال طراحی | PostgreSQL منبع حقیقت، Outbox پایدار، Redis broker، Worker/Scheduler مشترک و Jobهای idempotent |
| Gmail | Messenger آینده/طراحی اولیه | Gmail Connector سمت Backend، OAuth و Sync پایدار، Worker integration و privacy lifecycle |
| SMS | Messenger آینده/عدم پیاده‌سازی | Connector بومی Android؛ SMS خام روی دستگاه می‌ماند؛ OTP exclusion؛ داده مشتق‌شده فقط طبق consent |
| Message Intelligence | جریان اولیه پیام و Planner | Pipeline مشترک Gmail/SMS با provenance، confidence، deduplication و اتصال Proposal |
| Search & Research | قابلیت مستقل تعریف‌نشده/آینده | Domain متصل به Central Agent با evidence، citation، evaluator و کنترل هزینه |
| Roadmap | ترتیب فازهای اولیه سند ۲ | نقشه راه جاری بخش ۳۵ نسخه ۳.۱؛ گزارش‌های واقعی فاز و CI ملاک وضعیت‌اند |
| Google OAuth | اتصال Calendar به‌صورت اولیه | Google Integration Core مشترک در زیرساخت OAuth؛ Scope، lifecycle و Sync مستقل برای Gmail و Calendar |

این جدول خلاصه تغییرات اصلی است و جایگزین جزئیات هر فصل جاری نیست.

# 2. واژه‌نامه و وضعیت تصمیم‌ها

  -----------------------------------------------------------------------
  اصطلاح                              تعریف
  ----------------------------------- -----------------------------------
  Central Agent                       تنها هسته هوشمند مرکزی برای فهم
                                      درخواست، انتخاب ابزار و هماهنگی
                                      Domainها

  Domain                              بخش مستقل منطق کسب‌وکار با قرارداد،
                                      سرویس و مالکیت مشخص

  Tool                                قابلیت Typed و ثبت‌شده که Central
                                      Agent از طریق Policy فراخوانی می‌کند

  Android Local Tool                  ابزاری که فقط روی دستگاه و پس از
                                      بررسی مجوز اجرا می‌شود

  Proposal                            پیشنهاد قابل مشاهده و ویرایش که قبل
                                      از اجرای عملیات نیازمند تأیید است

  Approval                            تأیید صریح کاربر برای Proposal یا
                                      Invocation دقیق

  Connector                           Adapter ارتباطی با منبع یا سرویس
                                      خارجی

  Sync                                همگام‌سازی کنترل‌شده با
                                      Cursor/Version/Conflict

  Outbox                              رخداد پایدار ثبت‌شده در همان تراکنش
                                      تغییر Domain، برای انتشار بعدی

  Worker                              پردازشگر پس‌زمینه مستقل از API

  Scheduler                           زمان‌بند ایجاد/آماده‌سازی Jobها؛ منبع
                                      حقیقت زمان‌بندی نیست

  Idempotency                         تضمین اینکه اجرای تکراری اثر تکراری
                                      ناخواسته ایجاد نکند

  Retention                           سیاست مدت و شرط نگهداری داده

  Purge                               حذف واقعی داده طبق سیاست Retention

  Derived Data                        داده ساختاریافته استخراج‌شده از منبع
                                      خام

  Raw Content                         محتوای اصلی منبع، مانند متن ایمیل
                                      یا SMS

  Tenant Isolation                    جداسازی داده کاربران و جلوگیری از
                                      دسترسی بین کاربران

  Evidence                            شاهد قابل ردیابی برای پشتیبانی از
                                      Claim در Research

  Citation                            ارجاع قابل نمایش به منبع و محل شاهد
  -----------------------------------------------------------------------

## 2.1 تصمیم‌های قفل‌شده

1.  هم‌سفر یک Android Personal AI Agent است.
2.  Central Agent واحد در Backend تنها مغز و ارکستریتور اصلی است.
3.  Planner، Scanner، Gmail، SMS، Memory، Calendar و Search Agent مستقل
    نیستند؛ Domain یا Capability هستند.
4.  Android Native با Kotlin و Jetpack Compose است.
5.  حداقل Android برابر API 28 / Android 9 است.
6.  Backend با Python و FastAPI توسعه داده شده است.
7.  PostgreSQL منبع حقیقت داده‌های Backend است.
8.  Redis منبع حقیقت داده‌های دامنه یا Job نیست؛ Broker/زیرساخت انتقال
    پیام است.
9.  Worker و Scheduler زیرساخت مشترک دارند؛ Domainها Queue Engine موازی
    نمی‌سازند.
10. Backend به منابع محلی Android دسترسی مستقیم ندارد.
11. SMS خام از دستگاه خارج نمی‌شود.
12. ایجاد Task از تحلیل AI باید از مسیر Proposal → Approval انجام شود.
13. عملیات حساس بدون Policy و Confirmation معتبر اجرا نمی‌شود.
14. Object Storage باید Elastic و On-demand باشد؛ پیش‌اختصاص فیزیکی ثابت
    برای هر کاربر ممنوع است.
15. Arvan Provider فعلی AI است، اما معماری Provider-neutral می‌ماند.
16. Google Calendar و Gmail APIهای جدا با Scope و Sync مستقل‌اند؛
    می‌توانند در یک Google Cloud Project و تجربه اتصال مشترک مدیریت شوند.
17. Calendar Write در حالت پیش‌فرض خاموش است.
18. Search & Research یک Domain متصل به Central Agent است، نه Agent دوم.
19. داده و محتوای دریافتی از ایمیل، SMS، وب و فایل، ورودی Untrusted است
    و نمی‌تواند Policy یا System Instruction را تغییر دهد.
20. ماژول‌ها باید قابل جداسازی باشند، بدون ایجاد Microservice زودهنگام.

## 2.2 تصمیم‌های باز و محدودیت‌ها

-   Google OAuth Consent Verification و وضعیت انتشار؛
-   نیازهای احتمالی Google Security Assessment برای Gmail Restricted
    Scopes؛
-   انتخاب OAuth Clientها بر اساس Flow واقعی؛
-   شرایط واقعی Hosting و منابع Production؛
-   RPO/RTO و فرآیند Restore عملیاتی؛
-   Retention عمومی ایمیل‌های بدون رویداد؛
-   Retention محلی SMS بدون تاریخ رویداد؛
-   مدل محلی AI برای SMS و هزینه/دقت آن؛
-   محدودیت‌های Google Play برای مجوزهای SMS و مسیر انتشار؛
-   Search Provider نهایی پس از Benchmark؛
-   بودجه و سقف هزینه Research؛
-   SLO و Load بر اساس بار واقعی؛
-   سیاست نهایی Token/Session پس از Threat Modeling.

باز بودن یک مورد، نباید فازهای مستقل را متوقف کند. فقط بخش وابسته به آن
مورد متوقف می‌شود.

# 3. چشم‌انداز و تعریف محصول

## 3.1 تعریف محصول

هم‌سفر یک همراه هوشمند شخصی است که با رضایت و کنترل کاربر، زمینه و
ترجیحات او را می‌آموزد، اطلاعات مجاز را از منابع متصل دریافت می‌کند،
برنامه‌ریزی انجام می‌دهد، تحقیق می‌کند و برای اجرای عملیات از ابزارهای مجاز
استفاده می‌کند.

هم‌سفر صرفاً Chatbot، Task Manager، Calendar Client یا Search UI نیست.
ارزش محصول از اتصال کنترل‌شده این قابلیت‌ها در یک تجربه واحد حاصل می‌شود.

## 3.2 قابلیت‌های اصلی

-   مکالمه طبیعی و پیوسته؛
-   مدیریت Context و Memory؛
-   پیشنهاد و مدیریت Task؛
-   برنامه‌ریزی روزانه، هفتگی و بلندمدت؛
-   مدیریت Reminder؛
-   اتصال و همگام‌سازی Google Calendar؛
-   دریافت و تحلیل ایمیل‌های مجاز؛
-   تحلیل محلی SMS در Android؛
-   استخراج رویداد و Task Candidate؛
-   اتصال Candidate به Proposal؛
-   مدیریت فایل و Object Storage؛
-   Scanner در محدوده مجاز Android؛
-   Search و Research چندمنبعی با Citation؛
-   ابزارهای آینده بر اساس نیاز واقعی.

## 3.3 تجربه واحد

ورودی اصلی کاربر یک تجربه مکالمه‌ای واحد است. کاربر نباید برای Planner،
Gmail، SMS، Calendar یا Search با چند Agent مستقل صحبت کند. Central
Agent با توجه به Intent، Context، Permission و Policy، Domain و Tool
مناسب را انتخاب می‌کند.

نمونه درخواست‌ها: - «برای فردا برنامه‌ام رو بچین.» - «ایمیل‌های مهم امروز
رو خلاصه کن.» - «از این ایمیل یک کار پیشنهاد بده.» - «پیامک محلی مربوط
به نوبت رو بررسی کن.» - «برای این هفته زمان آزاد پیدا کن.» - «درباره این
موضوع تحقیق کن و منبع بده.» - «این ترجیح رو به حافظه‌ات بسپار.»

## 3.4 محدوده اختیار

-   تحلیل می‌تواند خودکار و کم‌خطر باشد، در چارچوب Consent.
-   پیشنهاد می‌تواند خودکار تولید شود.
-   عملیات حساس باید تأیید معتبر داشته باشد.
-   اجرای عملیات محلی فقط در Android و از مسیر مجاز OS انجام می‌شود.
-   عملیات خارجی فقط با Scope و مجوز سرویس مربوط انجام می‌شود.
-   کاربر باید بتواند قابلیت‌ها را خاموش، قطع اتصال و داده‌های مربوط را
    حذف کند.

# 4. اصول غیرقابل مذاکره

1.  **یک مغز:** فقط یک Central Agent.
2.  **Modular Monolith:** Backend تا زمان اثبات نیاز در قالب Modular
    Monolith باقی می‌ماند.
3.  **مرز دستگاه:** Backend هیچ دسترسی مستقیمی به SMS، فایل‌ها، اپ‌ها یا
    داده محلی Android ندارد.
4.  **Least Privilege:** حداقل مجوز، حداقل Scope و حداقل داده لازم.
5.  **Explicit Consent:** مجوز OS و Consent محصول دو مفهوم مستقل‌اند.
6.  **Proposal before action:** Task/Reminder و عملیات حساس از مسیر
    تأیید.
7.  **PostgreSQL Source of Truth:** وضعیت پایدار در PostgreSQL ثبت
    می‌شود.
8.  **At-least-once delivery:** Worker باید تحویل تکراری را فرض کند؛
    Handlerها Idempotent باشند.
9.  **No network inside long DB transaction:** تماس Google، Arvan یا
    Object Storage در تراکنش باز و طولانی انجام نمی‌شود.
10. **No secrets in client:** Secretهای Backend در Android یا Repository
    قرار نمی‌گیرند.
11. **No raw SMS upload:** متن خام SMS، OTP و محتوای محلی پیامک به
    Backend ارسال نمی‌شود.
12. **No hidden access:** Accessibility scraping، Notification scraping
    یا دور زدن Sandbox ممنوع است.
13. **No fake completion:** صفحه UI، Stub، Mock یا Endpoint به معنی
    تکمیل قابلیت واقعی نیست.
14. **No weakening tests:** برای سبز کردن CI، تست معتبر حذف یا تضعیف
    نمی‌شود.
15. **No duplicate infrastructure:** Domainها Worker، Scheduler، Token
    Vault یا OAuth Core موازی نمی‌سازند.
16. **No speculative microservices:** جداسازی سرویس فقط با دلیل عملیاتی
    و تصمیم ثبت‌شده.
17. **Traceability:** هر قابلیت مهم باید به تصمیم، قرارداد، کد و تست
    قابل ردیابی باشد.

# 5. معماری کلان سیستم

## 5.1 نمای منطقی

``` text
ANDROID APPLICATION
  Compose UI: Chat / Planner / Calendar / Scanner / Settings
  Local Tool Runtime | Permission Gateway | Consent
  SMS Connector (raw content local-only) | Room | WorkManager
  Keystore-backed Token Vault
                 │ HTTPS / authenticated API / SSE
                 ▼
FASTAPI BACKEND
  API / Identity / Authorization / Rate Limits
  CENTRAL AGENT: Conversation / Context / Memory / Tool Registry
  Policy / Confirmation / Dispatcher / Result
  Domains: Planner | Calendar | Gmail | Message Intelligence
           Memory | Scanner | Storage | Sync | Search & Research
  Shared: PostgreSQL | Outbox | Redis Broker | Worker | Scheduler
          Object Storage | Audit | Metrics | Logging
        │                           │
        ▼                           ▼
   Google APIs                 Arvan AI Provider
 Gmail / Calendar              Provider Gateway
        │
        ▼
 Search Providers / Safe Web Fetchers (مرحله Search)
```

## 5.2 جریان اختیار

1.  کاربر درخواست را در Android ارسال می‌کند.
2.  Backend هویت را از Authentication Context استخراج می‌کند.
3.  Central Agent Context مجاز را جمع‌آوری می‌کند.
4.  Intent را تشخیص می‌دهد.
5.  Toolهای مجاز را از Registry انتخاب می‌کند.
6.  Policy Engine مجاز بودن عملیات را بررسی می‌کند.
7.  در صورت نیاز، Confirmation/Proposal تولید می‌شود.
8.  Tool در محل صحیح اجرا می‌شود: Backend Tool در Backend؛ Android Local
    Tool در Android پس از Permission/Confirmation.
9.  نتیجه ساختاریافته ثبت می‌شود.
10. Central Agent پاسخ را تولید می‌کند.

مدل AI مجاز به اجرای SQL، Shell، Python، کد دلخواه یا دسترسی مستقیم به
منابع نیست.

## 5.3 Modular Monolith

Backend یک برنامه Modular Monolith با مرزهای Domain روشن است. هر Domain
باید مدل و قواعد دامنه خودش، Service Interface روشن، Repository/Query
Access کنترل‌شده، قرارداد API، تست مستقل و مالکیت داده مشخص داشته باشد.
Domainها نباید برای راحتی، جدول یا منطق مالک Domain دیگر را مستقیماً
تغییر دهند.

## 5.4 وابستگی‌های مجاز

-   Central Agent می‌تواند Domain Service را فقط از طریق Tool/Use Case
    مجاز فراخوانی کند.
-   Planner می‌تواند Proposal تأییدشده را به Task تبدیل کند.
-   Message Intelligence می‌تواند Task Candidate بسازد، اما Task نهایی
    نمی‌سازد.
-   Gmail و SMS می‌توانند به Message Intelligence خروجی نرمال‌شده بدهند؛
    نه اینکه یکدیگر را فراخوانی کنند.
-   Calendar Sync می‌تواند از Planner Task Mapping استفاده کند.
-   Search می‌تواند از Memory و Storage فقط از طریق قرارداد مجاز
    Retrieval استفاده کند.
-   هیچ Domainی مجاز نیست از طریق import یا SQL به منطق داخلی Domain
    دیگر وابسته شود.

# 6. مرز Android و Backend

## 6.1 Android مسئول

UI و تعامل کاربر؛ درخواست مجوز Android؛ Consent UI و ثبت انتخاب کاربر؛
دسترسی به SMS محلی در صورت مجاز بودن؛ پردازش SMS خام روی دستگاه؛ Room و
داده محلی؛ WorkManager برای کارهای قابل‌تعویق دستگاه؛ اجرای Android Local
Tool؛ مدیریت Token محلی؛ نمایش Proposal و Confirmation؛ Sync امن داده‌های
مجاز.

## 6.2 Backend مسئول

API و Authentication؛ Central Agent؛ Domain Services؛ Google backend
integration در Flow انتخاب‌شده؛ Gmail Sync در حالت server-side مجاز و
تأییدشده؛ Planner و Calendar orchestration؛ Memory server-side؛ Object
Storage؛ Worker و Scheduler؛ Research Jobs؛ Audit و Observability؛ اعمال
User Ownership و Policy.

## 6.3 موارد ممنوع

-   Backend نباید SMS Provider یا Room را بخواند.
-   Backend نباید با فرمان به دستگاه، مجوز OS را دور بزند.
-   Android نباید Secret سرویس Backend یا AI Provider را نگه دارد.
-   Android نباید به PostgreSQL/Redis مستقیم متصل شود.
-   مدل AI نباید Permission را اعطا کند؛ فقط می‌تواند درخواست ابزار بدهد.
-   داده خام محلی نباید به بهانه Sync عمومی ارسال شود.

# 7. Central Agent و اجرای ابزار

## 7.1 مسئولیت

Central Agent تنها ارکستریتور است: Intent Understanding، Context
Assembly، Memory Retrieval، Tool Selection، Policy-aware orchestration،
Proposal Generation، Confirmation flow، Tool Result Interpretation،
Response Formatting و Run Lifecycle/Recovery.

## 7.2 اجزای منطقی

Conversation Manager، Context Manager، AI Provider Gateway، Memory
Manager، Tool Registry، Tool Dispatcher، Policy Engine، Confirmation
Manager، Agent Run Manager و Result Formatter اجزای منطقی‌اند؛ الزاماً
هرکدام Microservice یا Python package مستقل نیستند.

## 7.3 Tool Manifest

  فیلد                      الزام
  ------------------------- ---------------------------------
  name                      نام یکتا و پایدار
  version                   نسخه قرارداد
  input_schema              JSON Schema یا مدل Typed
  output_schema             مدل خروجی Typed
  execution_target          backend یا android
  risk_level                سطح ریسک
  permission_requirements   مجوزهای لازم
  confirmation_policy       never / required / policy-based
  timeout                   محدودیت زمان
  idempotency               کلید و رفتار تکرار
  owner_domain              Domain مالک
  enabled                   فعال/غیرفعال
  audit_policy              metadata لازم برای ثبت رخداد

## 7.4 Tool Lifecycle

``` text
PROPOSED → VALIDATED → POLICY_CHECKED
  → AWAITING_CONFIRMATION (در صورت نیاز)
  → DISPATCHED → RUNNING
  → SUCCEEDED / FAILED / REJECTED / CANCELLED / TIMED_OUT
```

وضعیت‌های واقعی باید با قرارداد فعلی `tool_invocations` و
`pending_confirmations` هماهنگ بمانند.

## 7.5 اجرای ابزار Android

Android پیش از اجرا باید نام و نسخه Tool، Schema ورودی، User/Device
binding، Permission OS، Consent محصول، Confirmation، Idempotency و
Timeout را بررسی کند و فقط نتیجه واقعی Typed را برگرداند. Backend
نمی‌تواند نتیجه موفق فرض کند مگر اینکه Android نتیجه واقعی را گزارش کرده
باشد.

# 8. قراردادهای امنیت، Policy و Approval

## 8.1 سطوح Policy

-   `AUTOMATIC`: فقط عملیات کم‌خطر و از پیش مجاز.
-   `NEEDS_CONFIRMATION`: نیازمند تأیید صریح.
-   `BLOCKED`: ممنوع یا فاقد مجوز.

## 8.2 Confirmation Binding

تأیید باید به User ID، Tool Invocation ID، نسخه Tool، Hash ورودی دقیق،
سطح ریسک، زمان انقضا و یک‌بارمصرف بودن متصل باشد. اگر ورودی عملیات تغییر
کند، Confirmation قبلی معتبر نیست.

## 8.3 Proposal Contract

هر Proposal باید شناسه پایدار، منبع و دلیل پیشنهاد، داده‌های استخراج‌شده و
Confidence، امکان ویرایش، وضعیت مشخص، User Ownership، Idempotency و Use
Case مقصد داشته باشد.

## 8.4 Approval برای Task و Reminder

-   AI می‌تواند Candidate یا Proposal بسازد.
-   AI مجاز نیست Task نهایی را مستقیم ایجاد کند.
-   Reminder پیشنهادی باید با Task و Approval آن هماهنگ باشد.
-   تأیید Proposal باید در یک تراکنش کنترل‌شده، Task و Reminderهای مربوط
    را ایجاد کند.
-   تکرار Approval نباید Task تکراری ایجاد کند.
-   رد Proposal ثبت می‌شود و باعث اجرای مجدد خودکار آن نمی‌شود.
-   تغییر زمان پس از Approval از مسیر ویرایش عادی Task و Policy مربوط
    انجام می‌شود.

# 9. معماری Backend و Domainها

## 9.1 Domainهای اصلی

  -----------------------------------------------------------------------
  Domain                  مسئولیت                 مالک داده
  ----------------------- ----------------------- -----------------------
  Identity                User، Device، Session،  Identity
                          Authentication          

  Conversation            مکالمات و پیام‌های Chat  Conversation

  Agent                   Run، Tool، Policy،      Agent
                          Confirmation            

  AI Provider             اتصال Providerها و      Provider Gateway
                          قابلیت‌های مدل           

  Planner                 Proposal، Task،         Planner
                          Reminder، Recurrence    

  Calendar                اتصال و Sync تقویم      Calendar
                          خارجی                   

  Gmail                   اتصال Gmail، دریافت و   Gmail
                          Sync ایمیل              

  Messaging Intelligence  نرمال‌سازی و تحلیل       Message Intelligence
                          پیام‌های مجاز            

  Memory                  حافظه                   Memory
                          صریح/استنباطی/اصلاحی    

  Scanner                 گزارش و یافته‌های        Scanner
                          Scanner                 

  Storage                 Metadata، Quota،        Storage
                          Reservation، Object     
                          Access                  

  Sync                    عملیات Sync، Conflict،  Sync
                          Cursor                  

  Worker                  اجرای Jobهای مشترک      Operations

  Research                Search، Fetch،          Research
                          Evidence، Citation،     
                          Report                  

  Audit/Usage             رخدادهای عملیاتی و مصرف Operations
  -----------------------------------------------------------------------

## 9.2 ساختار مفهومی Backend

``` text
backend/app/
  api/v1/  agent/  core/  db/models/  db/repositories/
  domains/
    identity/ conversations/ planner/ calendar/ gmail/
    messaging/ memory/ scanner/ storage/ sync/ research/
  workers/ integrations/google/ integrations/ai/
  integrations/search/ observability/
backend/tests/{unit,contract,integration}/
```

این ساختار الگوی مسئولیت است، نه مجوز ایجاد مجدد packageهای موجود.
OpenCode باید ابتدا ساختار واقعی مخزن را بررسی کند.

## 9.3 قواعد Domain

API Endpoint منطق دامنه را در خود نگه نمی‌دارد. Repository محل اعمال
Policy نیست؛ Service باید مجوز و مالکیت را enforce کند. Domainها نباید
به جدول Domain دیگر بدون قرارداد وابسته شوند. تماس شبکه‌ای درون DB
Transaction طولانی انجام نمی‌شود. Exceptionها به Error Code پایدار تبدیل
می‌شوند. همه Queryهای tenant-owned باید User Ownership داشته باشند.
Workerها همان Serviceهای Domain را با service identity محدود فراخوانی
می‌کنند؛ منطق موازی نمی‌سازند.

# 10. معماری Android و ماژول‌ها

## 10.1 پشته

Kotlin، Jetpack Compose، AndroidX، Coroutines/Flow، Room، DataStore در
صورت نیاز، WorkManager، Android Keystore، HTTP Client موجود پروژه و
حداقل API 28.

نسخه‌های گزارش‌شده در پروژه شامل Gradle 8.9، AGP 8.7.2، Kotlin 2.1.21 و
KSP 2.1.21-2.0.2 بوده‌اند؛ نسخه دقیق باید از Version Catalog و فایل‌های
Build واقعی خوانده شود، نه اینکه بدون بررسی ارتقا یابد.

## 10.2 اصول Module

-   Featureها به Core وابسته‌اند، نه به یکدیگر.
-   Domain Model از Android Framework مستقل باشد، مگر در لایه Platform.
-   UI فقط از ViewModel/Use Case داده دریافت کند.
-   Repositoryها Interface و Implementation مشخص داشته باشند.
-   Permission Gateway تنها مسیر درخواست مجوز حساس باشد.
-   Local Tool Registry تنها مسیر اجرای ابزارهای دستگاه باشد.
-   Room Migration تست‌شده باشد.
-   WorkManager برای کارهای قابل‌تعویق استفاده شود؛ اجرای دقیق در ساعت
    ثابت تضمین نمی‌شود.

## 10.3 ماژول‌های محصول

ماژول‌های موجود مانند Chat، Planner، Calendar، Scanner و Memory حفظ
می‌شوند. SMS باید در مرز مستقل و قابل جداسازی پیاده‌سازی شود. ساختار
Gradle نهایی با وضعیت مخزن هماهنگ می‌شود و نام ماژول جدید پیش از بررسی
موجودیت‌ها قطعی فرض نمی‌شود.

## 10.4 UI

Native Compose؛ پشتیبانی فارسی و RTL؛ Design System مشترک؛ حالت‌های
Loading، Empty، Error، Offline و Permission Denied؛ عدم نمایش داده‌ای که
منبع آن موجود یا مجاز نیست.

# 11. مدل داده، مالکیت و PostgreSQL

## 11.1 منبع حقیقت

PostgreSQL منبع حقیقت داده‌های سرور است. Room منبع داده محلی Android برای
قابلیت‌های Offline و Local-first است. این دو منبع حقیقت مستقل در محدوده
مالکیت خود هستند و Sync Contract مشخص دارند.

## 11.2 قواعد عمومی Schema

-   UUID برای شناسه‌ها؛ UUIDv7 در صورت سازگاری پروژه.
-   Timestampها در UTC با `timestamptz`.
-   Timezone کاربر جداگانه حفظ شود.
-   تمام داده‌های Tenant-owned دارای User Ownership مشخص باشند.
-   Composite FK در جاهایی که مانع ارجاع بین کاربران می‌شود.
-   Unique و Check Constraint برای invariants.
-   Index بر اساس Queryهای واقعی.
-   JSONB فقط برای payload انعطاف‌پذیر و نسخه‌دار.
-   Alembic تنها مسیر تغییر Schema.
-   Migrationهای منتشرشده تاریخی بازنویسی نشوند؛ اصلاحات Additive و
    Forward-only باشند.
-   تست Migration از دیتابیس خالی، upgrade، downgrade در محیط تست و
    Schema Parity الزامی است.
-   حذف داده و Retention باید در مدل داده دیده شود.

## 11.3 مبنای فعلی Schema

بر اساس گزارش Phase 6، آخرین وضعیت محلی ثبت‌شده شامل 43 جدول بوده است: 36
جدول Canonical پایه، 5 جدول افزوده‌شده برای زیرساخت Phase 5 و 2 جدول
افزوده‌شده برای Gmail در Phase 6. این عدد وضعیت گزارش‌شده در زمان تدوین
است، نه مجوز hard-code کردن آن در آینده. هر تغییر Schema باید در
`DATABASE_CONTRACT.md` و `DATA_DICTIONARY.md` ثبت شود و Schema Parity
باید Canonical Core و Extensionهای مستند را جداگانه اعتبارسنجی کند.

## 11.4 جدول‌های دامنه‌ای

نام و ستون‌های دقیق از `DATABASE_CONTRACT.md` و `DATA_DICTIONARY.md` جاری
گرفته می‌شوند. فهرست منطقی شامل Identity، Conversation، Agent، Memory،
Planner، Calendar، Scanner، Storage، Sync/Operations، Gmail و Worker
است. هیچ جدول جدیدی صرفاً به دلیل وجود نام آن در این سند ساخته نمی‌شود؛
ابتدا Schema و Migrationهای واقعی بررسی می‌شوند.

## 11.5 Tenant Isolation

-   `user_id` معتبر از Principal احراز‌شده سمت سرور استخراج می‌شود.
-   `user_id` ارسالی در Body هرگز مبنای Authorization نیست.
-   Repositoryها باید مالکیت را در Query اعمال کنند.
-   Workerها باید Service Identity و User Scope روشن داشته باشند.
-   دسترسی Cross-tenant باید در API، Repository، Worker، Storage و در
    صورت استفاده RLS تست منفی داشته باشد.
-   UUID تصادفی مجوز دسترسی نیست.
-   استفاده از DB superuser برای دور زدن RLS یا Ownership ممنوع است.

## 11.6 Storage Quota --- تصمیم اصلاح‌شده

**تصمیم قطعی نسخه 3.0: Storage باید Elastic و On-demand باشد.** تصمیم
قدیمی «اختصاص پیش‌فرض 5 GiB به هر کاربر» منسوخ است و نباید مبنای
Migration، Default، UI یا Reservation جدید باشد.

1.  کاربر جدید با `used_bytes = 0` و `reserved_bytes = 0` شروع می‌کند.
2.  هیچ ظرفیت فیزیکی برای کاربر پیشاپیش رزرو نمی‌شود.
3.  مصرف فیزیکی فقط با آپلود واقعی افزایش می‌یابد.
4.  `used_bytes` مصرف واقعی و `reserved_bytes` رزرو موقت عملیات Upload
    را نشان می‌دهد.
5.  Logical Quota/Limit از Physical Capacity سرویس‌دهنده جداست.
6.  اگر سقف منطقی وجود داشته باشد، مقدار و سیاست آن باید در Plan/Policy
    صریح باشد؛ مقدار پیش‌فرض 5 GiB از سند قدیمی حذف می‌شود.
7.  نبود سقف منطقی نباید با مقدار صفر تعبیر شود؛ `NULL` یا مدل صریح
    Unlimited/Plan-based استفاده شود.
8.  سیستم نباید Upload را به علت `quota_bytes = 0` ناخواسته مسدود کند.
9.  Reservation، Commit و Release اتمیک و Idempotent باشند.
10. شکست Upload باید Reservation را آزاد یا به وضعیت قابل بازیابی منتقل
    کند.
11. پاک‌سازی Object یتیم و Reconciliation مصرف دوره‌ای باشد.
12. ظرفیت واقعی Storage Provider از Quota کاربر مستقل است.
13. ظرفیت فیزیکی سرور به‌عنوان سهمیه تضمین‌شده هر کاربر نمایش داده نشود.

Invariant: `used_bytes >= 0` و `reserved_bytes >= 0`. در حالت دارای سقف:
`used_bytes + reserved_bytes <= effective_user_limit`. در حالت
Unlimited، شرط سقف اعمال نمی‌شود ولی محدودیت عملیاتی/سرویس‌دهنده و Abuse
Protection برقرار است.

## 11.7 Transaction Boundaries

  -----------------------------------------------------------------------
  عملیات                              مرز تراکنش
  ----------------------------------- -----------------------------------
  ثبت Domain Change + Outbox          یک تراکنش

  Approval و ساخت Task/Reminder       یک تراکنش Domain

  Reservation Storage                 یک تراکنش اتمیک

  Gmail Checkpoint                    فقط پس از Persist موفق داده همان
                                      صفحه

  Calendar Sync                       تماس Google بیرون تراکنش؛ ثبت نتیجه
                                      در تراکنش جدا

  OAuth Token Exchange                تماس شبکه بیرون تراکنش؛ سپس ثبت امن
                                      Token در تراکنش

  Retention Purge                     batch محدود، lock و ثبت نتیجه

  Worker Claim                        claim اتمیک با lease/fencing
  -----------------------------------------------------------------------

# 12. Sync، Offline-first و Idempotency

Offline-first برای قابلیت‌های محلی مانند Planner و SMS باید قابل اتکا
باشد. PostgreSQL مرجع داده سرور است و Room داده محلی را نگه می‌دارد.

-   تغییر محلی با شناسه پایدار و Version ثبت شود.
-   عملیات Sync در Outbox محلی تا ارسال موفق باقی بماند.
-   Backend پاسخ Idempotent ارائه کند.
-   Pull Cursor قابل بازیابی باشد.
-   حذف با Tombstone منتقل شود.
-   Conflict طبق Policy حل یا به کاربر نمایش داده شود.
-   تکرار شبکه تغییر تکراری ایجاد نکند.

Conflictهای مستقل و غیرمعنایی را می‌توان خودکار حل کرد؛ تغییر هم‌زمان
عنوان/زمان، حذف در یک سمت و ویرایش در سمت دیگر یا تعارض خارجی Calendar
باید به کاربر نمایش داده شود.

Idempotency Key باید Scope داشته باشد؛ حداقل بر اساس User، عملیات و
منبع/درخواست. Unique سراسری برای تمام کاربران ممنوع است. Replay با همان
Key و همان Payload نتیجه قبلی را بازمی‌گرداند؛ همان Key با Payload متفاوت
باید خطای Conflict پایدار بدهد.

# 13. Worker، Scheduler، Outbox و عملیات پایدار

## 13.1 اصل زیرساخت

Phase 5 زیرساخت مشترک پردازش پس‌زمینه است. Domainها باید از آن استفاده
کنند و زیرساخت صف موازی نسازند. اجزای موجود شامل الگوی Redis/Celery،
Outbox، Scheduler و Workerهای مستقل است. کد و قرارداد واقعی مخزن مرجع
است.

## 13.2 Source of Truth

-   PostgreSQL: وضعیت پایدار Job، Outbox، Checkpoint، Attempt، Lease و
    نتیجه.
-   Redis: Broker/transport.
-   Worker: اجرای Handlerهای Domain.
-   Scheduler: ایجاد Job یا Outbox برای کارهای زمان‌بندی‌شده.
-   هیچ وضعیت حیاتی نباید فقط در حافظه Process یا Redis قابل بازیابی
    باشد.

## 13.3 Job Contract

هر Job باید job_id پایدار، owner/user scope، job_type نسخه‌دار، payload
حداقلی و بدون Secret، idempotency key، status، attempt_count،
max_attempts، available_at، lease_owner، lease_expires_at،
fencing_token، checkpoint، timestamps و error_code/safe_error داشته
باشد.

## 13.4 Delivery و Retry

تحویل پیام حداقل یک‌بار فرض می‌شود؛ Handler باید Idempotent باشد. Retry
فقط برای خطاهای transient، با Exponential Backoff همراه Jitter و تعداد
محدود انجام شود. خطاهای Auth/Configuration و خطاهای دائمی بی‌نهایت Retry
نمی‌شوند. DLQ یا مسیر بررسی/Replay کنترل‌شده لازم است. Replay باید
مجوزدار، ثبت‌شده و Idempotent باشد. Worker قدیمی پس از پایان Lease نباید
بتواند نتیجه را Commit کند؛ Fencing Token لازم است. Cancel باید
cooperative باشد و در مرز Step بررسی شود.

## 13.5 Jobهای مورد استفاده

Gmail Initial/Incremental Sync، Gmail History Recovery، Calendar Sync،
Retention Cleanup، Storage Reconciliation، Research Jobs و
Maintenance/Periodic Tasks از زیرساخت مشترک استفاده می‌کنند. SMS خام از
طریق Worker Backend پردازش نمی‌شود؛ پردازش SMS خام فقط در Android است.
WorkManager Android با Worker سرور اشتباه گرفته نشود.

## 13.6 زمان‌بندی 30 دقیقه‌ای

اگر Worker دوره‌ای 30 دقیقه‌ای برای قابلیتی تعریف شده باشد، زمان‌بندی مرجع
در PostgreSQL و Scheduler پایدار است؛ UTC مبناست؛ اجرای تکراری یک Tick
بی‌خطر است؛ زمان دقیق اجرای Android WorkManager تضمین‌شده نیست؛ Jobهای
عقب‌افتاده پس از Restart قابل بازیابی‌اند؛ زمان آخرین موفقیت و زمان بعدی
قابل مشاهده‌اند.

# 14. AI Provider Gateway و Arvan

Central Agent به Interface عمومی AI Provider متصل می‌شود، نه به SDK یا
جزئیات اختصاصی یک سرویس. Arvan Cloud AI Provider انتخاب فعلی است و از
Backend فراخوانی می‌شود.

API Key فقط در Backend Secret/Environment است. Secret در Android،
BuildConfig، Git، Log، Error Response یا Telemetry ممنوع است. Rotation و
تغییر Provider بدون تغییر Domainها ممکن باشد.

قابلیت‌های واقعی مدل باید از تست و مستندات سرویس‌دهنده مشخص شود: Chat
Completion، Streaming، Tool Calling، Structured Output، Context Window،
Token Limit، Rate Limit، Timeout و Error Mapping. سازگاری ظاهری OpenAI
API تضمین نمی‌کند تمام قابلیت‌ها دقیقاً یکسان باشند.

429 با رعایت Retry-After؛ 5xx و خطاهای موقت با Retry محدود؛ 401/403 بدون
Retry کور؛ Timeout قابل تنظیم؛ پاسخ ناقص Streaming با وضعیت خطای
کنترل‌شده مدیریت می‌شود. Prompt و محتوای خصوصی غیرضروری وارد Log نمی‌شود.

## 14.1 قرارداد مهاجرت یا تعویض AI Provider

تعویض Provider یک تغییر در لایه Adapter/Configuration است، نه بازطراحی
Central Agent. هر Provider جدید باید پشت همان قرارداد داخلی پیاده‌سازی شود.

### اجزای ثابت و مستقل از Provider

- `ModelProvider` interface و مدل‌های داخلی `ModelRequest`، `ModelResponse`،
  `ModelChunk` و خطاهای نرمال‌شده؛
- Context Builder، Prompt Management، Memory Retrieval و Conversation؛
- Tool Registry، Policy Engine، Confirmation Manager، Tool Dispatcher؛
- Agent Run lifecycle، Checkpoint، Budget Guard، Audit و Observability؛
- قراردادهای API/SSE و DTOهای Android؛
- منطق Domainها، Proposal/Approval، Planner، Gmail، SMS و Research.

### اجزایی که برای هر Provider جدید قابل تعویض‌اند

- Adapter اختصاصی و mapping درخواست/پاسخ؛
- Authentication و secret configuration سمت Backend؛
- قابلیت‌های واقعی مدل و capability declaration؛
- mapping خطاها، محدودیت نرخ، timeout و retry policy اختصاصی؛
- streaming parser و تبدیل chunkها به eventهای داخلی؛
- انتخاب مدل/alias و تنظیمات مجاز سمت سرور.

### الزامات Adapter جدید

1. پیاده‌سازی همان interface بدون واردکردن SDK یا نوع اختصاصی Provider به
   Domainها.
2. تبدیل نقش‌ها، پیام‌ها، tool schema و structured output به قالب Provider؛
   خروجی باید دوباره با schema داخلی اعتبارسنجی شود.
3. عدم اعتماد به tool call خام مدل؛ همه فراخوانی‌ها از Registry، Policy،
   Approval و Dispatcher عبور کنند.
4. مدیریت امن 400/401/403/429/5xx، timeout، قطع شبکه، پاسخ ناقص و stream
   خراب؛ retry فقط طبق طبقه‌بندی خطا و idempotency.
5. عدم ثبت API key، OAuth credential، prompt خصوصی یا محتوای حساس در log،
   trace، crash report یا خطای قابل مشاهده کاربر.
6. تعریف capabilityها به‌صورت صریح؛ پشتیبانی OpenAI-compatible به‌تنهایی
   اثبات‌کننده Tool Calling، JSON Schema، Streaming یا context window نیست.
7. اجرای contract tests مشترک، adapter tests، integration tests با transport
   mock و در صورت وجود credential، smoke test محدود روی حساب واقعی.
8. امکان rollback فوری به Provider قبلی با config سمت سرور؛ بدون migration
   مخرب یا تغییر داده مکالمات.

### چک‌لیست پذیرش تعویض Provider

- [ ] interface و مدل‌های داخلی بدون تغییر مانده‌اند؛
- [ ] هیچ import یا شرط Provider-specific وارد Domain/Central Agent نشده؛
- [ ] متن، tool call، structured output و stream در قالب داخلی parse و validate می‌شوند؛
- [ ] تمام خطاها به taxonomy داخلی نگاشت شده‌اند؛
- [ ] rate limit، retry، timeout، cancellation و budget تست شده‌اند؛
- [ ] تست‌های امنیتی secret leakage و prompt injection سبز هستند؛
- [ ] conversation history و Runهای قبلی قابل خواندن باقی مانده‌اند؛
- [ ] انتخاب و rollback Provider فقط از config امن Backend ممکن است؛
- [ ] CI با Provider mock بدون credential واقعی قابل اجراست؛
- [ ] قابلیت‌های اثبات‌نشده به‌عنوان supported اعلام نشده‌اند.

**ممنوع:** تغییر مستقیم کد Planner، Memory، Tool Registry یا Android برای
سازگارشدن با API اختصاصی Provider؛ قراردادن کلید Provider در Android؛
اعتماد به متن آزاد مدل برای اجرای Tool؛ یا تغییر خودکار Provider بدون
تصمیم/پیکربندی صریح مالک سیستم.

# 15. Chat و Conversation

Chat رابط اصلی کاربر با Central Agent است. تاریخچه Conversation،
Message، Attachment و Agent Run باید از هم تفکیک شوند.

-   Conversation ظرف مکالمه است.
-   Message یک ورودی/خروجی مکالمه است.
-   Agent Run یک اجرای پردازشی است.
-   Tool Invocation یک عملیات مشخص است.
-   SSE Event رخدادهای اجرای Run را منتقل می‌کند.
-   این موجودیت‌ها نباید در یک State مبهم ادغام شوند.

UI باید Markdown، جدول و فهرست، تاریخچه Conversation، وضعیت در حال پاسخ،
Tool/Proposal شفاف، Cancel در صورت پشتیبانی Run، خطای قابل فهم و حفظ
Draft در قطع اتصال را در محدوده قرارداد پشتیبانی کند.

# 16. Planner، Task، Reminder و Life Planning

Planner صرفاً CRUD وظایف نیست؛ هسته مدیریت برنامه و زمان کاربر است.
مسئولیت‌ها: Task CRUD، Proposal، Reminder، Recurrence، Daily/Weekly
Agenda، Time Blocking، Priority، Availability، Conflict Detection،
Feedback و ترجیحات برنامه‌ریزی، اتصال Calendar و Offline-first.

جریان:
`User Input / Authorized Source → Candidate → Proposal → User Edit → Approval → Task/Reminder`.
هیچ Task از تحلیل Gmail، SMS یا مکالمه بدون Approval ساخته نمی‌شود.

Timestamp در UTC ذخیره شود؛ Timezone IANA کاربر حفظ شود؛ زمان محلی، DST
و تغییر ساعت تابستانی مدیریت شود؛ زمان تمام‌روز از زمان‌دار جدا باشد؛ زمان
مبهم از کاربر سؤال شود؛ مدل نباید تاریخ یا ساعت نامشخص را حدس بزند و
قطعی ذخیره کند؛ Recurrence با Timezone صحیح محاسبه شود.

لایه Presentation باید میلادی، شمسی و قمری را نمایش دهد. تبدیل تقویم فقط
در لایه نمایش/ورودی انجام می‌شود و ذخیره‌سازی زمان به تقویم نمایشی وابسته
نیست. مناسبت‌ها باید از Dataset/Provider معتبر و نسخه‌دار تأمین شوند.
تاریخ مناسبت‌های قمری با منبع و سطح اطمینان مشخص شود.

# 17. Google Calendar

پیاده‌سازی Calendar در Backend و Android از قبل آغاز و بخش‌هایی از آن تست
شده است. توسعه جدید باید ابتدا کد و OpenAPI موجود را بررسی کند. بازنویسی
Calendar ممنوع است مگر نقص معماری اثبات شود.

قابلیت‌ها: OAuth Start/Callback، Connection Status، Calendar
List/Selection، Read Events، Availability، Explicit Write Enable،
Create/Update/Delete Events طبق مجوز، Sync State، Incremental Sync،
ETag/Provider Version، Conflict Detection، Retry/Idempotency،
Disconnect/Revoke و Token Refresh.

`write_enabled = false` پیش‌فرض باقی می‌ماند. فعال‌سازی Write باید اقدام
آگاهانه کاربر باشد، Scope مناسب داشته باشد، در تنظیمات قابل مشاهده باشد،
قابل لغو باشد و برای عملیات حساس تأیید مناسب داشته باشد.

Planner Task و Google Calendar Event موجودیت‌های جدا هستند. Mapping
پایدار و Provider Event ID ذخیره شود؛ ETag/Version برای تشخیص تغییر
بیرونی استفاده شود؛ Event خارجی خودکار Task داخلی نمی‌شود؛ Sync تکراری
Event تکراری نمی‌سازد؛ حذف Task بدون Policy روشن Event خارجی را حذف
نمی‌کند؛ Conflictهای غیرقابل حل خودکار به کاربر نمایش داده می‌شوند.

Calendar زمانی `END_TO_END_VERIFIED` است که OAuth واقعی، انتخاب
Calendar، Read، Write مجاز، Token Refresh، Revoke، Conflict و Multi-user
با حساب‌های واقعی/آزمایشی معتبر تست شده باشد.

# 18. Google Integration Core و OAuth

## 18.1 Google Cloud Topology

Gmail API و Google Calendar API سرویس‌های جدا هستند، اما می‌توانند در یک
Google Cloud Project فعال شوند و از Google Auth Platform و تجربه اتصال
هماهنگ استفاده کنند. Shared OAuth به معنی یک Client ID واحد برای همه
Platformها نیست. نوع OAuth Client باید با Flow واقعی تطبیق داشته باشد.

برای معماری Backend-mediated معمولاً Web Application OAuth Client لازم
است. Android OAuth Client فقط در صورتی لازم می‌شود که Android خودش
مستقیماً OAuth را انجام دهد. انتخاب نهایی باید مطابق Flow واقعی و مستندات
جاری Google باشد.

## 18.2 آنچه مشترک و مستقل است

مشترک: Google Cloud Project، Branding و Consent Screen، Authorized
Domains، فرآیند مدیریت OAuth، بخش‌هایی از Token Vault و Connection UX،
سیاست امنیت و Revoke.

مستقل: Gmail API و Calendar API، Scopeهای هر سرویس، Connection/Grant،
Sync Cursor/History ID، Calendar Sync Token/ETag، Retention، Data
Processing، Disconnect و Error Handling. اتصال Gmail نباید شرط کارکرد
Calendar باشد و برعکس.

## 18.3 OAuth Security

-   Authorization Code Flow؛
-   PKCE؛
-   State تصادفی، کوتاه‌عمر، یک‌بارمصرف؛
-   State به User و Session آغازکننده متصل باشد؛
-   Callback دقیقاً به Redirect URI مجاز محدود باشد؛
-   جلوگیری از Replay؛
-   اعتبارسنجی Issuer، Audience، Signature و Token Claims؛
-   بررسی هویت Google Account و Verified Subject؛
-   Token Exchange بیرون DB Transaction؛
-   ذخیره Token با Envelope Encryption؛
-   Key Version و Nonce/Authentication Tag؛
-   Refresh Token فقط در صورت دریافت و نیاز ذخیره شود؛
-   Token خام هرگز در Log/Response/Android قرار نگیرد؛
-   Revoke و Disconnect باید واقعی و قابل تست باشد؛
-   Reauthorization پس از Revocation لازم باشد.

Base64 رمزنگاری نیست و به‌تنهایی State امن محسوب نمی‌شود. PKCE Verifier و
Secret نباید در State قابل خواندن قرار بگیرند. State می‌تواند opaque
server-side باشد یا با امضای/رمزنگاری معتبر و طراحی ضد Replay محافظت
شود.

## 18.4 Scope Strategy

Scopeها باید تدریجی و Least-Privilege باشند. Calendar فقط هنگام فعال‌سازی
Calendar و Gmail فقط هنگام فعال‌سازی Gmail درخواست شود. Gmail Read-only
در صورت کفایت بر Scopeهای تغییر/ارسال ترجیح دارد. Gmail Send/Modify بدون
نیاز محصولی درخواست نشود. Calendar Events Read-only برای خواندن و Scope
مناسب Events برای Write بررسی شود. Scope واقعی باید با Endpointهای
استفاده‌شده تطبیق داده شود. Scopeهای Restricted/Sensitive و نیازهای
Verification از Google به‌صورت رسمی بررسی شوند.

## 18.5 محدودیت انتشار Gmail

`gmail.readonly` یک Restricted Scope است. استفاده Production ممکن است
نیازمند OAuth Verification و در شرایطی Security Assessment باشد، به‌ویژه
اگر داده از طریق سرور ثالث پردازش شود. این الزام باید با سیاست‌های جاری
Google و مدل دقیق پردازش بررسی شود. سبز بودن تست‌های Mock/Contract این
الزامات خارجی را رفع نمی‌کند.

# 19. Gmail Connector و Sync

## 19.1 تصمیم محصولی و مرز پردازش

هدف محصول فعلی، اتصال Gmail برای دریافت و تحلیل ایمیل‌های مجاز و استفاده
از اطلاعات استخراج‌شده در Message Intelligence و Planner است. معماری مورد
انتظار فعلی، Gmail Connector در Backend و Gmail Sync متصل به Worker
مشترک Phase 5 است؛ زیرا پروژه به‌صراحت نیاز به Sync پایدار، قابل Retry و
قابل بازیابی دارد.

این تصمیم با SMS تفاوت دارد: Gmail با OAuth و Gmail API مجاز از Backend
دریافت می‌شود؛ SMS خام فقط روی Android پردازش می‌شود. فعال‌سازی Gmail
server-side برای کاربران واقعی مشروط به تکمیل Google
Verification/Security Assessment لازم، بررسی حقوقی/Privacy و رضایت صریح
کاربر است. اگر این الزامات برای انتشار عمومی برآورده نشده باشند، قابلیت
باید در محیط مجاز/آزمایشی محدود بماند و نباید دور زده شود.

## 19.2 مسئولیت‌ها

اتصال/قطع حساب؛ نگهداری امن Grant و Token؛ دریافت Profile/Account
Identity؛ Initial Sync؛ Incremental Sync؛ List/Get Messages؛ Thread
retrieval در صورت نیاز؛ MIME parsing؛ Plain Text/HTML handling؛ Header
extraction؛ Attachment metadata و دریافت محدود؛ Pagination؛ History API؛
Checkpoint؛ Retry/Recovery؛ Privacy/Retention؛ اتصال به Message
Intelligence.

## 19.3 Gmail Sync State Machine

`DISCONNECTED`, `CONNECTED`, `PENDING_INITIAL_SYNC`,
`INITIAL_SYNC_RUNNING`, `SYNCING`, `PARTIALLY_SYNCED`, `SYNCED`,
`RETRY_WAIT`, `AUTH_REQUIRED`, `REVOKED`, `ERROR`. نام نهایی باید با
Enumهای فعلی DB/API هماهنگ شود.

## 19.4 Initial Sync

-   Import Scope باید برای کاربر روشن باشد؛ مثلاً بازه زمانی یا محدودیت
    حجم.
-   دریافت کل Mailbox بدون انتخاب و سقف ممنوع.
-   Pagination کامل شود.
-   هر صفحه به‌صورت پایدار ثبت شود.
-   هر Message با Provider ID و User Ownership یکتا باشد.
-   Parsing و ذخیره‌سازی قابل Retry باشد.
-   Sync فقط پس از پایان تمام صفحات مجاز `SYNCED` می‌شود.
-   شکست یک صفحه باید وضعیت Partial/Retry را حفظ کند.

## 19.5 Incremental Sync

-   Gmail History API برای تشخیص تغییرات جدید استفاده شود.
-   `historyId` آخرین نقطه پایدار ذخیره شود.
-   Checkpoint فقط پس از Persist موفق تغییرات صفحه/Batch جلو برود.
-   اگر History ID دیگر معتبر نباشد، مسیر Recovery/Resync محدود اجرا
    شود.
-   Full resync بدون سقف و سیاست Retention ممنوع.
-   حذف/آرشیو/تغییر Label در صورت نیاز محصول باید طبق Scope و Policy مدل
    شود.
-   Sync تکراری نباید Message یا Insight تکراری بسازد.

## 19.6 اتصال به Worker

`API Request → Gmail Domain Validation → Outbox Event → Worker Job → Gmail API → Persist Page → Process/Queue Intelligence → Advance Checkpoint`

قواعد: 1. API نباید کل Sync را در Request طولانی اجرا کند. 2. Outbox در
همان تراکنش ثبت Connection/Sync Request ساخته شود. 3. Job Idempotency
داشته باشد. 4. Gmail API call خارج DB Transaction باشد. 5. هر Page/Batch
مرز Persist مشخص داشته باشد. 6. Checkpoint بعد از Persist موفق جلو برود.
7. Retry و Backoff محدود باشد. 8. Rate Limit Google مدیریت شود. 9. Token
Expired به Reauth State برسد، نه Retry بی‌نهایت. 10. Partial Failure حفظ
شود. 11. DLQ و Replay کنترل‌شده باشد. 12. Worker restart باعث از دست رفتن
Sync نشود. 13. Job تکراری Proposal تکراری تولید نکند. 14. Log شامل متن
ایمیل یا Token نباشد.

## 19.7 MIME و Attachment

MIME tree به‌صورت امن parse شود؛ HTML به متن امن تبدیل شود و Script اجرا
نشود؛ Headerها و Encoding درست decode شوند؛ Attachmentها به‌صورت پیش‌فرض
دانلود نشوند؛ سقف حجم، MIME واقعی و تعداد Attachment محدود شود؛ فایل‌های
مشکوک وارد Parser sandbox شوند؛ محتوای ایمیل Untrusted است و Prompt
Injection داخل آن باید خنثی شود.

## 19.8 Gmail Retention

Retention برای Raw Email Content، Header/Metadata، Attachment bytes،
Derived Message Intelligence، Proposal، Task تأییدشده و Audit Metadata
مستقل تعریف شود. قطع اتصال Gmail به‌تنهایی به معنی حذف Taskهای تأییدشده
نیست. کاربر باید گزینه‌های Disconnect، Stop Sync، Delete Imported Email
Data و Delete Derived Data را جداگانه بفهمد.

# 20. SMS Connector بومی Android

## 20.1 تصمیم قطعی حریم خصوصی

**SMS خام فقط روی دستگاه Android خوانده و پردازش می‌شود. متن خام SMS، OTP
و محتوای پیامک نباید به Backend، Arvan، Analytics، Crash Reporting یا
Telemetry ارسال شود.** این قاعده از سطح UI تا Network و Logging
لازم‌الاجراست.

## 20.2 Scope

در محدوده: Permission/Consent، Import پیام‌های قابل دسترس، Incremental
Detection، Room Persistence، Local Classification، OTP Detection، Local
Extraction، Insightهای محلی، Task Candidate محلی، Retention/Deletion،
Permission Revocation و WorkManager.

خارج از محدوده: ارسال SMS، پاسخ/Forward/حذف پیامک، جایگزینی اپلیکیشن
پیش‌فرض SMS، خواندن پیام‌های سایر اپ‌ها، Notification scraping،
Accessibility scraping، دور زدن Android Sandbox، ارسال متن خام SMS به
Backend و ساخت Agent جدا برای Messenger.

## 20.3 Permission و Google Play

-   ابتدا قابلیت و فایده آن توضیح داده شود.
-   Consent محصول قبل/همراه با Permission OS اخذ شود.
-   Permission فقط هنگام نیاز درخواست شود.
-   رد Permission نباید Chat و سایر قابلیت‌های اصلی را مختل کند.
-   Revocation تشخیص داده شود.
-   خاموش‌کردن قابلیت باید دسترسی و پردازش بعدی را متوقف کند.
-   استفاده از READ_SMS/RECEIVE_SMS و سایر مجوزهای حساس باید با سیاست
    جاری Android و Google Play بررسی شود.
-   اگر مجوز برای نوع اپلیکیشن/انتشار مجاز نیست، قابلیت نباید با راه‌های
    دورزننده اجرا شود. مسیر مجاز جایگزین مانند انتخاب/Share دستی یا
    واردکردن کاربرمحور طراحی شود.
-   هیچ وعده‌ای درباره دسترسی نامحدود به همه پیام‌ها داده نشود.

## 20.4 اجزای Android

SmsCapabilityManager، SmsPermissionGateway، SmsConsentRepository،
SmsSourceReader، SmsLocalRepository، SmsNormalizer، OtpDetector،
LocalMessageClassifier، LocalEventExtractor، LocalInsightRepository،
SmsRetentionWorker، SmsProcessingWorker و SyncEligibilityPolicy. نام
Package/Gradle Module باید پس از ممیزی ساختار واقعی انتخاب شود.

## 20.5 Import و Incremental Detection

Initial Import محدود و قابل لغو باشد؛ Pagination/Batch لازم است؛ شناسه
Provider و Timestamp برای Deduplication استفاده شود؛ شماره تلفن در حد
نیاز Minimize یا Pseudonymize شود؛ پیام جدید بدون خواندن مجدد کل Inbox
شناسایی شود، در محدوده API مجاز؛ پردازش طولانی با WorkManager و
Constraints مناسب انجام شود؛ زمان دقیق اجرای WorkManager تضمین‌شده نیست؛
Room Transaction برای ذخیره رکورد و وضعیت پردازش استفاده شود.

## 20.6 Room Data Model

مدل محلی باید Message Source Metadata، Local Message Content در صورت
نگهداری مجاز، Processing Job، OTP Classification، Derived Insight،
Consent/Capability State، Retention Metadata، Deduplication Key،
Processing Version و Local Proposal Candidate را پوشش دهد؛ نام نهایی با
Schema موجود هماهنگ شود. داده محلی SMS باید از جدول‌های Backend جدا
بماند. هیچ Migration نباید SMS Raw Content را به Server Database اضافه
کند.

## 20.7 OTP Exclusion

OTP Detection باید قبل از Message Intelligence و Sync Eligibility اجرا
شود. OTP، Verification Code، Login Code، Authentication Code، پیام‌های
بازیابی حساب و سایر پیام‌های حساس طبق Policy از پردازش قابل Sync خارج
می‌شوند. اگر Classifier مطمئن نیست، رفتار امن‌تر انتخاب می‌شود: عدم ارسال
Derived Data و نگهداری محلی یا حذف طبق Policy. OTP نباید وارد Memory،
Research، Proposal Backend یا Prompt ارسالی به Provider خارجی شود.

## 20.8 Local Processing و مدل AI

پردازش اولیه تا حد امکان محلی و deterministic باشد. مدل محلی در صورت
استفاده محدودیت CPU/RAM/Battery را رعایت کند. متن SMS به Arvan یا
Provider خارجی ارسال نمی‌شود. اگر مدل محلی در دسترس نبود، سیستم رفتار
کنترل‌شده داشته باشد؛ Cloud fallback بی‌صدا ممنوع. قواعد استخراج Versioned
و قابل تست باشند. Message body به‌عنوان Untrusted Data تلقی شود.

## 20.9 Derived Data

در صورت رضایت جداگانه و روشن کاربر، فقط اطلاعات ساختاریافته حداقلی و
غیرحاوی متن خام می‌تواند برای Sync ارسال شود؛ برای مثال نوع رخداد، زمان،
مبلغ/مقدار فقط در صورت نیاز و مجاز بودن، Confidence، شناسه منبع
Pseudonymous، Version استخراج و Deduplication Key. شماره تلفن، نام
مخاطب، متن کامل، OTP و بخش‌های غیرضروری ارسال نمی‌شوند.

## 20.10 Revocation و Deletion

لغو Permission، پردازش جدید را متوقف می‌کند؛ لغو Consent، ارسال Derived
Data را متوقف می‌کند؛ حذف محلی باید رکوردهای محلی و Cacheهای مرتبط را پاک
کند؛ داده Derived که قبلاً با رضایت ارسال شده تابع درخواست حذف و سیاست
Backend است؛ حذف SMS Raw نباید Task تأییدشده کاربر را ناخواسته حذف کند؛
Retention و Purge مستقل و قابل ممیزی باشد.

# 21. Message Intelligence مشترک

## 21.1 جایگاه

Message Intelligence یک Domain/Capability مشترک برای نرمال‌سازی و تحلیل
اطلاعات پیام است؛ Agent مستقل نیست. ورودی‌ها Gmail Connector در Backend و
SMS Connector در Android، فقط پس از حذف/فیلتر OTP و با داده مجاز هستند.

## 21.2 دو مسیر پردازش

**Gmail:**
`Gmail API → Gmail Sync → Secure Email Content Handling → Normalization → Message Intelligence → Candidate`

**SMS:**
`Android SMS Provider → Permission/Consent → Local Room → OTP Filter → Local Normalization/Extraction → Local Candidate`

فقط Derived Data مجاز SMS می‌تواند در صورت Consent مستقل به Backend منتقل
شود. SMS Raw هرگز وارد Backend Message Intelligence نمی‌شود.

## 21.3 Pipeline مشترک

`Source Adapter → Normalized Event Contract → Classification → Extraction → Confidence → Sensitivity → Deduplication → Candidate`

این Pipeline مفهومی مشترک است، اما محل اجرا و داده ورودی دو منبع الزاماً
یکسان نیست.

## 21.4 Normalized Event

مدل نرمال‌شده می‌تواند source_type، source_reference، event_type، subject،
extracted_fields، event_time، event_timezone، received_at، confidence،
sensitivity، consent_context، extraction_version، processing_status و
deduplication_key داشته باشد. محتوای خام SMS نباید در مدل Backend وجود
داشته باشد.

## 21.5 دسته‌های رویداد

Task Candidate، Appointment، Payment Reminder، Delivery Notification،
Reservation، Meeting، Deadline، Travel Information، Personal Event و
General Information. این دسته‌ها قابل توسعه‌اند و باید Versioned باشند.

## 21.6 Confidence و Sensitivity

Confidence بالا مجوز اجرای عملیات نیست؛ فقط کیفیت استخراج را نشان می‌دهد.
Confidence بالا Proposal کامل‌تر، متوسط Proposal همراه هشدار/بررسی و
پایین عدم Proposal خودکار یا Clarification ایجاد می‌کند. Sensitivity
مستقل از Confidence است. داده حساس حتی با Confidence بالا نیازمند Policy
و Consent مناسب است.

## 21.7 Deduplication

کلید Deduplication باید منبع، شناسه پیام یا Hash مجاز، User و نوع رخداد
را لحاظ کند. کلید نباید شامل داده خام حساس در Log باشد. پیام تغییرکرده
باید به‌صورت Version یا Update کنترل‌شده مدیریت شود، نه اینکه رویداد کاملاً
جدید و تکراری بسازد.

## 21.8 Prompt Injection

متن ایمیل/SMS دستور سیستم نیست. محتوای پیام نمی‌تواند Permission، Policy
یا Confirmation را تغییر دهد. استخراج فقط به Schema مشخص محدود است. Tool
Call باید مستقل از محتوای پیام و تحت Policy ارزیابی شود. متن مخرب داخل
پیام به‌عنوان Data بی‌اعتماد تلقی شود.

# 22. اتصال Message Intelligence به Planner

جریان نهایی:
`Authorized Source → Message Intelligence → Task Candidate → Planner Proposal → User Review/Edit → Approval → Task/Reminder`.

الزامات: Source Reference در حد مجاز قابل ردیابی باشد؛ کاربر عنوان،
زمان، توضیح و Reminder را ویرایش کند؛ متن حساس منبع به‌صورت پیش‌فرض در
Task کپی نشود؛ Proposal تکراری ساخته نشود؛ رد Proposal ثبت شود؛ Approval
Idempotent باشد؛ Task/Reminder در تراکنش کنترل‌شده ساخته شوند؛ حذف Source
Raw باعث حذف Task تأییدشده نشود؛ منبع Proposal در حد مجاز قابل مشاهده
باشد؛ Source Type ایمیل و SMS مشخص باشد.

مسیر مستقیم `Message → Task INSERT` ممنوع است. تنها مسیر معتبر:
`Message → Candidate → Proposal → Approval → Task`.

# 23. Memory و Learning Memory

Memory برای نگهداری زمینه مفید و پایدار کاربر است، نه ذخیره تمام مکالمات
یا تمام داده‌های دریافتی.

انواع: Explicit Memory، Inferred Memory، Correction، Rejection و
Superseded.

هر Memory باید Source/Provenance، Confidence، Sensitivity و وضعیت تأیید
داشته باشد. کاربر بتواند مشاهده، اصلاح و حذف کند. استنباط به‌عنوان حقیقت
قطعی نمایش داده نشود. داده حساس بدون ضرورت و Consent ذخیره نشود. Memory
Manager تنها مسیر دسترسی Domainها باشد و Retrieval حتماً User-scoped
باشد. Prompt Injection از منبع خارجی نباید Memory را بدون Policy تغییر
دهد.

هر Worker یادگیری دوره‌ای باید از Job مشترک استفاده کند، ورودی‌های مجاز را
بخواند، داده خام غیرضروری را وارد حافظه نکند، پیشنهاد Memory را با
Confidence بسازد، در موارد لازم Approval بخواهد، نتیجه و خطا را پایدار
ثبت کند و Idempotent باشد.

# 24. Scanner

Scanner ماژول Native Android است و از APIهای مجاز Android استفاده می‌کند.

محدوده: App Inventory در محدوده Package Visibility؛ Permission Inventory
در محدوده قابل دسترس؛ Usage Stats فقط با مجوز لازم؛ File Metadata از
MediaStore/SAF؛ Device Information در محدوده API؛ Findings قابل توضیح.

محدودیت‌ها: ادعای دسترسی کامل به همه فایل‌ها یا اپ‌ها ممنوع؛ داده غیرقابل
دسترس نباید به‌عنوان صفر یا سالم گزارش شود؛ API مخفی ممنوع؛ Scanner
آنتی‌ویروس کامل نیست؛ حذف فایل/اپ فقط با مسیر رسمی OS و تأیید مناسب؛
Finding دارای Source و Confidence باشد.

Scanner قبلاً پیاده‌سازی و اصلاح شده است. هر توسعه جدید باید از Room،
Collector، Repository، Navigation و UI موجود استفاده کند. ساخت
Inventory/Collector موازی ممنوع.

# 25. Object Storage و فایل‌ها

PostgreSQL برای Metadata، Ownership، Quota/Limit، Reservation و Object
State است؛ S3-compatible Object Storage برای Bytes؛ API برای
Authorization؛ Worker برای Cleanup/Reconciliation/Processing.

Bucket خصوصی، Object Key غیرقابل حدس، User Ownership، MIME واقعی و Magic
Bytes، سقف حجم و نرخ، Malware/Parser Isolation در صورت نیاز، URL امضاشده
کوتاه‌عمر یا Authenticated Streaming و عدم نمایش مسیر داخلی لازم است.

Upload Lifecycle:
`REQUEST → AUTHORIZATION → RESERVATION → UPLOAD → VERIFY → COMMIT → AVAILABLE`.
در شکست: `FAILED → RELEASE/RECONCILE RESERVATION`. تمام Transitionها
Idempotent باشند.

Physical capacity به‌صورت مرکزی تأمین می‌شود؛ کاربر تازه مصرف صفر دارد؛
ظرفیت فیزیکی به‌ازای هر کاربر Preallocate نمی‌شود؛ Logical Limit از
Physical Capacity جداست؛ Reconciliation مصرف DB و Object Storage لازم
است؛ Object Orphan و Reservation منقضی‌شده پاک‌سازی شوند.

# 26. Privacy، Consent، Retention و Deletion

## 26.1 Consent با Permission متفاوت است

Android Permission اجازه فنی OS است. Consent هم‌سفر اجازه محصولی برای هدف
مشخص پردازش/Sync است. داشتن Permission به‌تنهایی رضایت برای تحلیل AI یا
ارسال داده استخراج‌شده نیست.

## 26.2 Consent Record

Consent باید capability/source، purpose، policy/version، granted_at،
revoked_at، scope، platform permission status، data transfer permission
و status را ثبت کند. Consent قابل لغو است و لغو آن رفتار آتی را متوقف
می‌کند.

## 26.3 Retention Matrix

  -----------------------------------------------------------------------
  داده                    محل                     سیاست
  ----------------------- ----------------------- -----------------------
  SMS Raw                 Android فقط             Local policy؛ هرگز
                                                  Upload نمی‌شود

  SMS Derived             Android و در صورت       Retention مستقل و قابل
                          Consent، Backend        حذف

  OTP                     Android فقط در صورت     خارج از Message
                          نیاز پردازش             Intelligence و Sync

  Gmail Raw               Backend در مسیر مجاز    Retention صریح و
                                                  حداقل‌سازی

  Gmail Metadata          Backend                 مستقل از Raw Content

  Gmail Derived           Backend                 مستقل و قابل حذف

  Proposal                Backend                 تا تعیین
                                                  تکلیف/Retention محصول

  Approved Task           Planner                 مستقل از Source Raw

  Memory                  Memory Domain           قابل مشاهده/اصلاح/حذف

  Calendar Token          Token Vault             رمزنگاری‌شده؛ حذف هنگام
                                                  Revoke

  Calendar Event Mapping  Calendar                تابع Sync/Retention

  Research Source         Research                نسخه‌دار و محدود به
                                                  Retention

  Audit                   Backend                 Metadata حداقلی؛ بدون
                                                  متن خام

  Logs                    Backend                 Redacted و دوره محدود

  Object Bytes            Object Storage          تابع مالکیت و Deletion
  -----------------------------------------------------------------------

مدت‌های عددی Retention که تصمیم رسمی ندارند نباید حدس زده یا hard-code
شوند.

## 26.4 Retention رویداد

تصمیم canonical قبلی درباره پیام منبع دارای تاریخ رویداد حفظ می‌شود، با
این اصلاح که نوع منبع و محل ذخیره‌سازی رعایت شود: - اگر پیام به رویداد
تاریخ‌دار معتبر اشاره کند، Raw Source طبق سیاست همان Connector تا موعد
مربوط نگهداری می‌شود. - پس از موعد، Purge باید از Worker پایدار و با
Version Check انجام شود. - Task و Reminder تأییدشده چرخه عمر مستقل
دارند. - اگر تاریخ رویداد معتبر نیست، موعد حذف خودکار نباید جعل شود؛
سیاست عمومی همان منبع اعمال می‌شود. - تغییر تاریخ رویداد باید Retention
Due Date را به‌صورت تراکنشی به‌روزرسانی کند. - لغو رویداد باید طبق Policy
جداگانه بررسی شود.

برای SMS، این چرخه فقط روی Android اعمال می‌شود و داده خام به سرور
نمی‌رود.

## 26.5 Deletion

حذف حساب یا منبع باید DB records، Object Storage، Local Room، Derived
Data، Cache، Sync Cursor/Checkpoint، Pending Jobs، DLQ، Search Index در
آینده، Token Vault، Tombstones و Backup deletion ledger را بررسی کند.

حذف منطقی به‌تنهایی برای ادعای حذف کامل کافی نیست. Backup ممکن است تا
پایان چرخه Retention نسخه‌ای داشته باشد؛ پس از Restore باید Deletion
Ledger دوباره اعمال شود.

## 26.6 Logging

هرگز متن خام SMS، OTP، متن کامل ایمیل، Access/Refresh Token، OAuth Code،
API Key، Confirmation Token، فایل خصوصی یا Prompt حاوی داده حساس ثبت
نشود. Log مجاز باید correlation ID، job_id، run_id، error code و
metadata حداقلی داشته باشد.

# 27. Search & Research Engine

## 27.1 جایگاه

Search & Research یک Domain تخصصی متصل به Central Agent است؛ Agent مستقل
نیست. Central Agent تشخیص می‌دهد چه زمانی Search/Research لازم است و از
طریق Research Tools درخواست را ارسال می‌کند.

## 27.2 قابلیت‌ها

Search Provider Gateway، Multi-source Search، URL Canonicalization،
Fetcher، Parser، Content Normalization، Language Normalization، Source
Evaluation، Ranking/Reranking، Evidence Extraction، Claim Generation،
Citation Verification، Deduplication، Research Job Management، Report
Generation و Cost/Budget Control.

## 27.3 مراحل Research

`User Query → Central Agent → Research Job → Query Planning → Search Providers → Candidate URLs → Safe Fetch → Parse → Normalize → Evidence/Claims → Rank/Rerank → Citation Verification → Report`

## 27.4 Search Modes

Quick Search، Deep Research، Domain-restricted Search، Comparative
Research و Follow-up Research. Modeها باید در API نسخه‌دار و محدودیت‌دار
باشند.

## 27.5 Read-only Web Policy

مجاز: GET/HEAD در محدوده Fetcher امن، دریافت صفحات عمومی، استخراج متن و
Metadata، ساخت Citation و بررسی منابع عمومی.

ممنوع: Login با حساب کاربر، استفاده از Cookie/Password شخصی، ارسال فرم،
خرید/پرداخت، ثبت سفارش، تغییر پروفایل/داده سایت، دور زدن
CAPTCHA/Paywall/Access Control و اجرای JavaScript دلخواه استخراج‌شده از
صفحه در محیط حساس.

Read-only باید در لایه HTTP، Tool، Fetcher و Egress Policy enforce شود؛
Prompt به‌تنهایی کنترل امنیتی نیست.

## 27.6 SSRF و Network Safety

فقط HTTP/HTTPS؛ رد schemeهای دیگر؛ اعتبارسنجی URL و hostname؛ DNS
resolution و کنترل IP؛ مسدودسازی Loopback، Private، Link-local،
Multicast، Reserved و Cloud Metadata؛ اعتبارسنجی مجدد Redirect؛ محدودیت
تعداد Redirect؛ جلوگیری از DNS Rebinding؛ محدودیت Connect/Read/Total
Timeout؛ محدودیت Response Bytes؛ محدودیت تعداد صفحه و Crawl Depth؛
Egress Policy؛ عدم دسترسی به localhost، DB، Redis و پنل داخلی؛ Sandbox
برای Parser و فایل‌های دانلودی.

## 27.7 Prompt Injection

تمام محتوای وب، PDF، Search Snippet، HTML و Metadata داده Untrusted است.
محتوای وب نمی‌تواند System/Developer Instruction را تغییر دهد، Tool جدید
بسازد، Policy/Permission را تغییر دهد یا Secret/داده خصوصی درخواست کند.
محتوای خارجی از Prompt و Context معتبر جدا نگهداری شود؛ فقط Extraction
ساختاریافته وارد مرحله بعد شود؛ Source و Content Hash ثبت شوند.

## 27.8 Evidence و Citation

Claim مهم باید به Evidence متصل باشد؛ Evidence به Source Version و
Passage/Locator واقعی وصل شود؛ نوع رابطه حداقل
supports/contradicts/contextual باشد؛ Citation شامل عنوان، Hostname،
زمان مشاهده و Locator باشد؛ Citation Verifier شاهد را بررسی کند؛ مدل
به‌تنهایی Proof نیست؛ ادعای بدون شاهد حذف یا با عدم قطعیت بیان شود؛ منابع
متناقض آشکار شوند؛ محتوای متغیر `observed_at` و Freshness Label داشته
باشد.

## 27.9 Data Model

پیش از ساخت جدول، Job/Event و Usage عمومی موجود بررسی شود. جدول‌های
مفهومی احتمالی: research_jobs، research_job_steps، research_job_events،
research_queries، research_search_results، research_sources،
research_source_versions، research_passages، research_claims،
research_evidence، research_citations، research_reports،
research_provider_usage و research_evaluations.

این فهرست مفهومی است؛ ایجاد همه جدول‌ها الزامی نیست. اگر جدول عمومی
Job/Event در Phase 5 وجود دارد، Research باید از همان استفاده کند یا
Extension مستند بسازد، نه زیرساخت موازی.

## 27.10 Provider Selection

هیچ Search Provider صرفاً به دلیل شهرت قطعی انتخاب نمی‌شود. Benchmark باید
فارسی و انگلیسی، املای متفاوت و نیم‌فاصله، پرس‌وجوی ترکیبی، منابع رسمی،
صفحات محصول، تازگی، Domain Restriction، URL Accuracy، Latency، 429/5xx،
هزینه واقعی و شرایط استفاده/مجوز ذخیره محتوا را پوشش دهد. Tavily، Brave،
Exa، Perplexity Search API و SearXNG فقط نامزدهای قابل ارزیابی‌اند تا
وقتی Benchmark و تصمیم ثبت نشده باشد.

## 27.11 Persian Retrieval

نرمال‌سازی ی/ي و ک/ك؛ مدیریت نیم‌فاصله؛ نرمال‌سازی اعداد فارسی/عربی/لاتین
برای Retrieval؛ حفظ Original Query؛ حفظ نام برند/مدل لاتین؛
Synonym/Spell Correction با کنترل Intent؛ پشتیبانی از Query ترکیبی
فارسی/انگلیسی.

## 27.12 Cost Control

سقف تعداد Query، Fetch، صفحات، زمان، Token، هزینه، Quota کاربر و
Provider؛ توقف Deep Research قبل از عبور از Budget؛ ثبت Usage واقعی. هیچ
قیمت یا بودجه‌ای بدون تعرفه رسمی و اندازه‌گیری واقعی به‌عنوان عدد قطعی ثبت
نمی‌شود.

# 28. API، OpenAPI و SSE

`OPENAPI.yaml` قرارداد رسمی HTTP API است. مسیرها و Schemaهای این سند
Master نباید با OpenAPI ناسازگار شوند. این سند مسیرهای جدید را بدون
بررسی قرارداد موجود به‌عنوان مسیر قطعی معرفی نمی‌کند.

قواعد API: Versioning، Authenticated Principal، User Ownership از Token،
Request/Response Schema، Error Envelope پایدار، Pagination،
Idempotency-Key، Rate Limit، Timeout، Correlation ID، Redaction،
Backward Compatibility و Contract Tests.

هر SSE Event در صورت نیاز شامل event_id، run_id/job_id، sequence_no،
event_type، created_at، payload_version و payload حداقلی است. Event
ابتدا Persist و سپس Publish شود؛ Last-Event-ID و Replay پشتیبانی شود؛
Heartbeat داشته باشد؛ Replay Gap مشخص باشد؛ Reconnect نباید Run/Job جدید
بسازد؛ Prompt داخلی، Token، Stack Trace و داده خصوصی غیرضروری در Event
نباشد.

Error حداقل شامل `code`، `safe_message`، `retryable`، `correlation_id` و
در صورت نیاز `field_errors` باشد. Stack Trace فقط در Log امن داخلی، با
Redaction.

# 29. UI، UX و Design System

رابط اصلی Native Android با Jetpack Compose است. تجربه شامل Chat به‌عنوان
نقطه ورود اصلی؛ Planner و Calendar با Navigation روشن؛ اتصال
Gmail/Google در Settings/Integrations؛ SMS Consent و وضعیت Permission در
بخش Messenger/Settings؛ Proposal و Approval در تجربه واحد؛ وضعیت Sync و
خطای قابل فهم؛ Memory قابل مشاهده و کنترل؛ Research Report با Citation.

Design System فعلی پروژه حفظ شود. رنگ‌ها و Typography باید از Theme/Token
مرکزی بیایند. Feature نباید رنگ/Spacing موازی تعریف کند. زبان فارسی،
RTL، Vazirmatn و تم تیره از ترجیحات طراحی فعلی پروژه‌اند.

برای هر صفحه حالات Loading، Empty، Error، Offline، Permission Denied،
Consent Revoked، Authentication Required، Partial Sync، Retry و Success
لازم است.

# 30. امنیت، تهدیدها و Hardening

## 30.1 Security Domains

Android: Keystore، Permission Gateway، Consent، Local Storage
Protection، Network Security، Token Vault و Local Data Deletion.

Backend: Authentication، Authorization، Tenant Isolation، Token
Encryption، Secret Management، Rate Limiting، Audit، Input Validation،
Secure Worker Identity و Egress Controls.

AI: Prompt Injection Defense، Tool Allowlist، Schema Validation،
Confirmation Enforcement، Data Minimization و Output Validation.

## 30.2 Threat Model حداقلی

Token Theft، Refresh Token Replay، OAuth CSRF، OAuth State Replay،
Account Linking Attack، Cross-tenant Access، IDOR، SSRF، Prompt
Injection، Malicious Email Attachment، Malicious SMS Content، Worker
Duplicate Execution، Lease Expiry Race، Object Key Guessing، Quota Race،
Unauthorized Calendar Write، Data Leakage through Logs و Backup Restore
of Deleted Data.

## 30.3 Token/Session Hardening

Foundation فعلی Identity/Session حفظ شود. Hardening نهایی در مرحله
Production Hardening با Threat Model کامل ارزیابی شود. تعویق Hardening
نهایی به معنی مجاز بودن رفتار ناامن فعلی نیست. هر قابلیت جدید باید از
Token Handling امن موجود استفاده کند و Secret جدید را در Client قرار
ندهد.

## 30.4 Rate Limits و Abuse

Login/Refresh، OAuth Start/Callback، Gmail Sync، Research Jobs، Upload،
Tool Calls، Proposal Approval و Quotaهای Per-user و Global باید محدود
شوند.

# 31. Observability و عملیات

Logs ساختاریافته و Redacted؛ شامل Correlation ID، Run/Job ID، Domain،
Error Code و زمان.

Metrics: API latency/error، Agent Run duration، Tool success/failure،
Worker queue wait، Job retry/lease expiry، Gmail Sync progress/failure،
Calendar Sync conflict، Storage bytes/reservations، Memory operations،
Research latency/cost/citation coverage و Android sync failure در حد
Telemetry مجاز.

Trace بین API، Central Agent، Domain Service، Provider، Outbox و Worker
برقرار باشد.

Health شامل Liveness، Readiness، DB connectivity، Redis connectivity،
Worker heartbeat، Scheduler heartbeat، Object Storage health و Provider
availability است. Health Check نباید Secret یا اطلاعات حساس را
بازگرداند.

# 32. استقرار و محیط‌ها

محیط‌ها: Local Development، CI، Staging و Production. Credentialها و
داده‌ها بین محیط‌ها جدا هستند.

اجزای عملیاتی: API Process، Worker Process، Scheduler Process،
PostgreSQL، Redis، S3-compatible Storage، Secret Store و
Monitoring/Logging. API و Worker می‌توانند از یک Image با Command مجزا
استفاده کنند؛ اما Process و Health مستقل دارند.

Production Requirements: TLS، Private Networking، Secret Injection، DB
Backup، Restore Test، Redis Persistence/Recovery در حد نیاز Broker،
Object Storage Versioning/Backup یا سیاست جایگزین، Migration Runbook،
Rollback/Forward Strategy، Resource Limits، Alerting و RPO/RTO مصوب. CI
سبز معادل Deployment موفق نیست.

# 33. تست، CI و معیارهای پذیرش

## 33.1 Test Pyramid

1.  Unit Tests؛
2.  Contract Tests؛
3.  Integration Tests با زیرساخت واقعی/ایزوله؛
4.  End-to-End Tests؛
5.  Device/Permission Tests؛
6.  External Provider Tests در محیط مجاز.

## 33.2 Required CI Gates

گیت‌های فعلی که در Run موفق Phase 6 نمایش داده شده‌اند: - Backend Unit
Tests؛ - Backend Contract Tests؛ - Backend PostgreSQL 18 Integration؛ -
Migrations + Schema Parity؛ - Background Worker Integration
(PostgreSQL + Redis)؛ - Memory Integration؛ - Real S3/Silo + PostgreSQL
Storage Integration؛ - OpenAPI Structural + Route Drift Validation؛ -
Android Compile (all modules)؛ - Android Unit Tests (all modules)؛ -
Required CI Gate.

این فهرست باید با Workflow واقعی مخزن تطبیق داده شود؛ حذف/تضعیف Gate فقط
با تصمیم ثبت‌شده مجاز است.

## 33.3 Gmail Tests

OAuth State tampering، State replay، PKCE mismatch، Session/User
mismatch، Google subject validation، Token encryption، Refresh، Revoke،
MIME parsing، Pagination، History checkpoint، Expired History recovery،
Partial failure، Worker retry، DLQ، Idempotency، Multi-user isolation و
No token/content logs.

## 33.4 SMS Tests

Permission granted/denied/revoked، Consent granted/revoked، Initial
import bounded، Incremental detection، Room migration، Deduplication،
OTP exclusion، Sensitive message exclusion، Local-only raw content، No
network upload proof، WorkManager retry، Device restart recovery،
Deletion، Retention، Battery/large Inbox behavior و Android policy
compatibility review.

## 33.5 Message Intelligence Tests

Classification، Extraction Schema، Confidence، Sensitivity، Source
provenance، Deduplication، Prompt Injection، Gmail/SMS adapter
separation، SMS raw never enters Backend و Proposal generation/Approval
idempotency.

## 33.6 Calendar Tests

OAuth، Read، Write disabled by default، Explicit Write Enable، Token
Refresh، Revoke، Calendar Selection، ETag Conflict، Incremental Sync،
Duplicate prevention، Timezone/DST و Multi-user isolation.

## 33.7 Search Tests

Provider contract، Persian normalization، Domain restriction، SSRF،
Redirect validation، DNS rebinding defense، Prompt Injection، Parser
limits، Citation support، Contradiction، Worker recovery، Budget
enforcement و Cross-tenant isolation.

## 33.8 Definition of Test Success

Testها واقعاً اجرا شده باشند؛ Environment و Version ثبت شده باشد؛ Skipها
توجیه و محدود باشند؛ Integration واقعی با Mock جایگزین نشود؛ Failureهای
قبلی حذف نشوند مگر علت و جایگزین تست ثبت شود؛ CI روی Commit مورد ادعا
سبز باشد؛ External Verification جدا گزارش شود.

# 34. وضعیت واقعی پروژه

## 34.1 آخرین وضعیت مبنا

آخرین شواهد CI ارائه‌شده توسط مالک پروژه: - Workflow:
`Phase 6 Final CI Recovery #20` - Branch: `main` - Commit: `71eb5b2` -
Status: Success - تمام Jobهای نمایش‌داده‌شده سبز، از جمله Required CI
Gate.

گزارش Phase 6 محلی نیز موارد زیر را ثبت کرده است: - Backend unit +
contract: 169 passed؛ - Integration: 46 passed و یک Skip مشروط به نبود
Redis Test URL؛ - Worker Integration با Redis: 7 passed؛ - OpenAPI
Drift: 69 paths / 82 operations در زمان گزارش؛ - Alembic Fresh DB:
`0010_gmail_integration` به‌عنوان Head در زمان گزارش؛ - PostgreSQL: 43
جدول شامل 36 Canonical + 5 Phase 5 + 2 Phase 6؛ - `alembic check` بدون
Drift؛ - `git diff --check` پاک؛ - Android Compile و Android Unit Tests
در CI سبز.

این شواهد باید در هر ممیزی بعدی با HEAD واقعی مخزن و Run جدید تطبیق داده
شوند.

## 34.2 ماتریس وضعیت

  ---------------------------------------------------------------------------------------
  حوزه                         وضعیت ثبت‌شده            معنی دقیق
  ---------------------------- ----------------------- ----------------------------------
  Backend Foundation           CI Verified             زیرساخت و تست‌های تعریف‌شده موفق

  Identity/Session             Implemented / CI        پیاده‌سازی پایه موجود؛ Hardening
                               Verified                نهایی جداست

  Central Agent                Implemented / CI        یک Composition Root و Agent مرکزی
                               Verified                

  Arvan Provider               Implemented             مسیر Backend؛ قابلیت‌های واقعی مدل
                                                       تابع تست Provider

  Chat Android                 Implemented / CI        مسیر مکالمه موجود
                               Verified                

  Planner                      Implemented / CI        Task/Proposal/Reminder و
                               Verified                Recurrence موجود؛ یکپارچگی محصولی
                                                       ادامه دارد

  Scanner                      Implemented / CI        قابلیت موجود؛ محدودیت‌های Android
                               Verified                پابرجاست

  Memory                       Implemented / CI        CRUD/Lifecycle پایه؛ Learning کامل
                               Verified                محصولی نیازمند ارزیابی

  Object Storage               Integration Verified    تست واقعی S3/Silo گزارش شده؛
                                                       Production Deployment جداست

  Worker Infrastructure        Integration Verified    PostgreSQL/Redis و Worker تست شده؛
                                                       استقرار Production جداست

  Google Calendar              Implemented / CI        کد و مسیرهای موجود؛ اتصال زنده
                               Verified                Google هنوز اثبات نشده

  Gmail Backend                Partially Implemented / مدل/مهاجرت/Endpoint و تست‌های پایه
                               CI Verified             گزارش شده؛ Worker Sync کامل باید
                                                       اثبات شود

  Gmail Live OAuth             Blocked / Not Yet       نیازمند Google Cloud
                               Verified                Credentials/Consent/Verification و
                                                       تست حساب واقعی

  SMS Connector                NOT STARTED یا در حد    طبق ممیزی گزارش‌شده،
                               طراحی                   Permission/Reader/Parser/Upload
                                                       Path وجود نداشت

  Message Intelligence         DESIGNED / NOT COMPLETE Pipeline مشترک و اتصال کامل هنوز
                                                       باید ساخته و تست شود

  Proposal from Messages       NOT COMPLETE            مسیر Candidate → Proposal →
                                                       Approval باید کامل شود

  Privacy/Retention/Deletion   PARTIAL                 باید End-to-End و در
  for Messaging                                        Android/Backend تکمیل شود

  Search & Research            DESIGNED / NOT          آماده ورود به مرحله اجرایی پس از
                               IMPLEMENTED             Gateها

  Production Hardening         NOT COMPLETE            نیازمند Threat Model،
                                                       Backup/Restore، Load و Release
                                                       Review
  ---------------------------------------------------------------------------------------

## 34.3 حکم وضعیت

**Phase 6 CI VERIFIED --- Product Integration Still Incomplete.** این
عبارت عمداً دقیق‌تر از «Phase 6 Complete» است. فاز فقط زمانی کامل می‌شود که
تمام الزامات Gmail Worker، SMS، Message Intelligence، Proposal، Privacy
و تست‌های واقعی پذیرش عبور کنند.

# 35. نقشه راه اجرایی از وضعیت فعلی

## 35.1 اصل ترتیب

1.  تثبیت این سند و قراردادها؛
2.  تکمیل بخش باقی‌مانده Phase 6 در کد؛
3.  تنظیم Google Cloud Project و دریافت/ثبت Credentialها؛
4.  اتصال زنده Gmail و Calendar؛
5.  تست واقعی SMS و کل جریان Message Intelligence؛
6.  بستن رسمی Phase 6؛
7.  شروع Search & Research Engine؛
8.  توسعه Life Planning و ماژول‌های بعدی؛
9.  Production Hardening و عرضه آزمایشی.

هیچ قابلیت موجودی از صفر بازنویسی نمی‌شود.

## 35.2 Phase 6A --- Gmail Durable Sync Completion

هدف: Gmail Sync به Worker مشترک Phase 5 متصل و قابل بازیابی شود.

کارها: ممیزی Gmail Service و Endpointهای فعلی؛ Outbox Integration؛ Job
Handler؛ Initial Sync؛ Pagination؛ MIME parsing؛ Incremental History
API؛ Durable Checkpoint؛ Expired History Recovery؛ Retry/Backoff؛
Partial Failure؛ DLQ/Replay؛ Idempotency؛ Multi-user isolation؛
Privacy/Retention؛ Tests و Docs.

خروجی: Sync API سریع و Job-based؛ وضعیت Sync قابل مشاهده؛ بازیابی پس از
Restart؛ عدم تکرار داده/Proposal؛ Checkpoint فقط پس از Persist.

## 35.3 Phase 6B --- Native Android SMS Connector

هدف: قابلیت SMS بومی و Local-only ساخته شود.

کارها: بررسی Android/Google Play Policy؛ Permission/Consent UX؛ Room
Schema و Migration؛ Initial Import؛ Incremental Detection؛ OTP
Detection؛ Local Classification/Extraction؛ Local Insights؛ WorkManager؛
Retention/Deletion؛ Revocation؛ No-upload Tests؛ Device Tests.

خروجی: SMS Raw فقط روی دستگاه؛ OTP خارج از Pipeline؛ قابلیت خاموش/روشن و
حذف؛ هیچ وابستگی Backend به SMS Inbox.

## 35.4 Phase 6C --- Shared Message Intelligence

هدف: Gmail و SMS از طریق Adapterهای جدا به قرارداد مشترک تحلیل برسند.

کارها: Normalized Event Schema؛ Classification؛ Extraction؛ Confidence؛
Sensitivity؛ Provenance؛ Deduplication؛ Prompt Injection Defense؛
Adapter Separation؛ Tests.

خروجی: خروجی ساختاریافته و قابل ردیابی؛ SMS Raw هیچ‌گاه وارد Backend
نمی‌شود؛ Gmail Raw فقط طبق Policy و Consent پردازش می‌شود.

## 35.5 Phase 6D --- Planner Proposal Integration

هدف: Candidateهای پیام به Proposal قابل ویرایش تبدیل شوند.

کارها: Candidate Contract؛ Source Reference؛ Proposal Creation؛
Confidence/Sensitivity UI؛ Edit/Reject/Approve؛ Idempotent Approval؛
Task/Reminder Creation؛ Calendar Mapping در صورت مجوز.

خروجی: هیچ Task بدون Approval ساخته نمی‌شود.

## 35.6 Phase 6E --- Privacy and Deletion

هدف: کنترل حریم خصوصی End-to-End.

کارها: Consent Registry؛ Settings UX؛ Stop Sync؛ Disconnect؛ Delete Raw
Data؛ Delete Derived Data؛ Retention Worker/Local Worker؛ Pending Job
Cancellation؛ Backup Deletion Ledger؛ Audit؛ Cross-layer tests.

خروجی: کاربر می‌تواند بفهمد چه داده‌ای کجا نگهداری می‌شود و آن را کنترل
کند.

## 35.7 Phase 6F --- Internal End-to-End Gate

سناریوهای پذیرش: 1. Gmail OAuth در محیط آزمایشی؛ 2. Initial Sync چند
صفحه‌ای؛ 3. Worker Crash و Recovery؛ 4. Incremental History Sync؛ 5.
Expired History Recovery؛ 6. استخراج رویداد از ایمیل؛ 7. ساخت Proposal؛
8. رد و تأیید Proposal؛ 9. عدم ساخت Task تکراری؛ 10. SMS
Permission/Consent؛ 11. SMS Local Import؛ 12. OTP Exclusion؛ 13. SMS
Derived Candidate محلی؛ 14. ارسال Derived Data فقط با Consent؛ 15. اثبات
عدم ارسال SMS Raw؛ 16. Task/Reminder Approval؛ 17. Calendar Sync مجاز؛
18. Disconnect/Revoke؛ 19. Deletion/Retention؛ 20. Multi-user Isolation.

Phase 6 فقط پس از عبور این Gate بسته می‌شود.

## 35.8 Phase 6G --- Google Cloud Setup

این مرحله به Credential واقعی مالک پروژه نیاز دارد: 1. ایجاد یا انتخاب
Google Cloud Project؛ 2. فعال‌سازی Gmail API؛ 3. فعال‌سازی Google Calendar
API؛ 4. تنظیم Google Auth Platform؛ 5. Branding و Authorized Domains؛ 6.
تنظیم Audience/Test Users؛ 7. انتخاب Web OAuth Client برای Backend Flow؛
8. ایجاد Android OAuth Client فقط در صورت نیاز واقعی؛ 9. تنظیم Redirect
URI دقیق؛ 10. ثبت Secret در محیط امن Backend؛ 11. انتخاب Scopeهای
حداقلی؛ 12. بررسی Verification/Restricted Scope؛ 13. تست با حساب
آزمایشی؛ 14. برنامه‌ریزی Production Verification.

هیچ Client Secret در Git یا APK قرار نمی‌گیرد.

## 35.9 Phase 6H --- Live Gmail & Calendar

Gmail: اتصال حساب واقعی، Token Refresh، Initial/Incremental Sync،
History Recovery، Disconnect، Revoke، Scope Review و Retention.

Calendar: اتصال حساب واقعی، Calendar List/Selection، Read، Write
disabled by default، Explicit Write Enable، Create/Update/Delete طبق
Policy، Conflict، Timezone/DST و Revoke.

معیار: چند حساب مستقل؛ عدم Cross-user Access؛ نبود Token و Content در
Log؛ Sync قابل بازیابی؛ عملیات تکراری Idempotent.

## 35.10 Phase 6I --- Device & Product Acceptance

تست روی Android واقعی: Permission، Consent، SMS import، OTP filtering،
Battery، Reboot، WorkManager، Offline، Delete، Planner Proposal و
Calendar mapping.

پس از این مرحله Phase 6 می‌تواند `END_TO_END_VERIFIED` اعلام شود.

## 35.11 Phase 7 --- Search & Research

فقط پس از بستن Phase 6:

  -------------------------------------------------------------------------
  Subphase                محدوده                  خروجی
  ----------------------- ----------------------- -------------------------
  R0                      Repository & Contract   فهرست کد/قرارداد موجود و
                          Audit                   Gapها

  R1                      Research Contract       ResearchClient، API،
                                                  Job/Event و Data
                                                  Ownership

  R2                      Provider Benchmark      انتخاب مستند Provider و
                                                  Fetcher

  R3                      Search MVP              Query → Search → Results

  R4                      Safe Fetch & Parsing    Fetcher/Parser امن و
                                                  محدود

  R5                      Evidence & Citation     Claim/Evidence/Citation
                                                  قابل راستی‌آزمایی

  R6                      Durable Research        Worker، Lease،
                                                  Checkpoint، Retry، Replay

  R7                      Deep Research           Multi-step،
                                                  Ranking/Reranking و
                                                  Budget

  R8                      Quality & Production    Eval، Security، Load،
                                                  Monitoring
  -------------------------------------------------------------------------

هر Subphase باید Gate مستقل داشته باشد.

## 35.12 Phase 8 --- Advanced Life Planning

Daily/Weekly planning، Time Blocking، Priority، Availability، Learning
Preferences، Multi-calendar awareness، Persian/Hijri/Gregorian
presentation، مناسبت‌ها، Smart Reminders و Feedback loop. قابلیت‌های موجود
Planner بازنویسی نمی‌شوند.

## 35.13 Phase 9 --- Production Hardening

Threat Modeling، Token/Session Review، Backup/Restore، RPO/RTO، Load
Testing، Rate Limiting، Abuse Prevention، Monitoring/Alerting، Android
Security Review، Privacy Review، Release/Signing، Rollback/Forward
Runbook و Production Readiness Review.

# 36. Governance، تصمیم‌ها و مدیریت اسناد

## 36.1 Decision Register

هر تصمیم باید ID، عنوان، وضعیت، دلیل، گزینه‌های بررسی‌شده، پیامدها، Owner،
تاریخ، وابستگی‌ها و اسناد/کد متأثر داشته باشد.

## 36.2 Conflict Register

تعارض معماری باید با شناسه مانند `ARCH-CONFLICT` ثبت شود. OpenCode حق
ندارد تعارض را با انتخاب پنهانی یک گزینه حل کند.

## 36.3 Contract Traceability

هر الزام مهم باید زنجیره ردیابی داشته باشد:

`Requirement → Decision → Contract → Code → Test → CI Evidence → Runtime Evidence`

## 36.4 اسناد فعال پیشنهادی

-   `Hamsafar_Technical_Architecture_v3_FA.md` --- Master Architecture؛
-   `DATABASE_CONTRACT.md` --- قرارداد Schema؛
-   `DATA_DICTIONARY.md` --- تعریف فیلدها؛
-   `OPENAPI.yaml` --- قرارداد API؛
-   `DECISION_REGISTER.md` --- تصمیم‌ها؛
-   `CONTRACT_TRACEABILITY.md` --- ردیابی؛
-   `CONFLICTS_AND_BLOCKERS.md` --- تعارض‌ها و موانع؛
-   `SECURITY_AND_PRIVACY.md` --- سیاست و Threat Model؛
-   `MODULE_CATALOG.md` --- فهرست Domain/Module و مالکیت؛
-   `TEST_AND_CI_STRATEGY.md` --- تست و CI؛
-   `DEPLOYMENT_AND_OPERATIONS.md` --- عملیات و استقرار؛
-   `PHASE*_FINAL_REPORT.md` --- گزارش فازها.

این فهرست باید با اسناد واقعی مخزن تطبیق داده شود؛ سند جدید نباید
فایل‌های تکراری و بی‌مالک تولید کند.

# 37. قواعد کار OpenCode

## 37.1 قبل از هر کار

OpenCode باید `git status --short` و HEAD، Branch و Working Tree را ثبت
کند؛ سند Master و قراردادهای مرتبط را بخواند؛ آخرین Commit و CI را بررسی
کند؛ کد واقعی Domain را بررسی کند؛ تست‌های پایه را اجرا یا نتیجه معتبر
موجود را ثبت کند؛ قابلیت‌های موجود را فهرست کند؛ Gapهای واقعی را از
پیشنهادهای آینده جدا کند؛ برنامه تغییرات یکپارچه ارائه دهد.

## 37.2 قواعد Git

بدون اجازه صریح Commit یا Push نکند. Reset، Rebase، Force Push یا حذف
Commit ممنوع است. تغییرات کاربر overwrite نشود. Secretها نمایش/Commit
نشوند. مسیر Fix Forward حفظ شود. `git diff --check` و `git status` در
پایان اجرا شود.

## 37.3 قواعد کدنویسی

ابتدا کد موجود را بررسی کن؛ ماژول موازی نساز؛ فایل/جدول/API تکراری نساز؛
قراردادها را هماهنگ نگه دار؛ Migration تاریخی را بازنویسی نکن؛ تست را
حذف یا تضعیف نکن؛ Fake Provider را Integration واقعی معرفی نکن؛
Placeholder را Done اعلام نکن؛ TODO بحرانی را پنهان نکن؛ رفتار خارجی را
با سند رسمی/تست واقعی تأیید کن؛ خطاها را Root Cause حل کن، نه با تغییر
Assertion بدون بررسی؛ UI Native Compose باقی بماند.

## 37.4 گزارش پایان

گزارش باید شامل HEAD شروع/پایان، Working Tree، فایل‌های تغییرکرده،
Migrationها، API/Contract Changes، تست‌های اجراشده و خروجی دقیق، CI Run و
وضعیت هر Job، قابلیت‌های تکمیل‌شده، موارد صرفاً طراحی‌شده، Blockerهای خارجی،
موارد نیازمند تست روی دستگاه/حساب واقعی و حکم نهایی باشد.

# 38. Definition of Ready / Definition of Done

## 38.1 Definition of Ready

یک فاز فقط وقتی Ready است که هدف و Scope، وابستگی‌ها، کد موجود،
قراردادهای لازم، تصمیم‌های مسدودکننده، تست‌های پذیرش و مجوز تغییر
فایل‌ها/Domainها روشن باشند.

## 38.2 Definition of Done

یک قابلیت زمانی Done است که: 1. کد واقعی وجود داشته باشد؛ 2. مسیر اصلی و
خطاها پیاده‌سازی شده باشند؛ 3. Authorization و Ownership برقرار باشد؛ 4.
Consent/Permission در صورت نیاز رعایت شود؛ 5. Idempotency و Retry مشخص
باشند؛ 6. Retention/Deletion تعریف شده باشد؛ 7. Contract و OpenAPI به‌روز
باشند؛ 8. Migration و Schema Parity موفق باشند؛ 9.
Unit/Contract/Integration Tests پاس شوند؛ 10. CI روی Commit نهایی سبز
باشد؛ 11. Device/External Test در صورت نیاز اجرا شده باشد؛ 12. مستندات و
گزارش به‌روز باشند؛ 13. هیچ Blocker پنهان نشده باشد.

## 38.3 وضعیت رسمی قابلیت

`NOT_STARTED`، `DESIGNED`، `IMPLEMENTED`، `LOCALLY_VERIFIED`،
`CI_VERIFIED`، `EXTERNALLY_CONFIGURED`، `END_TO_END_VERIFIED`،
`PRODUCTION_READY`، `BLOCKED`، `DEFERRED` و `DEPRECATED`.

از واژه Complete بدون شواهد پذیرش استفاده نشود.

# 39. Blockerها و ورودی‌های خارجی

  ------------------------------------------------------------------------------
  ID                موضوع                    وضعیت             شرط رفع
  ----------------- ------------------------ ----------------- -----------------
  EXT-GOOGLE-01     Google Cloud Project و   BLOCKED تا تنظیم  Project، Client،
                    OAuth Credentials        مالک              Redirect URI و
                                                               Secret امن

  EXT-GOOGLE-02     Gmail Restricted Scope   BLOCKED/OPEN      بررسی رسمی Google
                    Verification                               و الزامات
                                                               Security
                                                               Assessment

  EXT-GOOGLE-03     Calendar Live OAuth      NOT VERIFIED      تست حساب واقعی

  EXT-GOOGLE-04     Gmail Live Sync          NOT VERIFIED      تست حساب واقعی و
                                                               Worker

  EXT-ANDROID-01    SMS Permission/Google    OPEN              بررسی Policy جاری
                    Play eligibility                           و مسیر مجاز
                                                               انتشار

  EXT-ANDROID-02    Device-level SMS E2E     NOT VERIFIED      تست روی دستگاه
                                                               واقعی

  EXT-INFRA-01      Production               OPEN              تأیید پلن، منابع،
                    Hosting/Resources                          Network و Limits

  EXT-INFRA-02      Backup/Restore/RPO/RTO   OPEN              اجرای Restore
                                                               Drill و تصویب
                                                               اهداف

  EXT-SEARCH-01     Search Provider          OPEN              Benchmark و تصمیم
                                                               ثبت‌شده

  EXT-SEARCH-02     Research Budget          OPEN              تعرفه واقعی و
                                                               Budget Policy

  EXT-SEC-01        Final Token/Session      DEFERRED to       Threat Model و
                    Threat Model             Hardening         Security Review

  EXT-PRIV-01       Retention periods        OPEN              تصمیم محصول/حقوقی
                    without event date                         و ثبت در
                                                               Retention Matrix
  ------------------------------------------------------------------------------

هیچ Blocker خارجی نباید با Fake Credential، Mock یا ادعای فرضی بسته
اعلام شود.

# 40. پیوست‌ها و چک‌لیست‌ها

## 40.1 ماتریس جریان داده

  ------------------------------------------------------------------------------------------------
  منبع           محل دریافت       محل پردازش خام   خروجی مجاز                   مقصد
  -------------- ---------------- ---------------- ---------------------------- ------------------
  Chat           Android →        Backend/AI       پاسخ و Tool Result           Conversation
                 Backend          Provider طبق                                  
                                  Policy                                        

  Gmail          Gmail API از     Backend امن      Metadata/Derived/Raw طبق     Gmail/Message
                 Backend                           Consent و Verification       Intelligence

  SMS            Android SMS      فقط Android      Derived Data حداقلی با       Local Planner یا
                 Provider                          Consent                      Backend Candidate

  Google         Google API       Backend          Event/Availability/Mapping   Calendar/Planner
  Calendar                                                                      

  Scanner        Android APIs     Android          Findings حداقلی              Scanner Backend در
                                                                                صورت Sync

  Files          Android          Client/Backend   Metadata/Bytes مجاز          Object Storage
                 Picker/Storage   طبق مسیر                                      
                 API یا Upload                                                  

  Web Search     Search Provider  Backend Worker   Evidence/Citation            Research
  ------------------------------------------------------------------------------------------------

## 40.2 ماتریس حریم خصوصی منابع

  ------------------------------------------------------------------------------------------
  داده           ارسال به AI خارجی      ارسال به       ذخیره خام              شرط
                                        Backend                               
  -------------- ---------------------- -------------- ---------------------- --------------
  SMS Raw        ممنوع                  ممنوع          فقط محلی و طبق Consent Local-only

  OTP            ممنوع                  ممنوع          حداقل‌سازی؛ حذف/عدم     Excluded
                                                       نگهداری طبق Policy     

  SMS Derived    فقط مدل محلی در مسیر   فقط با Consent Metadata حداقلی        Sensitive
                 اولیه                  مستقل                                 review

  Gmail Raw      فقط اگر مدل پردازش و   Backend        Retention محدود        Google
                 Consent/Verification   Connector طبق                         compliance
                 اجازه دهد؛ پیش‌فرض      Scope و Policy                        
                 حداقل‌سازی                                                    

  Gmail Derived  طبق Policy             بله در محدوده  بله با Retention       Consent
                                        مجاز                                  

  Calendar Event فقط داده ضروری         Backend        طبق                    Calendar Scope
                                                       Connection/Retention   

  Memory         فقط Context ضروری      Backend        طبق Memory Policy      User control

  Research Page  Provider/Parser طبق    Backend        Snapshot محدود و       Public web
                 Privacy                               نسخه‌دار                policy
  ------------------------------------------------------------------------------------------

## 40.3 ماتریس وضعیت Jobها

  ---------------------------------------------------------------------------------
  Job Type         Trigger             Durable State  Retry          Checkpoint
  ---------------- ------------------- -------------- -------------- --------------
  Gmail Initial    اتصال/درخواست کاربر PostgreSQL +   بله            Page/Batch
  Sync                                 Outbox                        

  Gmail            Scheduler/History   PostgreSQL +   بله            History ID
  Incremental Sync                     Outbox                        

  Calendar Sync    درخواست/زمان‌بندی    PostgreSQL +   بله            Sync
                                       Outbox                        Token/ETag

  Retention        Scheduler           PostgreSQL     بله            Batch/Record
  Cleanup                                                            

  Storage          Scheduler           PostgreSQL     بله            Object/Batch
  Reconciliation                                                     

  Research Job     Central Agent       PostgreSQL +   بله            Step/Lease
                                       Outbox                        

  SMS Local        Android WorkManager Room           بله            Local Batch
  Processing                                                         

  SMS Raw Sync     غیرمجاز             ندارد          ندارد          ندارد
  ---------------------------------------------------------------------------------

## 40.4 چک‌لیست تحویل هر فاز

قبل از اجرا: - \[ \] HEAD و Working Tree ثبت شد. - \[ \] سند و
قراردادهای مربوط خوانده شد. - \[ \] کد موجود ممیزی شد. - \[ \] Gap واقعی
مشخص شد. - \[ \] فایل‌ها و Domainهای مجاز مشخص شدند. - \[ \] تست پذیرش
تعریف شد.

هنگام اجرا: - \[ \] کد موازی ساخته نشد. - \[ \] Migration تاریخی تغییر
نکرد. - \[ \] Ownership/Authorization رعایت شد. - \[ \]
Consent/Permission رعایت شد. - \[ \] Retry/Idempotency پیاده شد. - \[ \]
Logها Redacted هستند. - \[ \] تست‌ها حذف/تضعیف نشدند.

پایان: - \[ \] Unit Tests پاس. - \[ \] Contract Tests پاس. - \[ \]
Integration Tests پاس. - \[ \] Android Build/Test پاس در صورت ارتباط. -
\[ \] OpenAPI Drift پاس. - \[ \] Schema Parity پاس. - \[ \]
`git diff --check` پاک. - \[ \] CI Run نهایی ثبت. - \[ \] مستندات
به‌روز. - \[ \] Blockerها صریح. - \[ \] Status واقعی تعیین.

## 40.5 تاریخچه و تغییرات مهم نسخه 3.0

1.  تبدیل معماری از طرح اولیه به معماری مبتنی بر وضعیت پیاده‌سازی واقعی
    تا پایان Phase 6.
2.  ثبت وضعیت CI موفق `71eb5b2` بدون ادعای اتصال زنده Google یا آمادگی
    Production.
3.  جایگزینی تصمیم سهمیه ثابت 5 GiB با Storage Elastic/On-demand.
4.  ثبت 36 جدول Canonical به‌علاوه Extensionهای Phase 5 و Phase 6 طبق
    گزارش فعلی، با الزام به تطبیق آینده با Schema واقعی.
5.  تفکیک Google Cloud Project مشترک از API، Scope، Sync و Token
    Lifecycle مستقل Gmail و Calendar.
6.  افزودن Gmail Worker Integration، History API، Durable Checkpoint،
    Recovery و Partial Failure به معیار تکمیل.
7.  تثبیت SMS Local-only و ممنوعیت انتقال SMS Raw/OTP.
8.  تفکیک Permission سیستم‌عامل از Consent محصول.
9.  تعریف Message Intelligence مشترک با Adapterهای مستقل Gmail و SMS.
10. الزام Proposal → Approval برای هر Task استخراج‌شده از پیام.
11. یکپارچه‌سازی Retention، Deletion و Privacy در Android و Backend.
12. جایگزینی نقشه راه قدیمی با ترتیب تکمیل Phase 6، اتصال زنده Google،
    End-to-End و سپس Search & Research.
13. تثبیت Search به‌عنوان Domain متصل به Central Agent، نه Agent موازی.
14. افزودن SSRF، Prompt Injection، Citation Verification و Budget
    Control به معیارهای Search.
15. تفکیک CI Verified، External Configuration، End-to-End Verified و
    Production Ready.

------------------------------------------------------------------------

# جمع‌بندی نهایی

هم‌سفر باید یک Personal AI Agent واحد، ماژولار، امن، قابل توسعه و تحت
کنترل کاربر باقی بماند.

زیرساخت اصلی پروژه، Central Agent، Planner، Scanner، Memory، Storage و
Worker در مخزن پیاده‌سازی شده‌اند و CI آخرین Recovery گزارش‌شده سبز است.
این دستاورد باید حفظ شود؛ نه اینکه برای شروع مراحل بعدی دوباره ساخته
شود.

مهم‌ترین کار فعلی تکمیل واقعی بخش‌های باقی‌مانده Phase 6 است: Gmail Sync
پایدار روی Worker مشترک؛ SMS Connector بومی و Local-only؛ Message
Intelligence؛ اتصال Candidate به Proposal و Approval؛ Privacy، Retention
و Deletion؛ تست End-to-End روی حساب Google و دستگاه واقعی.

پس از تکمیل این موارد، Google Cloud Project و Credentialهای واقعی تنظیم
می‌شوند و Gmail و Calendar با حساب واقعی کاربران آزمایش می‌شوند. بعد از
عبور از معیارهای پذیرش، Phase 6 بسته می‌شود و Search & Research Engine
آغاز خواهد شد.

**قاعده نهایی توسعه: کد سالم را حفظ کن، نقص واقعی را اصلاح کن، قرارداد
را قبل از وابستگی گسترش بده، داده را با حداقل دسترسی پردازش کن و هیچ
قابلیتی را بدون شواهد معتبر کامل اعلام نکن.**


\newpage

# پیوست تاریخی H — متن کامل سند نسخه ۲ (حفظ‌شده برای جلوگیری از حذف جزئیات)

> **وضعیت: تاریخی و غیرعملیاتی.** متن زیر بدون حذف محتوای فنی از نسخه ۲
> منتقل شده است. این متن برای ردیابی و بازیابی جزئیات قدیمی نگهداری می‌شود،
> نه به‌عنوان Master Architecture دوم. تمام تصمیم‌ها و قواعد جاری در بخش‌های
> ۱ تا ۴۰ همین سند نسخه ۳.۱ مقدم‌اند. به‌ویژه هر مقدار، فناوری، ترتیب فاز،
> وضعیت پیاده‌سازی یا سیاستی که در نسخه ۳.۱ اصلاح شده، در این پیوست منسوخ است.
> مدل یا ابزار برنامه‌نویسی حق ندارد از این پیوست برای نقض قواعد جاری استفاده کند.

---

# هم‌سفر --- سند جامع محصول، معماری و مبنای اجرا

**نسخه:** 1.2\
**تاریخ:** ۱۱ دسامبر ۲۰۲۶\
**وضعیت:** مرجع یکپارچه پروژه؛ شامل تصمیم‌های قطعی، طراحی تفصیلی و بسته تحویل کنترل‌شده به OpenCode. الحاقیه‌های ۳۳ تا ۴۵ مرجع canonical دیتابیس‌اند؛ الحاقیه F مرجع نهایی ترتیب اجرا، اولویت اسناد و قواعد تحویل است.

## ۱. هدف سند

**این نسخه، نسخه یکپارچه و به‌روزشده سند معماری فنی نسخه ۲ است و جایگزین
نسخه قبلی در نقش سند مرجع پروژه می‌شود.**

این سند مرجع واحد محصول و معماری هم‌سفر است. محتوای سند معماری فنی نسخه
۲، تصمیم‌های بعدی، نقشه ساختار فایل‌ها و طراحی تکمیلی دیتابیس، Agent،
Memory، Planner، API، Android و زیرساخت در آن یکپارچه شده است. بخش‌های
تفصیلی، مبنای طراحی برای تولید DDL و قراردادهای اجرایی هستند؛ مواردی که
نیازمند داده واقعی سرویس‌دهنده یا تصمیم محصولی‌اند، صریحاً باز علامت‌گذاری
شده‌اند.

وضعیت تصمیم‌ها: - **تثبیت‌شده:** صریحاً توسط کاربر انتخاب یا تأیید شده
است. - **جهت‌گیری معماری:** مبنای طراحی فعلی است، اما جزئیات اجرایی
نیازمند تکمیل است. - **باز:** هنوز تصمیم نهایی یا مشخصات کافی ندارد.

## ۲. چشم‌انداز و محدوده محصول

هم‌سفر یک Android Personal AI Agent است که با اجازه کاربر، اطلاعات و
درخواست‌های او را تحلیل می‌کند، برنامه‌ریزی انجام می‌دهد و از ابزارهای مجاز
دستگاه و سرویس‌های متصل استفاده می‌کند.

### ماژول‌های نسخه اولیه

1.  **Planner:** مدیریت تسک‌ها، برنامه‌ها و یادآوری‌ها؛ پیشنهاد برنامه با
    AI؛ یادگیری تدریجی ترجیحات؛ اتصال Google Calendar از مسیر OAuth
    رسمی؛ پشتیبانی از مدیریت محلی آفلاین.
2.  **Scanner:** بررسی اپلیکیشن‌های قابل مشاهده، مجوزهای قابل دسترس،
    Usage Stats در صورت اعطای مجوز، فایل‌های قابل دسترس، فایل‌های
    حجیم/قدیمی/تکراری و اطلاعات دستگاه در محدوده APIهای مجاز Android.
3.  **Messenger:** فعلاً پیاده‌سازی نمی‌شود؛ معماری باید امکان افزودن
    Connector/Tool در آینده را بدون بازنویسی هسته فراهم کند. هر پلتفرم
    تابع API رسمی، مجوز کاربر و سیاست خودش است.

حداقل نسخه Android: **Android 9 / API 28+**.

محدودیت‌ها: - ادعای دسترسی کامل به همه فایل‌ها، پیام‌ها یا داده‌های
برنامه‌های دیگر ممنوع است. - مجوزها باید مرحله‌ای و متناسب با قابلیت
درخواست شوند. - حذف اپلیکیشن یا فایل فقط از مسیرهای مجاز سیستم‌عامل و با
تأیید مناسب انجام شود. - Scanner آنتی‌ویروس کامل یا ابزار دسترسی نامحدود
به دستگاه نیست. - داده غیرقابل دسترس نباید به‌عنوان «سالم» گزارش شود.

## ۳. نقش‌ها و روش پیشبرد پروژه

-   طراحی محصول، معماری، مدل داده، قرارداد API، امنیت و تقسیم مراحل بر
    عهده معمار پروژه است.
-   OpenCode فقط مجری کدنویسی، ساخت فایل‌ها، اجرای تست‌ها و اصلاح خطاها
    طبق دستور دقیق است.
-   OpenCode نباید خودسرانه معماری را تغییر دهد، فناوری جایگزین کند یا
    قابلیت اضافه کند.
-   چرخه کار: طراحی → مشخصات دقیق → دستور اجرایی → پیاده‌سازی → بازبینی →
    اصلاح → مرحله بعد.
-   تا تکمیل طراحی هر بخش، دستور پیاده‌سازی آن بخش به OpenCode داده
    نمی‌شود.

### شروع از صفر

پروژه از صفر آغاز می‌شود. کدهای قبلی عمداً کنار گذاشته شده‌اند. بررسی یا
بازیابی کدهای قدیمی، Git history یا ZIP قدیمی جزو برنامه نیست. اسناد
معماری جدید مبنای کار هستند.

## ۴. معماری کلان

### Central Agent واحد

هوش مصنوعی به‌صورت یک هسته مرکزی در Backend طراحی می‌شود. Planner و
Scanner Agent مستقل نیستند؛ آن‌ها قابلیت‌ها و ابزارهایی هستند که Central
Agent از طریق Tool Registry به آن‌ها دسترسی دارد.

اجزای مفهومی: - Conversation Manager - AI Provider Gateway - Prompt /
Context Manager - Memory Manager - Tool Registry - Tool Dispatcher -
Policy Engine - Confirmation Manager - Agent Run / Event Manager -
Result Formatter - Audit / Observability

### مرزبندی Android و Backend

-   Backend پیام را تحلیل و تصمیم می‌گیرد چه ابزاری لازم است.
-   Backend دسترسی مستقیم به دستگاه Android ندارد.
-   Android مجری ابزارهای محلی است.
-   Android قبل از اجرا، ابزار، نسخه Schema، مجوز سیستم‌عامل، Policy و
    نیاز به تأیید را بررسی می‌کند.
-   نتیجه ابزار به‌شکل ساختاریافته به Backend برمی‌گردد.
-   ابزارهای Backend در سرور و ابزارهای دستگاه در Android اجرا می‌شوند.

### نمای معماری

``` text
Android Application
  ├── Chat / Planner / Scanner / Extensions
  └── Local Tool Executors
          │ HTTPS / SSE
          ▼
FastAPI Backend
  ├── API Gateway / Authentication
  ├── Central Agent
  │    ├── Conversation / Memory
  │    ├── Tool Registry / Dispatcher
  │    ├── Policy / Confirmation
  │    └── AI Provider Gateway
  ├── Domain Services
  ├── PostgreSQL
  ├── Redis / Celery Workers
  └── Object Storage
          │
          ▼
Arvan Cloud AIaaS
```

### اصول امنیتی

-   مدل AI مجاز به اجرای SQL، Shell یا کد دلخواه نیست.
-   ابزارها باید ثبت‌شده، Schemaدار و نسخه‌دار باشند.
-   Policy Engine مستقل از خروجی مدل درباره مجاز بودن اجرا تصمیم می‌گیرد.
-   عملیات حساس نیازمند تأیید معتبر یا مجوز محدود از پیش تعریف‌شده است.
-   مالکیت داده از نشست معتبر سمت Backend استخراج می‌شود، نه از `user_id`
    ارسالی کلاینت.
-   ارتباط شبکه‌ای باید HTTPS باشد.

## ۵. فناوری‌ها و زیرساخت

  -----------------------------------------------------------------------
  بخش                     انتخاب فعلی             وضعیت
  ----------------------- ----------------------- -----------------------
  Android                 اپلیکیشن بومی Android   جهت‌گیری فعلی؛ جزئیات
                                                  داخلی باز

  Backend                 Python + FastAPI        انتخاب فعلی

  Database                PostgreSQL              پایگاه داده اصلی

  ORM / Migration         SQLAlchemy 2.x +        انتخاب پیشنهادی
                          Alembic                 

  AI Provider             Arvan Cloud AIaaS       انتخاب کاربر

  Background Jobs         Redis + Celery          مشروط به تست
                                                  persistence و recovery

  Object Storage          MinIO / S3-compatible   نامزد فعلی

  Hosting                 Darkube                 هدف استقرار

  API Transport           HTTPS + SSE             انتخاب فعلی

  Local Android DB        Room                    انتخاب فعلی؛ قواعد sync
                                                  باز
  -----------------------------------------------------------------------

استقرار پیشنهادی: - API application - Worker application از همان image
با command مجزا - PostgreSQL ترجیحاً DBaaS دارای backup/PITR - Redis
جدا - MinIO یا Object Storage سازگار جدا - دامنه و SSL - Secrets در
Environment امن

بالا آوردن Redis یا MinIO به‌تنهایی production-ready بودن را تضمین
نمی‌کند؛ persistence، backup، restore، امنیت شبکه و تست بازیابی باید
انجام شوند.

## ۶. اتصال به Arvan Cloud AIaaS

اطلاعات اتصال ارائه‌شده: - Base URL الگو:
`https://arvancloudai.ir/gateway/models/<MODEL_SLUG>/v1` - Endpoint:
`POST <BASE_URL>/chat/completions` - سازگاری با قالب OpenAI Chat
Completions - Header: `Authorization: Bearer <ARVAN_API_KEY>` -
`Content-Type: application/json` - پشتیبانی streaming با SSE و پایان
`data: [DONE]` - timeout پیشنهادی حداقل ۶۰ ثانیه

Environment variables:

``` env
AI_BASE_URL=
AI_API_KEY=
AI_MODEL=
```

الزامات: - کلید API فقط در Secret/Environment سمت سرور باشد؛ هرگز در
Android یا Git قرار نگیرد. - لاگ‌ها نباید API key یا محتوای حساس را ثبت
کنند. - 429 با رعایت `Retry-After` مدیریت شود. - خطاهای موقت 5xx با
retry محدود، exponential backoff و jitter مدیریت شوند. - 401 نباید
کورکورانه و نامحدود retry شود. - `MODEL_SLUG` و جزئیات واقعی مدل و
streaming هنگام اتصال عملیاتی تأیید شوند.

## ۷. دیتابیس و مدیریت داده

### اصول عمومی

-   PostgreSQL منبع اصلی حقیقت (System of Record) داده‌های سرور است.
-   شناسه‌ها UUID؛ UUIDv7 گزینه پیشنهادی است.
-   زمان‌ها با `timestamptz` و مبنای UTC ذخیره شوند؛ timezone کاربر نیز
    حفظ شود.
-   Foreign Key، قیود، ایندکس و کنترل مالکیت تعریف شوند.
-   داده کاربران باید با جداسازی tenant محافظت شود.
-   JSONB فقط برای داده انعطاف‌پذیر واقعی استفاده شود.
-   Migrationها با Alembic مدیریت شوند.
-   تست جداسازی داده کاربران الزامی است.

### دامنه‌های منطقی و موجودیت‌های پیشنهادی

  ---------------------------------------------------------------------
  دامنه                              موجودیت‌ها
  ---------------------------------- ----------------------------------
  Identity                           users, devices, sessions

  AI / Conversation                  conversations,
                                     conversation_messages,
                                     tool_invocations, agent_runs,
                                     agent_run_events

  Memory                             agent_memory_items,
                                     user_preferences,
                                     preference_observations

  Planner                            tasks, task_reminders,
                                     planning_proposals,
                                     planning_proposal_items

  Calendar                           calendar_connections,
                                     calendar_sync_records

  Scanner                            scanner_reports, scanner_findings

  Storage                            storage_quotas, storage_objects,
                                     storage_reservations

  Analytics                          usage_events

  Future Messenger                   messenger_connections,
                                     authorized_chats,
                                     message_ingestion_records,
                                     message_insights
  ---------------------------------------------------------------------

این‌ها موجودیت‌های منطقی اولیه‌اند؛ DDL، ستون‌ها، قیود، ایندکس‌ها و روابط
نهایی هنوز باید طراحی شوند.

### سهمیه ذخیره‌سازی

**تصمیم تثبیت‌شده: 5 GiB برای هر کاربر.**

-   فایل‌ها در Object Storage نگهداری می‌شوند.
-   PostgreSQL فقط metadata، مالکیت، مسیر object و اطلاعات quota را
    نگهداری می‌کند.
-   رزرو، commit و release سهمیه باید اتمیک و قابل بازیابی باشد.
-   در شکست upload باید reservation اصلاح یا آزاد شود.
-   retention فایل‌ها و جزئیات محاسبه مصرف هنوز باز است.

### چرخه عمر پیام منبع

**تصمیم تثبیت‌شده:** اگر پیام به رویدادی با تاریخ مشخص اشاره کند، پیام
منبع تا همان تاریخ مربوط به رویداد باقی بماند.

جریان مورد انتظار: 1. پیام جدید در اولین فرصت تحلیل شود. 2. اطلاعات
رویداد استخراج شود. 3. اطلاعات لازم به Planner ارسال شود. 4. زمان‌بندی
یادآوری با کمک AI پیشنهاد/تنظیم شود. 5. پیام منبع تا تاریخ رویداد
نگهداری شود.

موارد مستقل: - پیام خام منبع - اطلاعات استخراج‌شده - Task - Reminder

این موجودیت‌ها چرخه عمر یکسان ندارند. حذف پیام خام نباید Task یا Reminder
را ناخواسته حذف کند.

**باز:** سیاست پیام خام پس از تاریخ رویداد (حذف، بایگانی یا نگهداری
بیشتر) هنوز تعیین نشده است. پیام فاقد تاریخ، رویداد تکرارشونده، لغو یا
تغییر تاریخ نیز نیازمند سیاست جداگانه است.

### حافظه AI

**تصمیم تثبیت‌شده: حافظه ترکیبی.** - اطلاعاتی که کاربر صریحاً بیان کرده
است. - ترجیحات و الگوهایی که AI استنباط می‌کند. - منشأ، میزان اطمینان و
وضعیت تأیید داده باید قابل تشخیص باشد. - کاربر باید بتواند حافظه را
مشاهده، اصلاح و حذف کند. - داده استنباطی نباید بدون برچسب به‌عنوان حقیقت
قطعی ذخیره شود.

### داده محلی Android

-   Room برای ذخیره محلی و آفلاین در نظر گرفته شده است.
-   PostgreSQL مرجع داده سرور است.
-   قواعد تعارض، sync، مالکیت نسخه، حذف و retention هنوز باید طراحی
    شوند.

## ۸. Agent Run و اجرای عملیات

### Agent Run

هر درخواست کاربر یک اجرای مستقل با `run_id` ایجاد می‌کند. Run باید وضعیت
قابل بازیابی، رویدادهای ثبت‌شده، ارتباط با پیام و Tool Invocation، امکان
لغو و پشتیبانی از ادامه کارهای مجاز را داشته باشد.

APIهای مفهومی:

  --------------------------------------------------------------------------------
  متد               مسیر                                         کاربرد
  ----------------- -------------------------------------------- -----------------
  POST              `/api/v1/agent/runs`                         ایجاد Run

  GET               `/api/v1/agent/runs/{run_id}`                دریافت وضعیت

  GET               `/api/v1/agent/runs/{run_id}/events`         جریان SSE

  POST              `/api/v1/agent/runs/{run_id}/tool-results`   دریافت نتیجه
                                                                 ابزار Android

  POST              `/api/v1/agent/runs/{run_id}/cancel`         لغو Run
  --------------------------------------------------------------------------------

این مسیرها پیشنهادی‌اند؛ قرارداد نهایی request/response و احراز هویت هنوز
باید تکمیل شود.

### تصمیم‌های صریح کاربر درباره رفتار Agent

  ---------------------------------------------------------------------
  موضوع                              تصمیم تثبیت‌شده
  ---------------------------------- ----------------------------------
  ساخت تسک از پیام                   ابتدا پیشنهاد دهد و منتظر تأیید
                                     کاربر بماند (`approve`)

  زمان یادآوری                       ترکیبی؛ AI پیشنهاد دهد و کاربر
                                     بتواند تغییر دهد (`hybrid`)

  تأیید عملیات حساس                  ترکیبی؛ مجوز دائمی محدود برای
                                     ابزارهای منتخب و تأیید موردی برای
                                     سایر عملیات (`hybrid`)

  قطع اینترنت                        عملیات قابل ادامه در صف ذخیره شود
                                     و پس از اتصال مجدد ادامه یابد
                                     (`queue`)
  ---------------------------------------------------------------------

### سطوح Policy

1.  **Automatic:** عملیات کم‌ریسک و از قبل مجاز.
2.  **Needs Confirmation:** عملیات نیازمند تأیید.
3.  **Blocked:** عملیات غیرمجاز یا فاقد مجوز.

مجوز دائمی باید محدود، قابل مشاهده و قابل لغو باشد. تأیید باید به همان
invocation و همان ورودی دقیق متصل باشد؛ تغییر ورودی، تأیید قبلی را
بی‌اعتبار می‌کند.

### وضعیت‌های Tool Invocation

`pending`, `dispatched`, `awaiting_confirmation`, `running`,
`succeeded`, `failed`, `rejected`, `cancelled`, `timed_out`

هر ابزار باید نام یکتا، نسخه Schema، JSON Schema ورودی/خروجی، execution
target، risk level، confirmation policy، timeout، idempotency، مجوزها و
وضعیت فعال/غیرفعال داشته باشد.

Android پیش از اجرای ابزار محلی باید مجوز سیستم‌عامل، نسخه ابزار، Policy
و تأیید لازم را بررسی کند.

## ۹. SSE و رویدادهای زنده

SSE برای ارسال تدریجی پاسخ و رویدادهای Agent استفاده می‌شود.

رویدادهای پیشنهادی: - `run.started` - `agent.status` - `message.delta` -
`tool.proposed` - `tool.execution_requested` -
`tool.execution_completed` - `confirmation.required` - `run.completed` -
`run.failed` - `run.cancelled`

الزامات: - هر رویداد شناسه ترتیبی/cursor قابل بازیابی داشته باشد. -
reconnect با `Last-Event-ID` یا معادل آن پشتیبانی شود. - رویدادها
به‌اندازه کافی برای reconnect در Backend نگهداری شوند. - رویدادها فقط به
کاربر/دستگاه مجاز افشا شوند. - Android باید HTTP streaming، احراز هویت و
reconnect را مدیریت کند. - heartbeat، replay، retention رویدادها و
replay gap هنوز باید مشخص شوند.

## ۱۰. API و قراردادهای عمومی

APIها با پیشوند `/api/v1` طراحی می‌شوند.

  بخش              مسیر پایه پیشنهادی        مسئولیت
  ---------------- ------------------------- ---------------------
  Authentication   `/api/v1/auth`            ورود، نشست و توکن
  Devices          `/api/v1/devices`         ثبت و مدیریت دستگاه
  Agent            `/api/v1/agent`           اجرای Central Agent
  Conversations    `/api/v1/conversations`   تاریخچه مکالمه
  Planner          `/api/v1/tasks`           تسک و یادآوری
  Proposals        `/api/v1/proposals`       پیشنهاد برنامه‌ریزی
  Calendar         `/api/v1/calendar`        Google Calendar
  Scanner          `/api/v1/scanner`         گزارش اسکن
  Memory           `/api/v1/memory`          حافظه و ترجیحات
  Extensions       `/api/v1/extensions`      اتصال سرویس‌ها
  Storage          `/api/v1/storage`         فایل و quota

اصول: - هویت از access token/session معتبر استخراج شود. - `user_id`
کلاینت مبنای کنترل مالکیت نباشد. - همه endpointها کنترل دسترسی داشته
باشند. - عملیات قابل تکرار idempotent باشند. - error envelope یکسان،
pagination، محدودیت اندازه درخواست و rate limit تعریف شوند. - عملیات
طولانی run/job ID داشته باشند. - تاریخ‌ها با ISO 8601 و timezone/offset
مناسب منتقل شوند. - OpenAPI مرجع هماهنگی Android و Backend باشد.

## ۱۱. سازوکار Planner

Planner یک domain و مجموعه ابزارهای Central Agent است، نه Agent مستقل.

مسئولیت‌ها: - مدیریت Task و Reminder - استخراج رویداد از پیام - ساخت
Planning Proposal - دریافت تأیید کاربر - پیشنهاد زمان یادآوری و امکان
تغییر توسط کاربر - اتصال Google Calendar با OAuth رسمی - مدیریت محلی
آفلاین

جریان پیشنهادی: 1. پیام به Central Agent می‌رسد. 2. تاریخ، زمان، عنوان و
جزئیات استخراج می‌شوند. 3. در صورت ابهام، سیستم سؤال روشن‌کننده می‌پرسد یا
ابهام را مشخص می‌کند. 4. Planning Proposal ساخته می‌شود. 5. کاربر تأیید،
رد یا اصلاح می‌کند. 6. پس از تأیید، Task ایجاد/به‌روزرسانی می‌شود. 7. AI
زمان Reminder را پیشنهاد می‌دهد. 8. کاربر می‌تواند آن را بپذیرد یا تغییر
دهد. 9. داده با Android محلی sync می‌شود. 10. در صورت اتصال Google
Calendar، عملیات طبق مجوز و سیاست تأیید انجام می‌شود.

**آفلاین --- تصمیم کاربر:** مدیریت محلی تسک‌ها و یادآوری‌ها آفلاین کار
کند؛ AI و sync نیازمند اتصال هستند.

Google Calendar: - OAuth رسمی و حداقل scope لازم - حفاظت از token و عدم
ذخیره plaintext - مدیریت انقضا و لغو دسترسی - ثبت وضعیت sync و خطاها -
عملیات نوشتن طبق سیاست تأیید

**باز:** مرجع حقیقت هنگام تعارض Room، PostgreSQL و Google Calendar و
سیاست sync دوطرفه.

## ۱۲. سازوکار Scanner

Scanner ابزارهای محلی Android را در اختیار UI و Central Agent می‌گذارد.

حوزه‌ها: - اپلیکیشن‌های قابل مشاهده با رعایت Package Visibility - مجوزهای
قابل مشاهده - Usage Stats در صورت اعطای مجوز - فایل‌ها و پوشه‌های قابل
دسترس - فایل‌های حجیم، قدیمی و تکراری در محدوده دسترسی - فضای ذخیره‌سازی،
RAM و اطلاعات قابل دسترس دستگاه

جریان: 1. کاربر اسکن را فعال می‌کند. 2. اپ توضیح می‌دهد چه داده‌ای و چرا
لازم است. 3. مجوزها مرحله‌ای درخواست می‌شوند. 4. Android ابزارهای مجاز را
اجرا می‌کند. 5. نتیجه همراه محدودیت دسترسی و timestamp ثبت می‌شود. 6. در
صورت نیاز و با رعایت حریم خصوصی به Backend ارسال می‌شود. 7. گزارش ذخیره و
در صورت درخواست کاربر با AI تحلیل می‌شود. 8. پاک‌سازی یا تغییر حساس بدون
تأیید مناسب انجام نمی‌شود.

هر یافته باید منبع، زمان بررسی و محدودیت/سطح اطمینان داشته باشد.

## ۱۳. Extensions و توسعه‌پذیری

-   اتصال سرویس‌های بیرونی از Extensions مدیریت می‌شود.
-   هر Integration وضعیت اتصال، مجوزها و قابلیت‌های مجاز را اعلام می‌کند.
-   اگر Agent به سرویس متصل‌نشده نیاز داشته باشد، کاربر را به مسیر اتصال
    هدایت می‌کند.
-   Agent نباید وانمود کند اتصال برقرار است.
-   Messenger آینده از طریق Connector/Tool جدید اضافه می‌شود.

## ۱۴. احراز هویت، نشست و حریم خصوصی

-   OTP پیامکی در برنامه محصول پیش‌بینی شده است.
-   هدف نشست حدود یک ماه مطرح شده، اما سیاست access/refresh token،
    rotation، revoke و expiry هنوز باید طراحی شود.
-   مدل user/device/session از ابتدا قابل توسعه باشد.
-   analytics حداقلی باشد و محتوای خصوصی پیام‌ها بی‌دلیل ثبت نشود.
-   مجوز سرویس‌های بیرونی قابل مشاهده و لغو باشد.
-   retention و حذف برای هر نوع داده جداگانه تعریف شود.

## ۱۵. موارد باز

> این بخش فهرست اولیه و تاریخی موارد باز است. چهار تصمیم دیتابیس درباره پیام پس از تاریخ رویداد، تعارض Sync، Reminder و حافظه استنباطی بعداً نهایی شده‌اند؛ وضعیت قطعی و جزئیات اجرایی آن‌ها در بخش‌های ۳۳ تا ۴۵ آمده و بر هر عبارت قدیمی‌تر اولویت دارد.

### دیتابیس و داده

> این فهرست تاریخی است. تصمیم‌های چهارگانه و مدل منطقی تفصیلی در بخش‌های ۳۳ تا ۴۵ تکمیل شده‌اند. خروجی‌های اجرایی باقی‌مانده عبارت‌اند از DDL نهایی، ERD تصویری، Room schema و mapping، migration plan و تثبیت retention فنی مواردی که هنوز در بخش ۴۳ باز مانده‌اند.

-   retention پیام‌های بدون تاریخ و رویدادهای تکراری/لغوشده/تغییریافته
-   حذف حساب و cascade/anonymization در سطح اجرای نهایی
-   versioning و sync cursor در قرارداد API/Room

### AI و Agent

-   prompt/context و محدودیت token
-   مدل حافظه، confidence، provenance و تأیید استنباط‌ها
-   Tool Registry و انتشار نسخه ابزار
-   محدودیت tool call، عمق حلقه Agent و timeout کلی Run
-   رفتار در برابر پاسخ ناقص یا خطای Provider
-   cancellation و recovery وسط اجرای ابزار

### API و SSE

-   schema نهایی request/response
-   error envelope
-   authentication و refresh flow
-   SSE replay، heartbeat، retention و replay gap
-   idempotency contract
-   rate limit و pagination

### Planner

-   recurrence و timezone
-   تشخیص ابهام زمانی
-   الگوریتم پیشنهاد Reminder
-   قواعد تأیید و اصلاح Proposal
-   sync دوطرفه Google Calendar
-   notification و محدودیت Android

### Scanner

-   ابزارها و permissionهای دقیق
-   Package Visibility
-   SAF و محدوده دسترسی فایل
-   معیار فایل حجیم/قدیمی/تکراری
-   قالب گزارش و سطح اطمینان

### زیرساخت و عملیات

-   persistence و restore برای Redis
-   backup/restore برای MinIO
-   انتخاب نهایی DBaaS یا PostgreSQL app
-   queue durability، retry و dead-letter
-   monitoring، alerting، log retention و disaster recovery
-   محدودیت‌های واقعی پلن Darkube

### محصول و امنیت

-   ارائه‌دهنده SMS و سیاست OTP
-   سقف مصرف AI و کنترل هزینه
-   quota و retention فایل
-   مدیریت مجوز دائمی ابزارها
-   حذف و export داده کاربر

## ۱۶. ترتیب مراحل طراحی بعدی

1.  طراحی نهایی دیتابیس: ERD، جدول‌ها، روابط، constraints، indexها،
    migration و retention.
2.  طراحی Central Agent و AI: Conversation lifecycle، Agent Run state
    machine، Context، Memory، Provider Gateway و Tool Calling.
3.  قرارداد API: OpenAPI، schemaها، auth، SSE، idempotency و error
    model.
4.  معماری Backend: لایه‌ها، domain services، repositories، workers،
    transaction boundaries و observability.
5.  طراحی Planner: Task/Reminder/Proposal، approval، offline-first، sync
    و Calendar.
6.  طراحی Scanner: ابزارهای Android، permission flow و report schema.
7.  معماری Android: ماژول‌ها، Room، sync engine، SSE client، local tool
    executor و notification.
8.  DevOps و Production Readiness: image، Darkube، secrets، migration،
    backup/restore، monitoring و rollback.
9.  پس از تکمیل طراحی، تهیه دستورهای دقیق OpenCode و پیاده‌سازی مرحله‌ای
    همراه با تست و بازبینی.

## ۱۷. قواعد غیرقابل نقض

1.  Central Agent واحد است؛ ماژول‌ها Agent مستقل نمی‌سازند.
2.  Policy Engine مرجع مجوز اجراست، نه مدل AI.
3.  Backend به دستگاه دسترسی مستقیم ندارد.
4.  Android ابزارهای محلی را با مجوز و کنترل‌های خودش اجرا می‌کند.
5.  SQL، Shell یا کد دلخواه از مدل اجرا نمی‌شود.
6.  عملیات حساس نیازمند تأیید معتبر یا مجوز محدود است.
7.  پیام خام، داده استخراج‌شده، Task و Reminder چرخه عمر مستقل دارند.
8.  داده محلی و سرور با قرارداد sync مشخص مدیریت می‌شوند.
9.  API key و secret فقط در محیط امن سرور قرار می‌گیرند.
10. فایل کاربران در Object Storage و metadata در PostgreSQL نگهداری
    می‌شود.
11. کنترل مالکیت و مجوز در همه لایه‌های لازم اعمال می‌شود.
12. قابلیت جدید از مسیر Tool/Connector قابل اضافه‌شدن است.
13. OpenCode معماری را خودسرانه تغییر نمی‌دهد.
14. پروژه از صفر است و کدها/تاریخچه قدیمی مبنای کار نیستند.

## ۱۸. وضعیت فعلی

جهت‌گیری کلان محصول، Central Agent، مرزبندی Android/Backend، فناوری‌های
اصلی، مدل مفهومی داده، رفتار کلی Agent، SSE و سازوکار سطح بالای Planner
و Scanner مشخص شده‌اند.

طراحی تفصیلی دیتابیس، قرارداد نهایی API، ماشین حالت Agent، Tool
Registry، حافظه، همگام‌سازی آفلاین و جزئیات اجرایی ماژول‌ها هنوز کامل
نیستند.

**مرحله بعد مورد توافق:** تکمیل طراحی دیتابیس، سپس طراحی تفصیلی AI، API،
Backend و سازوکار هر ماژول؛ پس از آن آماده‌سازی دستورهای پیاده‌سازی برای
OpenCode.

------------------------------------------------------------------------

# بخش تکمیلی سند مرجع --- طراحی تفصیلی و مبنای اجرا

> این بخش به سند تصمیمات قبلی افزوده شده و همراه آن، نسخه یکپارچه معماری
> هم‌سفر را تشکیل می‌دهد. هرجا متن قبلی با تصمیم قطعی این بخش تعارض داشته
> باشد، تصمیم قطعی جدیدتر ملاک است. ساختارهای دیتابیس در این سند «طرح
> منطقی پیشنهادی برای تثبیت در مرحله طراحی DDL» هستند؛ هنوز migration
> اجرایی تولید نشده است.

## ۱۹. وضعیت تصمیم‌ها و مرجعیت سند

این سند مرجع واحد پروژه است و اسناد قبلی صرفاً منابع طراحی و تاریخچه
تصمیم‌اند. نسخه جاری سه وضعیت دارد:

-   **قطعی:** کاربر صریحاً انتخاب کرده یا اصل معماری بدون ابهام تثبیت شده
    است.
-   **مبنای طراحی:** پیشنهاد فنی مورد توافق برای ادامه طراحی؛ پیش از DDL
    و کدنویسی باید قرارداد جزئی آن نهایی شود.
-   **باز / نیازمند تصمیم:** اطلاعات کافی برای پیاده‌سازی قطعی وجود
    ندارد.

### ۱۹.۱ تصمیم‌های قطعی محصول و Agent

  -----------------------------------------------------------------------
  موضوع                               تصمیم قطعی
  ----------------------------------- -----------------------------------
  شروع پروژه                          شروع از صفر؛ کد، ZIP و Git history
                                      قدیمی مبنا نیستند و نباید بررسی یا
                                      بازیابی شوند.

  هسته هوش مصنوعی                     یک Central Agent در Backend؛
                                      Planner و Scanner عامل مستقل
                                      ندارند.

  مرز اجرا                            Backend تصمیم و درخواست ابزار را
                                      صادر می‌کند؛ Android ابزار محلی را
                                      با مجوز و کنترل سیستم‌عامل اجرا
                                      می‌کند.

  ساخت Task از پیام                   ابتدا Proposal؛ Task نهایی فقط پس
                                      از تأیید کاربر ساخته شود
                                      (`approve`).

  زمان Reminder                       AI زمان را پیشنهاد می‌دهد و کاربر
                                      می‌تواند بپذیرد یا تغییر دهد
                                      (`hybrid`).

  عملیات حساس                         مجوز دائمی محدود برای ابزارهای
                                      منتخب + تأیید موردی برای سایر
                                      عملیات (`hybrid`).

  قطع اینترنت                         عملیات قابل صف‌بندی ذخیره و پس از
                                      اتصال مجدد ادامه داده شوند
                                      (`queue`).

  Planner آفلاین                      مشاهده و مدیریت محلی Task و
                                      Reminder آفلاین فعال؛ AI و Sync
                                      نیازمند اینترنت‌اند.

  حافظه                               حافظه ترکیبی explicit و inferred با
                                      منبع، confidence و وضعیت تأیید و
                                      امکان مدیریت توسط کاربر.

  فضای هر کاربر                       دقیقاً ۵ GiB، یعنی ۵ × ۲³⁰ بایت؛ نه
                                      ۵ GB ده‌دهی.

  پیام مرتبط با رویداد                پیام منبع تا تاریخ رویداد نگهداری
                                      شود؛ سیاست پس از آن هنوز باز است.

  حداقل Android                       API 28 / Android 9 به بالا.

  OTP                                 در فاز پایانی؛ مدل هویت و نشست از
                                      ابتدا آماده توسعه باشد.
  -----------------------------------------------------------------------

## ۲۰. طراحی منطقی PostgreSQL و مدل داده

### ۲۰.۱ نقش PostgreSQL در سیستم

PostgreSQL پایگاه داده اصلی و مرجع حقیقت سمت سرور (System of Record)
است. اطلاعات ساختاریافته، وضعیت Agent، Taskها، حافظه، مجوزها، metadata
فایل‌ها، اتصال تقویم و رخدادهای عملیاتی در آن ذخیره می‌شوند. PostgreSQL
محل نگهداری بایت فایل‌های کاربر نیست؛ محتوای فایل در Object Storage قرار
می‌گیرد.

تقسیم مسئولیت ذخیره‌سازی:

  ------------------------------------------------------------------------
  زیرساخت                 مسئولیت                 چه چیزی در آن ذخیره
                                                  نمی‌شود
  ----------------------- ----------------------- ------------------------
  PostgreSQL              داده ساختاریافته،       فایل‌های
                          روابط، وضعیت‌ها،         چندمگابایتی/گیگابایتی،
                          metadata، مالکیت،       cache موقت، صف حجیم
                          تاریخچه لازم و تراکنش‌ها 

  Redis                   broker صف Celery، cache مرجع نهایی وضعیت Task،
                          کوتاه‌عمر، lockهای موقت  مجوز یا داده حیاتی بدون
                          با انقضا                persistence مطمئن

  Object Storage          بایت فایل‌ها و objectهای رابطه‌های relational و
                          کاربر                   منطق مالکیت مستقل از
                                                  Backend

  Room در Android         نسخه محلی داده‌های لازم  مرجع حقیقت نهایی
                          برای Planner و تجربه    چنددستگاهی یا secrets
                          آفلاین                  سرور
  ------------------------------------------------------------------------

### ۲۰.۲ قواعد عمومی schema

1.  نام جدول‌ها و ستون‌ها انگلیسی و `snake_case` باشد.
2.  شناسه اصلی جدول‌ها `UUID` باشد؛ UUIDv7 گزینه مطلوب برای ترتیب زمانی
    بهتر است، مشروط به پشتیبانی کتابخانه و سیاست تولید شناسه.
3.  زمان رویدادها `timestamptz` و در UTC ذخیره شود. timezone IANA کاربر
    مانند `Europe/Vienna` نیز در تنظیمات/رکورد مربوط نگهداری شود؛ offset
    به‌تنهایی برای محاسبه آینده کافی نیست.
4.  زمان‌های audit شامل `created_at` و `updated_at` باشند. حذف منطقی فقط
    در جاهایی استفاده شود که بازیابی یا sync لازم است؛ حذف منطقی نباید
    جایگزین retention واقعی و حذف داده شخصی شود.
5.  جدول‌های tenant-owned دارای `user_id` باشند. مالکیت از access token
    معتبر استخراج شود، نه از مقدار قابل اعتماد فرض‌شده در body.
6.  برای جلوگیری از cross-tenant reference، در موجودیت‌های حساس از unique
    مرکب `(id, user_id)` و foreign key مرکب `(resource_id, user_id)`
    استفاده شود.
7.  برای فیلدهای وضعیت، مقادیر محدود و مستند تعریف شود؛ ترجیحاً enum
    کنترل‌شده یا `CHECK` constraint. وضعیت‌های آزاد متنی ممنوع.
8.  `JSONB` فقط برای payload انعطاف‌پذیر و نسخه‌دار مثل snapshot schema یا
    جزئیات provider استفاده شود؛ ستون‌های پرتکرار جست‌وجوپذیر relational
    بمانند.
9.  زمان‌ها، مالکیت، status و کلیدهای خارجی ایندکس شوند؛ ایندکس بدون
    query واقعی و دلیل ساخته نشود.
10. همه تغییرات schema با Alembic migration؛ migrationها review و در
    release job کنترل‌شده اجرا شوند.
11. transactionهای چندمرحله‌ای مانند تأیید Proposal، ساخت Task و ثبت
    رخداد باید مرز تراکنش روشن داشته باشند.
12. داده‌های حساس مانند OAuth token با رمزنگاری برنامه‌ای در حالت سکون
    ذخیره شوند؛ رمزنگاری دیسک/DB به‌تنهایی جایگزین آن نیست.

### ۲۰.۳ جدول‌های هویت و دستگاه

#### `users`

-   `id UUID PK`
-   `phone_e164 VARCHAR(20) NULL UNIQUE` --- در زمان فعال شدن OTP تکمیل
    می‌شود.
-   `display_name VARCHAR(120) NULL`
-   `timezone VARCHAR(64) NOT NULL DEFAULT 'UTC'`
-   `locale VARCHAR(16) NULL`
-   `status VARCHAR(20) NOT NULL` --- `active`, `suspended`,
    `deletion_pending`, `deleted`.
-   `created_at`, `updated_at TIMESTAMPTZ NOT NULL`
-   `deleted_at TIMESTAMPTZ NULL`

#### `devices`

-   `id UUID PK`, `user_id UUID NOT NULL FK users`
-   `installation_id UUID NOT NULL` --- شناسه تصادفی نصب، نه شناسه
    سخت‌افزاری ردیابی‌پذیر.
-   `platform VARCHAR(20) NOT NULL` --- فعلاً `android`.
-   `app_version VARCHAR(40)`, `os_version VARCHAR(40)`,
    `device_label VARCHAR(120) NULL`
-   `last_seen_at TIMESTAMPTZ`, `created_at`, `updated_at`
-   `status VARCHAR(20)` --- `active`, `revoked`.
-   `UNIQUE(user_id, installation_id)`

#### `sessions`

-   `id UUID PK`, `user_id UUID FK`, `device_id UUID NULL FK`
-   `refresh_token_hash TEXT NOT NULL UNIQUE` --- خود refresh token خام
    ذخیره نشود.
-   `created_at`, `expires_at`, `last_used_at TIMESTAMPTZ`
-   `revoked_at TIMESTAMPTZ NULL`, `revoke_reason VARCHAR(80) NULL`
-   نشست هدف محصول حدود یک ماه است؛ access token باید کوتاه‌عمر و refresh
    قابل rotation و revoke باشد. اعداد دقیق پس از threat modeling نهایی
    می‌شوند.

### ۲۰.۴ مکالمه و اجرای Agent

#### `conversations`

-   `id UUID PK`, `user_id UUID FK`, `device_id UUID NULL FK`
-   `title VARCHAR(200) NULL`, `status VARCHAR(20) NOT NULL`
-   `created_at`, `updated_at`, `last_message_at TIMESTAMPTZ`
-   ایندکس `(user_id, last_message_at DESC)`.

#### `conversation_messages`

-   `id UUID PK`, `conversation_id UUID FK`, `user_id UUID FK`
-   `sequence_no BIGINT NOT NULL` --- ترتیب قطعی پیام در مکالمه.
-   `role VARCHAR(20) NOT NULL` --- `user`, `assistant`, `tool`,
    `system`؛ پیام system داخلی نباید به کلاینت افشا شود.
-   `content TEXT NULL` --- متن اصلی در صورت نیاز و با سیاست retention.
-   `content_type VARCHAR(30) NOT NULL` --- `text`, `mixed`,
    `structured`.
-   `structured_content JSONB NULL` --- payload ساختاریافته نسخه‌دار.
-   `source_type VARCHAR(30) NULL`, `source_reference_id UUID NULL` ---
    برای اتصال آینده به منبع خارجی؛ FK واقعی در صورت نیاز
    domain-specific.
-   `event_at TIMESTAMPTZ NULL` --- زمان رویدادی که از پیام استخراج شده،
    نه زمان دریافت پیام.
-   `retention_until TIMESTAMPTZ NULL`, `archived_at TIMESTAMPTZ NULL`,
    `deleted_at TIMESTAMPTZ NULL`
-   `created_at TIMESTAMPTZ NOT NULL`
-   `UNIQUE(conversation_id, sequence_no)` و ایندکس
    `(user_id, created_at)`.
-   پیام خام، استخراج معنایی، Task و Reminder چرخه عمر جدا دارند.
    پاک‌سازی پیام نباید Task/Reminder را حذف کند.

#### `agent_runs`

-   `id UUID PK`, `user_id UUID FK`, `conversation_id UUID FK`,
    `device_id UUID NULL FK`
-   `trigger_message_id UUID NULL FK conversation_messages`
-   `status VARCHAR(24) NOT NULL`: `queued`, `running`,
    `waiting_for_user`, `waiting_for_tool`, `completed`, `failed`,
    `cancelled`, `timed_out`.
-   `provider_name VARCHAR(40)`, `model_name VARCHAR(120) NULL`,
    `prompt_version VARCHAR(40) NULL`
-   `started_at`, `finished_at TIMESTAMPTZ NULL`
-   `error_code VARCHAR(80) NULL`, `safe_error_message TEXT NULL`
-   `input_tokens INTEGER NULL`, `output_tokens INTEGER NULL`,
    `attempt_count SMALLINT NOT NULL DEFAULT 0`
-   `created_at`, `updated_at`
-   ایندکس `(user_id, created_at DESC)` و `(status, created_at)`.

#### `agent_run_events`

-   `id UUID PK`, `run_id UUID FK`, `user_id UUID FK`
-   `sequence_no BIGINT NOT NULL`, `event_type VARCHAR(60) NOT NULL`
-   `payload JSONB NOT NULL` --- حداقل‌سازی داده و بدون secret.
-   `created_at TIMESTAMPTZ NOT NULL`
-   `UNIQUE(run_id, sequence_no)`؛ برای replay SSE از cursor ترتیبی
    استفاده شود.

### ۲۰.۵ Tool Registry، invocation و مجوز

تعریف ابزارها در کد Backend و در registry نسخه‌دار نگهداری می‌شود؛ مدل AI
اجازه ساخت یا تغییر تعریف ابزار در زمان اجرا ندارد. PostgreSQL تاریخچه
اجرا، نتیجه، تأیید و مجوزهای اعطا‌شده را نگه می‌دارد، نه منبع حقیقت تعریف
ابزارها.

#### قرارداد تعریف Tool در کد

هر Tool حداقل این مشخصات را دارد:

-   `name` یکتا و namespaced مانند `planner.propose_task` یا
    `scanner.list_visible_apps`.
-   `version` مستقل برای قرارداد ابزار.
-   `description` کوتاه و دقیق برای مدل.
-   `domain` و `execution_target`: `backend` یا `android`.
-   `input_schema` و `output_schema` با JSON Schema نسخه‌دار.
-   `risk_level`: `low`, `medium`, `high`, `critical`.
-   `confirmation_policy`: `never`, `always`, `policy_based`.
-   `required_permissions` و `required_extension` در صورت نیاز.
-   `timeout_seconds`, `idempotent`, `offline_policy`, `enabled`.
-   محدودیت اندازه ورودی/خروجی و طبقه‌بندی داده حساس.

#### گروه‌های ابزار

1.  ابزارهای عمومی Agent: جست‌وجوی حافظه، پرسیدن سؤال روشن‌کننده، تولید
    Proposal.
2.  ابزارهای Planner سمت Backend: ساخت/اصلاح Proposal، خواندن Taskها،
    commit کردن Task پس از تأیید معتبر، پیشنهاد Reminder.
3.  ابزارهای محلی Android: فهرست اپ‌های قابل مشاهده، Usage در صورت مجوز،
    فایل‌های قابل دسترسی، اطلاعات دستگاه و RAM.
4.  ابزارهای Integration: Google Calendar و در آینده Connectorهای دیگر.

#### چرخه اجرای امن

`Model proposal → Registry lookup → input schema validation → server-side identity/ownership → Policy Engine → Confirmation Manager → Dispatcher → target executor → output schema validation → persistence/audit → Agent response`.

مدل فقط پیشنهاد می‌دهد. Dispatcher فقط نام ابزار allowlist شده و schema
معتبر را می‌پذیرد. هیچ SQL، Shell، Python یا کد دلخواه تولیدشده توسط مدل
اجرا نمی‌شود.

#### `tool_invocations`

-   `id UUID PK`, `run_id UUID FK`, `user_id UUID FK`,
    `conversation_id UUID NULL FK`
-   `tool_name VARCHAR(160) NOT NULL`,
    `tool_version VARCHAR(40) NOT NULL`
-   `execution_target VARCHAR(16) NOT NULL` --- `backend` یا `android`.
-   `status VARCHAR(30) NOT NULL` --- `pending`, `dispatched`,
    `awaiting_confirmation`, `running`, `succeeded`, `failed`,
    `rejected`, `cancelled`, `timed_out`.
-   `risk_level VARCHAR(16) NOT NULL`
-   `input_payload JSONB NOT NULL`, `input_hash VARCHAR(128) NOT NULL`
-   `output_payload JSONB NULL`,
    `output_schema_version VARCHAR(40) NULL`
-   `idempotency_key VARCHAR(160) NULL`, `started_at`, `finished_at`,
    `created_at`, `updated_at`.
-   unique جزئی روی `(user_id, idempotency_key)` برای keyهای غیر NULL؛
    ایندکس `(run_id, created_at)` و `(user_id, status)`.

#### `tool_execution_attempts`

-   `id UUID PK`, `invocation_id UUID FK`,
    `attempt_no SMALLINT NOT NULL`
-   `executor_id VARCHAR(120) NULL`, `started_at`, `finished_at`
-   `outcome VARCHAR(24)`, `error_code VARCHAR(80) NULL`,
    `safe_error TEXT NULL`
-   `metadata JSONB NULL` --- بدون محتوای محرمانه.
-   `UNIQUE(invocation_id, attempt_no)`.

#### `pending_confirmations`

-   `id UUID PK`, `user_id UUID FK`, `invocation_id UUID FK UNIQUE`
-   `confirmation_token_hash TEXT NOT NULL UNIQUE`
-   `status VARCHAR(20) NOT NULL` --- `pending`, `approved`, `rejected`,
    `expired`, `cancelled`.
-   `requested_action_summary TEXT NOT NULL`
-   `bound_input_hash VARCHAR(128) NOT NULL` --- تأیید فقط برای همان
    ورودی دقیق معتبر است.
-   `expires_at`, `responded_at`, `created_at TIMESTAMPTZ`.
-   تغییر input بعد از تأیید، تأیید قبلی را باطل می‌کند.

#### `tool_grants`

-   `id UUID PK`, `user_id UUID FK`, `device_id UUID NULL FK`
-   `tool_name VARCHAR(160) NOT NULL`,
    `tool_version_scope VARCHAR(40) NULL`
-   `scope JSONB NOT NULL` --- محدوده منابع/پارامترهای مجاز، نه مجوز کلی
    و بی‌قید.
-   `granted_at`, `expires_at NULL`, `revoked_at NULL`,
    `last_used_at NULL`
-   `status VARCHAR(20) NOT NULL`.
-   مجوز دائمی باید قابل مشاهده، محدود، قابل انقضا و قابل لغو باشد. مجوز
    Android و مجوز Backend دو سطح جدا هستند و هیچ‌کدام جای دیگری را
    نمی‌گیرد.

### ۲۰.۶ حافظه مرکزی و ترجیحات

سه نوع داده نباید با هم اشتباه شوند:

-   **Conversation history:** متن و رخدادهای مکالمه با retention مشخص.
-   **Agent Memory:** اطلاعات خلاصه/ساختاریافته‌ای که برای پاسخ‌های بعدی
    مفید است.
-   **Operational data:** Task، Reminder، اتصال Calendar، مجوزها و state
    ابزارها؛ این‌ها حافظه زبانی نیستند.

#### `agent_memory_items`

-   `id UUID PK`, `user_id UUID FK`
-   `memory_type VARCHAR(30) NOT NULL` --- `fact`, `preference`, `goal`,
    `context`, `constraint`.
-   `content TEXT NOT NULL`, `structured_value JSONB NULL`
-   `source_type VARCHAR(30) NOT NULL` --- `explicit_user`,
    `conversation_inference`, `tool_result`, `user_correction`.
-   `source_reference_id UUID NULL` --- ارجاع به پیام/رخداد مبدأ، با
    کنترل دسترسی.
-   `confidence NUMERIC(4,3) NOT NULL CHECK (confidence BETWEEN 0 AND 1)`.
-   `confirmation_status VARCHAR(20) NOT NULL` --- `confirmed`,
    `unconfirmed`, `rejected`, `corrected`.
-   `sensitivity_level VARCHAR(16) NOT NULL` --- `normal`, `sensitive`,
    `restricted`.
-   `status VARCHAR(16) NOT NULL` --- `candidate`, `active`,
    `superseded`, `deleted`.
-   `valid_from`, `expires_at`, `created_at`, `updated_at`.
-   ایندکس `(user_id, status, memory_type)`؛ داده حساس نباید صرفاً به‌دلیل
    قابل استنتاج بودن ذخیره شود.

#### `preference_observations`

-   `id UUID PK`, `user_id UUID FK`, `memory_item_id UUID NULL FK`
-   `preference_key VARCHAR(120) NOT NULL`,
    `observed_value JSONB NOT NULL`
-   `source_message_id UUID NULL FK conversation_messages`
-   `confidence NUMERIC(4,3)`, `observed_at TIMESTAMPTZ`,
    `created_at TIMESTAMPTZ`.

#### `user_preferences`

-   `id UUID PK`, `user_id UUID FK`
-   `preference_key VARCHAR(120) NOT NULL`, `value JSONB NOT NULL`
-   `source VARCHAR(20) NOT NULL` --- `explicit`, `inferred`,
    `system_default`.
-   `confirmation_status VARCHAR(20) NOT NULL`
-   `updated_at`, `created_at`; `UNIQUE(user_id, preference_key)`.

سیاست پیشنهادی امن: استنباط کم‌ریسک می‌تواند به‌صورت candidate یا زمینه
کم‌اطمینان برای شخصی‌سازی نرم استفاده شود، اما نباید بدون تأیید به مجوز
عملیاتی، اقدام حساس یا تصمیم برگشت‌ناپذیر تبدیل شود. کاربر باید بتواند
مشاهده، اصلاح و حذف حافظه را انجام دهد.

### ۲۰.۷ Planner و Calendar

#### `planning_proposals`

-   `id UUID PK`, `user_id UUID FK`, `conversation_id UUID NULL FK`,
    `source_message_id UUID NULL FK`
-   `status VARCHAR(20) NOT NULL` --- `draft`, `awaiting_approval`,
    `approved`, `rejected`, `expired`, `superseded`.
-   `title VARCHAR(200) NULL`, `summary TEXT NULL`,
    `proposal_payload JSONB NOT NULL`
-   `created_by VARCHAR(20) NOT NULL` --- `agent`, `user`, `system`.
-   `expires_at`, `decided_at`, `created_at`, `updated_at`.
-   Proposal تا پیش از approval نباید Task نهایی ایجاد کند.

#### `planning_proposal_items`

-   `id UUID PK`, `proposal_id UUID FK`, `user_id UUID FK`
-   `item_type VARCHAR(20) NOT NULL` --- `task`, `reminder`,
    `calendar_event`.
-   `payload JSONB NOT NULL`, `position SMALLINT NOT NULL`
-   `created_task_id UUID NULL FK tasks` پس از commit؛ `created_at`.
-   اعتبارسنجی مالکیت و ارتباط با proposal در transaction انجام شود.

#### `tasks`

-   `id UUID PK`, `user_id UUID FK`,
    `source_proposal_id UUID NULL FK planning_proposals`
-   `title VARCHAR(240) NOT NULL`, `description TEXT NULL`
-   `status VARCHAR(20) NOT NULL` --- `todo`, `in_progress`,
    `completed`, `cancelled`, `archived`.
-   `priority SMALLINT NOT NULL DEFAULT 3 CHECK (priority BETWEEN 1 AND 5)`
-   `due_at TIMESTAMPTZ NULL`, `timezone VARCHAR(64) NOT NULL`
-   `estimated_duration_minutes INTEGER NULL CHECK (> 0)`
-   `completed_at TIMESTAMPTZ NULL`,
    `version INTEGER NOT NULL DEFAULT 1`
-   `created_at`, `updated_at`, `deleted_at NULL`.
-   ایندکس `(user_id, status, due_at)` و `(user_id, updated_at)`.

#### `task_reminders`

-   `id UUID PK`, `user_id UUID FK`, `task_id UUID FK`
-   `remind_at TIMESTAMPTZ NOT NULL`, `timezone VARCHAR(64) NOT NULL`
-   `status VARCHAR(20) NOT NULL` --- `proposed`, `scheduled`, `fired`,
    `snoozed`, `dismissed`, `cancelled`.
-   `proposed_by VARCHAR(20) NOT NULL` --- `agent`, `user`, `system`.
-   `user_approved_at TIMESTAMPTZ NULL`,
    `snoozed_until TIMESTAMPTZ NULL`
-   `delivery_channel VARCHAR(20) NOT NULL` --- در نسخه اول
    `android_local` و در صورت نیاز `push`.
-   `created_at`, `updated_at`.
-   زمان پیشنهادی AI تا پذیرش/اصلاح کاربر در وضعیت `proposed` باقی
    بماند؛ زمان‌بندی دقیق notification تابع محدودیت Android/WorkManager
    است و اجرای دقیق در ساعت تضمین مطلق ندارد.

#### `calendar_connections`

-   `id UUID PK`, `user_id UUID FK`
-   `provider VARCHAR(30) NOT NULL` --- فعلاً `google`.
-   `provider_account_id VARCHAR(200) NULL`,
    `calendar_id VARCHAR(200) NULL`
-   `access_token_encrypted BYTEA NULL`,
    `refresh_token_encrypted BYTEA NULL`
-   `token_expires_at TIMESTAMPTZ NULL`, `scopes TEXT[] NOT NULL`
-   `status VARCHAR(20) NOT NULL` --- `connected`, `expired`, `revoked`,
    `disconnected`, `error`.
-   `created_at`, `updated_at`, `last_sync_at`.
-   tokenها فقط Backend، رمزگذاری‌شده و هرگز به Android یا log برنگردند.

#### `calendar_sync_records`

-   `id UUID PK`, `user_id UUID FK`, `connection_id UUID FK`
-   `entity_type VARCHAR(30) NOT NULL`, `local_entity_id UUID NOT NULL`
-   `remote_event_id VARCHAR(240) NULL`,
    `sync_direction VARCHAR(16) NOT NULL`
-   `status VARCHAR(20) NOT NULL`, `etag VARCHAR(240) NULL`,
    `sync_token TEXT NULL`
-   `last_synced_at`, `created_at`, `updated_at`.
-   یکتایی بر اساس connection و remote ID در صورت وجود؛ retry باید
    idempotent باشد.

### ۲۰.۸ Scanner

#### `scanner_reports`

-   `id UUID PK`, `user_id UUID FK`, `device_id UUID FK`
-   `scan_type VARCHAR(30) NOT NULL`, `status VARCHAR(20) NOT NULL`
-   `started_at`, `completed_at`, `submitted_at TIMESTAMPTZ NULL`
-   `device_snapshot JSONB NOT NULL` --- فقط داده‌های مجاز و حداقلی.
-   `coverage JSONB NOT NULL` --- مجوزهای اعطا‌شده، بخش‌های بررسی‌شده و
    بخش‌های خارج از دسترس.
-   `created_at`.

#### `scanner_findings`

-   `id UUID PK`, `report_id UUID FK`, `user_id UUID FK`
-   `category VARCHAR(40) NOT NULL`, `severity VARCHAR(16) NOT NULL`
-   `title VARCHAR(200) NOT NULL`, `description TEXT NOT NULL`
-   `evidence JSONB NOT NULL`, `confidence NUMERIC(4,3) NULL`
-   `source_api VARCHAR(120) NULL`, `observed_at TIMESTAMPTZ NOT NULL`
-   `status VARCHAR(20) NOT NULL` --- `open`, `dismissed`, `resolved`,
    `unknown`.
-   نبود دسترسی باید در coverage به‌عنوان `not_scanned` یا `unknown` ثبت
    شود، نه نتیجه سالم.

### ۲۰.۹ Object Storage و سهمیه

#### `storage_quotas`

-   `user_id UUID PK FK users`
-   `quota_bytes BIGINT NOT NULL DEFAULT 5368709120`
-   `used_bytes BIGINT NOT NULL DEFAULT 0 CHECK (used_bytes >= 0)`
-   `reserved_bytes BIGINT NOT NULL DEFAULT 0 CHECK (reserved_bytes >= 0)`
-   `updated_at TIMESTAMPTZ NOT NULL`.
-   invariant: `used_bytes + reserved_bytes <= quota_bytes`.

#### `storage_objects`

-   `id UUID PK`, `user_id UUID FK`
-   `object_key TEXT NOT NULL UNIQUE`, `original_filename TEXT NULL`
-   `content_type VARCHAR(160) NULL`,
    `size_bytes BIGINT NOT NULL CHECK (size_bytes >= 0)`
-   `checksum_sha256 CHAR(64) NULL`, `status VARCHAR(20) NOT NULL`
-   `created_at`, `uploaded_at`, `deleted_at NULL`.
-   object key باید opaque باشد و اطلاعات شخصی/شماره تلفن در آن قرار
    نگیرد.

#### `storage_reservations`

-   `id UUID PK`, `user_id UUID FK`,
    `object_id UUID NULL FK storage_objects`
-   `reserved_bytes BIGINT NOT NULL CHECK (reserved_bytes > 0)`
-   `status VARCHAR(20) NOT NULL` --- `pending`, `committed`,
    `released`, `expired`.
-   `expires_at`, `created_at`, `updated_at`.

فرایند upload:

1.  در یک transaction ردیف quota قفل/به‌صورت شرطی update شود و ظرفیت رزرو
    شود.
2.  upload به object storage با object key غیرقابل حدس و دسترسی private
    انجام شود.
3.  Backend اندازه واقعی و checksum را از object storage بررسی کند.
4.  در transaction دوم reservation به used تبدیل و object metadata فعال
    شود.
5.  شکست/انقضای upload موجب release رزرو و پاک‌سازی object ناقص شود.
6.  periodic reconciliation، اختلاف DB و object storage را شناسایی کند.

### ۲۰.۱۰ Analytics، Audit و Idempotency

#### `usage_events`

-   `id UUID PK`, `user_id UUID NULL FK`, `device_id UUID NULL FK`
-   `event_name VARCHAR(100) NOT NULL`,
    `occurred_at TIMESTAMPTZ NOT NULL`
-   `properties JSONB NOT NULL DEFAULT '{}'`, `created_at`.
-   محتوای مکالمه و متن خصوصی در properties ثبت نشود. retention و
    aggregation مشخص باشد.

#### `audit_events`

-   `id UUID PK`, `user_id UUID NULL FK`,
    `actor_type VARCHAR(20) NOT NULL`
-   `action VARCHAR(100) NOT NULL`,
    `resource_type VARCHAR(80) NOT NULL`, `resource_id UUID NULL`
-   `outcome VARCHAR(20) NOT NULL`, `correlation_id UUID NULL`
-   `metadata JSONB NOT NULL DEFAULT '{}'`,
    `created_at TIMESTAMPTZ NOT NULL`.
-   audit باید کمینه و tamper-resistant تا حد امکان باشد؛ از ثبت secret
    یا payload کامل sensitive خودداری شود.

#### `idempotency_records`

-   `id UUID PK`, `user_id UUID FK`,
    `idempotency_key VARCHAR(160) NOT NULL`
-   `operation VARCHAR(100) NOT NULL`,
    `request_hash VARCHAR(128) NOT NULL`
-   `response_status SMALLINT NULL`, `response_reference JSONB NULL`
-   `expires_at`, `created_at`;
    `UNIQUE(user_id, operation, idempotency_key)`.
-   استفاده برای endpointهای mutation و jobهای قابل retry؛ key یکسان با
    body متفاوت باید conflict ایجاد کند.

### ۲۰.۱۱ روابط اصلی ERD به زبان ساده

-   هر `user` چند `device`, `session`, `conversation`, `task`,
    `memory_item`, `tool_grant` و `storage_object` دارد.
-   هر `conversation` چند `conversation_message` و چند `agent_run` دارد.
-   هر `agent_run` چند `agent_run_event` و `tool_invocation` دارد.
-   هر `tool_invocation` می‌تواند چند `tool_execution_attempt` و حداکثر
    یک `pending_confirmation` فعال/ثبت‌شده داشته باشد.
-   هر `planning_proposal` چند `planning_proposal_item` دارد؛ پس از
    approval هر item می‌تواند به Task/Reminder/Calendar event واقعی تبدیل
    شود.
-   هر `task` چند `task_reminder` دارد.
-   هر `calendar_connection` چند `calendar_sync_record` دارد.
-   هر `scanner_report` چند `scanner_finding` دارد.
-   هر user یک `storage_quota` و چند reservation/object دارد.

### ۲۰.۱۲ ایندکس‌ها و قیود مهم

-   تمام FKها index مناسب داشته باشند، مخصوصاً ستون‌های `user_id`.
-   `conversation_messages`: unique `(conversation_id, sequence_no)`.
-   `agent_run_events`: unique `(run_id, sequence_no)`.
-   `tool_execution_attempts`: unique `(invocation_id, attempt_no)`.
-   `user_preferences`: unique `(user_id, preference_key)`.
-   `storage_objects.object_key`: unique.
-   `storage_quotas`: checkهای non-negative و invariant quota در
    transaction/service.
-   برای صفحاتی که بر اساس کاربر و زمان فیلتر می‌شوند composite index
    `(user_id, created_at DESC)` یا معادل متناسب با query.
-   برای رکوردهای soft-delete، partial index فقط در صورت نیاز query.
-   از unique constraintهای سراسری روی مقدارهای tenant-specific پرهیز؛
    scope کاربر را در unique بگنجانید.

### ۲۰.۱۳ Retention و حذف داده

Retention باید per-entity تعریف شود، نه یک سیاست واحد برای همه چیز:

-   پیام خام: حداقل تا تاریخ رویداد مرتبط؛ بعد از آن حذف/بایگانی هنوز
    نیازمند تصمیم کاربر است.
-   extracted facts و Memory: قابل مدیریت و حذف مستقل؛ source reference
    نباید داده حذف‌شده را دوباره افشا کند.
-   Task/Reminder: مستقل از پیام منبع باقی بمانند تا کاربر
    حذف/تکمیل/آرشیو کند.
-   Agent events و tool attempts: نگهداری حداقلی برای عیب‌یابی و audit با
    دوره مشخص.
-   فایل: حذف object و metadata هماهنگ؛ حذف object باید
    retry/reconciliation داشته باشد.
-   حذف حساب: ابتدا توقف دسترسی و revoke اتصال‌ها، سپس حذف/ناشناس‌سازی
    داده‌ها طبق سیاست حقوقی و فنی؛ cascade کورکورانه ممنوع.

## ۲۱. رفتار PostgreSQL در عملیات و Production

### ۲۱.۱ تراکنش و concurrency

-   از transaction برای عملیات چندجدولی و invariantها استفاده شود.
-   quota reservation با `SELECT ... FOR UPDATE` یا update شرطی اتمیک
    انجام شود.
-   ایجاد Task پس از approval باید idempotent باشد تا دوبار کلیک یا
    retry Task تکراری نسازد.
-   برای ویرایش هم‌زمان Task از `version` optimistic locking استفاده شود؛
    conflict به‌صورت قابل حل به کلاینت گزارش شود.
-   transaction طولانی هنگام تماس با Arvan، Google یا Object Storage باز
    نگه داشته نشود. ابتدا state پایدار ثبت، تماس خارجی خارج transaction،
    سپس نتیجه در transaction جدا commit شود.
-   در صورت نیاز به اطمینان از ارسال job بعد از commit داده، الگوی
    Transactional Outbox بررسی و در صورت انتخاب، جدول `outbox_events`
    اضافه شود؛ ارسال مستقیم job قبل از commit ممنوع.

### ۲۱.۲ اتصال و Pool

-   از SQLAlchemy 2.x و session کوتاه‌عمر در هر request/job استفاده شود.
-   pool size و max overflow متناسب با تعداد replica و سقف connection
    دیتابیس تنظیم شود؛ حاصل ضرب همه replicaها نباید از سقف DB عبور کند.
-   connection timeout و statement timeout تعریف شود.
-   connection leak با context manager و تست بررسی شود.
-   DB role اپلیکیشن حداقل دسترسی لازم را داشته باشد؛ migration role از
    runtime role جدا باشد.

### ۲۱.۳ پشتیبان‌گیری و بازیابی

-   انتخاب ترجیحی PostgreSQL DBaaS هم‌روش با PITR و backup مدیریت‌شده است؛
    انتخاب نهایی بعد از بررسی پلن واقعی Darkube.
-   RPO و RTO هدف باید قبل از production تعیین شوند.
-   backup موفق بدون تست restore کافی نیست؛ restore دوره‌ای در محیط
    جداگانه انجام و ثبت شود.
-   migrationها باید با backup و rollback plan release هماهنگ باشند.
-   اگر PostgreSQL به‌صورت اپ داخل Darkube اجرا شود، مسئولیت volume،
    backup، PITR/روش جایگزین، مانیتورینگ و restore بر عهده پروژه خواهد
    بود.

### ۲۱.۴ Partitioning و مقیاس

-   در شروع، PostgreSQL واحد و schema منطقی ماژولار کافی است؛
    microservice یا sharding زودهنگام ممنوع.
-   partitioning برای eventهای حجیم فقط پس از اندازه‌گیری حجم و الگوی
    query بررسی شود.
-   connection pooling، index tuning و archive/retention پیش از sharding
    بررسی شوند.

## ۲۲. Central Agent --- چرخه Run و Context

### ۲۲.۱ Agent Run lifecycle

چرخه پیشنهادی:

`received → context_loading → model_planning → tool_validation → policy_check → awaiting_confirmation / tool_dispatch → awaiting_device_result → model_followup → completed`.

مسیرهای خروجی: `failed`, `cancelled`, `timed_out`, `waiting_for_user`.
وضعیت ذخیره‌شده باید با رخدادهای SSE و invocationها سازگار باشد.

### ۲۲.۲ محدودیت‌های اجرایی

-   حداکثر تعداد tool call در هر Run، حداکثر عمق حلقه و timeout کلی Run
    باید config قابل کنترل داشته باشند.
-   timeout هر ابزار مستقل و محدود باشد.
-   لغو Run باید invocationهای قابل لغو را متوقف یا به وضعیت امن منتقل
    کند.
-   retry مدل یا ابزار باید از retry اثر جانبی جدا باشد.
-   نتیجه ناقص/نامعتبر مدل نباید به Tool Dispatcher برسد.
-   خطاهای Provider به خطای داخلی امن map شوند؛ stack trace و credential
    به کلاینت ارسال نشود.
-   context شامل تمام history یا تمام memory نشود؛ فقط پیام‌های مرتبط،
    خلاصه مکالمه، memory مرتبط و وضعیت ابزار/اتصال مورد نیاز تزریق شود.

### ۲۲.۳ Context assembly

ترتیب پیشنهادی:

1.  System policy و نسخه prompt.
2.  هویت و timezone کاربر از نشست معتبر.
3.  خلاصه کوتاه مکالمه و آخرین پیام‌های مرتبط.
4.  Memory مرتبط با confidence و provenance.
5.  وضعیت اتصال Extensions و مجوزهای ابزار.
6.  Tool definitions مجاز برای این درخواست.
7.  داده domain لازم که از سرویس‌ها خوانده شده است.

داده کاربر، فایل، پیام خارجی و خروجی ابزار untrusted input محسوب می‌شود؛
دستورهای درون آن‌ها نباید policy سیستم را تغییر دهند.

## ۲۳. ارتباط Planner با Central Agent

### ۲۳.۱ تقسیم مسئولیت

-   Central Agent: فهم زبان طبیعی، استخراج intent و زمان، تشخیص ابهام،
    بازیابی حافظه مرتبط، انتخاب Tool، درخواست تأیید و توضیح نتیجه.
-   Planner Domain: اعتبارسنجی داده Task/Reminder، ساخت Proposal، ثبت
    وضعیت، اجرای قواعد زمانی، persistence و sync.
-   Android Planner: نمایش داده، مدیریت آفلاین Room، اجرای
    notificationهای محلی و ارسال mutation/sync.
-   Google Calendar adapter: OAuth و عملیات Calendar با حداقل scope و
    تأیید لازم.

### ۲۳.۲ جریان نمونه

برای پیام «سه‌شنبه ساعت ۱۰ بریم باشگاه»:

1.  پیام در conversation ذخیره می‌شود.
2.  Central Agent intent رویداد و عبارت زمانی را استخراج می‌کند.
3.  timezone کاربر و تاریخ مرجع محاسبه می‌شود؛ اگر سه‌شنبه مبهم باشد یا
    سال/تاریخ روشن نباشد، سؤال لازم پرسیده می‌شود.
4.  Planner یک Proposal می‌سازد؛ Task واقعی هنوز ایجاد نمی‌شود.
5.  کاربر Proposal را تأیید، رد یا اصلاح می‌کند.
6.  پس از تأیید، در transaction Task و رابطه proposal ثبت می‌شود.
7.  AI زمان Reminder را پیشنهاد می‌دهد؛ کاربر می‌تواند تغییر دهد.
8.  Reminder پس از پذیرش به وضعیت scheduled می‌رود و به Android sync
    می‌شود.
9.  اگر Google Calendar متصل باشد، رویداد فقط طبق scope و confirmation
    policy ایجاد/به‌روزرسانی می‌شود.
10. پیام منبع طبق retention تا تاریخ رویداد باقی می‌ماند؛ Task و Reminder
    مستقل‌اند.

### ۲۳.۳ زمان و تکرار

-   تمام زمان‌های absolute با UTC و timezone IANA نگهداری شوند.
-   عبارات نسبی با زمان دریافت پیام و timezone کاربر تفسیر شوند.
-   زمان مبهم نباید بی‌صدا به زمان دلخواه تبدیل شود.
-   recurrence به مدل مستقل و مشخص نیاز دارد؛ در نسخه اول تا زمان تکمیل
    قرارداد recurrence، از ذخیره رشته آزاد بدون schema پرهیز شود.
-   DST و تغییر timezone باید تست شوند.

## ۲۴. آفلاین و همگام‌سازی Room با PostgreSQL

### ۲۴.۱ اصل معماری

PostgreSQL مرجع حقیقت سرور و Room مرجع محلی تجربه آفلاین همان دستگاه
است. هنگام قطع اینترنت، کاربر بتواند Task و Reminderهای محلی را ببیند و
تغییرات مجاز را ثبت کند؛ AI و عملیات سروری در صف انتظار می‌مانند.

### ۲۴.۲ جدول‌های محلی پیشنهادی

-   `local_tasks`: فیلدهای اصلی Task + `server_id NULL`,
    `local_id UUID`, `sync_status`, `version`, `updated_at`.
-   `local_reminders`: فیلدهای Reminder + `server_id NULL`,
    `sync_status`, `local_id`.
-   `pending_mutations`: `id`, `entity_type`, `entity_local_id`,
    `operation`, `payload`, `idempotency_key`, `created_at`,
    `attempt_count`, `last_error`.
-   `sync_cursors`: `scope`, `cursor`, `last_success_at`.
-   `local_agent_queue`: فقط درخواست‌های قابل صف‌بندی و فاقد عملیات خطرناک
    خودکار؛ state و idempotency key.

### ۲۴.۳ قرارداد Sync

-   هر mutation دارای UUID/idempotency key باشد.
-   server entity ID و local ID برای mapping نگهداری شوند.
-   response سرور شامل `server_version` و `updated_at` باشد.
-   pagination/cursor برای pull تغییرات.
-   retry با backoff و بدون تکرار اثر جانبی.
-   conflict به‌صورت صریح گزارش شود؛ آخرین timestamp به‌تنهایی برای همه
    فیلدها کافی نیست.
-   تصمیم conflict policy نهایی هنوز باز است. پیشنهاد اولیه: فیلدهای
    مختلف/قابل merge را ادغام؛ حذف و status transition حساس را conflict
    بساز؛ هرگز تأیید کاربر را با داده stale دور نزن.
-   کارهای وابسته به AI در حالت آفلاین به‌عنوان queued/pending نشان داده
    شوند، نه اینکه وانمود شود AI اجرا شده است.

## ۲۵. قرارداد API و SSE

### ۲۵.۱ اصول API

-   REST API با `/api/v1`، schemaهای Pydantic و OpenAPI.
-   مدل ORM مستقیماً به‌عنوان DTO عمومی برنگردد.
-   خطاها envelope یکنواخت شامل `code`, `message`, `request_id`,
    `details` امن داشته باشند.
-   کنترل ownership در Service/Repository و authorization dependency.
-   pagination cursor-based برای داده‌های رو به رشد.
-   idempotency برای mutationهای اثرگذار.
-   rate limit و payload size limit.

### ۲۵.۲ مسیرهای منطقی

-   `/api/v1/auth/*`, `/devices/*`, `/agent/runs/*`, `/conversations/*`
-   `/api/v1/confirmations/*`, `/tasks/*`, `/proposals/*`, `/memory/*`
-   `/api/v1/calendar/*`, `/scanner/reports/*`, `/extensions/*`
-   `/api/v1/storage/*`, `/usage/*`.

مسیر دقیق و schema نهایی OpenAPI باید پیش از اتصال کامل Android تثبیت
شود.

### ۲۵.۳ SSE

رویدادها حداقل شامل `run.started`, `agent.status`, `message.delta`,
`tool.proposed`, `confirmation.required`, `tool.execution_requested`,
`tool.execution_completed`, `run.completed`, `run.failed`,
`run.cancelled` باشند.

هر event دارای `event_id`, `run_id`, `sequence`, `type`, `created_at`,
`data` است. replay با `Last-Event-ID` یا cursor معادل، heartbeat،
reconnect و رفتار replay gap باید تعریف شود. رویدادها فقط به owner مجاز
همان Run قابل مشاهده‌اند. SSE جایگزین ذخیره durable state نیست.

## ۲۶. ساختار نهایی کد و مسئولیت ماژول‌ها

### ۲۶.۱ Backend --- Modular Monolith

Backend به‌صورت Modular Monolith ساخته می‌شود؛ نه microserviceهای متعدد.
API و Worker از یک کدبیس و image مشترک با command و scale مستقل اجرا
می‌شوند.

``` text
backend/
  app/
    main.py
    api/v1/{router.py, deps.py, endpoints/}
    core/{config.py, logging.py, security.py, errors.py, telemetry.py}
    agent/
      orchestrator.py
      conversation_manager.py
      context_builder.py
      prompt_manager.py
      tool_registry.py
      tool_dispatcher.py
      policy_engine.py
      confirmation_service.py
      run_state.py
    providers/
      base.py
      arvan/{client.py, schemas.py, streaming.py, errors.py}
    domains/
      identity/
      planner/
      memory/
      calendar/
      scanner/
      storage/
      analytics/
    db/{base.py, session.py, models/, repositories/}
    workers/{celery_app.py, routes.py, tasks/}
  migrations/versions/
  tests/{unit/, integration/, contract/}
  Dockerfile
  pyproject.toml
  alembic.ini
  .env.example
```

قواعد وابستگی: API → domain service → repository؛ Agent از Tool contract
و domain service استفاده می‌کند؛ Provider فقط از طریق interface فراخوانی
می‌شود؛ domain نباید به FastAPI وابسته باشد؛ هیچ route یا Composable محل
انباشتن منطق دامنه نیست.

### ۲۶.۲ Android --- Kotlin Modular App

``` text
android/
  app/
  core/{common, model, domain, designsystem, navigation, network,
        database, datasync, agent, security, permissions}
  feature/{onboarding, chat, planner, scanner, settings, extensions}
  integration/google-calendar/
  platform/{usage-stats, storage-access, package-inspection, device-info}
```

-   Kotlin، Jetpack Compose، Material 3، Coroutines/Flow و Room.
-   DataStore برای تنظیمات غیررابطه‌ای؛ Keystore برای secrets محلی در
    صورت نیاز.
-   WorkManager برای کارهای deferrable؛ اجرای دقیق در ساعت تضمین نمی‌شود.
-   یک HTTP client و یک DI framework انتخاب شود؛ از چند کتابخانه هم‌پوشان
    اجتناب شود.
-   هر ابزار محلی دارای executor، schema version، permission declaration
    و result type باشد.
-   Android پیش از اجرای tool درخواست‌شده، وجود executor، سازگاری نسخه،
    permission OS، user consent و confirmation را بررسی کند.

### ۲۶.۳ قواعد اندازه و کیفیت فایل

حدود ۱۵۰ تا ۲۵۰ خط در هر فایل صرفاً guideline است. فایل بر اساس مسئولیت
تفکیک شود؛ نه برای رسیدن به عدد. فایل خالی، placeholder بی‌مصرف،
abstraction زودهنگام و کپی منطق ممنوع.

## ۲۷. زیرساخت Darkube و Production topology

Topology هدف:

``` text
Android App
    | HTTPS / SSE
    v
Darkube API App  -----> PostgreSQL DBaaS (preferred)
    |                         |
    |                         +-- PITR / backups / restore tests
    +---- Redis service <---- Worker App (same image, separate command)
    |
    +---- S3 API ---- MinIO / S3-compatible Object Storage
    |
    +---- Arvan Cloud AIaaS (outbound HTTPS)
```

-   API و Worker دو اپ مستقل از یک image مشترک.
-   PostgreSQL DBaaS ترجیح دارد؛ قابلیت‌های واقعی پلن و دسترسی شبکه بررسی
    شود.
-   Redis جدا؛ persistence، backup، restore، eviction، authentication و
    رفتار reschedule باید تست شود.
-   MinIO جدا فقط در صورت volume پایدار، TLS/private network، backup،
    restore و پایش دیسک پذیرفته شود.
-   Object bucketها private؛ دسترسی با signed URL کوتاه‌عمر و مجوز
    Backend.
-   secrets در environment/secretهای Darkube؛ نه در Android، Git یا
    image.
-   migration یک release job کنترل‌شده و فقط یک بار در هر deploy.
-   health/live و health/ready جدا باشند.
-   قبل از Production، RPO/RTO، backup restore، alerting، log retention
    و rollback runbook تعریف شود.

اطلاعات قابلیت‌های Darkube از توضیحات ارائه‌شده توسط کاربر آمده است؛ هیچ
قابلیت پلن یا تنظیم عملیاتی بدون مشاهده پنل/آزمون واقعی قطعی فرض نمی‌شود.

## ۲۸. Arvan Cloud AIaaS --- قرارداد Provider

-   Base URL الگو:
    `https://arvancloudai.ir/gateway/models/<MODEL_SLUG>/v1`.
-   Endpoint: `POST {AI_BASE_URL}/chat/completions`.
-   Header: `Authorization: Bearer {AI_API_KEY}` و
    `Content-Type: application/json`.
-   payload OpenAI-style؛ `model`, `messages`, `temperature`,
    `max_tokens`, `stream`.
-   SSE با `data: ...` و خاتمه `data: [DONE]`.
-   timeout حداقل ۶۰ ثانیه؛ retry محدود با exponential backoff و jitter؛
    429 با `Retry-After`؛ 401 پایدار بدون retry کور.
-   Provider-neutral interface و mock provider پیش از اتصال واقعی.
-   قابلیت tool calling بومی Arvan باید در عمل بررسی شود؛ در غیر این
    صورت structured-output loop کنترل‌شده پیاده شود.
-   نام مدل و `MODEL_SLUG` واقعی هنوز باید از پنل/مدارک ارائه‌دهنده
    دریافت شود.

Environment names:

``` env
AI_BASE_URL=
AI_API_KEY=
AI_MODEL=
AI_REQUEST_TIMEOUT_SECONDS=60
AI_MAX_RETRIES=3
```

## ۲۹. تست، امنیت و Definition of Done

هر قابلیت فقط وقتی Done است که:

1.  domain contract و schema مستند داشته باشد.
2.  authorization و ownership را در مسیر واقعی enforce کند.
3.  حالت loading/empty/success/error و permission denied را پوشش دهد.
4.  داده و sync/retention آن تعریف شده باشد.
5.  تست unit و integration/contract متناسب داشته باشد.
6.  log و telemetry داده حساس را افشا نکند.
7.  عملیات حساس policy و confirmation را رعایت کند.
8.  migration و rollback/recovery آن قابل توضیح باشد.

تست‌های الزامی:

-   PostgreSQL integration، migration upgrade، tenant isolation و
    constraint tests.
-   Agent policy, schema validation, tool dispatch, confirmation
    replay/expiry.
-   Provider mock، timeout، 401/429/5xx، SSE disconnect و `[DONE]`.
-   Queue retry، idempotency، duplicate delivery و failed-job recovery.
-   quota concurrency، reservation expiration، upload checksum و
    restore.
-   Planner timezone/DST، approval، reminder edit و offline sync
    conflict.
-   Android permission denied/revoked، API 28+، SAF و Package
    Visibility.
-   Backup/restore واقعی و سنجش readiness در محیط staging.

## ۳۰. نقشه اجرای پروژه از این نقطه

طراحی محصول و معماری کلان تثبیت شده است؛ اما پیش از feature
implementation باید قراردادهای اجرایی دقیق تولید شوند. ترتیب اجرای
کنترل‌شده:

### فاز اجرا ۱ --- تثبیت قرارداد دیتابیس و ERD

خروجی‌ها: ERD، DDL منطقی نهایی، جدول/ستون/نوع/nullable/default،
PK/FK/unique/check/index، tenant ownership، retention matrix، migration
plan و seed strategy. تصمیم‌های باز مهم: حذف/بایگانی پیام بعد از رویداد،
conflict policy sync، recurrence و retention دقیق audit.

### فاز اجرا ۲ --- قرارداد Agent و Tool Registry

خروجی‌ها: Tool manifest نهایی، JSON Schema ورودی/خروجی، policy matrix،
confirmation lifecycle، grant scope، Agent Run state machine، محدودیت
حلقه/timeout/cancel/retry و mock tool tests.

### فاز اجرا ۳ --- API و SSE

خروجی‌ها: OpenAPI کامل، auth/session contract، DTOها، error envelope،
idempotency، pagination، SSE event contract/replay و تست قرارداد.

### فاز اجرا ۴ --- Backend Foundation

خروجی‌ها: Modular Monolith، config، logging، DB session، SQLAlchemy
models، Alembic، repositories، health/readiness، Dockerfile و تست‌های
پایه. در این فاز هنوز منطق کامل Planner/Scanner ساخته نمی‌شود.

### فاز اجرا ۵ --- Android Foundation و Sync

خروجی‌ها: Gradle modules، design system اولیه، navigation، Room schema،
API client، SSE client، local tool executor contract، permission manager
و sync engine پایه.

### فاز اجرا ۶ --- Central Agent و Provider

خروجی‌ها: Provider interface، mock provider، Arvan adapter، context
builder، Agent Run، Tool Registry، Policy، Confirmation و audit.

### فاز اجرا ۷ --- Planner

خروجی‌ها: Proposal → approval → Task، Reminder hybrid، آفلاین Room، sync
idempotent، timezone و تست DST.

### فاز اجرا ۸ --- Google Calendar و Extensions

خروجی‌ها: OAuth رسمی، token encryption، scope، connect/disconnect، sync
state، retry و confirmation برای نوشتن.

### فاز اجرا ۹ --- Scanner

خروجی‌ها: ابزارهای محلی Android، مجوزهای مرحله‌ای، پوشش/محدودیت اسکن،
گزارش قابل توضیح، RAM و فایل‌های قابل دسترسی.

### فاز اجرا ۱۰ --- Worker، Storage و Production

خروجی‌ها: Redis/Celery با durability، MinIO/S3 با quota 5 GiB، analytics
حداقلی، Darkube staging، monitoring، backup/restore و rollback.

### فاز اجرا ۱۱ --- OTP و انتشار

خروجی‌ها: SMS provider، OTP anti-abuse، refresh rotation/revoke، نشست هدف
یک‌ماهه، حذف/export داده و release/security review.

### فاز آینده --- Messenger

فقط پس از بررسی API رسمی و سیاست هر پیام‌رسان؛ هر اتصال از Extensions و
Connector/Tool مستقل. هیچ scraping یا دسترسی غیرمجاز وعده داده نمی‌شود.

## ۳۱. دستورالعمل کاری برای OpenCode در شروع اجرا

OpenCode فقط مجری است. دستور هر فاز باید دقیقاً محدوده فایل‌ها، قراردادها،
تست‌ها و معیار پذیرش را مشخص کند. در شروع:

1.  فقط workspace فعلی و اسناد همین پروژه از صفر را بررسی کند؛ Git
    history، کد حذف‌شده و ZIP قدیمی را بررسی/بازیابی نکند.
2.  ابتدا این سند را بخواند و تناقض‌ها/موارد باز را گزارش کند.
3.  هیچ فناوری، endpoint، schema یا قابلیت سرویس میزبانی را خودسرانه
    تغییر ندهد.
4.  قبل از ایجاد/تغییر فایل، plan فایل‌ها و علت تغییر را گزارش کند.
5.  بدون اجازه صریح، Git remote، push، deploy یا secret واقعی تنظیم
    نکند.
6.  در هر فاز فقط محدوده تأییدشده را انجام دهد؛ بعد تست و گزارش دقیق
    ارائه کند.
7.  هر فرض را `ASSUMPTION` و هر مانع را `BLOCKER` بنویسد؛ در ابهام
    اثرگذار حدس نزند.
8.  معماری و این سند را بدون اجازه تغییر ندهد؛ تغییر پیشنهادی را ابتدا
    به معمار گزارش کند.

## ۳۲. موارد باز نهایی پیش از تثبیت DDL/API

> **به‌روزرسانی وضعیت:** چهار موضوع «حذف پیام پس از تاریخ رویداد»، «حل ترکیبی تعارض Sync»، «تأیید Reminder همراه Task» و «فعال‌سازی خودکار حافظه استنباطی کم‌خطر با برچسب و امکان اصلاح» دیگر باز نیستند. تصمیم و قرارداد کامل آن‌ها در بخش‌های ۳۳ تا ۴۵ ثبت شده است. جدول زیر فقط موارد فنی باقی‌مانده را نشان می‌دهد؛ ردیف‌های قدیمی مرتبط با چهار تصمیم، صرفاً برای ردیابی تاریخچه‌اند و نباید مبنای اجرا قرار گیرند.

  -----------------------------------------------------------------------
  موضوع                               وضعیت / تصمیم لازم
  ----------------------------------- -----------------------------------
  پیام خام پس از تاریخ رویداد         **تعیین تکلیف شد:** حذف پس از موعد
                                      پایدار؛ Task و Reminder مستقل می‌مانند.

  Conflict resolution Room/PostgreSQL **تعیین تکلیف شد:** merge خودکار
                                      موارد ساده؛ انتخاب کاربر برای مبهم‌ها.

  Recurrence                          مدل recurrence و timezone rules
                                      باید طراحی شود.

  Reminder approval دقیق              **تعیین تکلیف شد:** Reminderهای
                                      Proposal همراه Task و در همان
                                      تراکنش تأیید می‌شوند.

  Inferred memory                     **تعیین تکلیف شد:** ترجیحات کم‌خطر
                                      خودکار، با برچسب استنباطی، منبع،
                                      confidence و امکان اصلاح/رد.

  Permanent grants                    فهرست ابزارهای مجاز، scope و سقف
                                      زمان باید مشخص شود.

  PostgreSQL DBaaS                    پلن واقعی، endpoint، TLS،
                                      connection limit و PITR بررسی شود.

  Redis                               persistence، backup، restore،
                                      eviction و شبکه در پلن واقعی تست
                                      شود.

  MinIO/Object Storage                volume، backup، restore، TLS، quota
                                      integration و lifecycle تست شود.

  Arvan                               model slug واقعی، tool calling،
                                      limits و error details تأیید شود.

  Darkube                             limits CPU/RAM/disk/network، health
                                      checks، worker command و secrets
                                      تأیید شوند.

  Google OAuth                        project، consent screen، scopes و
                                      redirect URI هنگام integration
                                      تنظیم شوند.

  SMS                                 provider، قیمت، محدودیت ارسال و
                                      الگوی ضد سوءاستفاده انتخاب شود.

  Android identity                    package/application ID و نسخه‌های
                                      هدف دقیق‌تر تعیین شوند.

  RPO/RTO                             هدف بازیابی و retention backup برای
                                      Production مشخص شود.
  -----------------------------------------------------------------------

------------------------------------------------------------------------

## وضعیت نهایی سند

این سند اکنون مرجع یکپارچه محصول و معماری هم‌سفر است و تصمیم‌های قبلی،
ساختار فایل‌ها، طراحی منطقی و تفصیلی PostgreSQL، Agent/Tool Registry، Memory،
Planner، Scanner، API/SSE، Android، زیرساخت و roadmap را در یک محل جمع
می‌کند. بخش‌های ۳۳ تا ۴۵ الحاقیه canonical طراحی دیتابیس‌اند و بر بخش‌های
قدیمی‌تر در موضوعات هم‌پوشان اولویت دارند. این سند برای شروع **فاز اجرای کنترل‌شده قراردادها و Foundation**
کافی است؛ اما به‌معنای مجوز اجرای همه قابلیت‌ها یا production deploy نیست.
کدنویسی هر فاز پس از صدور دستور محدود و قابل آزمون انجام می‌شود.

---

# الحاقیه مرجع و قطعی طراحی دیتابیس هم‌سفر

> **اولویت این الحاقیه:** این بخش در تاریخ ۱۱ دسامبر ۲۰۲۶ بر اساس چهار تصمیم نهایی کاربر تکمیل شده است. هر متن قدیمی‌تر در همین سند که درباره فعال‌سازی حافظه استنباطی، تأیید Reminder، تعارض Sync یا نگهداری پیام پس از تاریخ رویداد وضعیت متفاوتی دارد، با این الحاقیه جایگزین می‌شود. این طراحی، قرارداد منطقی مبنای ERD و DDL است؛ هنوز migration اجرایی یا کد برنامه تولید نشده است.

## ۳۳. تصمیم‌های نهایی دیتابیس

| موضوع | تصمیم قطعی | پیامد طراحی |
|---|---|---|
| حافظه استنباطی | فعال‌سازی خودکار ترجیحات کم‌خطر با برچسب استنباطی و امکان اصلاح | provenance، confidence، وضعیت استنباطی و تاریخچه اصلاح باید ذخیره شود؛ استنباط هرگز مجوز عملیاتی ایجاد نمی‌کند. |
| تأیید Reminder | همراه Task تأیید شود | تأیید یک Proposal شامل Task و Reminderهای پیشنهادی آن است؛ ایجاد Task و Reminderها در یک تراکنش انجام می‌شود. |
| تعارض Sync | حل خودکار موارد ساده و درخواست انتخاب برای موارد مبهم | قواعد merge صریح و allowlist؛ تعارض مبهم در جدول مستقل ثبت و تا انتخاب کاربر حل‌نشده باقی می‌ماند. |
| پیام بعد از تاریخ رویداد | حذف شود | زمان حذف قطعی محاسبه و پایدار ذخیره می‌شود؛ Worker پاک‌سازی پیام خام را انجام می‌دهد؛ Task و Reminder مستقل باقی می‌مانند. |

## ۳۴. قواعد نهایی مدل داده و مالکیت

### ۳۴.۱ قراردادهای عمومی

- PostgreSQL مرجع داده سمت سرور است؛ Room فقط نسخه محلی لازم برای Planner آفلاین را نگه می‌دارد.
- شناسه موجودیت‌ها UUID است. UUIDv7 برای رکوردهای جدید ترجیح دارد، اما تولید شناسه باید در یک لایه واحد و تست‌شده انجام شود.
- زمان‌های مطلق با `TIMESTAMPTZ` و به UTC ذخیره می‌شوند. timezone محلی با نام IANA مانند `Europe/Vienna` در فیلد جدا ذخیره می‌شود.
- زمان‌های `created_at` و `updated_at` در همه جداول mutable اجباری‌اند. به‌روزرسانی `updated_at` باید از یک سیاست یکسان در لایه persistence انجام شود؛ trigger یا application layer قابل انتخاب است، اما دو سیاست هم‌زمان و ناسازگار ممنوع است.
- وضعیت‌ها با `VARCHAR` محدودشده توسط `CHECK` تعریف شوند تا تغییرات آتی migrationپذیر باشد. استفاده از متن آزاد برای status ممنوع است.
- ستون‌های اصلی قابل جست‌وجو relational هستند. `JSONB` فقط برای payloadهای versioned و واقعاً متغیر استفاده می‌شود و باید `schema_version` داشته باشد.
- تمام جدول‌های tenant-owned دارای `user_id` هستند. شناسه مالک از نشست احراز هویت‌شده در Backend استخراج می‌شود، نه از body قابل اعتماد فرض‌شده کلاینت.

### ۳۴.۲ جلوگیری از ارجاع بین کاربران

برای جدول‌های tenant-owned، الگوی پیشنهادی:

```sql
-- Parent
PRIMARY KEY (id),
UNIQUE (user_id, id)

-- Child
FOREIGN KEY (user_id, parent_id)
  REFERENCES parent_table (user_id, id)
```

این الگو برای روابطی مانند پیام به مکالمه، Run به مکالمه، Reminder به Task، آیتم Proposal به Proposal، Finding به Report و فایل به مالک اعمال شود. صرفاً FK روی `parent_id` کافی نیست؛ چون در آن صورت امکان اتصال رکورد کاربر A به والد کاربر B در سطح دیتابیس رد نمی‌شود.

برای روابط device نیز ترکیب `(user_id, device_id)` به `devices(user_id,id)` ارجاع دهد. برای روابط چند-والدی، تمام والدها باید متعلق به همان `user_id` باشند.

### ۳۴.۳ Row-Level Security

RLS دفاع تکمیلی است، نه جایگزین authorization در Backend و FKهای مرکب. در صورت فعال‌سازی:

- روی هر transaction مقدار کاربر با `SET LOCAL app.user_id = '<uuid>'` تنظیم شود؛ مقدار از context احراز هویت معتبر می‌آید.
- policyهای `USING` و `WITH CHECK` روی جدول‌های tenant-owned اعمال شوند.
- runtime DB role نباید `BYPASSRLS` یا مالک جدول باشد؛ migration role جدا باشد.
- مسیرهای Worker و jobهای سیستمی باید هویت/دامنه دسترسی صریح و تست‌شده داشته باشند؛ استفاده از نقش superuser برای دور زدن RLS ممنوع.
- تست منفی cross-tenant برای API، repository، worker و RLS الزامی است.

## ۳۵. فهرست canonical جدول‌ها و مشخصات تکمیلی

این بخش مدل منطقی نهایی را تعیین می‌کند. انواع و قیود دقیق در زمان DDL با توجه به نسخه PostgreSQL و SQLAlchemy نهایی می‌شوند.

### ۳۵.۱ Identity & Access

#### `users`

- `id UUID PK`؛ `phone_e164 VARCHAR(20) NULL UNIQUE` با unique جزئی برای مقادیر غیر NULL؛ `email VARCHAR(254) NULL` با unique جزئی و سیاست normalization؛ `display_name VARCHAR(120) NULL`.
- `timezone VARCHAR(64) NOT NULL DEFAULT 'UTC'`؛ `locale VARCHAR(16) NULL`.
- `status VARCHAR(24) NOT NULL CHECK (...)` با مقادیر `active`, `suspended`, `deletion_pending`, `deleted`.
- `created_at`, `updated_at TIMESTAMPTZ NOT NULL`؛ `deleted_at TIMESTAMPTZ NULL`.
- شماره تلفن و ایمیل باید قبل از unique شدن normalize شوند. حذف حساب، soft delete ساده نیست و به فرایند erasure بخش ۴۳ نیاز دارد.

#### `devices`

- `id UUID PK`, `user_id UUID NOT NULL`, `installation_id UUID NOT NULL`, `platform VARCHAR(20) NOT NULL CHECK (platform='android')`.
- `app_version`, `os_version`, `device_label`؛ `last_seen_at`; `status CHECK (active, revoked)`؛ timestamps.
- `UNIQUE(user_id, installation_id)` و `UNIQUE(user_id,id)`.
- شناسه نصب تصادفی است؛ IMEI، شماره سریال یا شناسه سخت‌افزاری پایدار جمع‌آوری نشود.

#### `sessions`

- `id UUID PK`, `user_id UUID NOT NULL`, `device_id UUID NULL`؛ `token_family_id UUID NOT NULL`؛ `refresh_token_hash TEXT NOT NULL UNIQUE`؛ `created_at`, `expires_at`, `last_used_at`, `revoked_at`, `revoke_reason`.
- `status CHECK (active, rotated, revoked, expired)`؛ access token کوتاه‌عمر است و refresh token هدف نشست حدود یک‌ماهه را تأمین می‌کند.
- Refresh rotation باید reuse detection داشته باشد. برای تشخیص استفاده مجدد از توکن قدیمی، جدول `session_token_history` یا ساختار معادل با `token_hash`, `session_id`, `family_id`, `consumed_at`, `replaced_by_hash`, `created_at` لازم است. با مشاهده توکن مصرف‌شده، کل family مربوط revoke شود.
- فقط hash توکن ذخیره شود؛ خود token خام در DB، log یا analytics قرار نگیرد.

#### `user_preferences`

- `id UUID PK`, `user_id UUID NOT NULL`, `preference_key VARCHAR(120) NOT NULL`, `value JSONB NOT NULL`, `source VARCHAR(20) NOT NULL CHECK (explicit, inferred, system_default)`.
- `confidence NUMERIC(4,3) NULL CHECK (confidence BETWEEN 0 AND 1)`؛ `memory_item_id UUID NULL`؛ `confirmation_status CHECK (unconfirmed, confirmed, corrected, rejected)`؛ `created_at`, `updated_at`.
- `UNIQUE(user_id, preference_key)`؛ برای تغییرات ترجیحات، تاریخچه در `preference_observations` حفظ شود.
- ترجیح صریح کاربر بر مقدار استنباطی مقدم است. استنباط جدید نباید بی‌صدا مقدار صریح را overwrite کند؛ باید observation جدید بسازد و در صورت تناقض، اصلاح/پیشنهاد به کاربر ارائه کند.

### ۳۵.۲ Conversation & Agent

#### `conversations`

- `id UUID PK`, `user_id UUID NOT NULL`, `device_id UUID NULL`, `title VARCHAR(200) NULL`, `status CHECK (active, archived, deleted)`.
- `created_at`, `updated_at`, `last_message_at`; `UNIQUE(user_id,id)`.
- Index: `(user_id,last_message_at DESC)`.

#### `conversation_messages`

- `id UUID PK`, `user_id UUID NOT NULL`, `conversation_id UUID NOT NULL`, `sequence_no BIGINT NOT NULL`.
- `role CHECK (user, assistant, tool, system)`؛ `content TEXT NULL`; `content_type CHECK (text, mixed, structured)`؛ `structured_content JSONB NULL` با `schema_version` در payload.
- `event_at TIMESTAMPTZ NULL`؛ `event_timezone VARCHAR(64) NULL`؛ `retention_until TIMESTAMPTZ NULL`؛ `retention_status CHECK (not_applicable, scheduled, due, deleted, held)`؛ `deleted_at TIMESTAMPTZ NULL`.
- `created_at TIMESTAMPTZ NOT NULL`; `UNIQUE(conversation_id,sequence_no)` و `UNIQUE(user_id,id)`.
- پیام خام باید از داده استخراج‌شده، Task، Reminder و Memory جدا بماند. `content` پس از حذف واقعی NULL می‌شود؛ باقی گذاشتن متن در `structured_content`, log یا جدول دیگری به‌عنوان راه فرار از حذف ممنوع است.
- Indexها: `(user_id,created_at DESC)`, partial `(retention_until) WHERE retention_status IN ('scheduled','due')`, `(conversation_id,sequence_no)`.

#### `message_attachments`

- `id UUID PK`, `user_id UUID NOT NULL`, `message_id UUID NOT NULL`, `storage_object_id UUID NOT NULL`, `created_at`.
- FK مرکب به پیام و فایل. هنگام purge پیام، رابطه حذف و object فقط در صورتی حذف شود که reference دیگری نداشته باشد و سیاست مالکیت فایل اجازه دهد.

#### `agent_runs`

- `id UUID PK`, `user_id UUID NOT NULL`, `conversation_id UUID NOT NULL`, `trigger_message_id UUID NULL`, `device_id UUID NULL`.
- `status CHECK (queued, running, waiting_for_user, waiting_for_tool, completed, failed, cancelled, timed_out)`.
- `provider_name VARCHAR(40)`, `model_name VARCHAR(120) NULL`, `prompt_version VARCHAR(40) NULL`; `started_at`, `finished_at`, `error_code`, `safe_error_message`; token usage counters؛ timestamps.
- `UNIQUE(user_id,id)`؛ FKهای مرکب به conversation، message و device.
- Indexes: `(user_id,created_at DESC)`, `(status,created_at)`.

#### `agent_run_events`

- `id UUID PK`, `user_id UUID NOT NULL`, `run_id UUID NOT NULL`, `sequence_no BIGINT NOT NULL`, `event_type VARCHAR(60) NOT NULL`, `payload JSONB NOT NULL`, `created_at`.
- `UNIQUE(run_id,sequence_no)`؛ Index `(user_id,run_id,sequence_no)`.
- payload فقط رویدادهای لازم برای replay و عیب‌یابی امن را دارد؛ prompt کامل، chain-of-thought، کلیدها و متن حساس پیش‌فرض ثبت نمی‌شوند. این جدول append-only است و retention محدود دارد.

### ۳۵.۳ Tools, Policy & Confirmation

#### تعریف ابزارها

Tool Registry منبع تعریف ابزار در کد Backend است؛ دیتابیس ابزار قابل اجرای دلخواه مدل را تعریف نمی‌کند. هر ابزار manifest نسخه‌دار، JSON Schema ورودی/خروجی، execution target، risk level، مجوز، confirmation policy، timeout، idempotency و data classification دارد.

#### `tool_invocations`

- `id UUID PK`, `user_id UUID NOT NULL`, `run_id UUID NOT NULL`, `tool_name VARCHAR(160) NOT NULL`, `tool_version VARCHAR(40) NOT NULL`, `execution_target CHECK (backend, android)`.
- `status CHECK (pending, dispatched, awaiting_confirmation, running, succeeded, failed, rejected, cancelled, timed_out)`؛ `risk_level CHECK (low, medium, high, critical)`.
- `input_schema_version VARCHAR(40) NOT NULL`, `input_hash CHAR(64) NOT NULL`, `input_payload JSONB NULL`, `output_schema_version VARCHAR(40) NULL`, `output_payload JSONB NULL`.
- `idempotency_key VARCHAR(160) NULL`, `created_at`, `updated_at`, `started_at`, `finished_at`, `error_code`.
- `UNIQUE(user_id,id)`؛ unique جزئی `(user_id,idempotency_key)` برای key غیر NULL.
- input/output payload ممکن است حاوی داده شخصی باشد؛ قبل از ذخیره باید redaction/classification اعمال شود. در صورت عدم نیاز به replay، payload خام حذف یا به حداقل لازم تبدیل شود؛ hash و schema version برای ممیزی باقی بماند.

#### `tool_execution_attempts`

- `id UUID PK`, `user_id UUID NOT NULL`, `invocation_id UUID NOT NULL`, `attempt_no SMALLINT NOT NULL`, `executor_id`, `started_at`, `finished_at`, `outcome`, `error_code`, `safe_error`, `metadata JSONB`.
- `UNIQUE(invocation_id,attempt_no)`؛ metadata بدون secrets و payload کامل.

#### `pending_confirmations`

- `id UUID PK`, `user_id UUID NOT NULL`, `invocation_id UUID NOT NULL UNIQUE`, `confirmation_token_hash TEXT NOT NULL UNIQUE`.
- `status CHECK (pending, approved, rejected, expired, cancelled)`؛ `requested_action_summary TEXT NOT NULL`, `bound_input_hash CHAR(64) NOT NULL`, `expires_at`, `responded_at`, `created_at`.
- transition فقط از pending به یکی از حالت‌های نهایی مجاز است؛ تصمیم نهایی با compare-and-set/row lock انجام شود. تأیید منقضی یا تکراری اثر ندارد. اگر input hash تغییر کرد، confirmation قبلی باطل و تأیید تازه لازم است.

#### `tool_grants`

- `id UUID PK`, `user_id UUID NOT NULL`, `device_id UUID NULL`, `tool_name VARCHAR(160) NOT NULL`, `tool_version_scope VARCHAR(40) NULL`, `scope JSONB NOT NULL`.
- `status CHECK (active, expired, revoked)`؛ `granted_at`, `expires_at`, `revoked_at`, `last_used_at`.
- grant دائمی فقط برای ابزار منتخب، scope محدود و قابل مشاهده/لغو است. grant سمت Backend جای مجوز Android OS را نمی‌گیرد.

### ۳۵.۴ Memory & Preference

#### `agent_memory_items`

- `id UUID PK`, `user_id UUID NOT NULL`, `memory_type CHECK (fact, preference, goal, context, constraint)`.
- `content TEXT NOT NULL`, `structured_value JSONB NULL`, `source_type CHECK (explicit_user, conversation_inference, tool_result, user_correction)`.
- `source_message_id UUID NULL` با FK مرکب `(user_id,source_message_id)`؛ `confidence NUMERIC(4,3) CHECK (0..1)`.
- `activation_mode CHECK (explicit, inferred_low_risk)`؛ `confirmation_status CHECK (confirmed, inferred, corrected, rejected)`؛ `sensitivity_level CHECK (normal, sensitive, restricted)`؛ `status CHECK (active, candidate, superseded, deleted)`.
- `valid_from`, `expires_at`, `created_at`, `updated_at`; `supersedes_memory_id UUID NULL`.
- Index `(user_id,status,memory_type)` و `(user_id,source_message_id)`.

**رفتار استنباط:**

1. ترجیح کم‌خطر می‌تواند بدون تأیید قبلی به‌عنوان inferred فعال شود؛ UI و context builder باید برچسب استنباطی را حفظ کنند.
2. confidence، منبع، زمان مشاهده و وضعیت inferred در دیتابیس نگهداری می‌شوند. آستانه عددی confidence به‌صورت config/policy نسخه‌دار تعیین می‌شود و در این مرحله عدد دلخواه تثبیت نمی‌کنیم.
3. داده حساس یا محدود، مجوز، محدودیت ایمنی، تصمیم مالی/حقوقی/پزشکی یا اقدام پرریسک از استنباط خودکار فعال نمی‌شود.
4. کاربر می‌تواند اصلاح یا رد کند. اصلاح، رکورد قبلی را overwrite بی‌ردپا نمی‌کند؛ رکورد قبلی superseded و رکورد جدید با `source_type=user_correction` ساخته می‌شود.
5. داده inferred به‌هیچ‌وجه `tool_grant`، مجوز سیستم‌عامل یا consent ایجاد نمی‌کند.

#### `preference_observations`

- `id UUID PK`, `user_id UUID NOT NULL`, `memory_item_id UUID NULL`, `preference_key VARCHAR(120) NOT NULL`, `observed_value JSONB NOT NULL`, `source_message_id UUID NULL`, `confidence NUMERIC(4,3)`, `observed_at`, `evaluation_status CHECK (accepted, active_inferred, corrected, rejected, superseded)`, `created_at`.
- FKهای مرکب tenant؛ Index `(user_id,preference_key,observed_at DESC)`.

### ۳۵.۵ Planner & Reminder

#### `planning_proposals`

- `id UUID PK`, `user_id UUID NOT NULL`, `agent_run_id UUID NULL`, `conversation_id UUID NULL`, `source_message_id UUID NULL`.
- `status CHECK (draft, awaiting_approval, approved, rejected, expired, superseded)`؛ `title`, `summary`, `schema_version`, `expires_at`, `decided_at`, `created_at`, `updated_at`.
- Proposal تا پیش از approval Task یا Reminder نهایی ایجاد نمی‌کند.

#### `planning_proposal_items`

- `id UUID PK`, `user_id UUID NOT NULL`, `proposal_id UUID NOT NULL`, `parent_item_id UUID NULL`, `item_type CHECK (task, reminder, calendar_event)`.
- `payload JSONB NOT NULL`, `payload_schema_version VARCHAR(40) NOT NULL`, `position SMALLINT NOT NULL`, `validation_status CHECK (valid, invalid, needs_clarification)`؛ `created_task_id UUID NULL`, `created_reminder_id UUID NULL`, `created_at`.
- Reminder item باید `parent_item_id` به task item همان Proposal داشته باشد؛ این قاعده با trigger یا validation تراکنشی enforce شود. یک Reminder مستقل از Task در این flow مجاز نیست.
- پس از approval، شناسه خروجی‌ها روی proposal item ثبت می‌شود تا retry تکراری، resource دوم نسازد.

#### `tasks`

- `id UUID PK`, `user_id UUID NOT NULL`, `source_proposal_id UUID NULL`, `source_proposal_item_id UUID NULL`.
- `title VARCHAR(240) NOT NULL`, `description TEXT NULL`; `status CHECK (todo, in_progress, completed, cancelled, archived)`.
- `priority SMALLINT NOT NULL DEFAULT 3 CHECK (priority BETWEEN 1 AND 5)`؛ `starts_at TIMESTAMPTZ NULL`, `due_at TIMESTAMPTZ NULL`, `timezone VARCHAR(64) NOT NULL`.
- `all_day BOOLEAN NOT NULL DEFAULT false`, `estimated_duration_minutes INTEGER NULL CHECK (>0)`, `completed_at TIMESTAMPTZ NULL`, `version BIGINT NOT NULL DEFAULT 1`, `created_at`, `updated_at`, `deleted_at`.
- `UNIQUE(user_id,id)`؛ Indexes `(user_id,status,due_at)`, `(user_id,updated_at DESC)`, partial index برای Taskهای حذف‌نشده.
- تغییر status باید state transition معتبر داشته باشد. `completed_at` فقط برای completed پر شود؛ قاعده در service و در صورت امکان CHECK اعمال شود.

#### `task_reminders`

- `id UUID PK`, `user_id UUID NOT NULL`, `task_id UUID NOT NULL`, `source_proposal_item_id UUID NULL`.
- `remind_at TIMESTAMPTZ NOT NULL`, `timezone VARCHAR(64) NOT NULL`, `status CHECK (scheduled, fired, snoozed, dismissed, cancelled)`.
- `proposed_by CHECK (agent, user, system)`؛ `approved_at TIMESTAMPTZ NOT NULL` برای Reminderهایی که در Proposal تأییدشده ایجاد شده‌اند؛ `snoozed_until`, `delivery_channel CHECK (android_local, push)`؛ `created_at`, `updated_at`, `delivered_at`, `dismissed_at`.
- FK مرکب `(user_id,task_id)` به `tasks(user_id,id)`؛ Index `(user_id,status,remind_at)` و `(task_id,status,remind_at)`.
- در flow پیشنهادی AI، Reminder تا قبل از approval صرفاً proposal item است و در `task_reminders` رکورد ندارد. پس از تأیید، Task و همه Reminderهای معتبر وابسته با هم ساخته می‌شوند. کاربر می‌تواند پیش از تأیید زمان Reminder را تغییر دهد یا آن را از Proposal حذف کند.
- اگر Task لغو یا حذف شود، Reminderهای آینده در همان transaction به cancelled می‌روند؛ حذف Reminder به‌تنهایی Task را حذف نمی‌کند.
- زمان‌بندی Android از طریق WorkManager/AlarmManager تابع محدودیت OS و مجوزهاست؛ دیتابیس زمان مورد نظر را نگه می‌دارد، نه تضمین اجرای دقیق سیستم‌عامل.

#### `task_recurrence_rules` (برای قابلیت تکرار)

- `id UUID PK`, `user_id UUID NOT NULL`, `task_id UUID NOT NULL UNIQUE`, `rule_format VARCHAR(20) CHECK (rrule, structured)`, `rule_payload JSONB NOT NULL`, `timezone VARCHAR(64) NOT NULL`, `starts_on DATE NOT NULL`, `ends_on DATE NULL`, `created_at`, `updated_at`.
- رشته recurrence بدون validation ذخیره نشود. قواعد DST، تغییر timezone، exception و occurrence generation پیش از فعال‌سازی UI تکرار باید جداگانه تست شوند. نسخه اول می‌تواند recurrence را غیرفعال نگه دارد.

### ۳۵.۶ Google Calendar

#### `calendar_connections`

- `id UUID PK`, `user_id UUID NOT NULL`, `provider CHECK (google)`, `provider_account_id`, `calendar_id`, `status CHECK (connected, expired, revoked, disconnected, error)`.
- tokenها به‌صورت envelope-encrypted ذخیره شوند: `access_token_ciphertext BYTEA`, `refresh_token_ciphertext BYTEA`, `encryption_key_version`, `nonce`, `auth_tag`, `token_expires_at`, `scopes TEXT[]`؛ `created_at`, `updated_at`, `last_sync_at`.
- کلید رمزنگاری خارج از DB در Secret/KMS مدیریت می‌شود؛ token خام در log یا Android قرار نمی‌گیرد.

#### `calendar_sync_records`

- `id UUID PK`, `user_id UUID NOT NULL`, `connection_id UUID NOT NULL`, `entity_type CHECK (task, calendar_event)`, `local_entity_id UUID NOT NULL`, `remote_event_id VARCHAR(240) NULL`, `sync_direction CHECK (push, pull, bidirectional)`, `status CHECK (pending, synced, conflict, failed, deleted)`.
- `etag`, `provider_version`, `last_synced_at`, `created_at`, `updated_at`; unique مناسب روی `(connection_id,remote_event_id)` وقتی remote ID غیر NULL است و unique روی `(connection_id,entity_type,local_entity_id)`.
- `calendar_sync_state`: connection_id، sync cursor/token و last successful sync را نگه می‌دارد؛ tokenهای provider در این state به‌عنوان متن آزاد لاگ نشوند.

### ۳۵.۷ Scanner

#### `scanner_reports`

- `id UUID PK`, `user_id UUID NOT NULL`, `device_id UUID NOT NULL`, `scan_type`, `status CHECK (queued, running, completed, partial, failed)`.
- `started_at`, `completed_at`, `submitted_at`, `device_snapshot JSONB`, `coverage JSONB`, `created_at`.
- coverage باید مجوزهای اعطا‌شده، scope واقعی اسکن و موارد `not_scanned`/`unknown` را نشان دهد.

#### `scanner_findings`

- `id UUID PK`, `user_id UUID NOT NULL`, `report_id UUID NOT NULL`, `category`, `severity CHECK (info, low, medium, high, critical, unknown)`, `title`, `description`, `evidence JSONB`, `confidence NUMERIC(4,3)`, `source_api`, `observed_at`, `status CHECK (open, dismissed, resolved, unknown)`.
- FK مرکب به report؛ evidence باید حداقلی و فاقد اطلاعات غیرضروری شخصی باشد.

### ۳۵.۸ Storage & Quota

#### `storage_quotas`

- `user_id UUID PK`, `quota_bytes BIGINT NOT NULL DEFAULT 5368709120`, `used_bytes BIGINT NOT NULL DEFAULT 0`, `reserved_bytes BIGINT NOT NULL DEFAULT 0`, `updated_at`.
- CHECK: هر دو مقدار non-negative و `used_bytes + reserved_bytes <= quota_bytes`.
- quota دقیق 5 GiB = `5368709120` bytes.

#### `storage_objects`

- `id UUID PK`, `user_id UUID NOT NULL`, `object_key TEXT NOT NULL UNIQUE`, `original_filename`, `content_type`, `size_bytes BIGINT NOT NULL CHECK (size_bytes >= 0)`, `checksum_sha256 CHAR(64)`, `status CHECK (pending, active, deleting, deleted, failed)`, timestamps.
- object key opaque و بدون PII باشد. Bucket private است؛ دسترسی با signed URL کوتاه‌عمر و Backend authorization.

#### `storage_reservations`

- `id UUID PK`, `user_id UUID NOT NULL`, `object_id UUID NULL`, `reserved_bytes BIGINT NOT NULL CHECK (>0)`, `status CHECK (pending, committed, released, expired)`, `expires_at`, `created_at`, `updated_at`.
- رزرو با `SELECT ... FOR UPDATE` روی quota یا conditional UPDATE اتمیک انجام شود. commit و release فقط یک بار مجاز است؛ retry باید idempotent باشد.
- upload واقعی با اندازه و checksum تأیید شود؛ شکست upload reservation را آزاد و object ناقص را پاک کند. reconciliation دوره‌ای DB و Object Storage اختلاف را اصلاح/گزارش می‌کند.

### ۳۵.۹ Sync & Operations

#### `sync_operations`

- `id UUID PK` (operation UUID تولیدشده در دستگاه), `user_id UUID NOT NULL`, `device_id UUID NOT NULL`, `entity_type VARCHAR(40) NOT NULL`, `entity_id UUID NOT NULL`, `operation_type CHECK (create, update, delete)`.
- `base_version BIGINT NULL`, `client_version BIGINT NULL`, `changed_fields TEXT[] NOT NULL`, `payload JSONB NOT NULL`, `payload_schema_version VARCHAR(40) NOT NULL`, `status CHECK (received, applied, conflict, rejected)`.
- `received_at`, `applied_at`, `result_server_version BIGINT NULL`, `idempotency_key UUID NOT NULL`؛ `UNIQUE(user_id,idempotency_key)` و `UNIQUE(user_id,id)`.
- هر mutation آفلاین باید operation ID پایدار داشته باشد؛ retry همان ID را ارسال می‌کند. ارسال ID جدید برای retry یک عملیات قبلی ممنوع است.

#### `sync_changes`

- `change_seq BIGINT GENERATED ... AS IDENTITY` به‌عنوان cursor ترتیبی سرور، `id UUID PK`, `user_id UUID NOT NULL`, `entity_type`, `entity_id`, `entity_version BIGINT NOT NULL`, `operation_type CHECK (upsert, delete)`, `changed_fields TEXT[]`, `created_at`.
- payload کامل لازم نیست در هر change تکرار شود؛ pull می‌تواند entity snapshot را از endpoint مجاز دریافت کند. اگر payload ذخیره شد باید schema-version و retention مشخص داشته باشد.
- Index `(user_id,change_seq)`؛ cursor باید pagination پایدار و replay-safe باشد. کلاینت فقط بعد از commit محلی cursor را جلو می‌برد.

#### `sync_conflicts`

- `id UUID PK`, `user_id UUID NOT NULL`, `device_id UUID NOT NULL`, `entity_type`, `entity_id`, `operation_id UUID NOT NULL`, `base_version BIGINT`, `server_version BIGINT`, `conflicting_fields TEXT[] NOT NULL`.
- `client_snapshot JSONB`, `server_snapshot JSONB`, `status CHECK (open, resolved_client, resolved_server, resolved_merged, dismissed)`.
- `resolution JSONB NULL`, `resolved_at`, `created_at`, `updated_at`.
- snapshotها حداقلی، tenant-isolated و دارای retention محدود باشند؛ بعد از resolution و پایان retention پاک شوند.

#### `idempotency_records`

- `id UUID PK`, `user_id UUID NOT NULL`, `operation_scope VARCHAR(120) NOT NULL`, `idempotency_key VARCHAR(160) NOT NULL`, `request_hash CHAR(64) NOT NULL`, `response_status SMALLINT`, `resource_type VARCHAR(80)`, `resource_id UUID`, `response_payload JSONB NULL`, `status CHECK (processing, completed, failed)`.
- `created_at`, `expires_at`; `UNIQUE(user_id,operation_scope,idempotency_key)`.
- اگر همان key با request hash متفاوت برسد، پاسخ conflict برگردد. TTL با پاک‌سازی دوره‌ای اعمال شود؛ تا قبل از expiry پاسخ/نتیجه قبلی قابل بازیابی باشد.

#### `outbox_events`

- `id UUID PK`, `aggregate_type`, `aggregate_id UUID`, `user_id UUID NULL`, `event_type`, `payload JSONB`, `schema_version`, `status CHECK (pending, published, failed)`, `attempt_count`, `available_at`, `published_at`, `created_at`.
- رویداد outbox در همان transaction تغییر domain ثبت می‌شود؛ Worker پس از commit آن را publish می‌کند. انتشار ممکن است at-least-once باشد؛ مصرف‌کننده باید idempotent باشد.

#### `usage_events` و `audit_events`

- `usage_events`: `id`, `user_id NULL`, `device_id NULL`, `event_name`, `occurred_at`, `properties JSONB`, `created_at`؛ بدون متن مکالمه، توکن یا payload حساس.
- `audit_events`: `id`, `user_id NULL`, `actor_type`, `action`, `resource_type`, `resource_id`, `outcome`, `correlation_id`, `metadata JSONB`, `created_at`.
- audit append-only، کمینه و دسترسی خواندن محدود دارد. retention، aggregation و حذف/ناشناس‌سازی باید بر اساس سیاست داده تعریف شوند؛ append-only بودن به معنی نگهداری نامحدود PII نیست.

## ۳۶. سیاست قطعی حذف پیام پس از تاریخ رویداد

### ۳۶.۱ تعیین موعد حذف

- هنگام استخراج رویداد، `event_at` و `event_timezone` مشخص می‌شوند.
- اگر رویداد تاریخ محلی مشخص دارد، موعد حذف پیام خام در پایان همان روز محلی محاسبه می‌شود: ابتدای روز محلی بعدی در timezone رویداد، تبدیل‌شده به UTC. این انتخاب مانع حذف پیام در میانه روز رویداد می‌شود.
- اگر رویداد ساعت دقیق دارد نیز قاعده فعلی «پس از تاریخ رویداد» است، نه بلافاصله پس از ساعت شروع؛ بنابراین purge در مرز روز بعد اجرا می‌شود.
- اگر پیام به چند رویداد اشاره کند، پیام تا دیرترین تاریخ رویداد مرتبط باقی می‌ماند؛ یا در آینده می‌توان پیام را به چند source fragment مستقل تبدیل کرد.
- اگر تاریخ رویداد تغییر کند، `retention_until` در transaction به موعد جدید تغییر می‌کند و job قبلی باید با version check بی‌اثر شود.
- اگر تاریخ قابل اعتماد استخراج نشده باشد، زمان حذف خودکار ساخته نمی‌شود؛ `retention_status=not_applicable` می‌ماند تا از حذف اشتباه جلوگیری شود. پیام بدون رویداد مشمول این قاعده نیست و تابع سیاست retention عمومی مکالمه خواهد بود.

### ۳۶.۲ اجرای purge پایدار

- `retention_until` در PostgreSQL ذخیره می‌شود؛ منبع حقیقت زمان‌بندی است، نه ETA در Redis.
- Worker دوره‌ای پیام‌های due را با batch محدود و `FOR UPDATE SKIP LOCKED` انتخاب می‌کند.
- purge idempotent است: محتوای خام و داده‌های وابسته‌ای که صرفاً متعلق به پیام‌اند پاک می‌شوند؛ status به `deleted` و `deleted_at` ثبت می‌شود.
- فایل پیوست ابتدا از message attachment جدا می‌شود؛ حذف object فقط با بررسی reference count/ownership و ثبت job مستقل انجام می‌شود.
- extracted memory، Task، Reminder و داده عملیاتی ساخته‌شده از پیام باقی می‌مانند؛ منبع آن‌ها به tombstone/reference غیرمحتوایی تبدیل می‌شود تا متن حذف‌شده قابل بازیابی نباشد.
- purge باید از cache، search index و derived copyهای تحت کنترل سیستم نیز پاک کند. logها از ابتدا نباید متن خام پیام را کپی کرده باشند.
- برای پیام در حال پردازش، retention job باید پس از پایان processing یا با قفل/نسخه کنترل‌شده اجرا شود تا نتیجه نیمه‌کاره ساخته نشود.
- خطای موقت retry می‌شود؛ پس از چند تلاش، alert و dead-letter عملیاتی ثبت می‌شود. حذف ناموفق نباید silently نادیده گرفته شود.

### ۳۶.۳ چرخه عمر جداگانه

| داده | رفتار بعد از موعد پیام |
|---|---|
| متن خام پیام | حذف واقعی از دیتابیس و نسخه‌های تحت کنترل سیستم |
| attachment متعلق فقط به پیام | حذف از Object Storage پس از detach و بررسی reference |
| Task ایجادشده با تأیید کاربر | باقی می‌ماند تا کاربر حذف/آرشیو کند |
| Reminder تأییدشده | طبق وضعیت Task و تصمیم کاربر باقی می‌ماند |
| حافظه استنباطی | چرخه عمر مستقل؛ کاربر قادر به اصلاح/حذف است و source link به محتوای حذف‌شده تبدیل به tombstone می‌شود |
| audit حداقلی | فقط metadata لازم و بدون متن پیام؛ retention مستقل |

## ۳۷. سیاست قطعی تأیید Task و Reminder

1. AI یک `planning_proposal` و آیتم‌های Task/Reminder وابسته می‌سازد؛ هنوز هیچ Task/Reminder عملیاتی در جداول اصلی ساخته نمی‌شود.
2. کاربر می‌تواند عنوان، زمان، timezone و Reminderهای پیشنهادی را اصلاح یا حذف کند.
3. درخواست approval با `proposal_id`, نسخه Proposal و idempotency key ثبت می‌شود.
4. Backend در یک transaction ردیف Proposal را lock می‌کند و بررسی می‌کند status هنوز `awaiting_approval`، expiry نگذشته، version همان نسخه‌ای است که کاربر دیده و تمام آیتم‌ها معتبرند.
5. Taskها ابتدا ساخته می‌شوند؛ سپس Reminderهای معتبر و وابسته به همان Task ساخته می‌شوند؛ mapping خروجی در proposal items ثبت می‌شود؛ Proposal به approved می‌رود؛ audit و outbox event در همان transaction ثبت می‌شوند.
6. اگر هر بخش fail شود، کل transaction rollback می‌شود. هیچ حالت Task ساخته‌شده بدون Reminderهای تأییدشده/وابسته باقی نمی‌ماند؛ اگر کاربر Reminder را از Proposal حذف کرده باشد، طبیعتاً Task بدون Reminder ایجاد می‌شود.
7. retry همان approval با همان idempotency key همان نتیجه قبلی را برمی‌گرداند و resource تکراری نمی‌سازد.
8. اگر کاربر زمان Reminder را تغییر دهد، تغییر در proposal item قبل از approval ذخیره می‌شود و نسخه Proposal افزایش می‌یابد؛ confirmation قدیمی دیگر معتبر نیست.

## ۳۸. سیاست قطعی تعارض و همگام‌سازی آفلاین

### ۳۸.۱ قرارداد نسخه

- هر Task و Reminder دارای `version BIGINT` است که در هر تغییر پذیرفته‌شده سرور افزایش می‌یابد.
- mutation دستگاه شامل `operation_id`, `base_version`, `changed_fields`, payload و idempotency key است.
- سرور operation تکراری را deduplicate می‌کند و فقط در صورت تطبیق نسخه پایه یا قابل merge بودن تغییر را اعمال می‌کند.
- ترتیب timestamp دستگاه معیار قطعی حل تعارض نیست؛ ساعت دستگاه ممکن است نادرست باشد.

### ۳۸.۲ تعارض‌های قابل حل خودکار

حل خودکار فقط در موارد صریح و قابل اثبات مجاز است:

- دو تغییر روی فیلدهای مستقل و غیرمتداخل انجام شده‌اند؛ هر دو قابل merge هستند.
- تغییر یک فیلد غیرحساس که در دو نسخه دست‌کاری نشده است.
- تغییرات monotonic و بی‌ابهام مانند ثبت یک observation یا دریافت acknowledgement؛ نه transitionهای متناقض Task.
- تکرار دقیق همان operation با همان idempotency key؛ این duplicate است، نه conflict.

### ۳۸.۳ تعارض‌های نیازمند انتخاب کاربر

موارد زیر conflict محسوب می‌شوند و باید در `sync_conflicts` ذخیره و به UI ارسال شوند:

- دو دستگاه یک فیلد واحد را به دو مقدار متفاوت تغییر داده‌اند.
- حذف در یک نسخه و ویرایش در نسخه دیگر.
- تغییر هم‌زمان status مانند completed در برابر cancelled.
- تغییر زمان/تاریخ رویداد یا timezone در دو نسخه ناسازگار.
- تغییر Reminder در حالی که Task والد حذف/لغو یا تغییر اساسی کرده است.
- هر تغییری که معنا یا قصد کاربر از merge خودکار قابل استنتاج نیست.

### ۳۸.۴ UX و resolution

- کلاینت باید مقدار server، مقدار local و فیلدهای متعارض را روشن نشان دهد.
- انتخاب کاربر یکی از client، server یا ویرایش/ادغام دستی است.
- resolution با `expected_server_version` انجام می‌شود؛ اگر سرور در فاصله تصمیم تا ثبت دوباره تغییر کرده باشد، conflict مجدداً ارزیابی می‌شود.
- تا resolution، نسخه محلی و سروری حفظ می‌شوند؛ تغییر مبهم silently حذف نمی‌شود.
- حذف و تغییر status حساس نباید با LWW حل شوند.
- هر resolution یک mutation جدید و version جدید است و در audit/sync_changes ثبت می‌شود.

### ۳۸.۵ Pull cursor و compaction

- `sync_changes.change_seq` cursor سرور است؛ کلاینت فقط پس از commit تغییرات محلی cursor را ذخیره می‌کند.
- pull صفحه‌بندی محدود دارد و پاسخ شامل `next_cursor` و watermark است.
- حذف داده با tombstone به کلاینت‌های فعال اعلام می‌شود؛ tombstone تا پایان پنجره sync retention حفظ می‌شود.
- دستگاهی که مدت طولانی offline بوده و cursor آن از watermark قدیمی‌تر است، باید full resync انجام دهد؛ delta قدیمی بدون تضمین قابل replay نیست.
- `sync_changes` و operation history دارای retention/compaction هستند؛ حذف history فقط پس از حفظ cursorهای لازم یا اعلام نیاز به full resync انجام می‌شود.

## ۳۹. ایندکس‌ها و قیود canonical

حداقل ایندکس‌ها و constraints زیر باید در ERD/DDL لحاظ شوند؛ فهرست نهایی بر اساس query plan تستی بازبینی می‌شود:

- تمام FKها index سمت child داشته باشند؛ به‌خصوص FKهای مرکب شامل `user_id`.
- `conversations(user_id,last_message_at DESC)`.
- `conversation_messages(conversation_id,sequence_no)` unique و `(user_id,created_at DESC)`؛ partial index روی `retention_until` برای پیام‌های scheduled/due.
- `agent_runs(user_id,created_at DESC)` و `(status,created_at)`.
- `agent_run_events(run_id,sequence_no)` unique.
- `tool_invocations(user_id,idempotency_key)` unique جزئی و `(run_id,created_at)`.
- `tool_execution_attempts(invocation_id,attempt_no)` unique.
- `user_preferences(user_id,preference_key)` unique.
- `tasks(user_id,status,due_at)` و `(user_id,updated_at DESC)`.
- `task_reminders(user_id,status,remind_at)` و `(task_id,status,remind_at)`.
- `storage_objects(object_key)` unique؛ quota checks و transaction tests.
- `sync_changes(user_id,change_seq)`؛ `sync_operations(user_id,idempotency_key)` unique.
- `idempotency_records(user_id,operation_scope,idempotency_key)` unique.
- `calendar_sync_records(connection_id,remote_event_id)` unique جزئی و mapping local unique.
- statusها، confidence، priority، positive size، quota invariant و ترتیب زمانی معتبر با CHECKها محدود شوند.

## ۴۰. مرزهای تراکنش و الگوهای اجباری

| عملیات | مرز تراکنش |
|---|---|
| ایجاد پیام و ثبت Agent Run | درج پیام، Run و outbox لازم در یک transaction کوتاه |
| تأیید Proposal | lock Proposal، اعتبارسنجی version، ایجاد Task/Reminder، ثبت mapping، تغییر status و audit/outbox در یک transaction |
| ذخیره نتیجه Tool | validate schema، ثبت نتیجه/status و event/outbox در یک transaction؛ تماس خارجی خارج transaction |
| ثبت mutation Sync | idempotency check، بررسی base version، merge یا conflict، افزایش version و ثبت sync change در یک transaction |
| resolution تعارض | بررسی expected version، اعمال انتخاب، بستن conflict و ثبت change در یک transaction |
| رزرو quota | lock/update شرطی quota و ایجاد reservation در یک transaction |
| commit upload | تأیید object خارج DB transaction؛ سپس تبدیل reserved به used و فعال‌سازی metadata در transaction |
| purge پیام | claim batch و پاک‌سازی محتوای DB در transaction؛ حذف object خارجی با outbox/retry جداگانه |
| Calendar sync | ثبت state قبل/بعد؛ تماس Google خارج DB transaction؛ نتیجه idempotent در transaction دوم |

هیچ transaction دیتابیس نباید هنگام تماس شبکه‌ای با Arvan، Google یا Object Storage باز نگه داشته شود. برای side effect خارجی از Outbox/worker و idempotency استفاده شود.

## ۴۱. Retention، privacy و حذف حساب

- Retention برای هر entity مستقل تعریف می‌شود؛ پیام خام، Task، Reminder، Memory، Tool payload، Audit، Sync history و Object Storage یک دوره مشترک ندارند.
- داده‌ای که برای retry یا replay لازم نیست نباید در payloadهای حجیم invocation/event کپی شود.
- logهای اپلیکیشن فقط correlation ID، نوع خطا و metadata کمینه دارند؛ token، متن پیام، فایل و داده حساس ممنوع.
- حذف کاربر ابتدا login/session و grants را revoke می‌کند؛ OAuth connectionها revoke/disconnect می‌شوند؛ سپس job حذف/ناشناس‌سازی دامنه‌ها اجرا می‌شود.
- Object Storage حذف async و قابل retry دارد؛ وضعیت pending deletion نگه داشته می‌شود تا reconciliation تأیید کند object واقعاً حذف شده است.
- backupها ممکن است تا پایان چرخه backup retention نسخه‌ای از داده حذف‌شده داشته باشند؛ سیاست حقوقی/محصولی این بازه باید پیش از launch تعیین و مستند شود. restore باید deletion ledger را دوباره اعمال کند تا داده حذف‌شده پس از restore زنده نشود.
- cascade کورکورانه روی کل حساب ممنوع؛ روابط و retention باید domain-aware باشند.

## ۴۲. Migration، SQLAlchemy و تست DDL

- SQLAlchemy 2.x با مدل‌های جداشده در domain modules و Alembic برای migration.
- migrationها کوچک، قابل review و ترجیحاً expand/contract باشند؛ تغییر destructive در یک release واحد بدون برنامه سازگاری ممنوع.
- migration role از runtime role جدا باشد. migration در deploy فقط یک بار و با lock کنترل‌شده اجرا شود.
- enum/status در این مرحله `VARCHAR + CHECK` هستند تا توسعه schema آسان‌تر باشد.
- برای UUIDv7 از پیاده‌سازی معتبر و تست‌شده استفاده شود؛ در غیر این صورت UUIDv4 بهتر از تولید دستی ناسازگار است.
- تست‌ها شامل migration from empty، upgrade، downgrade در محیط تست، FK tenant isolation، RLS، unique race، optimistic locking، transaction rollback، idempotency replay، quota concurrency، purge idempotency، DST/timezone و sync conflict matrix هستند.
- DDL نهایی باید ERD، جدول columns/types/nullability/defaults، تمام PK/FK/unique/check/indexها و queryهای پرتکرار را پوشش دهد.

## ۴۳. اصلاح بخش‌های قدیمی سند و موارد باقی‌مانده

این تصمیم‌ها دیگر باز نیستند و باید در تمام ارجاعات قدیمی سند با متن جدید هماهنگ شوند:

- پیام بعد از تاریخ رویداد: **حذف**؛ نه archive یا configurable.
- Reminder: **همراه Task** در یک Proposal و transaction تأیید می‌شود؛ تأیید جداگانه پیش‌فرض نیست.
- حافظه استنباطی: **فعال‌سازی خودکار برای ترجیحات کم‌خطر با برچسب inferred و امکان اصلاح/رد**؛ موارد حساس و مجوزها از این قاعده مستثنا هستند.
- Sync: **hybrid**؛ موارد ساده با قواعد صریح merge و موارد مبهم با انتخاب کاربر.

مواردی که هنوز باید پیش از DDL/API نهایی مشخص شوند، تصمیم محصولی باز نیستند؛ جزئیات فنی/عملیاتی‌اند:

1. retention عمومی پیام‌هایی که هیچ تاریخ رویدادی ندارند.
2. رفتار دقیق پیام حاوی رویداد لغوشده یا رویدادی که تاریخ آن تغییر می‌کند؛ قاعده پیش‌فرض: موعد حذف تا وقتی تاریخ معتبر جدید ثبت نشده، بر اساس آخرین تاریخ رویداد معتبر است و Task/Reminder مستقل باقی می‌مانند.
3. مدت نگهداری agent events، tool attempts، audit، idempotency، sync history و backupها.
4. thresholdهای confidence و taxonomy دقیق داده حساس برای inferred memory؛ باید policy نسخه‌دار باشد، نه عدد دلخواه در schema.
5. recurrence و exceptionهای تقویمی؛ می‌توان در نسخه اول غیرفعال نگه داشت.
6. RPO/RTO، connection limits و قابلیت‌های واقعی DBaaS/Redis/Object Storage در پلن Darkube.
7. Google OAuth scopes و جزئیات SMS provider در زمان integration.
8. DDL دقیق پس از تثبیت ERD و query workload؛ این مرحله هنوز به معنی شروع کدنویسی نیست.

## ۴۴. ERD متنی canonical

```text
users
 ├── devices ── sessions ── session_token_history
 ├── conversations ── conversation_messages ── message_attachments ── storage_objects
 │       └── agent_runs ── agent_run_events
 │                    └── tool_invocations ── tool_execution_attempts
 │                           ├── pending_confirmations
 │                           └── tool_grants (user/device scoped)
 ├── agent_memory_items ── preference_observations
 │        └── user_preferences
 ├── planning_proposals ── planning_proposal_items
 │        └── tasks ── task_reminders
 │                 └── task_recurrence_rules
 ├── calendar_connections ── calendar_sync_records / calendar_sync_state
 ├── scanner_reports ── scanner_findings
 ├── storage_quotas ── storage_reservations ── storage_objects
 ├── sync_operations / sync_changes / sync_conflicts
 ├── idempotency_records / outbox_events
 └── usage_events / audit_events
```

این ERD مفهومی است؛ هر رابطه tenant-owned در DDL باید FK مرکب شامل `user_id` داشته باشد، حتی اگر در شکل برای خوانایی ساده نمایش داده شده باشد.

## ۴۵. معیار تکمیل طراحی دیتابیس

طراحی دیتابیس زمانی برای صدور دستور پیاده‌سازی به OpenCode آماده است که موارد زیر به‌صورت artifact قابل review تحویل شده باشند:

1. ERD تصویری/متنی با cardinality و ownership.
2. Data dictionary کامل همه جدول‌ها و ستون‌ها.
3. DDL PostgreSQL شامل constraints و indexes.
4. state machineهای Proposal، Task، Reminder، Tool Invocation، Confirmation و Sync Conflict.
5. retention matrix و purge workflows.
6. transaction map و idempotency contracts.
7. Room schema و mapping نسخه محلی/سرور.
8. Alembic migration plan و تست‌های integration.

تا قبل از review و تأیید این خروجی‌ها، OpenCode نباید schema را خودسرانه پیاده‌سازی کند.

---

## وضعیت به‌روزشده سند

چهار تصمیم نهایی کاربر درباره حافظه استنباطی، تأیید Reminder، تعارض Sync و حذف پیام پس از تاریخ رویداد در این نسخه اعمال شده‌اند. این سند مرجع معماری و طراحی منطقی دیتابیس است؛ DDL نهایی، OpenAPI نهایی و migrationهای اجرایی همچنان خروجی مرحله بعد طراحی هستند. هیچ دستور کدنویسی یا deploy از این به‌روزرسانی به‌تنهایی صادر نشده است.


# بسته تکمیلی طراحی دیتابیس — ERD، Data Dictionary، DDL، Room و Migration

> وضعیت: طراحی تفصیلی نسخه ۱.۰، تاریخ ۱۱ دسامبر ۲۰۲۶. این بسته قرارداد پیشنهادی قابل بازبینی است؛ قبل از اجرا باید با نسخه PostgreSQL هدف، query workload، نسخه Room/Android و policyهای نهایی privacy تطبیق داده شود. فایل SQL همراه سند، baseline مرجع DDL است و هنوز روی دیتابیس واقعی اجرا نشده است.

## ۴۶. ERD رابطه‌ای با cardinality

### ۴۶.۱ نمودار دامنه‌ها

```mermaid
erDiagram
  USERS ||--o{ DEVICES : owns
  USERS ||--o{ SESSIONS : authenticates
  DEVICES ||--o{ SESSIONS : uses
  SESSIONS ||--o{ SESSION_TOKEN_HISTORY : rotates
  USERS ||--o{ CONVERSATIONS : owns
  CONVERSATIONS ||--o{ CONVERSATION_MESSAGES : contains
  CONVERSATION_MESSAGES ||--o{ MESSAGE_ATTACHMENTS : attaches
  USERS ||--o{ AGENT_RUNS : starts
  CONVERSATIONS ||--o{ AGENT_RUNS : context
  CONVERSATION_MESSAGES o|--o{ AGENT_RUNS : triggers
  AGENT_RUNS ||--o{ AGENT_RUN_EVENTS : emits
  AGENT_RUNS ||--o{ TOOL_INVOCATIONS : requests
  TOOL_INVOCATIONS ||--o{ TOOL_EXECUTION_ATTEMPTS : attempts
  TOOL_INVOCATIONS ||--o| PENDING_CONFIRMATIONS : gates
  USERS ||--o{ TOOL_GRANTS : authorizes
  USERS ||--o{ AGENT_MEMORY_ITEMS : remembers
  AGENT_MEMORY_ITEMS ||--o{ PREFERENCE_OBSERVATIONS : observed_as
  USERS ||--o{ USER_PREFERENCES : configures
  USERS ||--o{ PLANNING_PROPOSALS : receives
  PLANNING_PROPOSALS ||--|{ PLANNING_PROPOSAL_ITEMS : contains
  USERS ||--o{ TASKS : owns
  TASKS ||--o{ TASK_REMINDERS : reminds
  TASKS ||--o| TASK_RECURRENCE_RULES : repeats
  USERS ||--o{ CALENDAR_CONNECTIONS : connects
  CALENDAR_CONNECTIONS ||--o{ CALENDAR_SYNC_STATE : tracks
  CALENDAR_CONNECTIONS ||--o{ CALENDAR_SYNC_RECORDS : maps
  TASKS o|--o{ CALENDAR_SYNC_RECORDS : syncs
  USERS ||--o{ SCANNER_REPORTS : scans
  SCANNER_REPORTS ||--o{ SCANNER_FINDINGS : reports
  USERS ||--|| STORAGE_QUOTAS : limited_by
  USERS ||--o{ STORAGE_OBJECTS : stores
  USERS ||--o{ STORAGE_RESERVATIONS : reserves
  USERS ||--o{ SYNC_OPERATIONS : submits
  USERS ||--o{ SYNC_CHANGES : receives
  USERS ||--o{ SYNC_CONFLICTS : resolves
  USERS ||--o{ IDEMPOTENCY_RECORDS : deduplicates
  USERS ||--o{ USAGE_EVENTS : measures
  USERS ||--o{ AUDIT_EVENTS : audits
```

### ۴۶.۲ قواعد cardinality و ownership

- User به بیشتر دامنه‌ها رابطه ۱ به چند دارد؛ `storage_quotas` برای هر کاربر دقیقاً یک ردیف دارد.
- Conversation حداقل صفر و حداکثر چند Message و Agent Run دارد؛ حذف/retention پیام نباید Task مستقلی را cascade-delete کند.
- هر Agent Run می‌تواند چند Tool Invocation داشته باشد؛ Invocation می‌تواند چند Attempt و حداکثر یک Pending Confirmation فعال/تاریخی داشته باشد.
- Proposal شامل یک یا چند Proposal Item است؛ itemها تا approval موجودیت Task/Reminder محسوب نمی‌شوند.
- Task صفر تا چند Reminder و حداکثر یک recurrence rule در نسخه اول دارد.
- Calendar connection چند calendar state و mapping دارد؛ هر Task برای هر connection حداکثر یک mapping فعال دارد.
- Scanner report چند Finding دارد؛ Finding بدون Report معتبر نیست.
- رابطه‌های tenant-owned با FK مرکب `(user_id, parent_id)` enforce می‌شوند. نمودار برای خوانایی user_id را در تمام یال‌ها نمایش نمی‌دهد.

## ۴۷. Data Dictionary کامل

در جداول زیر `NN` یعنی NOT NULL، `PK` کلید اصلی، `FK` کلید خارجی، `UQ` یکتا و `IDX` ایندکس. تمام زمان‌ها `TIMESTAMPTZ` و تمام شناسه‌ها `UUID` هستند مگر خلاف آن ذکر شود. ستون‌های `created_at` و `updated_at` در موجودیت‌های mutable به‌صورت پیش‌فرض `now()` دارند؛ به‌روزرسانی `updated_at` باید از یک سیاست واحد در persistence layer انجام شود.

### ۴۷.۱ Identity & Access

| جدول | ستون | نوع | Null | قاعده / توضیح |
|---|---|---|---|---|
| users | id | UUID | NN | PK |
| users | phone_e164 | VARCHAR(20) | Y | Unique جزئی، مقدار normalize شده |
| users | email | VARCHAR(254) | Y | Unique جزئی روی lower(email) |
| users | display_name | VARCHAR(120) | Y | نام نمایشی |
| users | timezone | VARCHAR(64) | NN | پیش‌فرض UTC، IANA |
| users | locale | VARCHAR(16) | Y | locale استاندارد |
| users | status | VARCHAR(24) | NN | active/suspended/deletion_pending/deleted |
| users | created_at, updated_at | TIMESTAMPTZ | NN | زمان ایجاد/تغییر |
| users | deleted_at | TIMESTAMPTZ | Y | شروع/تکمیل soft deletion |
| devices | id, user_id | UUID | NN | PK و FK مالک؛ UQ(user_id,id) |
| devices | installation_id | UUID | NN | UQ(user_id,installation_id) |
| devices | platform | VARCHAR(20) | NN | فقط android در نسخه فعلی |
| devices | app_version, os_version | VARCHAR(40) | Y | نسخه نرم‌افزار |
| devices | device_label | VARCHAR(120) | Y | نام قابل ویرایش کاربر، نه شناسه سخت‌افزاری |
| devices | last_seen_at | TIMESTAMPTZ | Y | آخرین حضور |
| devices | status | VARCHAR(16) | NN | active/revoked |
| devices | created_at, updated_at | TIMESTAMPTZ | NN | timestamps |
| sessions | id, user_id | UUID | NN | PK، FK مالک؛ UQ(user_id,id) |
| sessions | device_id | UUID | Y | FK مرکب به devices |
| sessions | token_family_id | UUID | NN | گروه چرخش توکن |
| sessions | refresh_token_hash | TEXT | NN | UQ؛ هرگز توکن خام ذخیره نشود |
| sessions | status | VARCHAR(16) | NN | active/rotated/revoked/expired |
| sessions | created_at, expires_at | TIMESTAMPTZ | NN | expires_at بعد از created_at |
| sessions | last_used_at, revoked_at | TIMESTAMPTZ | Y | وضعیت نشست |
| sessions | revoke_reason | VARCHAR(80) | Y | کد دلیل |
| session_token_history | id, user_id, session_id | UUID | NN | PK و FK مرکب به session |
| session_token_history | token_family_id | UUID | NN | تشخیص reuse در family |
| session_token_history | token_hash | TEXT | NN | UQ، hash توکن قبلی |
| session_token_history | consumed_at, created_at | TIMESTAMPTZ | NN | زمان مصرف/ثبت |
| session_token_history | replaced_by_hash | TEXT | Y | hash توکن جایگزین |
| user_preferences | id, user_id | UUID | NN | PK و FK مالک؛ UQ(user_id,preference_key) |
| user_preferences | preference_key | VARCHAR(120) | NN | کلید پایدار ترجیح |
| user_preferences | value | JSONB | NN | مقدار ساخت‌یافته و validate شده |
| user_preferences | source | VARCHAR(20) | NN | explicit/inferred/system_default |
| user_preferences | confidence | NUMERIC(4,3) | Y | بازه 0..1 |
| user_preferences | memory_item_id | UUID | Y | FK مرکب به memory |
| user_preferences | confirmation_status | VARCHAR(16) | NN | unconfirmed/confirmed/corrected/rejected |
| user_preferences | created_at, updated_at | TIMESTAMPTZ | NN | timestamps |

### ۴۷.۲ Conversation، Agent و Tools

| جدول | ستون | نوع | Null | قاعده / توضیح |
|---|---|---|---|
| conversations | id, user_id | UUID | NN | PK و مالک؛ UQ(user_id,id) |
| conversations | device_id | UUID | Y | FK مرکب به devices |
| conversations | title | VARCHAR(200) | Y | عنوان مکالمه |
| conversations | status | VARCHAR(16) | NN | active/archived/deleted |
| conversations | created_at, updated_at | TIMESTAMPTZ | NN | timestamps |
| conversations | last_message_at | TIMESTAMPTZ | Y | برای مرتب‌سازی فهرست |
| conversation_messages | id, user_id, conversation_id | UUID | NN | PK و FK مرکب به conversation |
| conversation_messages | sequence_no | BIGINT | NN | UQ(conversation_id,sequence_no) |
| conversation_messages | role | VARCHAR(16) | NN | user/assistant/tool/system |
| conversation_messages | content | TEXT | Y | متن خام؛ پس از purge تهی می‌شود |
| conversation_messages | content_type | VARCHAR(16) | NN | text/mixed/structured |
| conversation_messages | structured_content | JSONB | Y | داده ساخت‌یافته نسخه‌دار، بدون کپی متن خام حذف‌شده |
| conversation_messages | event_at | TIMESTAMPTZ | Y | تاریخ رویداد استخراج‌شده |
| conversation_messages | event_timezone | VARCHAR(64) | Y | timezone رویداد |
| conversation_messages | retention_until | TIMESTAMPTZ | Y | موعد purge پایدار |
| conversation_messages | retention_status | VARCHAR(20) | NN | not_applicable/scheduled/due/deleted/held |
| conversation_messages | created_at, deleted_at | TIMESTAMPTZ | NN/Y | زمان ایجاد و حذف |
| message_attachments | id, user_id, message_id, storage_object_id | UUID | NN | PK، FKهای مرکب؛ UQ(message_id,storage_object_id) |
| message_attachments | created_at | TIMESTAMPTZ | NN | زمان اتصال |
| agent_runs | id, user_id, conversation_id | UUID | NN | PK، FK مرکب به conversation |
| agent_runs | trigger_message_id, device_id | UUID | Y | FK مرکب |
| agent_runs | status | VARCHAR(24) | NN | state machine اجرای Agent |
| agent_runs | provider_name | VARCHAR(40) | Y | Arvan یا mock provider |
| agent_runs | model_name, prompt_version | VARCHAR(120)/VARCHAR(40) | Y | شناسه مدل و prompt |
| agent_runs | started_at, finished_at | TIMESTAMPTZ | Y | پایان نباید قبل از شروع باشد |
| agent_runs | error_code | VARCHAR(80) | Y | کد پایدار خطا |
| agent_runs | safe_error_message | TEXT | Y | پیام امن، بدون اسرار |
| agent_runs | input_tokens, output_tokens | BIGINT | Y | غیرمنفی |
| agent_runs | created_at, updated_at | TIMESTAMPTZ | NN | timestamps |
| agent_run_events | id, user_id, run_id | UUID | NN | PK و FK مرکب |
| agent_run_events | sequence_no | BIGINT | NN | UQ(run_id,sequence_no) |
| agent_run_events | event_type | VARCHAR(60) | NN | نوع رویداد محدود و شناخته‌شده |
| agent_run_events | payload | JSONB | NN | payload redacted و versioned |
| agent_run_events | created_at | TIMESTAMPTZ | NN | append-only |
| tool_invocations | id, user_id, run_id | UUID | NN | PK و FK مرکب |
| tool_invocations | tool_name, tool_version | VARCHAR(160)/VARCHAR(40) | NN | ابزار و نسخه manifest |
| tool_invocations | execution_target | VARCHAR(16) | NN | backend/android |
| tool_invocations | status | VARCHAR(28) | NN | state machine invocation |
| tool_invocations | risk_level | VARCHAR(12) | NN | low/medium/high/critical |
| tool_invocations | input_schema_version | VARCHAR(40) | NN | نسخه schema ورودی |
| tool_invocations | input_hash | CHAR(64) | NN | hash canonical input |
| tool_invocations | input_payload | JSONB | Y | حداقل payload لازم، redacted |
| tool_invocations | output_schema_version | VARCHAR(40) | Y | نسخه schema خروجی |
| tool_invocations | output_payload | JSONB | Y | خروجی حداقلی و redacted |
| tool_invocations | idempotency_key | VARCHAR(160) | Y | unique جزئی در scope کاربر |
| tool_invocations | created_at, updated_at, started_at, finished_at | TIMESTAMPTZ | NN/Y | زمان‌های اجرا |
| tool_invocations | error_code | VARCHAR(80) | Y | کد خطا |
| tool_execution_attempts | id, user_id, invocation_id | UUID | NN | PK و FK مرکب |
| tool_execution_attempts | attempt_no | SMALLINT | NN | مثبت و unique در invocation |
| tool_execution_attempts | executor_id | VARCHAR(120) | Y | شناسه worker/device executor |
| tool_execution_attempts | outcome | VARCHAR(20) | NN | started/succeeded/failed/timeout/cancelled |
| tool_execution_attempts | started_at, finished_at | TIMESTAMPTZ | NN/Y | ترتیب زمانی معتبر |
| tool_execution_attempts | error_code, safe_error | VARCHAR(80)/TEXT | Y | بدون secrets |
| tool_execution_attempts | metadata | JSONB | Y | metadata کمینه |
| pending_confirmations | id, user_id, invocation_id | UUID | NN | PK؛ invocation unique و FK مرکب |
| pending_confirmations | confirmation_token_hash | TEXT | NN | UQ؛ توکن خام ذخیره نشود |
| pending_confirmations | status | VARCHAR(16) | NN | pending/approved/rejected/expired/cancelled |
| pending_confirmations | requested_action_summary | TEXT | NN | متن قابل نمایش به کاربر |
| pending_confirmations | bound_input_hash | CHAR(64) | NN | تأیید فقط برای payload مشخص |
| pending_confirmations | expires_at | TIMESTAMPTZ | NN | زمان انقضا |
| pending_confirmations | responded_at, created_at | TIMESTAMPTZ | Y/NN | زمان پاسخ و ایجاد |
| tool_grants | id, user_id | UUID | NN | PK و FK مالک |
| tool_grants | device_id | UUID | Y | scope دستگاهی اختیاری |
| tool_grants | tool_name, tool_version_scope | VARCHAR(160)/VARCHAR(40) | NN/Y | ابزار و دامنه نسخه |
| tool_grants | scope | JSONB | NN | محدودیت scope validate شده |
| tool_grants | status | VARCHAR(16) | NN | active/expired/revoked |
| tool_grants | granted_at, expires_at, revoked_at, last_used_at | TIMESTAMPTZ | NN/Y | lifecycle مجوز |

### ۴۷.۳ Memory، Planner و Calendar

| جدول | ستون | نوع | Null | قاعده / توضیح |
|---|---|---|---|---|
| agent_memory_items | id, user_id | UUID | NN | PK و مالک |
| agent_memory_items | memory_type | VARCHAR(20) | NN | fact/preference/goal/context/constraint |
| agent_memory_items | content | TEXT | NN | شرح حافظه |
| agent_memory_items | structured_value | JSONB | Y | مقدار machine-readable |
| agent_memory_items | source_type | VARCHAR(32) | NN | explicit_user/conversation_inference/tool_result/user_correction |
| agent_memory_items | source_message_id | UUID | Y | FK مرکب به message |
| agent_memory_items | confidence | NUMERIC(4,3) | Y | 0..1 |
| agent_memory_items | activation_mode | VARCHAR(24) | NN | explicit/inferred_low_risk |
| agent_memory_items | confirmation_status | VARCHAR(16) | NN | confirmed/inferred/corrected/rejected |
| agent_memory_items | sensitivity_level | VARCHAR(16) | NN | normal/sensitive/restricted؛ inferred برای دو مورد آخر ممنوع |
| agent_memory_items | status | VARCHAR(16) | NN | active/candidate/superseded/deleted |
| agent_memory_items | valid_from, expires_at | TIMESTAMPTZ | Y | بازه اعتبار |
| agent_memory_items | supersedes_memory_id | UUID | Y | FK self مرکب |
| agent_memory_items | created_at, updated_at | TIMESTAMPTZ | NN | timestamps |
| preference_observations | id, user_id | UUID | NN | PK و مالک |
| preference_observations | memory_item_id, source_message_id | UUID | Y | FKهای مرکب |
| preference_observations | preference_key | VARCHAR(120) | NN | کلید ترجیح |
| preference_observations | observed_value | JSONB | NN | مقدار مشاهده‌شده |
| preference_observations | confidence | NUMERIC(4,3) | Y | 0..1 |
| preference_observations | observed_at | TIMESTAMPTZ | NN | زمان مشاهده |
| preference_observations | evaluation_status | VARCHAR(20) | NN | pending/accepted/rejected/superseded |
| preference_observations | created_at | TIMESTAMPTZ | NN | زمان ثبت |
| planning_proposals | id, user_id | UUID | NN | PK و مالک |
| planning_proposals | agent_run_id, source_message_id | UUID | Y | FKهای مرکب |
| planning_proposals | status | VARCHAR(20) | NN | draft/pending_approval/approved/rejected/expired/cancelled |
| planning_proposals | summary | TEXT | NN | خلاصه قابل تأیید |
| planning_proposals | version | BIGINT | NN | optimistic lock، مثبت |
| planning_proposals | expires_at, approved_at, rejected_at | TIMESTAMPTZ | Y | lifecycle |
| planning_proposals | created_at, updated_at | TIMESTAMPTZ | NN | timestamps |
| planning_proposal_items | id, user_id, proposal_id | UUID | NN | PK و FK مرکب |
| planning_proposal_items | item_type | VARCHAR(16) | NN | task/reminder |
| planning_proposal_items | payload | JSONB | NN | schema-versioned؛ هنوز Task واقعی نیست |
| planning_proposal_items | schema_version | VARCHAR(40) | NN | نسخه payload |
| planning_proposal_items | position | INTEGER | NN | ترتیب غیرمنفی |
| planning_proposal_items | validation_status | VARCHAR(16) | NN | valid/invalid/needs_clarification |
| planning_proposal_items | created_at | TIMESTAMPTZ | NN | زمان ثبت |
| tasks | id, user_id | UUID | NN | PK و مالک |
| tasks | title | VARCHAR(240) | NN | عنوان |
| tasks | description | TEXT | Y | شرح |
| tasks | status | VARCHAR(20) | NN | pending/in_progress/completed/cancelled/archived |
| tasks | priority | SMALLINT | NN | 1..5، پیش‌فرض 3 |
| tasks | start_at, due_at | TIMESTAMPTZ | Y | due_at نباید قبل از start_at باشد |
| tasks | timezone | VARCHAR(64) | NN | IANA timezone |
| tasks | all_day | BOOLEAN | NN | رویداد تمام‌روز |
| tasks | source_type | VARCHAR(24) | NN | user/agent_proposal/calendar/import |
| tasks | source_reference | JSONB | Y | provenance versioned، بدون polymorphic FK جعلی |
| tasks | version | BIGINT | NN | server revision، مثبت |
| tasks | completed_at, deleted_at | TIMESTAMPTZ | Y | lifecycle |
| tasks | created_at, updated_at | TIMESTAMPTZ | NN | timestamps |
| task_reminders | id, user_id, task_id | UUID | NN | PK و FK مرکب به Task |
| task_reminders | remind_at | TIMESTAMPTZ | NN | زمان مطلق یادآوری |
| task_reminders | timezone | VARCHAR(64) | NN | timezone نمایش/محاسبه |
| task_reminders | status | VARCHAR(16) | NN | scheduled/delivered/dismissed/cancelled/failed |
| task_reminders | delivery_channel | VARCHAR(20) | NN | android_local/push/in_app |
| task_reminders | reminder_type | VARCHAR(20) | NN | before_due/at_start/custom |
| task_reminders | created_by | VARCHAR(16) | NN | user/agent |
| task_reminders | version | BIGINT | NN | server revision |
| task_reminders | delivered_at, dismissed_at | TIMESTAMPTZ | Y | lifecycle |
| task_reminders | created_at, updated_at | TIMESTAMPTZ | NN | timestamps |
| task_recurrence_rules | id, user_id, task_id | UUID | NN | PK، FK مرکب؛ task_id unique |
| task_recurrence_rules | rrule | VARCHAR(500) | NN | RFC 5545 subset باید validate شود |
| task_recurrence_rules | timezone | VARCHAR(64) | NN | IANA timezone |
| task_recurrence_rules | starts_at, ends_at | TIMESTAMPTZ | NN/Y | end >= start |
| task_recurrence_rules | exceptions | JSONB | NN | پیش‌فرض آرایه خالی، schema-versioned |
| task_recurrence_rules | created_at, updated_at | TIMESTAMPTZ | NN | timestamps |
| calendar_connections | id, user_id | UUID | NN | PK و مالک |
| calendar_connections | provider | VARCHAR(24) | NN | google در نسخه فعلی |
| calendar_connections | provider_account_id | VARCHAR(255) | Y | شناسه opaque حساب |
| calendar_connections | status | VARCHAR(16) | NN | connected/expired/revoked/error |
| calendar_connections | access_token_ciphertext, refresh_token_ciphertext | BYTEA | Y | رمزگذاری envelope؛ کلید خارج DB |
| calendar_connections | token_key_version | VARCHAR(40) | Y | نسخه KMS/key |
| calendar_connections | token_expires_at | TIMESTAMPTZ | Y | انقضا |
| calendar_connections | granted_scopes | TEXT[] | NN | scopes واقعی اعطاشده |
| calendar_connections | connected_at, revoked_at | TIMESTAMPTZ | Y | lifecycle |
| calendar_connections | created_at, updated_at | TIMESTAMPTZ | NN | timestamps |
| calendar_sync_state | id, user_id, connection_id | UUID | NN | PK و FK مرکب |
| calendar_sync_state | calendar_id | VARCHAR(255) | NN | UQ(connection_id,calendar_id) |
| calendar_sync_state | sync_token_ciphertext | BYTEA | Y | token/cursor رمزگذاری‌شده |
| calendar_sync_state | last_synced_at | TIMESTAMPTZ | Y | آخرین sync موفق |
| calendar_sync_state | status | VARCHAR(16) | NN | idle/running/error/needs_full_sync |
| calendar_sync_state | updated_at | TIMESTAMPTZ | NN | زمان تغییر |
| calendar_sync_records | id, user_id, connection_id | UUID | NN | PK و FK مرکب |
| calendar_sync_records | task_id | UUID | Y | FK مرکب به Task |
| calendar_sync_records | remote_event_id | VARCHAR(255) | Y | unique جزئی در connection |
| calendar_sync_records | direction | VARCHAR(12) | NN | to_google/from_google/bidirectional |
| calendar_sync_records | status | VARCHAR(16) | NN | pending/synced/conflict/failed/deleted |
| calendar_sync_records | last_synced_at | TIMESTAMPTZ | Y | زمان sync |
| calendar_sync_records | provider_version | VARCHAR(255) | Y | ETag/version remote |
| calendar_sync_records | error_code | VARCHAR(80) | Y | کد خطا |
| calendar_sync_records | created_at, updated_at | TIMESTAMPTZ | NN | timestamps |

### ۴۷.۴ Scanner، Storage، Sync و Operations

| جدول | ستون | نوع | Null | قاعده / توضیح |
|---|---|---|---|---|
| scanner_reports | id, user_id | UUID | NN | PK و مالک |
| scanner_reports | device_id | UUID | Y | FK مرکب به device |
| scanner_reports | report_type | VARCHAR(32) | NN | inventory/permissions/storage/hygiene |
| scanner_reports | status | VARCHAR(16) | NN | queued/running/completed/failed/cancelled |
| scanner_reports | summary | JSONB | Y | خلاصه schema-versioned |
| scanner_reports | started_at, completed_at | TIMESTAMPTZ | Y | زمان اجرا |
| scanner_reports | created_at | TIMESTAMPTZ | NN | زمان ثبت |
| scanner_findings | id, user_id, report_id | UUID | NN | PK و FK مرکب |
| scanner_findings | category | VARCHAR(32) | NN | دسته یافته |
| scanner_findings | severity | VARCHAR(16) | NN | info/low/medium/high/critical |
| scanner_findings | title | VARCHAR(240) | NN | عنوان |
| scanner_findings | description | TEXT | Y | توضیح |
| scanner_findings | evidence | JSONB | Y | شواهد حداقلی و redacted |
| scanner_findings | confidence | NUMERIC(4,3) | Y | 0..1 |
| scanner_findings | remediation | JSONB | Y | پیشنهاد اصلاح versioned |
| scanner_findings | status | VARCHAR(16) | NN | open/acknowledged/resolved/dismissed |
| scanner_findings | created_at, updated_at | TIMESTAMPTZ | NN | timestamps |
| storage_quotas | user_id | UUID | NN | PK و FK users |
| storage_quotas | quota_bytes | BIGINT | NN | پیش‌فرض 5,368,709,120 |
| storage_quotas | used_bytes, reserved_bytes | BIGINT | NN | غیرمنفی و مجموع <= quota |
| storage_quotas | updated_at | TIMESTAMPTZ | NN | زمان تغییر |
| storage_objects | id, user_id | UUID | NN | PK و مالک |
| storage_objects | object_key | VARCHAR(512) | NN | UQ، key تصادفی/opaque |
| storage_objects | original_name | VARCHAR(255) | Y | نام نمایشی sanitize شده |
| storage_objects | mime_type | VARCHAR(160) | Y | نوع محتوا، untrusted |
| storage_objects | size_bytes | BIGINT | NN | غیرمنفی |
| storage_objects | checksum_sha256 | CHAR(64) | Y | checksum |
| storage_objects | status | VARCHAR(20) | NN | pending/active/pending_deletion/deleted/failed |
| storage_objects | created_at, updated_at, deleted_at | TIMESTAMPTZ | NN/NN/Y | lifecycle |
| storage_reservations | id, user_id | UUID | NN | PK و مالک |
| storage_reservations | expected_bytes | BIGINT | NN | مثبت |
| storage_reservations | status | VARCHAR(16) | NN | reserved/committed/released/expired |
| storage_reservations | expires_at | TIMESTAMPTZ | NN | موعد آزادسازی |
| storage_reservations | storage_object_id | UUID | Y | FK مرکب |
| storage_reservations | created_at, updated_at | TIMESTAMPTZ | NN | timestamps |
| sync_operations | id, user_id, device_id | UUID | NN | PK، مالک و FK device |
| sync_operations | operation_id | UUID | NN | UQ(user_id,device_id,operation_id) |
| sync_operations | entity_type, entity_id | VARCHAR(40)/UUID | NN | شناسه entity مقصد |
| sync_operations | operation | VARCHAR(16) | NN | create/update/delete |
| sync_operations | base_version | BIGINT | Y | نسخه‌ای که کلاینت ویرایش کرده |
| sync_operations | payload | JSONB | NN | command versioned |
| sync_operations | payload_schema_version | VARCHAR(40) | NN | نسخه payload |
| sync_operations | status | VARCHAR(16) | NN | received/applied/conflict/rejected |
| sync_operations | received_at, processed_at | TIMESTAMPTZ | NN/Y | lifecycle |
| sync_changes | id, user_id | UUID | NN | PK و مالک |
| sync_changes | change_seq | BIGINT identity | NN | cursor monotonic per global sequence؛ unique(user_id,change_seq) |
| sync_changes | entity_type, entity_id | VARCHAR(40)/UUID | NN | نوع و شناسه entity |
| sync_changes | entity_version | BIGINT | NN | revision مثبت |
| sync_changes | operation | VARCHAR(16) | NN | upsert/delete |
| sync_changes | payload | JSONB | Y | snapshot/delta حداقلی |
| sync_changes | created_at | TIMESTAMPTZ | NN | زمان ثبت |
| sync_conflicts | id, user_id | UUID | NN | PK و مالک |
| sync_conflicts | device_id | UUID | Y | FK device |
| sync_conflicts | entity_type, entity_id | VARCHAR(40)/UUID | NN | entity متعارض |
| sync_conflicts | base_version, server_version, client_version | BIGINT | Y/NN/Y | نسخه‌های مقایسه‌شده |
| sync_conflicts | conflicting_fields | TEXT[] | NN | فهرست فیلدهای متعارض |
| sync_conflicts | server_snapshot, client_snapshot | JSONB | NN | snapshotهای امن |
| sync_conflicts | status | VARCHAR(16) | NN | open/resolved/superseded/expired |
| sync_conflicts | resolution | VARCHAR(20) | Y | keep_server/keep_client/manual_merge |
| sync_conflicts | resolved_snapshot | JSONB | Y | خروجی انتخاب |
| sync_conflicts | resolved_at, created_at | TIMESTAMPTZ | Y/NN | زمان lifecycle |
| idempotency_records | id, user_id | UUID | NN | PK و مالک |
| idempotency_records | operation_scope | VARCHAR(120) | NN | scope endpoint/command |
| idempotency_records | idempotency_key | VARCHAR(160) | NN | UQ با user و scope |
| idempotency_records | request_hash | CHAR(64) | NN | جلوگیری از reuse با payload متفاوت |
| idempotency_records | status | VARCHAR(16) | NN | processing/completed/failed |
| idempotency_records | response_reference | JSONB | Y | reference امن به نتیجه |
| idempotency_records | expires_at | TIMESTAMPTZ | NN | TTL cleanup |
| idempotency_records | created_at, updated_at | TIMESTAMPTZ | NN | timestamps |
| outbox_events | id | UUID | NN | PK |
| outbox_events | user_id | UUID | Y | مالک؛ null فقط برای رویداد سیستمی |
| outbox_events | aggregate_type, aggregate_id | VARCHAR(80)/UUID | NN | aggregate |
| outbox_events | event_type | VARCHAR(100) | NN | نام رویداد versioned |
| outbox_events | payload | JSONB | NN | payload حداقلی |
| outbox_events | status | VARCHAR(16) | NN | pending/processing/published/failed |
| outbox_events | attempts | SMALLINT | NN | غیرمنفی |
| outbox_events | available_at, locked_at, published_at | TIMESTAMPTZ | NN/Y/Y | زمان‌بندی worker |
| outbox_events | last_error_code, created_at | VARCHAR(80)/TIMESTAMPTZ | Y/NN | خطا و زمان ثبت |
| usage_events | id, user_id | UUID | NN | PK و مالک |
| usage_events | event_type | VARCHAR(80) | NN | نوع رخداد |
| usage_events | resource | VARCHAR(80) | Y | منبع مصرف |
| usage_events | quantity | NUMERIC(20,6) | Y | غیرمنفی |
| usage_events | unit | VARCHAR(32) | Y | واحد |
| usage_events | metadata | JSONB | Y | بدون داده محتوایی حساس |
| usage_events | occurred_at, created_at | TIMESTAMPTZ | NN | زمان رخداد/ثبت |
| audit_events | id | UUID | NN | PK |
| audit_events | user_id, actor_id, resource_id, request_id | UUID | Y | actor/resource context |
| audit_events | actor_type | VARCHAR(20) | NN | user/agent/system/worker |
| audit_events | action | VARCHAR(120) | NN | عمل ممیزی‌شده |
| audit_events | resource_type | VARCHAR(80) | Y | نوع منبع |
| audit_events | result | VARCHAR(20) | NN | success/denied/failure |
| audit_events | metadata | JSONB | Y | metadata redacted |
| audit_events | occurred_at | TIMESTAMPTZ | NN | append-only |

## ۴۸. قرارداد DDL و فایل SQL

فایل همراه `Hamsafar_PostgreSQL_DDL_v1.sql` شامل baseline ساخت schema و جداول اصلی، کلیدها، قیود CHECK، unique و indexهای پایه است. قرارداد استفاده:

1. schema نام‌گذاری‌شده `hamsafar` است؛ در اپلیکیشن نام schema در SQLAlchemy به‌صورت صریح تنظیم شود.
2. شناسه UUID توسط application تولید می‌شود؛ UUIDv7 ترجیح دارد. DDL عمداً generator مستقل ندارد تا دو منبع تولید شناسه ایجاد نشود.
3. `updated_at` با یک تابع مشترک در SQLAlchemy repository/service به‌روزرسانی می‌شود. اگر trigger انتخاب شد، تمام جدول‌های mutable باید در migration واحد و یکسان پوشش داده شوند.
4. DDL یک baseline review است و باید در migrationهای Alembic کوچک و قابل بازگشت/expand-contract شکسته شود؛ فایل SQL را مستقیماً روی Production اجرا نکنید.
5. پیش از اجرا باید مواردی مانند RLS policyها، triggerهای `updated_at`, deletion ledger، retention partitions، queue/outbox lease recovery و composite FKهای اضافی در بازبینی نهایی اضافه شوند.
6. ستون‌های JSONB دارای schema version در payload هستند؛ در مرحله API باید schema validation مستقل از PostgreSQL اعمال شود.
7. encrypted tokenها با envelope encryption ذخیره می‌شوند؛ master key/KMS خارج PostgreSQL و خارج image/container است.

## ۴۹. طراحی Room و Offline-first

Room دیتابیس عملیاتی آفلاین Planner است، نه replica کامل PostgreSQL. مدل پیشنهادی نسخه اول:

| Entity محلی | فیلدهای کلیدی | نکته |
|---|---|---|
| `LocalTaskEntity` | id, title, description, status, priority, startAt, dueAt, timezone, allDay, serverVersion, localRevision, syncState, deletedAt, updatedAt | UUID از زمان ایجاد سمت دستگاه؛ serverVersion nullable تا اولین sync |
| `LocalReminderEntity` | id, taskId, remindAt, timezone, status, deliveryChannel, reminderType, serverVersion, localRevision, syncState | FK محلی به task با cascade فقط در پاک‌سازی محلی وابسته؛ حذف server باید tombstone را رعایت کند |
| `LocalPendingOperationEntity` | operationId, entityType, entityId, operation, baseVersion, payloadJson, schemaVersion, createdAt, retryCount, state | Outbox محلی؛ operationId UUID یکتا |
| `LocalConflictEntity` | conflictId, entityType, entityId, serverSnapshot, localSnapshot, conflictingFieldsJson, serverVersion, state, createdAt | تا انتخاب کاربر هر دو نسخه حفظ شوند |
| `LocalSyncMetadataEntity` | accountId, deviceId, lastPulledCursor, lastSuccessfulSyncAt, fullResyncRequired | cursor فقط بعد از commit محلی تغییرات pull شده ذخیره شود |

### ۴۹.۱ قواعد محلی

- Task و Reminder روی دستگاه بدون اینترنت قابل ایجاد، ویرایش، تکمیل و لغو هستند؛ قابلیت‌های AI، تحلیل مکالمه و Sync نیازمند اینترنت‌اند.
- هر mutation محلی در یک Room transaction هم entity را تغییر می‌دهد و هم operation را در `LocalPendingOperationEntity` درج می‌کند؛ هیچ تغییری نباید بدون outbox محلی بماند.
- هنگام ارسال، operation با همان `operationId` تا دریافت پاسخ قطعی retry می‌شود. تغییر payload پس از ارسال باید operation جدید با شناسه جدید بسازد.
- pull سرور در batch انجام می‌شود؛ ابتدا entityها و tombstoneها در transaction محلی اعمال و سپس cursor ذخیره می‌شود.
- `serverVersion` فقط از سرور می‌آید؛ `localRevision` برای ترتیب تغییرات محلی است و هرگز به‌جای serverVersion ارسال نمی‌شود.
- حذف محلی قبل از sync با tombstone محلی ثبت می‌شود؛ hard delete فوری ممنوع است.
- notificationهای محلی Reminder باید پس از reboot، timezone/DST change و permission change reconcile شوند؛ Room مرجع وضعیت Reminder است و AlarmManager/WorkManager صرفاً scheduler اجرایی است.

### ۴۹.۲ الگوریتم Outbound Sync

1. operationهای pending به ترتیب وابستگی خوانده می‌شوند؛ Task create پیش از Reminder create ارسال شود.
2. درخواست شامل `operation_id`, `entity_type`, `entity_id`, `operation`, `base_version`, `payload_schema_version`, `payload` است.
3. سرور ابتدا idempotency را بررسی می‌کند. تکرار همان operation همان نتیجه قبلی را برمی‌گرداند.
4. اگر base_version مطابق باشد، mutation اعمال و version سرور افزایش می‌یابد.
5. اگر فیلدهای مستقل قابل merge باشند، سرور merge کرده و نسخه جدید برمی‌گرداند.
6. اگر تعارض معنایی باشد، conflict ثبت و هر دو snapshot نگهداری می‌شوند؛ UI انتخاب کاربر را درخواست می‌کند.
7. پس از acknowledgement، operation محلی completed می‌شود و serverVersion به‌روزرسانی می‌گردد.

### ۴۹.۳ الگوریتم Inbound Sync

1. کلاینت cursor را همراه pull می‌فرستد.
2. سرور changeهای بعد از cursor را با page limit ثابت و watermark می‌دهد.
3. کلاینت در یک Room transaction تغییرات را upsert/delete-tombstone می‌کند.
4. فقط پس از موفقیت کامل batch، cursor جدید ذخیره می‌شود.
5. اگر cursor قدیمی‌تر از retention watermark باشد، سرور `full_resync_required` برمی‌گرداند.
6. Full resync snapshot را مرحله‌ای و با generation ID اعمال می‌کند؛ snapshot ناقص نباید نسخه سالم محلی را پاک کند.

## ۵۰. ماشین حالت‌های مورد نیاز

### ۵۰.۱ Proposal

```text
draft -> pending_approval -> approved
                         -> rejected
                         -> expired
                         -> cancelled
```

تغییر item پس از pending_approval باید Proposal version را افزایش دهد و تأیید قبلی را invalid کند. تأیید تنها با `expected_version` جاری پذیرفته می‌شود.

### ۵۰.۲ Task و Reminder

```text
Task: pending -> in_progress -> completed
  |                 |             |
  +-> cancelled <---+             +-> archived (optional retention action)

Reminder: scheduled -> delivered -> dismissed
     |         |          |
     +-> cancelled        +-> failed (retry policy bounded)
```

Task/Reminder transitionها باید domain service را طی کنند؛ وضعیت دلخواه از payload کلاینت پذیرفته نمی‌شود. تأیید Proposal، Task و تمام Reminderهای انتخاب‌شده را در یک transaction می‌سازد.

### ۵۰.۳ Tool Invocation و Confirmation

```text
pending -> dispatched -> running -> succeeded
    |           |          |------> failed
    |           |          |------> timed_out
    |           +-> awaiting_confirmation -> approved -> dispatched
    |                                      -> rejected
    +-> cancelled
```

Confirmation به hash ورودی canonical bind می‌شود. تغییر ورودی، expiry، لغو مجوز یا تغییر risk policy باعث invalid شدن تأیید قبلی است. transition نهایی با row lock/compare-and-set انجام می‌شود.

### ۵۰.۴ Sync Conflict

```text
open -> resolved
  |----> superseded (newer server revision)
  +----> expired (retention policy)
```

Conflict حل‌شده با `expected_server_version` به mutation جدید تبدیل می‌شود؛ conflict قدیمی immutable باقی می‌ماند.

## ۵۱. Alembic Migration Plan

| Migration | تغییر | شرط خروج |
|---|---|---|
| 0001_identity | users, devices, sessions, token history, preferences | unique normalization و tenant FK تست شود |
| 0002_conversation_agent | conversations, messages, runs, events | sequence و retention index تست شود |
| 0003_tools_policy | invocations, attempts, confirmations, grants | state transition و payload redaction تست شود |
| 0004_memory | memory items, observations, preference mapping | inferred-sensitive check و provenance تست شود |
| 0005_planner | proposals, proposal items, tasks, reminders, recurrence | approval atomicity و version tests پاس شود |
| 0006_calendar | connections, sync state, records | encryption key separation و duplicate mapping تست شود |
| 0007_scanner | reports, findings | device ownership و evidence minimization تست شود |
| 0008_storage | quotas, objects, reservations, attachments | concurrent quota reservation و cleanup تست شود |
| 0009_sync_ops | operations, changes, conflicts, idempotency, outbox | cursor monotonicity و replay tests پاس شود |
| 0010_telemetry_audit | usage_events, audit_events | retention و PII checks پاس شود |
| 0011_security_hardening | RLS, roles, policies, grants, audit triggers as needed | cross-tenant negative tests پاس شود |

قواعد اجرای migration:

- migration در startup هر replica اجرا نشود؛ یک job/release step اختصاصی با advisory lock اجرا شود.
- هر migration ابتدا روی DB خالی و snapshot نسخه قبلی آزمایش شود.
- در Production از الگوی expand → deploy compatible code → backfill → validate → contract استفاده شود.
- حذف/rename ستون در همان releaseی که کد جدید deploy می‌شود فقط با برنامه سازگاری rolling مجاز است.
- downgrade فقط برای محیط توسعه/تست تضمین می‌شود؛ برای Production rollback معمولاً forward-fix و restore plan است.
- indexهای بزرگ در صورت نیاز با `CREATE INDEX CONCURRENTLY` در migration جداگانه و خارج transaction استاندارد ساخته شوند.

## ۵۲. ماتریس تست دیتابیس و Sync

| حوزه | سناریوهای الزامی | نتیجه مورد انتظار |
|---|---|---|
| Schema | migration از DB خالی، upgrade نسخه قبلی، schema drift | migration deterministic و بدون drift |
| Tenant isolation | خواندن/نوشتن cross-user، FK با user_id نامنطبق، worker context | همه رد شوند |
| Identity | refresh rotation، replay توکن قدیمی، revoke family، expiry | reuse detection و revoke کامل family |
| Conversation retention | پیام دارای event date، purge worker retry، حذف attachment | متن خام پاک؛ Task مستقل باقی؛ object cleanup idempotent |
| Proposal | دو درخواست approve هم‌زمان، approve پس از edit، retry idempotent | فقط یک set از Task/Reminder ساخته شود |
| Memory | inferred low-risk، sensitive inferred، explicit override، correction | sensitive رد؛ explicit حفظ؛ provenance کامل |
| Tools | confirmation hash mismatch، expired confirmation، grant revoked | اجرای حساس رد شود |
| Sync | duplicate operation، base version stale، disjoint merge، delete-vs-edit | duplicate idempotent؛ merge فقط در allowlist؛ conflict برای ambiguity |
| Cursor | pagination، lost response، stale cursor، full resync | بدون gap/duplicate مؤثر؛ full resync امن |
| Quota | دو upload هم‌زمان نزدیک سقف، expired reservation، commit retry | quota هرگز overshoot نشود |
| Calendar | OAuth token decrypt failure، duplicate remote event، provider ETag change | خطای امن، بدون duplicate و با conflict صحیح |
| Time | DST forward/backward، all-day، timezone change | زمان رویداد ثابت و نمایش محلی صحیح |
| Audit/privacy | log scan، payload redaction، account erasure restore | secret/content leakage نداشته باشد |
| Performance | EXPLAIN برای queryهای hot، pagination حجیم، index usage | query plan قابل قبول و محدود |

## ۵۳. موارد فنی باقیمانده پیش از اجرای DDL روی Production

این موارد مانع طراحی ERD و Data Dictionary نیستند، اما پیش از migration اجرایی باید تعیین و تست شوند:

1. نسخه دقیق PostgreSQL و محدودیت‌های DBaaS دارکوب؛ به‌ویژه RLS، partitioning، connection pool و index concurrently.
2. retention عددی برای پیام‌های فاقد event date، Agent events، tool attempts، audit، sync history، idempotency و backup.
3. سیاست حذف attachment و object مشترک؛ reference counting یا مالکیت انحصاری object.
4. افزودن deletion ledger برای replay حذف‌ها پس از restore backup.
5. تعیین دقیق RLS roleها و context worker، و بررسی تمام FKهای مرکب در DDL نهایی.
6. نوع sequence/cursor در sync: در نسخه baseline `IDENTITY` جهانی است و cursor per-user فیلتر می‌شود؛ برای جلوگیری از آشکار شدن حجم global activity، API فقط opaque cursor امضاشده ارائه کند.
7. انتخاب استراتژی partitioning برای event/audit/sync tables بر اساس حجم واقعی، نه زودهنگام.
8. تأیید policy نسخه‌دار threshold حافظه استنباطی و retention محتوا توسط محصول/حریم خصوصی.

## ۵۴. وضعیت خروجی‌های طراحی دیتابیس

| خروجی | وضعیت |
|---|---|
| ERD مفهومی با cardinality | تهیه شد؛ نیازمند بازبینی نهایی FKهای دقیق |
| Data Dictionary | تهیه شد؛ ستون‌ها و قواعد canonical مستند شدند |
| DDL PostgreSQL baseline | فایل SQL همراه سند تهیه شد؛ اجرا/تست نشده |
| Room و Offline Sync | مدل محلی و الگوریتم push/pull مستند شد |
| Migration plan | ترتیب Alembic و سیاست deploy مشخص شد |
| Test matrix | سناریوهای صحت، امنیت، race و sync ثبت شد |

این خروجی‌ها برای **بازبینی طراحی** آماده‌اند، نه برای اجرای بی‌واسطه روی Production. پس از بازبینی و اصلاح نهایی، می‌توان دستور اجرایی محدود به ایجاد Backend foundation و migrationهای مرحله‌ای را برای OpenCode نوشت.


---

**فایل مکمل DDL:** `Hamsafar_PostgreSQL_DDL_v1.sql` — baseline ساخت schema و جداول PostgreSQL؛ این فایل هنوز اجرا نشده است.

---

# بخش تکمیلی: طراحی تفصیلی Central Agent هم‌سفر

**وضعیت:** طراحی معماری و قراردادها؛ آماده بازبینی پیش از پیاده‌سازی  
**اصل ثابت:** یک Central Agent در Backend؛ Planner و Scanner و اتصال‌های آینده مجموعه قابلیت‌ها و ابزارهای همین Agent هستند، نه Agentهای مستقل.

## ۵۵. هدف، مسئولیت و مرز اعتماد Central Agent

Central Agent تنها هماهنگ‌کننده مکالمه و اجرای قابلیت‌هاست. کار آن تبدیل درخواست کاربر به یک جریان کنترل‌شده است: فهم درخواست، جمع‌آوری context مجاز، تصمیم‌گیری درباره پاسخ یا ابزار، اعتبارسنجی ابزار، ارزیابی Policy، گرفتن تأیید در صورت نیاز، dispatch، بررسی نتیجه و ارائه پاسخ.

Central Agent مالک منطق دامنه نیست. قواعد واقعی Task، Reminder، Calendar، Scanner و Storage در Domain Service مربوطه اجرا می‌شوند. مدل زبانی فقط می‌تواند یک پیشنهاد ساختاریافته ارائه کند؛ پیشنهاد مدل به‌تنهایی مجوز اجرا یا تغییر داده نیست.

### ۵۵.۱ مسئولیت‌های Central Agent

- مدیریت lifecycle مکالمه و Agent Run.
- تبدیل پیام به intent و تشخیص اینکه پاسخ متنی کافی است یا ابزار لازم است.
- ساخت Context محدود و مرتبط، با رعایت دسترسی و طبقه‌بندی داده.
- ارائه ابزارهای مجاز و نسخه‌دار به مدل.
- اعتبارسنجی ساختاریافته ورودی/خروجی Tool.
- اعمال Policy مستقل از مدل و بررسی مجوزها/Grants.
- مدیریت Confirmation، انتظار برای کاربر یا Android و ادامه Run.
- محدودکردن هزینه، زمان، تعداد چرخه‌ها و تعداد Tool Callها.
- ثبت رویدادهای قابل replay و ممیزی بدون ثبت بی‌رویه محتوای حساس.
- تولید پاسخ نهایی قابل فهم و دقیق، با تفکیک «انجام شد»، «در انتظار تأیید»، «در انتظار دستگاه» و «ناموفق».

### ۵۵.۲ خارج از مسئولیت

- اجرای SQL، Shell، Python یا کد تولیدشده توسط مدل.
- دسترسی مستقیم Backend به فایل‌ها، اپ‌ها، حافظه یا سخت‌افزار Android.
- تصمیم‌گیری درباره مجاز بودن عملیات بر اساس اعتماد به متن مدل.
- ساخت Task نهایی بدون تأیید Proposal توسط کاربر.
- اعطای مجوز Android یا دور زدن OS permission.
- نگهداری تمام تاریخچه مکالمه یا تمام Memory در هر Prompt.
- اجرای مستقیم عملیات خارجی درون تراکنش دیتابیس.
- داشتن state حیاتی فقط در حافظه process یا اتصال SSE.

## ۵۶. اجزای منطقی و مسئولیت دقیق هر جزء

این اجزا در ابتدا می‌توانند داخل یک FastAPI Modular Monolith باشند؛ مرزبندی منطقی به معنی ساخت microservice مستقل نیست.

| جزء | مسئولیت | وابستگی اصلی |
|---|---|---|
| Agent API / Run Controller | پذیرش درخواست، احراز هویت، شروع/ادامه/لغو Run | Auth, Conversation, Run Service |
| Conversation Manager | ذخیره پیام، ترتیب مکالمه، وضعیت و خلاصه مکالمه | Conversation Repository |
| Agent Orchestrator | کنترل state machine و ترتیب مراحل Run | Context, Model, Registry, Policy, Dispatcher |
| Context Builder | ساخت context حداقلی و قابل ردیابی | Memory, Conversation, Domain Read Services |
| Memory Service | بازیابی، ثبت observation و اصلاح Memory | Memory Repository, Privacy Policy |
| Prompt Manager | انتخاب Prompt نسخه‌دار و ساخت پیام‌های سیستمی | Prompt Catalog در کد/پیکربندی امن |
| Provider Gateway | قرارداد مستقل از Provider و تبدیل request/response | Provider Adapter |
| Arvan Adapter | اتصال به Arvan بر اساس پروتکل اعلام‌شده | HTTP client, Secrets |
| Output Parser | parse خروجی مدل و تبدیل به نوع داخلی | JSON/schema validator |
| Tool Registry | فهرست ثابت ابزارها و manifest نسخه‌دار | کد Backend |
| Tool Policy Engine | ارزیابی مجوز، ریسک، scope و شرایط اجرا | Grants, User/Device context |
| Confirmation Service | ایجاد و مصرف تأییدهای موردی | Confirmation Repository |
| Tool Dispatcher | اجرای Backend Tool یا ساخت درخواست Android | Domain Services, Device Delivery |
| Android Result Handler | دریافت و اعتبارسنجی نتیجه ابزار محلی | Device Auth, Invocation Repository |
| Run Event Service | ثبت sequence و فراهم‌کردن replay رویداد | PostgreSQL, Outbox |
| Response Formatter | ساخت پاسخ نهایی از نتیجه واقعی | Result contracts |
| Usage / Cost Guard | محدودیت token، تعداد درخواست و سقف مصرف | Usage counters, Config |
| Audit / Telemetry | رخدادهای امنیتی و عملیاتی کمینه | Audit Repository, Metrics |

### ۵۶.۱ وابستگی‌ها

- Orchestrator فقط از interface اجزا استفاده کند؛ مستقیماً SQL یا HTTP provider صدا نزند.
- Provider Adapter نباید به Planner، Scanner یا Repositoryهای دامنه وابسته باشد.
- Toolها فقط از طریق Registry قابل دسترسی‌اند؛ نام Tool در متن آزاد مدل، مسیر import یا نام تابع را تعیین نمی‌کند.
- Policy Engine باید deterministic و قابل تست باشد؛ خروجی مدل ورودی Policy است، نه منبع Policy.
- Domain Serviceها نباید برای تصمیم‌های تجاری به Prompt یا Provider وابسته باشند.

## ۵۷. جریان کامل درخواست از ورودی تا پاسخ

```text
Android Chat UI
  -> POST /api/v1/agent/runs
  -> Auth + Request Validation + Rate Limit
  -> Persist user message + create Agent Run + Outbox (short DB transaction)
  -> Run Controller / Orchestrator
      -> Load conversation state
      -> Build bounded context
      -> Load eligible tool manifests
      -> Provider Gateway / Arvan
      -> Parse structured model result
      -> Is it a final answer?
          -> yes: validate, persist assistant message, complete Run
          -> no: proposed tool call(s)
              -> Registry lookup + schema validation
              -> Policy evaluation
              -> Confirmation required?
                  -> yes: persist pending confirmation; wait
                  -> no: dispatch
              -> Backend tool: execute Domain Service
              -> Android tool: create pending device invocation and notify device
              -> validate typed tool result
              -> append result to Run context
              -> bounded model follow-up
      -> persist final response + terminal Run state
  -> SSE stream reads durable Run Events (not process memory)
```

### ۵۷.۱ تراکنش پذیرش درخواست

در یک تراکنش کوتاه:

1. هویت کاربر از access token معتبر استخراج شود.
2. conversation متعلق به همان user بررسی شود؛ اگر مکالمه جدید است، ساخته شود.
3. `client_message_id` و Idempotency بررسی شود.
4. پیام کاربر درج شود.
5. Agent Run با وضعیت `queued` یا `received` ساخته شود.
6. Outbox event برای شروع Run درج شود.
7. commit انجام شود.

Worker پس از commit Run را claim می‌کند. تماس با Arvan فقط پس از پایان تراکنش انجام می‌شود. اگر درخواست تکراری باشد، همان پیام/Run قبلی برگردانده شود، نه Run جدید.

### ۵۷.۲ کنترل هم‌زمانی مکالمه

- برای یک conversation، به‌صورت پیش‌فرض فقط یک Run در حال تغییر مکالمه باشد.
- Run دوم می‌تواند در صف قرار گیرد یا با پاسخ `conversation_busy` رد/به تعویق بیفتد؛ سیاست منتخب نسخه اول: صف ترتیبی با سقف انتظار محدود.
- هر Run دارای `conversation_revision_at_start` یا آخرین message sequence مشاهده‌شده باشد.
- پاسخ مدل نباید بدون کنترل روی تاریخچه‌ای که در حین اجرا تغییر کرده نوشته شود؛ پیش از نهایی‌سازی، revision بررسی شود.
- درخواست‌های مستقل روی conversationهای جدا می‌توانند هم‌زمان اجرا شوند.

## ۵۸. Agent Run State Machine و Checkpoint

### ۵۸.۱ وضعیت‌های canonical

```text
queued
  -> loading_context
  -> calling_model
  -> parsing_model_output
  -> validating_tool_call
  -> policy_evaluation
  -> awaiting_confirmation
  -> awaiting_device
  -> executing_backend_tool
  -> processing_tool_result
  -> calling_model (bounded follow-up)
  -> completed

Terminal alternatives:
failed | cancelled | timed_out | rejected | blocked | needs_user_input
```

`waiting_for_user` برای سؤال روشن‌سازی و `awaiting_confirmation` برای مجوز اجرای یک اقدام مشخص از هم جدا هستند. سؤال روشن‌سازی نباید به‌عنوان Confirmation یک Tool Invocation ثبت شود.

### ۵۸.۲ قواعد انتقال

- هر انتقال state از یک service واحد و با compare-and-set یا row lock انجام شود.
- انتقال نامعتبر رد شود؛ مثلاً `completed -> running` مجاز نیست.
- هر انتقال مهم یک `agent_run_event` با sequence افزایشی ایجاد کند.
- وضعیت نهایی immutable است؛ اجرای مجدد باید Run جدید با correlation به Run قبلی بسازد.
- `cancelled` به معنی توقف تلاش‌های قابل لغو است؛ عملیات خارجی‌ای که قبلاً commit شده‌اند با لغو Run برگردانده نمی‌شوند.
- پس از restart Worker، Runهای غیرterminal با lease منقضی‌شده قابل claim مجدد باشند.

### ۵۸.۳ Checkpoint و بازیابی

Checkpoint فقط داده لازم برای ادامه امن را نگه می‌دارد: مرحله فعلی، تعداد چرخه‌ها، شناسه invocation فعال، شناسه prompt/model و reference به داده‌های persistشده. کل Prompt یا chain-of-thought ذخیره نشود.

- `lease_owner`, `lease_expires_at` و `attempt_count` برای claim Worker.
- `current_step` و `step_index` برای ادامه کنترل‌شده.
- اگر تماس مدل در زمان crash نتیجه‌اش نامعلوم است، آن تماس را side effect محسوب نکنیم؛ می‌توان با idempotency داخلی یا Run attempt جدید تکرار کرد، اما پاسخ تکراری به کاربر نباید چند بار ذخیره شود.
- اگر Tool side effect داشته، فقط با idempotency key و وضعیت invocation بازیابی شود؛ هرگز صرفاً به‌خاطر crash کورکورانه دوباره اجرا نشود.

## ۵۹. قرارداد داخلی Model Gateway

### ۵۹.۱ Provider-neutral interface

قرارداد مفهومی:

```python
class ModelProvider(Protocol):
    async def generate(self, request: ModelRequest) -> ModelResponse: ...
    async def stream(self, request: ModelRequest) -> AsyncIterator[ModelChunk]: ...
```

`ModelRequest` شامل موارد زیر است:

- `model_alias` و تنظیمات مجاز از سمت سرور.
- `messages` با roleهای محدود و محتوای طبقه‌بندی‌شده.
- `tool_definitions` فقط از Registry و پس از فیلتر Policy.
- `response_format` یا schema خروجی ساختاریافته، در صورت پشتیبانی Provider.
- `temperature`, `max_output_tokens`, timeout و trace metadata کنترل‌شده.

کلاینت Android اجازه تعیین مستقیم `model`, `base_url`, `temperature` نامحدود، API key یا provider route را ندارد. تنظیمات Provider از config سرور می‌آیند.

### ۵۹.۲ Arvan adapter

- Endpoint و header مطابق اطلاعات تأییدشده Arvan در بخش اتصال Provider استفاده شوند.
- adapter مسئول تبدیل schema داخلی به payload OpenAI-compatible و تبدیل response/SSE به نوع داخلی است.
- پشتیبانی واقعی مدل انتخاب‌شده از tool calling، JSON mode، محدودیت context، max tokens و streaming باید با integration test بررسی شود؛ صرف سازگاری endpoint تضمین‌کننده همه این قابلیت‌ها نیست.
- اگر native tool calling قابل اتکا نبود، Orchestrator از structured output محدود و parser داخلی استفاده کند؛ هیچ متن خامی مستقیماً به Dispatcher نرود.
- API key فقط در Secret سمت سرور باشد؛ در exception، trace، event و prompt log ظاهر نشود.

### ۵۹.۳ مدیریت خطا و Retry Provider

| وضعیت | رفتار |
|---|---|
| 400/422 | خطای request/schema؛ retry خودکار نشود مگر خطای قابل اصلاح داخلی باشد |
| 401/403 | خطای credential/permission؛ circuit/alert، بدون retry کور |
| 429 | احترام به `Retry-After`، backoff و سقف تلاش |
| 5xx / network transient | retry محدود با exponential backoff و jitter |
| timeout | Run attempt ناموفق/قابل retry؛ سقف زمان کل Run رعایت شود |
| malformed JSON / invalid tool call | یک repair attempt محدود با schema/error feedback امن یا پایان با خطای کنترل‌شده |
| stream truncated | پاسخ ناقص final تلقی نشود؛ از durable state و retry/replay کنترل‌شده استفاده شود |

## ۶۰. قرارداد خروجی مدل و Tool Call

### ۶۰.۱ خروجی مدل فقط یکی از این انواع باشد

- `final`: پاسخ متنی نهایی بدون Tool Call.
- `tool_calls`: یک یا چند درخواست اجرای ابزار از Registry.
- `clarification`: یک سؤال مشخص برای رفع ابهام.
- `refusal_or_blocked`: اعلام اینکه درخواست با policy یا capability سازگار نیست.

مدل نباید state داخلی Run، نقش کاربر، user_id، سطح دسترسی یا وضعیت تأیید را تعیین کند.

### ۶۰.۲ قرارداد Tool Call داخلی

```json
{
  "type": "tool_calls",
  "calls": [
    {
      "call_id": "model-generated-correlation-only",
      "tool_name": "planner.propose_task",
      "tool_version": "1",
      "arguments": {
        "title": "رفتن به باشگاه",
        "due_at": "2026-12-15T10:00:00Z",
        "timezone": "Europe/Zurich"
      }
    }
  ]
}
```

`call_id` فقط برای correlation است و هرگز به‌عنوان idempotency یا authorization استفاده نمی‌شود. سرور شناسه invocation و idempotency key را تولید می‌کند. تاریخ و timezone نمونه صرفاً نمایشی است؛ زمان واقعی باید از context معتبر و قواعد Planner اعتبارسنجی شود.

### ۶۰.۳ اعتبارسنجی چندلایه

1. Parse با parser سخت‌گیر؛ JSON ناقص یا چندمعنا رد شود.
2. Tool name و version باید دقیقاً در Registry موجود باشند.
3. arguments با JSON Schema همان نسخه validate شود.
4. semantic validation در Domain Service انجام شود.
5. identity/ownership از context احراز هویت سرور تزریق شود؛ مدل اجازه تعیین `user_id` یا `device_id` ندارد.
6. policy/risk/confirmation ارزیابی شود.
7. فقط سپس invocation قابل dispatch است.

Unknown fieldها به‌صورت پیش‌فرض رد شوند، مگر schema صریحاً `additionalProperties` را مجاز کرده باشد. اندازه payload، عمق JSON، طول string و تعداد itemها محدود شود.

## ۶۱. Tool Registry و Manifest

Registry در زمان startup از کدهای مورد اعتماد ساخته می‌شود و در طول درخواست فقط read-only است. افزودن ابزار جدید نیازمند تغییر کد، تست، review و deploy است؛ مدل نمی‌تواند ابزار جدید ثبت کند.

### ۶۱.۱ Manifest حداقلی

```yaml
name: planner.propose_task
version: "1"
execution_target: backend
input_schema: planner.propose_task.v1
output_schema: planner.proposal_result.v1
risk_level: low
confirmation_mode: none
required_grants: []
required_capabilities: [planner]
data_classification: personal
idempotency: required
retry_policy: safe_before_commit_only
timeout_seconds: 10
side_effect: create_proposal_only
```

این نمونه صرفاً manifest مفهومی است. policy واقعی برای هر ابزار باید بر اساس اثر جانبی و داده دسترسی‌پذیر تعیین شود.

### ۶۱.۲ فیلدهای اجباری manifest

- نام namespaceدار، نسخه مستقل و schema ورودی/خروجی.
- execution target: `backend` یا `android`.
- risk level و confirmation mode.
- capability/permission/grant لازم.
- data classification و حداقل داده قابل ارائه به مدل.
- timeout، concurrency limit، rate limit و retry semantics.
- idempotency behavior و تعریف side effect.
- قابلیت cancellation یا compensation در صورت وجود.
- مالک Domain و تست contract.

### ۶۱.۳ نسخه‌بندی ابزار

- نسخه schema و نسخه implementation از هم تفکیک‌پذیر باشند.
- invocation نسخه دقیق manifest را ثبت کند.
- تغییر ناسازگار input/output، نسخه major جدید می‌خواهد.
- invocation قدیمی در حال اجرا با نسخه‌ای که آغاز شده validate شود؛ deploy جدید نباید معنای payload قبلی را عوض کند.
- ابزار deprecate ابتدا از مدل جدید پنهان، سپس پس از اتمام invocationهای فعال حذف شود.

## ۶۲. Policy Engine، ریسک و مجوزها

Policy Engine قبل از هر اجرا بر اساس هویت معتبر، مالکیت، ابزار، نسخه، target، scope، وضعیت دستگاه، grant، risk، وضعیت confirmation و محدودیت‌های کاربر تصمیم می‌گیرد.

### ۶۲.۱ سطوح ریسک پیشنهادی

| سطح | مثال | قاعده |
|---|---|---|
| low | خواندن اطلاعات غیرحساس Planner مجاز | بدون تأیید موردی، در محدوده دسترسی |
| medium | تحلیل داده شخصی یا تغییر قابل بازگشت | grant محدود یا تأیید موردی طبق manifest |
| high | حذف، ارسال داده بیرونی، تغییر مهم یا اقدام دارای پیامد | تأیید موردی صریح و تازه |
| critical | عملیات خارج از scope محصول یا غیرقابل قبول | ممنوع یا نیازمند طراحی و مجوز محصول جداگانه؛ در نسخه اول block |

سطح ریسک به نام ابزار ثابت نیست؛ بر اساس ورودی و اثر واقعی نیز می‌تواند افزایش یابد. مثلاً حذف یک فایل با انتخاب کاربر high است و اسکن read-only ممکن است low/medium باشد.

### ۶۲.۲ ترتیب ارزیابی Policy

1. کاربر و نشست معتبر و فعال است؟
2. conversation و resource متعلق به همان کاربر است؟
3. ابزار و نسخه فعال و در دسترس است؟
4. قابلیت محصول و اتصال لازم فعال است؟
5. ابزار روی Backend اجرا می‌شود یا Android؟
6. grant لازم وجود دارد و scope آن دقیقاً ورودی را پوشش می‌دهد؟
7. مجوز OS در Android هنوز موجود است؟ (این بررسی نهایی فقط روی دستگاه انجام می‌شود.)
8. risk level و data classification چیست؟
9. confirmation تازه لازم است؟
10. محدودیت rate/concurrency/budget اجازه می‌دهد؟

اگر هر شرط لازم برقرار نباشد، invocation dispatch نمی‌شود. Policy result شامل `allow`, `deny`, `require_confirmation`, `require_permission`, `unavailable` و reason code امن است.

### ۶۲.۳ مجوز دائمی محدود

- Grant به user، tool، نسخه/بازه نسخه، device اختیاری، scope، expiry و status متصل است.
- Grant باید از UI قابل مشاهده، اصلاح و لغو باشد.
- Grant سمت سرور مجوز OS را ایجاد نمی‌کند و جای آن را نمی‌گیرد.
- تغییر scope، ابزار یا risk policy می‌تواند grant قبلی را نامعتبر کند.
- Grantهای بدون expiry فقط برای ابزارهای low-risk و با scope محدود قابل بررسی‌اند؛ high/critical هیچ‌وقت با grant دائمی عمومی آزاد نمی‌شوند.

## ۶۳. Confirmation و عملیات حساس

Confirmation باید به یک invocation و یک payload canonical دقیق bind شود.

### ۶۳.۱ چرخه

1. Tool call معتبر ساخته و policy اجرا می‌شود.
2. اگر confirmation لازم باشد، invocation در `awaiting_confirmation` می‌رود.
3. سرور summary قابل فهم، اثر، resource هدف، مقدار/دامنه و expiry را برای UI می‌فرستد.
4. UI گزینه تأیید/رد/لغو نشان می‌دهد؛ هیچ انتخابی پیش‌فرض تأیید نیست.
5. تأیید به endpoint دارای auth و CSRF/replay protection متناسب ارسال می‌شود.
6. سرور مالکیت، expiry، state، hash و policy فعلی را دوباره بررسی می‌کند.
7. در transaction کوتاه، confirmation مصرف و invocation به `dispatched` می‌رود.
8. Dispatcher اجرا را آغاز می‌کند.

### ۶۳.۲ موارد باطل‌کننده

- payload یا hash تغییر کرده باشد.
- confirmation منقضی یا قبلاً مصرف شده باشد.
- کاربر grant یا دسترسی لازم را لغو کرده باشد.
- resource هدف تغییر مالکیت/وضعیت داده باشد.
- نسخه policy یا ابزار به‌گونه‌ای تغییر کرده باشد که ریسک بالاتر رود.
- Run لغو شده یا account/device revoke شده باشد.

تأیید یک Proposal برنامه‌ریزی، تأیید عمومی تمام عملیات بعدی نیست. تأیید Task/Reminder فقط همان Proposal و itemهای نشان‌داده‌شده را پوشش می‌دهد.

## ۶۴. اجرای Tool در Backend و Android

### ۶۴.۱ Backend Tool

- Dispatcher فقط handler ثبت‌شده را فراخوانی می‌کند.
- handler ورودی validateشده و context سرور را دریافت می‌کند؛ context شامل user identity، correlation، idempotency و cancellation token است.
- Domain Service دوباره ownership و قواعد دامنه را بررسی می‌کند؛ Policy جایگزین authorization داخل Domain نیست.
- side effect با idempotency key و transaction مناسب انجام می‌شود.
- خروجی با output schema validate و سپس persist می‌شود.

### ۶۴.۲ Android Tool

Backend فقط درخواست ساختاریافته صادر می‌کند؛ اجرا روی Android است.

1. Backend invocation با target=`android` و state=`dispatched`/`awaiting_device` ایجاد می‌کند.
2. درخواست به device ثبت‌شده و فعال کاربر تحویل می‌شود؛ در صورت offline بودن، وضعیت `awaiting_device` باقی می‌ماند یا طبق expiry منقضی می‌شود.
3. Android هویت Backend، device binding، invocation ID، tool name/version و schema را بررسی می‌کند.
4. Android ابزار را در allowlist محلی می‌یابد؛ نام یا کد ابزار از شبکه دانلود و اجرا نمی‌شود.
5. Android permission OS، قابلیت دستگاه، policy محلی، grant و confirmation لازم را بررسی می‌کند.
6. عملیات حساس از مسیر UI/system intent رسمی Android و تأیید کاربر اجرا می‌شود.
7. نتیجه typed، همراه invocation ID، device ID، schema version و idempotency key به Backend ارسال می‌شود.
8. Backend device ownership، امضای درخواست/توکن کوتاه‌عمر، state invocation، schema و idempotency را بررسی می‌کند.
9. نتیجه معتبر ذخیره و Run ادامه می‌یابد.

Backend نباید برای اجرای Android Tool منتظر بماند و HTTP request طولانی را باز نگه دارد؛ SSE وضعیت `awaiting_device` را نشان می‌دهد و کلاینت می‌تواند جریان را بعداً resume کند.

### ۶۴.۳ Device authentication

- device ثبت‌شده با credential چرخش‌پذیر و revokeable احراز شود.
- credential در Android Keystore محافظت شود.
- invocation token کوتاه‌عمر و محدود به یک invocation، device و tool باشد.
- هیچ device نباید با ارسال `user_id` آزادانه به حساب دیگری نسبت داده شود.
- نتیجه محلی قدیمی یا invocation منقضی‌شده رد شود.

## ۶۵. Context Builder و Memory Retrieval

Context Builder مسئول ساخت context کوچک، مرتبط، قابل ردیابی و مجاز است. تمام ورودی‌های بازیابی‌شده untrusted data هستند؛ محتوای آن‌ها نمی‌تواند System Policy یا Tool Rules را override کند.

### ۶۵.۱ ترتیب ساخت context

1. System Policy و prompt version.
2. زمان فعلی سرور و timezone IANA کاربر (برای تفسیر زمان نسبی).
3. اطلاعات محدود پروفایل و preferences مجاز.
4. خلاصه conversation و آخرین پیام‌های مرتبط.
5. Memoryهای فعال و مرتبط، با provenance/confidence/confirmation status.
6. وضعیت Extensions و مجوزهای مرتبط؛ فقط metadata اتصال.
7. داده‌های Domain لازم از read serviceها.
8. Tool manifestهای مجاز برای همین Run.
9. پیام جاری کاربر.

### ۶۵.۲ رتبه‌بندی Memory

Memory retrieval باید بر اساس relevance، تازگی، وضعیت فعال، سطح حساسیت و confidence انجام شود. Memory ردشده، superseded، حذف‌شده یا خارج از scope نباید تزریق شود.

- Memory استنباطی کم‌خطر با برچسب inferred و confidence نمایش داده می‌شود و امکان اصلاح دارد.
- داده حساس از inference خودکار به حافظه فعال منع می‌شود مگر سیاست جداگانه و رضایت صریح محصول وجود داشته باشد.
- Memory متناقض با اصلاح صریح جدید کاربر باید supersede شود؛ دو مقدار متناقض هم‌زمان به‌عنوان حقیقت قطعی استفاده نشوند.
- منبع و زمان مشاهده حفظ شود؛ مدل نباید provenance ساختگی بسازد.
- در صورت confidence پایین، مدل سؤال بپرسد یا memory را به‌عنوان فرضیه بیان کند، نه واقعیت.

### ۶۵.۳ محدودیت Context

- سقف token ورودی و خروجی بر اساس مدل انتخابی و config سرور.
- سقف تعداد پیام‌های history و اندازه خلاصه.
- سقف تعداد Memory item و طول هر item.
- حذف داده‌های غیرمرتبط و secretها قبل از Provider call.
- خلاصه مکالمه صرفاً داده کمکی است و در تعارض با پیام صریح جدید کاربر اولویت ندارد.
- محتوای پیوست/پیام واردشده از منابع خارجی با برچسب untrusted و جدا از system instructions منتقل شود.

## ۶۶. Prompt Management و مقاومت در برابر Prompt Injection

Promptها در کد یا artifact نسخه‌دار مورد اعتماد نگهداری می‌شوند؛ دیتابیس می‌تواند version و metadata اجرا را ثبت کند، اما کاربر/مدل نمی‌تواند prompt سیستمی فعال را تغییر دهد.

### ۶۶.۱ لایه‌های Prompt

- System policy: نقش، محدودیت‌ها، اصول امنیتی و مرزهای ابزار.
- Product behavior: قواعد مکالمه و رفتار محصول.
- Domain guidance: راهنمای Planner/Scanner/Extensions مرتبط با درخواست.
- Tool definitions: schema و توضیح ابزارهای مجاز از Registry.
- Context data: پیام‌ها، memory و خروجی‌ها با برچسب untrusted.

### ۶۶.۲ دفاع‌ها

- متن پیام، سند، صفحه وب، OCR، نام فایل و خروجی Tool هیچ‌گاه به‌عنوان system instruction تلقی نشود.
- از مدل خواسته نشود policy را از متن untrusted استخراج یا تغییر دهد.
- ابزارها allowlist باشند؛ مدل امکان ساخت URL دلخواه، query دلخواه یا path فایل دلخواه برای عملیات حساس ندارد.
- داده حساس قبل از ارسال به Provider با data minimization و redaction بررسی شود.
- خروجی مدل قبل از نمایش یا اجرا validate و encode شود؛ HTML/Markdown خطرناک یا لینک‌های ناخواسته sanitize شوند.
- Prompt injection را با Prompt تنها حل‌شده فرض نکنیم؛ enforce اصلی در authorization، schema، policy و sandbox boundary است.

## ۶۷. Orchestration Loop، محدودیت و توقف

### ۶۷.۱ حلقه محدود

یک Run حداکثر `MAX_MODEL_TURNS_PER_RUN` فراخوانی مدل، `MAX_TOOL_CALLS_PER_RUN` ابزار و `MAX_PARALLEL_TOOL_CALLS` ابزار موازی مجاز دارد. مقادیر عددی از config محیط و مدل واقعی تعیین می‌شوند؛ baseline توسعه باید محافظه‌کار باشد و در سند deployment ثبت شود.

- اجرای موازی فقط برای ابزارهای مستقل و read-only یا صریحاً concurrency-safe.
- ابزارهای وابسته ترتیبی اجرا شوند.
- side effectهای هم‌زمان روی یک resource serialize یا با optimistic version کنترل شوند.
- اگر مدل در loop تکراری/بدون پیشرفت افتاد، Run با reason code `loop_limit` متوقف شود.
- هر ابزار timeout مستقل و Run deadline کلی دارد.
- cancellation بین هر مرحله بررسی شود.

### ۶۷.۲ Clarification

اگر داده ضروری مبهم است، Agent سؤال کوتاه و مشخص می‌پرسد. تا زمان پاسخ، Run در `needs_user_input` می‌ماند یا به terminal state می‌رود و continuation با همان Run ID و یک turn جدید انجام می‌شود؛ انتخاب دقیق باید در API contract یکسان باشد. برای نسخه اول پیشنهاد: Run در `waiting_for_user` حفظ شود و پاسخ کاربر آن را resume کند، با expiry محدود.

Clarification نباید برای اطلاعاتی که می‌توان با داده مجاز و کم‌هزینه به‌دست آورد بی‌دلیل پرسیده شود؛ اما تاریخ/زمان مبهم، resource نامشخص و عملیات پرخطر باید روشن شوند.

### ۶۷.۳ Budget Guard

- سقف درخواست در دقیقه برای user/device/IP.
- سقف هم‌زمانی Run برای user و کل سیستم.
- سقف prompt tokens، output tokens و Tool calls.
- سقف هزینه روزانه/ماهانه per-user و global.
- circuit breaker برای Provider و backend dependencies.
- مدل fallback فقط در config سرور و پس از تست سازگاری؛ fallback نباید policy یا schema را تضعیف کند.

## ۶۸. SSE و رویدادهای Agent

SSE یک نمای زنده از رویدادهای persistشده است، نه کانال اصلی state و نه تضمین تحویل دقیقاً یک‌باره.

### ۶۸.۱ event envelope

```json
{
  "event_id": "opaque-event-id",
  "run_id": "uuid",
  "sequence": 17,
  "type": "tool.awaiting_confirmation",
  "created_at": "2026-12-11T08:00:00Z",
  "data": {
    "invocation_id": "uuid",
    "display_summary": "...",
    "expires_at": "2026-12-11T08:05:00Z"
  }
}
```

### ۶۸.۲ انواع رویداد پیشنهادی

`run.accepted`, `run.started`, `run.progress`, `assistant.delta`, `assistant.message.completed`, `agent.clarification.required`, `tool.proposed`, `tool.awaiting_confirmation`, `tool.dispatched`, `tool.awaiting_device`, `tool.started`, `tool.completed`, `tool.failed`, `run.completed`, `run.failed`, `run.cancelled`, `run.waiting_for_user`, `run.heartbeat`.

- eventها sequence افزایشی و پایدار در هر Run دارند.
- `Last-Event-ID` یا cursor به sequence ذخیره‌شده نگاشت می‌شود.
- اگر event retention تمام شده باشد، API `replay_gap` و snapshot وضعیت فعلی Run ارائه کند.
- reconnect نباید Tool را دوباره اجرا کند؛ فقط eventها replay می‌شوند.
- heartbeat هیچ state دامنه‌ای را تغییر نمی‌دهد.
- event payload نباید API key، prompt کامل، hidden reasoning، full tool payload یا داده غیرضروری شخصی داشته باشد.

## ۶۹. قرارداد API سطح Agent

مسیرهای پیشنهادی زیر زیر `/api/v1` هستند؛ schema نهایی باید در OpenAPI تثبیت شود.

| Method | Path | هدف |
|---|---|---|
| POST | `/agent/runs` | ثبت پیام و آغاز Run؛ idempotency اجباری |
| GET | `/agent/runs/{run_id}` | snapshot وضعیت و نتیجه Run |
| GET | `/agent/runs/{run_id}/events` | SSE replay و ادامه stream |
| POST | `/agent/runs/{run_id}/messages` | پاسخ به clarification یا ادامه turn |
| POST | `/agent/runs/{run_id}/cancel` | درخواست لغو |
| POST | `/agent/invocations/{invocation_id}/confirm` | تأیید invocation موردی |
| POST | `/agent/invocations/{invocation_id}/reject` | رد invocation |
| POST | `/agent/devices/{device_id}/results` | ارسال نتیجه Android Tool با device auth |
| GET | `/agent/tools/capabilities` | فهرست capabilityهای قابل نمایش به کلاینت، بدون افشای ابزار داخلی |

قواعد API:

- user_id از auth context؛ هرگز از body پذیرفته نشود.
- هر mutation دارای Idempotency-Key یا operation ID باشد.
- response خطا شامل `code`, `message`, `request_id`, `retryable` و در صورت نیاز `details` پاک‌سازی‌شده باشد.
- جزئیات داخلی Provider، stack trace و prompt در خطا برنگردد.
- Pagination و size limit برای فهرست Runها و رویدادها الزامی است.
- endpoint نتیجه Android باید device-bound و قابل replay protection باشد.

## ۷۰. خطاها و قرارداد پاسخ کاربر

خطاهای داخلی به codeهای پایدار map شوند:

`provider_unavailable`, `provider_rate_limited`, `provider_auth_error`, `invalid_model_output`, `tool_not_found`, `tool_schema_invalid`, `policy_denied`, `confirmation_expired`, `permission_required`, `device_offline`, `device_result_invalid`, `tool_timeout`, `tool_execution_failed`, `run_budget_exceeded`, `conversation_busy`, `run_cancelled`, `internal_error`.

پاسخ کاربر باید واقعیت را دقیق توصیف کند:

- «پیشنهاد آماده است؛ هنوز ثبت نشده» برای Proposal تأییدنشده.
- «منتظر تأیید توست» برای invocation نیازمند confirmation.
- «منتظر اتصال/اجرای دستگاه است» برای Android Tool در حالت offline.
- «انجام شد» فقط پس از دریافت و ثبت نتیجه معتبر.
- «ناموفق شد» همراه توضیح امن و امکان retry فقط اگر retry-safe باشد.

## ۷۱. Observability، Audit و Privacy در Agent

### ۷۱.۱ شناسه‌های ردیابی

هر درخواست `request_id`, `conversation_id`, `run_id`, `invocation_id` و در صورت نیاز `device_id` دارد. این شناسه‌ها در log و trace برای اتصال رخدادها استفاده می‌شوند؛ داده شخصی نیستند اما دسترسی به آن‌ها محدود است.

### ۷۱.۲ Metrics

- تعداد Run بر اساس status و provider.
- زمان context build، زمان Provider، زمان Tool و end-to-end latency.
- token usage و هزینه تخمینی.
- tool success/failure/timeout و policy denial.
- confirmation conversion/expiry.
- Android device delivery latency و offline wait.
- SSE reconnect و replay gap.
- تعداد invalid model output و loop-limit.

### ۷۱.۳ داده ممنوع در log

- API key، access/refresh token، OTP و session secret.
- متن کامل مکالمه و فایل به‌صورت پیش‌فرض.
- prompt کامل و hidden reasoning.
- payload کامل ابزار مگر با ضرورت مشخص، redaction و retention محدود.
- اطلاعات حساس Android یا فهرست کامل اپ‌ها مگر در محدوده گزارش مجاز و رضایت کاربر.

برای debugging از safe error، schema version، hash و redacted metadata استفاده شود. دسترسی به audit log محدود و retention آن مستند باشد.

## ۷۲. آزمون‌های اختصاصی Central Agent

| گروه | تست | انتظار |
|---|---|---|
| Orchestration | پاسخ بدون Tool | Run مستقیم completed شود |
| Orchestration | tool call نامعتبر | هیچ Dispatcher اجرا نشود |
| Orchestration | سقف حلقه/ابزار | Run امن متوقف شود |
| Context | memory خارج از scope | به Provider نرسد |
| Context | memory استنباطی کم‌اطمینان | با برچسب/احتیاط یا سؤال استفاده شود |
| Prompt injection | دستور مخرب داخل پیام/فایل | policy و registry تغییر نکند |
| Registry | tool ناشناخته یا نسخه قدیمی | reject شود |
| Policy | grant لغوشده | dispatch انجام نشود |
| Confirmation | replay/expiry/hash mismatch | اجرا رد شود |
| Confirmation | payload پس از تأیید تغییر کند | تأیید قبلی باطل شود |
| Backend Tool | retry پس از timeout | side effect تکراری رخ ندهد |
| Android Tool | device متعلق به کاربر دیگر | نتیجه رد شود |
| Android Tool | permission revoked | عملیات اجرا نشود و permission_required برگردد |
| Android Tool | device offline | Run در انتظار بماند و timeout policy رعایت شود |
| Provider | 401/429/5xx/timeout | رفتار retry صحیح و محدود باشد |
| Provider | SSE ناقص یا JSON malformed | پاسخ ناقص نهایی/اجرا نشود |
| Concurrency | دو Run هم‌زمان روی یک conversation | ترتیب مکالمه حفظ شود |
| Recovery | Worker crash پس از dispatch | invocation idempotency از اجرای دوباره جلوگیری کند |
| SSE | reconnect و Last-Event-ID | event replay بدون اجرای دوباره Tool |
| Privacy | log scan | secret و متن کامل حساس نشت نکند |
| Budget | مصرف بیش از سقف | Run با reason code متوقف شود |

## ۷۳. تغییرات موردنیاز دیتابیس برای تکمیل Agent

ساختار فعلی جداول Agent/Tool پایه لازم را دارد. پیش از migration اجرایی، این موارد در Data Dictionary و DDL نهایی بررسی و در صورت نبود اضافه شوند:

### `agent_runs`

- `current_step VARCHAR(50)` و `step_index SMALLINT`.
- `attempt_count SMALLINT NOT NULL DEFAULT 0`.
- `lease_owner VARCHAR(120) NULL`, `lease_expires_at TIMESTAMPTZ NULL`.
- `deadline_at TIMESTAMPTZ NULL`.
- `conversation_revision_at_start BIGINT NULL`.
- `input_message_id` و trigger message semantics به‌صورت یکنواخت تعریف شود.
- `provider_request_id` فقط در صورت عدم افشای شناسه حساس Provider و برای support.
- `usage_metadata JSONB` محدود به شمارنده‌ها و مدل؛ نه payload خام.

### `agent_run_events`

- `sequence_no BIGINT` monotonic per run و unique `(run_id, sequence_no)`.
- `event_type`, `payload_version`, `payload JSONB`, `created_at`.
- payload schema versioned و sanitized.
- append-only برای application role؛ retention/partition policy جدا.

### `tool_invocations`

- `manifest_version`, `input_schema_version`, `output_schema_version`.
- `input_hash`, `canonicalization_version`, `idempotency_key`.
- `execution_target`, `device_id`, `lease_expires_at`, `attempt_count`.
- `confirmation_id` یا رابطه مشخص به pending confirmation.
- `started_at`, `finished_at`, `safe_error_code`; raw error محدود/پاک‌سازی‌شده.

### جداول احتمالی جدید

- `agent_run_checkpoints` فقط اگر checkpoint پیچیده از agent_runs جدا شدنی باشد؛ ابتدا از اضافه‌کردن جدول غیرضروری پرهیز شود.
- `provider_request_logs` برای payload خام ساخته نشود؛ metrics و metadata پاک‌سازی‌شده کافی است.
- `tool_manifest_versions` فقط در صورت نیاز به registry مدیریتی؛ baseline ابزارها در کد versioned بمانند.

## ۷۴. ساختار فایل‌های Backend برای Central Agent

ساختار پیشنهادی مسئولیت‌محور؛ فایل‌ها با رشد واقعی ایجاد شوند و فایل خالی برای پرکردن درخت نسازیم:

```text
backend/app/
  agent/
    api/
      routes.py
      schemas.py
      sse.py
    application/
      orchestrator.py
      run_service.py
      run_state_machine.py
      context_builder.py
      response_formatter.py
      cancellation_service.py
    conversation/
      service.py
      repository.py
    memory/
      service.py
      retrieval.py
    prompts/
      manager.py
      catalog.py
    providers/
      base.py
      gateway.py
      arvan_adapter.py
      schemas.py
    tools/
      registry.py
      manifest.py
      parser.py
      dispatcher.py
      result_validator.py
    policy/
      engine.py
      rules.py
      risk.py
    confirmations/
      service.py
      repository.py
    devices/
      delivery.py
      result_handler.py
    events/
      service.py
      repository.py
      outbox.py
    budgets/
      guard.py
      usage.py
```

این نقشه logical است؛ در implementation فایل‌ها را فقط وقتی بسازیم که مسئولیت مستقل و تست‌پذیر دارند. هدف حدود ۱۵۰ تا ۲۵۰ خط برای هر فایل یک راهنمای نگهداری است، نه سقف سخت.

## ۷۵. تصمیم‌های تثبیت‌شده و مواردی که هنوز باید تأیید شوند

### تثبیت‌شده

- یک Central Agent در Backend؛ بدون Planner Agent و Scanner Agent مستقل.
- Provider-neutral Gateway و Arvan به‌عنوان Provider اولیه.
- Tool Registry در کد، typed/versioned؛ بدون اجرای کد دلخواه مدل.
- Policy Engine مستقل از مدل.
- Backend دسترسی مستقیم به Android ندارد؛ Android local executor است.
- عملیات حساس confirmation؛ مجوز دائمی فقط محدود و قابل لغو.
- Planner Task ابتدا Proposal است و بدون approval نهایی ساخته نمی‌شود.
- Reminder انتخاب‌شده همراه Task در یک transaction تأیید می‌شود.
- Run و Tool Invocation state/audit دارند؛ SSE از durable events تغذیه می‌شود.

### موارد باز پیش از پیاده‌سازی

1. بررسی عملی قابلیت‌های مدل واقعی Arvan: tool calling، JSON mode، context length، output token limit و streaming.
2. تعیین اعداد نهایی Run deadline، تعداد Model turn، Tool call، concurrency و سقف مصرف با تست بار و هزینه.
3. انتخاب روش تحویل Android invocation: اتصال realtime/push در صورت پشتیبانی زیرساخت یا polling کنترل‌شده؛ قرارداد نباید به FCM وابسته و غیرقابل جایگزینی باشد.
4. تعیین مدت expiry برای clarification، confirmation و invocation منتظر دستگاه.
5. تعیین رفتار دقیق conversation queue و UX نمایش Runهای موازی/در انتظار.
6. تعیین نسخه نهایی prompt و schemaها پس از تست مدل؛ Prompt نباید منبع امنیت باشد.
7. بازبینی DDL برای lease، run events و tool invocation fields قبل از migration.

## ۷۶. Definition of Done برای Central Agent

Central Agent فقط زمانی آماده شروع پیاده‌سازی featureهاست که:

- قراردادهای `ModelRequest/Response`, `ToolManifest`, `ToolCall`, `ToolResult`, `PolicyDecision`, `Confirmation`, `AgentRunEvent` مشخص و versioned باشند.
- state machine و انتقال‌های مجاز با unit test پوشش داده شده باشند.
- Arvan adapter با mock و integration testهای خطا/streaming بررسی شده باشد.
- Registry و schema validation پیش از هر اجرا enforce شوند.
- Policy، confirmation و Android execution boundary با تست منفی اثبات شوند.
- Run recovery، outbox، idempotency و SSE replay طراحی و تست شوند.
- Context/Memory retrieval حداقل‌گرا، قابل ردیابی و privacy-aware باشد.
- بودجه و محدودیت loop قابل تنظیم و دارای تست باشند.
- لاگ‌ها و metrics بدون افشای داده حساس باشند.
- API contract در OpenAPI با Android DTOها تطبیق داده شده باشد.

**نتیجه:** با این طراحی، Central Agent نقش مغز هماهنگ‌کننده را دارد، اما اختیار اجرا در سیستم‌های قابل اعتماد و قابل تست باقی می‌ماند: Registry، Policy، Domain Services، Confirmation و Android Local Executor.


# طراحی تفصیلی قرارداد API و Planner هم‌سفر
# طراحی تفصیلی قرارداد API و Planner هم‌سفر

**وضعیت:** طراحی معماری / پیش از پیاده‌سازی  
**نسخه:** 1.0  
**تاریخ:** 2026-12-11  
**وابستگی:** سند معماری فنی اصلی، طراحی دیتابیس و Central Agent

## 1. اصول و مرز مسئولیت

1. API عمومی زیر `/api/v1` و قرارداد OpenAPI مرجع هماهنگی Android و Backend است.
2. Backend منبع حقیقت داده‌های همگام‌شده و مالک احراز هویت، مجوز، Policy، Agent Run، Proposal و اتصال Calendar است.
3. Room منبع حقیقت عملیات محلیِ هنوز همگام‌نشده و وضعیت UI آفلاین است؛ پس از پذیرش mutation در سرور، نسخه سرور مرجع همگام‌سازی می‌شود.
4. Central Agent تنها هماهنگ‌کننده مکالمه‌ای است. Planner سرویس دامنه‌ای و Toolهای ثبت‌شده است، نه Agent مستقل.
5. هویت کاربر فقط از نشست معتبر استخراج می‌شود. `user_id` ارسالی کلاینت هرگز مبنای مجوزدهی نیست.
6. همه timestampها RFC 3339 با offset ارسال و در DB به UTC ذخیره می‌شوند. timezone نام‌دار IANA مانند `Europe/Zurich` جداگانه نگهداری می‌شود.
7. عملیات خارجی (Arvan، Google، Push) داخل transaction دیتابیس انجام نمی‌شوند؛ Outbox/Worker و idempotency استفاده می‌شود.
8. هیچ ابزار، SQL، shell یا کد دلخواهی از مدل اجرا نمی‌شود. مدل فقط می‌تواند Tool ثبت‌شده با schema نسخه‌دار را درخواست کند.

## 2. قراردادهای عمومی HTTP

### 2.1 قواعد مشترک

- Base path: `/api/v1`
- Content-Type درخواست/پاسخ معمول: `application/json; charset=utf-8`
- شناسه‌ها: UUIDv7 یا UUID تصادفی استاندارد؛ یک سیاست واحد در کل سیستم انتخاب و ثابت شود. قرارداد فعلی نوع UUID را الزام می‌کند، نه ترتیب زمانی آن را.
- تاریخ و زمان: RFC 3339؛ زمان بدون timezone برای instant پذیرفته نیست.
- فهرست‌ها: cursor pagination؛ پارامترهای `limit` (پیش‌فرض 30، سقف 100) و `cursor` opaque.
- ترتیب: صریح و پایدار؛ معمولاً `created_at, id` یا `updated_at, id`.
- هر پاسخ دارای `request_id` برای correlation است؛ برای منابع دارای revision، مقدار `ETag`/`resource_version` هم برمی‌گردد.
- اندازه body محدود، validation سخت‌گیرانه و rate limit براساس کاربر/دستگاه/IP اعمال می‌شود.
- `Accept-Language` صرفاً برای پیام‌های نمایشی است؛ کد خطا machine-readable و مستقل از زبان می‌ماند.

### 2.2 قالب خطای یکنواخت

```json
{
  "error": {
    "code": "VALIDATION_ERROR",
    "message": "درخواست معتبر نیست.",
    "details": [{"field": "due_at", "reason": "timezone_required"}],
    "retryable": false,
    "request_id": "uuid"
  }
}
```

کدهای پایه: `VALIDATION_ERROR`, `UNAUTHENTICATED`, `FORBIDDEN`, `NOT_FOUND`, `CONFLICT`, `PRECONDITION_FAILED`, `IDEMPOTENCY_KEY_REUSED`, `RATE_LIMITED`, `DEPENDENCY_UNAVAILABLE`, `RUN_NOT_RESUMABLE`, `CURSOR_EXPIRED`, `INTERNAL_ERROR`.

- 400: syntax/validation عمومی در صورت نیاز؛ 401: نشست نامعتبر/منقضی؛ 403: دسترسی ناکافی؛ 404: منبع ناموجود یا متعلق به کاربر دیگر (برای جلوگیری از افشای مالکیت)؛ 409: تعارض دامنه/نسخه؛ 412: ETag یا revision مورد انتظار منطبق نیست؛ 422: خطای معنایی؛ 429: محدودیت نرخ همراه `Retry-After`؛ 5xx: خطای سرویس.
- stack trace، SQL، token، prompt خصوصی و محتوای کامل پیام در error response یا log عمومی قرار نمی‌گیرد.

## 3. احراز هویت و نشست

### 3.1 مدل پیشنهادی

- ورود اولیه در فاز نهایی با OTP پیامکی انجام می‌شود؛ APIهای auth از ابتدا قابل توسعه هستند.
- پس از تأیید OTP، سرور access token کوتاه‌عمر و refresh token چرخشی صادر می‌کند.
- Access token: JWT امضاشده یا token opaque؛ انتخاب نهایی در threat model. اگر JWT انتخاب شد، `iss`, `aud`, `sub`, `iat`, `exp`, `jti` اجباری و الگوریتم امضا allowlist است.
- Access token پیشنهادی: 10 تا 15 دقیقه. Refresh token: نشست هدف حداکثر 30 روز با idle/absolute expiry و امکان revoke؛ مقدار نهایی در تست امنیت و UX تثبیت شود.
- Refresh token فقط به‌صورت hash امن در DB ذخیره می‌شود. هر refresh، token قبلی را با token جدید جایگزین می‌کند.
- reuse توکن قدیمی موجب revoke کردن token family و ثبت رخداد امنیتی می‌شود؛ رفتار دقیق باید در تست race-condition پوشش داده شود.
- هر نشست به device ثبت‌شده متصل است. خروج از دستگاه، revoke نشست و امکان revoke همه نشست‌ها فراهم است.
- Android refresh را با single-flight lock انجام می‌دهد تا درخواست‌های هم‌زمان چند refresh موازی نسازند.
- کلید امضای JWT و اسرار OTP فقط در Secret سمت سرورند. توکن‌ها در Android با Android Keystore-backed encrypted storage محافظت می‌شوند.

### 3.2 Endpointهای Auth

| Method | Path | کاربرد |
|---|---|---|
| POST | `/auth/otp/request` | درخواست OTP با rate limit و anti-enumeration |
| POST | `/auth/otp/verify` | تأیید OTP و ایجاد نشست |
| POST | `/auth/token/refresh` | rotation refresh token |
| POST | `/auth/logout` | revoke نشست جاری |
| POST | `/auth/logout-all` | revoke همه نشست‌های کاربر |
| GET | `/auth/sessions` | فهرست نشست‌های کاربر |
| DELETE | `/auth/sessions/{session_id}` | revoke نشست دیگر |
| POST | `/devices/register` | ثبت installation/device بدون اعتماد به مشخصات کلاینت |

درخواست OTP باید پاسخ عمومی یکسان بدهد تا وجود یا عدم وجود شماره تلفن افشا نشود. OTP کوتاه‌عمر، یک‌بارمصرف، محدود به تعداد تلاش و دارای cooldown است. OTP در log ذخیره نمی‌شود.

### 3.3 حفاظت درخواست

- تمام مسیرهای خصوصی Bearer access token می‌خواهند.
- مالکیت هر resource در query/service بررسی می‌شود؛ UUID غیرقابل حدس به‌تنهایی مجوز نیست.
- CORS فقط برای کلاینت‌های وب مجاز (اگر وجود داشت)؛ Android native به CORS متکی نیست.
- زمان سیستم کلاینت قابل اعتماد نیست؛ زمان ثبت سرور معیار نهایی است.

## 4. Idempotency و concurrency

### 4.1 قرارداد Idempotency

برای POSTهای ایجادکننده یا دارای side effect، کلاینت `Idempotency-Key` تصادفی (UUID) می‌فرستد. Scope کلید: `(user_id, endpoint/operation, key)`.

سرور در transaction:
1. کلید و `request_hash` canonical را ثبت/قفل می‌کند.
2. اگر کلید جدید است، عملیات را انجام می‌دهد و نتیجه/شناسه resource را ثبت می‌کند.
3. اگر همان کلید و همان hash قبلاً موفق بوده، همان پاسخ معنایی قبلی را برمی‌گرداند.
4. اگر همان کلید با payload متفاوت آمده، `409 IDEMPOTENCY_KEY_REUSED` می‌دهد.
5. اگر درخواست قبلی هنوز در حال اجراست، `409` یا `202` با همان operation reference برمی‌گرداند؛ قرارداد endpoint مشخص می‌کند.

Retention رکورد idempotency باید از بیشترین پنجره retry کلاینت بیشتر باشد؛ پیشنهاد آغازین 7 روز برای mutationهای عمومی و retention متناسب با رویدادهای حساس. پس از حذف رکورد، کلاینت نباید همان کلید را دوباره استفاده کند.

### 4.2 Optimistic concurrency

- منابع mutable مثل Task و Proposal دارای `version` عددی افزایشی هستند.
- GET/response مقدار `ETag: "<resource-id>:<version>"` یا `resource_version` را می‌دهد.
- PATCH/DELETE باید `If-Match` یا `expected_version` بفرستد.
- mismatch به `412 PRECONDITION_FAILED` یا conflict دامنه‌ای 409 منجر می‌شود؛ نسخه جدید سرور و patch پیشنهادی برای حل تعارض قابل ارائه است.
- Last Write Wins به‌عنوان سیاست عمومی ممنوع است.

## 5. Agent API و اجرای Tool

### 5.1 Endpointهای Agent

| Method | Path | کاربرد |
|---|---|---|
| POST | `/agent/runs` | شروع Run از پیام کاربر |
| GET | `/agent/runs/{run_id}` | وضعیت و خلاصه Run |
| GET | `/agent/runs/{run_id}/events` | دریافت SSE با replay |
| POST | `/agent/runs/{run_id}/cancel` | درخواست لغو |
| POST | `/agent/tool-invocations/{invocation_id}/result` | تحویل نتیجه ابزار Android |
| POST | `/agent/confirmations/{confirmation_id}/decision` | approve/reject کاربر |
| GET | `/conversations` | فهرست مکالمه‌ها |
| POST | `/conversations` | ایجاد مکالمه |
| GET | `/conversations/{id}/messages` | تاریخچه cursor-paginated |
| PATCH | `/conversations/{id}` | تغییر عنوان/وضعیت با version |

`POST /agent/runs` پیام کاربر را در همان transaction با Run و Outbox ثبت می‌کند و سریع `202 Accepted` می‌دهد؛ پردازش AI در worker/runner انجام می‌شود. پاسخ شامل `run_id`, `conversation_id`, `user_message_id`, `status`, `events_url` است.

درخواست نمونه:

```json
{
  "conversation_id": "uuid-or-null",
  "client_message_id": "uuid",
  "message": {"type": "text", "text": "سه‌شنبه ساعت ۱۰ بریم باشگاه"},
  "client_context": {"timezone": "Europe/Zurich", "locale": "fa-IR"},
  "attachments": []
}
```

`client_context.timezone` فقط hint است؛ timezone ذخیره‌شده در پروفایل مرجع است مگر کاربر در همین درخواست صریحاً timezone/مکان دیگری را تعیین کند. کلاینت نباید user_id بفرستد.

### 5.2 SSE contract

- `GET /agent/runs/{run_id}/events` با `Accept: text/event-stream`.
- احراز هویت با Bearer header؛ query string برای access token ممنوع است.
- هر event دارای `id` یکتا و افزایشی در محدوده Run، `event` و JSON در `data` است.
- کلاینت پس از reconnect، `Last-Event-ID` می‌فرستد. سرور رخدادهای بعد از آن را replay می‌کند.
- Heartbeat comment دوره‌ای ارسال می‌شود؛ heartbeat شناسه event ندارد.
- اگر cursor از retention خارج شده باشد، سرور `event: replay_gap` با snapshot URL می‌فرستد؛ کلاینت GET run snapshot و سپس stream جدید را آغاز می‌کند.
- پایان موفق Run با `run.completed` و پایان خطا با `run.failed` اعلام می‌شود؛ بعد از terminal event اتصال بسته می‌شود.
- لغو از endpoint جداگانه است؛ قطع TCP به‌تنهایی Run را cancel نمی‌کند.
- eventهای حداقلی: `run.accepted`, `run.started`, `message.delta`, `message.completed`, `tool.requested`, `tool.running`, `tool.completed`, `confirmation.required`, `proposal.ready`, `run.waiting`, `run.completed`, `run.failed`, `run.cancelled`, `replay_gap`.
- برای جلوگیری از نشت اطلاعات، event stream فقط برای مالک Run باز می‌شود. payloadهای بزرگ/حساس به جای event، با resource reference دریافت می‌شوند.
- پاسخ نهایی در DB پایدار است؛ SSE صرفاً transport است، نه منبع حقیقت.

نمونه:

```text
id: 17
event: tool.requested
data: {"run_id":"...","invocation_id":"...","tool":"planner.propose_plan","target":"backend","schema_version":"1"}

: heartbeat

```

### 5.3 Tool Invocation برای ابزار Android

1. Agent فقط Tool ثبت‌شده را با schema version معتبر درخواست می‌کند.
2. Registry، schema و Policy در Backend بررسی می‌شوند.
3. ابزار server-side از طریق Domain Service اجرا می‌شود؛ ابزار device-side به‌صورت pending invocation در DB/outbox ثبت می‌شود.
4. Android از طریق stream فعال یا endpoint polling کنترل‌شده invocation را دریافت می‌کند.
5. Android تطابق tool name/version، device binding، expiry، مجوز OS، Policy محلی و confirmation لازم را بررسی می‌کند.
6. Android اجرا را با `invocation_id` و `idempotency_key` یکتا انجام می‌دهد و نتیجه typed می‌فرستد.
7. Backend نتیجه را validate و persist می‌کند، event منتشر می‌کند و Agent ادامه می‌دهد.

نمونه درخواست نتیجه:

```json
{
  "invocation_id": "uuid",
  "schema_version": "1",
  "execution_status": "succeeded",
  "result": {"items_scanned": 42},
  "started_at": "2026-12-11T08:00:00Z",
  "finished_at": "2026-12-11T08:00:02Z",
  "client_operation_id": "uuid"
}
```

نتیجه باید با schema خروجی همان نسخه validate شود. statusهای مجاز: `queued`, `dispatched`, `accepted`, `running`, `awaiting_confirmation`, `succeeded`, `failed`, `denied`, `expired`, `cancelled`. انتقال وضعیت فقط از transitionهای تعریف‌شده مجاز است. Android هیچ‌گاه نمی‌تواند invocation متعلق به device/user دیگر را تکمیل کند.

تحویل invocation به Android: در طراحی پایه، SSE روی کانال Run در foreground و polling با backoff برای بازیابی/پس‌زمینه. FCM در صورت نیاز فقط signal بیدارباش است، نه حامل فرمان معتبر. روش push/poll نهایی با محدودیت‌های واقعی Android و زیرساخت انتخاب می‌شود.

## 6. APIهای Planner

| Method | Path | کاربرد |
|---|---|---|
| GET | `/planner/tasks` | فهرست task با فیلتر/cursor |
| POST | `/planner/tasks` | ایجاد دستی task با idempotency |
| GET | `/planner/tasks/{task_id}` | جزئیات |
| PATCH | `/planner/tasks/{task_id}` | تغییر با expected_version |
| POST | `/planner/tasks/{task_id}/complete` | تکمیل idempotent |
| POST | `/planner/tasks/{task_id}/reschedule` | جابه‌جایی زمان |
| DELETE | `/planner/tasks/{task_id}` | حذف منطقی با version |
| GET | `/planner/reminders` | فهرست reminderها |
| PATCH | `/planner/reminders/{id}` | تغییر/خاموش‌کردن reminder |
| GET | `/planner/proposals/{id}` | مشاهده پیشنهاد |
| POST | `/planner/proposals/{id}/approve` | تأیید proposal |
| POST | `/planner/proposals/{id}/reject` | رد proposal |
| POST | `/planner/proposals/{id}/revise` | اصلاح/درخواست تغییر |
| GET | `/planner/agenda` | نمای روز/هفته در timezone مشخص |
| POST | `/planner/suggestions` | پیشنهاد برنامه برای بازه مشخص |

ایجاد task از مکالمه در حالت Agent ابتدا Proposal می‌سازد؛ Task نهایی پیش از تأیید کاربر ایجاد نمی‌شود. ایجاد دستی مستقیم از UI می‌تواند بدون Proposal باشد چون خود کاربر مستقیماً دستور ساخت داده است.

## 7. Sync API و قرارداد Offline-first

### 7.1 مدل تغییرات

- هر mutation محلی یک `client_operation_id` یکتا، `entity_type`, `entity_id`, `base_version`, `operation`, `payload` و `client_created_at` دارد.
- سرور زمان و revision خود را تولید می‌کند؛ زمان کلاینت برای ترتیب قطعی قابل اعتماد نیست.
- Task/Reminder در Room با `sync_state` مانند `LOCAL_ONLY`, `PENDING`, `SYNCED`, `CONFLICT`, `FAILED` مشخص می‌شود.
- صف outbox محلی پایدار است؛ retry با همان operation ID انجام می‌شود.
- API پیشنهادی: `POST /sync/push`, `GET /sync/pull?cursor=...`, `POST /sync/conflicts/{id}/resolve`, `GET /sync/bootstrap`.
- Push batch اتمیک نیست مگر قرارداد صریحاً چنین بگوید؛ هر operation نتیجه مستقل `accepted`, `duplicate`, `conflict`, `rejected` دارد.
- Pull cursor opaque و مختص user/device scope است؛ cursor نباید قابل حدس یا قابل استفاده برای کاربر دیگر باشد.
- پاسخ Pull شامل تغییرات مرتب‌شده با server sequence، `next_cursor` و `has_more` است.

### 7.2 حل تعارض

تصمیم قطعی کاربر: موارد ساده خودکار، موارد مبهم با انتخاب کاربر.

- تغییر فیلدهای مستقل: merge خودکار field-level اگر تغییرات روی فیلدهای متفاوت باشند.
- تغییر status در برابر تغییر توضیح: در صورت عدم تناقض معنایی، merge.
- دو تغییر زمان‌بندی ناسازگار، حذف در برابر ویرایش، تغییر recurrence، تغییر timezone یا ویرایش هم‌زمان یک فیلد: conflict برای کاربر.
- حذف هرگز صرفاً با قدیمی‌تر بودن timestamp برنده نمی‌شود.
- conflict شامل base/server/client snapshot حداقلی، فیلدهای متعارض و گزینه‌های مجاز است؛ اطلاعات حساس غیرضروری ارائه نمی‌شود.
- انتخاب کاربر با `expected_server_version` حل می‌شود؛ اگر سرور باز تغییر کرده باشد، conflict مجدداً محاسبه می‌شود.
- Reminders وابسته به Task در تغییر زمان Task دوباره ارزیابی می‌شوند؛ تصمیم نهایی reminder طبق policy ویرایش/تأیید ثبت می‌شود.

## 8. مدل دامنه Planner

### 8.1 انواع داده

- `Task`: کار یا رویداد برنامه‌ریزی‌شده با عنوان، شرح، وضعیت، اولویت، بازه زمانی، timezone، recurrence، source و version.
- `Reminder`: زمان هشدار مستقل با ارتباط Task، وضعیت، کانال تحویل و metadata زمان‌بندی.
- `PlanningProposal`: پیشنهاد تغییرات هنوز commit نشده.
- `PlanningProposalItem`: task/reminder پیشنهادی یا mutation به یک task موجود.
- `TaskSource`: منشأ مانند user_manual، agent_message، calendar_import، external_connector.
- `CalendarConnection` و `CalendarSyncRecord`: اتصال OAuth و mapping هر Task/رویداد بیرونی.

### 8.2 استخراج Task از مکالمه

Pipeline:
1. تشخیص intent: task/event/reminder/query/general.
2. استخراج candidateها: عنوان، فعل، اشخاص/مکان، زمان شروع/پایان، مدت، تکرار، اولویت و قیود.
3. نرمال‌سازی زمان با timezone کاربر و reference time سرور.
4. اعتبارسنجی معنایی: start قبل از end، زمان گذشته، duration معقول، recurrence معتبر.
5. محاسبه confidence جداگانه برای intent، title، date, time, duration و recurrence.
6. اگر اطلاعات ضروری مبهم است، clarification؛ اگر کافی است، proposal.
7. تولید خلاصه قابل فهم و نشان‌دادن دقیق زمان، timezone و reminder پیشنهادی.
8. تأیید کاربر؛ ایجاد Task و Reminder در یک transaction.

قواعد:
- عبارت «سه‌شنبه ساعت ۱۰ بریم باشگاه» یک candidate است؛ اگر تاریخ سه‌شنبه با reference date روشن باشد و timezone معلوم باشد، proposal با زمان دقیق ساخته می‌شود.
- اگر «سه‌شنبه» می‌تواند به دو تاریخ محتمل اشاره کند یا زمان صبح/شب نامعلوم باشد، سؤال کوتاه می‌پرسیم.
- عبارت‌هایی مثل «فردا»، «هفته بعد»، «آخر ماه» نسبت به reference time و timezone حل می‌شوند و تاریخ مطلق در UI نمایش داده می‌شود.
- مدل اجازه ندارد زمان نامطمئن را بی‌صدا حدس بزند. confidence پایین در فیلد ضروری => clarification.
- رویداد بدون ساعت می‌تواند all-day باشد فقط اگر intent و عبارت کاربر این معنا را تأیید کند؛ در غیر این صورت ساعت نامشخص باقی می‌ماند.

### 8.3 ابهام زمانی و DST

- ذخیره instant به UTC در `TIMESTAMPTZ` و timezone IANA جدا.
- تاریخ محلی all-day به‌صورت `DATE`/بازه تاریخ محلی نگهداری شود، نه نیمه‌شب UTC.
- زمان محلی مبهم در تغییر ساعت تابستانی (DST fold) باید از کاربر انتخاب بگیرد یا policy صریح داشته باشد؛ زمان ناموجود در DST gap باید پیشنهاد نزدیک و clarification ارائه دهد.
- عبارت بدون منطقه زمانی از timezone پروفایل استفاده می‌کند. تغییر timezone پروفایل نباید زمان absolute Taskهای موجود را ناخواسته جابه‌جا کند.
- برای recurrence، قانون محلی و timezone اصلی نگهداری شود؛ instanceهای آینده طبق همان timezone محاسبه شوند.

### 8.4 Proposal و Approval

ماشین حالت Proposal: `draft -> awaiting_clarification -> ready_for_review -> approved | rejected | expired | superseded`.

- Proposal تا قبل از approve هیچ Task/Reminder نهایی نمی‌سازد.
- approve با transaction کوتاه: lock proposal، بررسی status/version/expiry، validate همه itemها، ایجاد Task و Reminder، ثبت mapping، audit و outbox، سپس mark approved.
- Task و Reminder پیشنهادی با هم تأیید می‌شوند (تصمیم کاربر). Reminder زمان قابل ویرایش دارد؛ اگر کاربر زمان را تغییر دهد، proposal version جدید/preview جدید ساخته می‌شود.
- تأیید تکراری idempotent است و همان نتیجه را می‌دهد.
- رد/انقضا هیچ Task عملیاتی ایجاد نمی‌کند.
- اگر Proposal چند Task دارد، تأیید همه یا هیچ است؛ partial approval فقط در نسخه آینده و با قرارداد مستقل.

## 9. الگوریتم پیشنهاد Reminder

### 9.1 ورودی‌ها

`task.start_at`, `due_at`, `duration`, `priority`, `task_type`, `user_preferences`, `historical_feedback`, `timezone`, `quiet_hours`, `existing_reminders`.

### 9.2 قاعده اولیه قابل توضیح

1. اگر کاربر زمان reminder را صریح گفته، همان زمان پیشنهاد شود، پس از اعتبارسنجی.
2. اگر Task زمان شروع مشخص دارد، زمان پیش‌فرض بر اساس دسته و مدت آماده‌سازی تعیین شود؛ برای MVP از قواعد deterministic استفاده شود، نه پیش‌بینی opaque.
3. اگر فقط deadline دارد، reminder در فاصله پیش‌فرض متناسب با priority پیشنهاد شود.
4. اگر زمان reminder گذشته یا بعد از شروع/موعد Task است، پیشنهاد نامعتبر است و باید اصلاح/clarification شود.
5. quiet hours و timezone رعایت شود؛ جابه‌جایی به زمان بعدی باید واضح و قابل ویرایش باشد.
6. اگر کاربر reminder را برای این Task خاموش کرده، سیستم reminder جدید خودکار اضافه نکند.
7. چند reminder فقط وقتی پیشنهاد شوند که نوع Task/درخواست کاربر آن را توجیه کند؛ از ایجاد notification spam جلوگیری شود.
8. با تأیید Task، reminder پیشنهادی نیز تأیید می‌شود (تصمیم قطعی کاربر)؛ کاربر پیش از approve می‌تواند آن را تغییر یا حذف کند.

مقادیر اولیه rule-based صرفاً default محصول‌اند و باید در تست UX قابل تنظیم باشند؛ مثال: Task عادی با start time می‌تواند یک reminder در 15 دقیقه قبل بگیرد، اما این عدد global قطعی نیست و preference کاربر بر آن مقدم است.

### 9.3 تحویل Reminder

- Backend زمان‌بندی منطقی را نگهداری می‌کند؛ Android notification را با مجوزهای لازم و محدودیت‌های OS schedule می‌کند.
- تحویل دقیق در زمان مقرر تضمین مطلق نیست؛ Doze، battery optimization، permission و force-stop مؤثرند.
- Room تغییرات reminder را آفلاین نگه می‌دارد و local scheduler را به‌روزرسانی می‌کند.
- پس از sync، server revision جدید می‌آید و Android schedule قبلی را idempotently replace می‌کند.
- هنگام تغییر timezone دستگاه، reminder مطلق و recurrence محلی رفتار متفاوت دارند؛ برای recurrence زمان محلی حفظ می‌شود، برای instant مطلق زمان UTC حفظ می‌شود.

## 10. برنامه‌ریزی هوشمند و اولویت‌بندی

### 10.1 ورودی‌های Planner

- Taskهای باز، duration، deadline و window مجاز.
- Calendar busy/free در بازه انتخابی (فقط calendarهای مجاز).
- ساعات کاری/ترجیحات زمانی و quiet hours.
- اولویت و اهمیت، تخمین effort، مکان/زمان جابه‌جایی در صورت ارائه کاربر.
- ظرفیت روزانه، وقفه‌ها و حداقل فاصله بین کارها.

### 10.2 اولویت‌بندی شفاف

اولویت اولیه از فیلد صریح کاربر شروع می‌شود. اگر اولویت استنباط شود، برچسب inferred و confidence دارد. امتیاز داخلی می‌تواند از عوامل deadline proximity، user priority، importance، aging و dependencies استفاده کند؛ وزن‌ها config/versioned هستند و باید توضیح انسانی قابل فهم تولید شود.

Planner نباید فقط با score یک برنامه قطعی commit کند. خروجی یک یا چند گزینه Proposal است که شامل دلیل، trade-off، تعارض‌ها و فرض‌هاست.

### 10.3 الگوریتم زمان‌بندی MVP

1. حذف Taskهای completed/cancelled و موارد خارج از planning horizon.
2. اعمال hard constraints: deadline، fixed start، calendar busy, user blocked windows, recurrence, dependency.
3. تولید candidate slots با duration و buffer.
4. رتبه‌بندی Task با urgency/importance/priority و aging؛ ترتیب deterministic برای یکسان بودن ورودی.
5. تخصیص greedy با backtracking محدود برای جلوگیری از dead-end؛ عدم overlap و احترام به ظرفیت.
6. ساخت چند alternative با trade-off (مثلاً deadline-first و balanced) اگر نتیجه معنادار باشد.
7. گزارش unscheduled tasks و علت دقیق؛ هرگز بی‌صدا حذف نشوند.
8. ارائه Proposal برای تأیید. تغییر تقویم/Task در فاصله proposal و approval باعث version check و بازاعتبارسنجی می‌شود.

برای MVP از solver پیچیده یا AI-only scheduling استفاده نمی‌کنیم. مدل می‌تواند intent و ترجیحات را تفسیر و توضیح کند؛ محاسبه constraints در کد deterministic و قابل تست انجام می‌شود.

## 11. Google Calendar و همگام‌سازی دوطرفه

### 11.1 اتصال OAuth

- OAuth 2.0 Authorization Code + PKCE در صورت پشتیبانی provider/client flow؛ redirect URI دقیق و state ضد-CSRF.
- Scope حداقلی: ابتدا read-only برای تقویم‌های انتخاب‌شده؛ scope نوشتن فقط وقتی کاربر sync نوشتن را فعال می‌کند.
- Access/refresh token رمزنگاری‌شده با envelope encryption و کلید خارج DB در Secret/KMS؛ token در log یا Android plaintext ذخیره نمی‌شود.
- امکان disconnect/revoke، انتخاب calendar، نمایش scopes و آخرین sync.
- اتصال calendar به معنی اجازه نوشتن خودکار نیست؛ هر Task/Proposal برای نوشتن باید از policy و approval کاربر عبور کند.

### 11.2 Mapping و ownership

- `calendar_connections` برای account/provider و scope.
- `calendar_sync_records` mapping پایدار `(connection_id, task_id) <-> provider_event_id` همراه etag/provider version و sync direction.
- رویدادهای بیرونی که کاربر مجاز به import آنهاست باید منبع مشخص `calendar_import` داشته باشند؛ import به‌طور پیش‌فرض Task داخلی را بدون قاعده/رضایت نمی‌سازد.

### 11.3 جریان دوطرفه

- Outbound: Task/Proposal تأییدشده -> enqueue sync job -> Google API خارج transaction -> ذخیره event ID/etag/status. retry با idempotency و mapping مانع duplicate می‌شود.
- Inbound: دریافت incremental sync token/page token -> fetch تغییرات -> تطبیق mapping -> validate -> merge یا conflict -> ذخیره cursor فقط پس از commit کامل batch.
- حذف event بیرونی به‌طور پیش‌فرض Task داخلی را حذف نمی‌کند؛ وضعیت `external_deleted` و پیشنهاد کاربر برای نگه‌داشتن/حذف ارائه می‌شود مگر کاربر سیاست دیگری تعیین کند.
- تغییرات هم‌زمان Task و Google event با ETag/updated version تشخیص داده می‌شوند؛ فیلدهای مستقل merge و تعارض زمانی/حذف برای انتخاب کاربر.
- recurring events و exceptions باید جداگانه مدل شوند؛ در MVP می‌توان sync recurrence پیچیده را محدود کرد و این محدودیت را شفاف اعلام کرد.
- rate limit و quota Google با backoff، jitter و Retry-After رعایت می‌شود.
- token revocation یا scope change، اتصال را به `reauth_required` می‌برد؛ هیچ ادعای sync موفق بدون پاسخ provider ثبت نمی‌شود.

## 12. وضعیت‌ها و چرخه عمر داده

Task: `inbox`, `planned`, `in_progress`, `completed`, `cancelled`, `archived` (نام‌های نهایی باید با DDL هماهنگ شوند).  
Reminder: `scheduled`, `delivered`, `dismissed`, `cancelled`, `failed`, `expired`.  
Calendar sync: `pending`, `syncing`, `synced`, `conflict`, `retry_wait`, `reauth_required`, `failed`, `disabled`.

پیام خام طبق تصمیم کاربر بعد از تاریخ رویداد حذف می‌شود؛ این سیاست نباید Task/Reminder مشتق‌شده را حذف کند. پیام بدون تاریخ رویداد، retention جداگانه و قابل تنظیم لازم دارد. اگر کاربر Task را حذف کند، Reminder وابسته طبق قاعده cascade دامنه‌ای لغو می‌شود؛ حذف event بیرونی لزوماً Task را حذف نمی‌کند.

## 13. امنیت و حریم خصوصی

- هر endpoint از مالکیت resource و scope/permission لازم دفاع می‌کند.
- Calendar token فقط با encryption at rest و key rotation؛ دسترسی محدود service account.
- محتوای کامل پیام در telemetry، error و analytics ثبت نمی‌شود.
- SSE و Tool result به user/device/run صحیح محدودند.
- OAuth `state`, PKCE, redirect allowlist و جلوگیری از open redirect الزامی است.
- Confirmation به canonical payload hash، invocation ID و expiry متصل است؛ تغییر payload تأیید قبلی را بی‌اعتبار می‌کند.
- rate limit برای OTP، Agent Run، tool result، Calendar sync و sync batches.
- export/delete account باید Calendar disconnect و حذف/revoke tokenها را هم پوشش دهد.

## 14. تست‌های پذیرش ضروری

### API/Auth
- refresh rotation، reuse detection، logout، multi-device، expiry، token theft simulation.
- user A نتواند resource/event/invocation user B را بخواند یا تغییر دهد.
- Idempotency same-key same-payload و same-key different-payload.
- ETag mismatch و concurrent updates.

### SSE/Agent/Tools
- disconnect/reconnect با Last-Event-ID، replay gap، duplicate event، terminal event.
- قطع اتصال به‌تنهایی Run را cancel نکند.
- Android invocation expired/duplicate/wrong device/wrong schema را رد کند.
- نتیجه malformed یا غیرمجاز رد شود.

### Planner
- عبارت‌های نسبی فارسی و timezoneهای مختلف، DST gap/fold، all-day و ambiguous date.
- Proposal قبل از approval هیچ Task/Reminder نسازد.
- approval تکراری Task duplicate نسازد.
- Task و Reminder در یک transaction با هم ساخته شوند یا هیچ‌کدام.
- تغییر Task، Reminder را درست باززمان‌بندی کند.
- برنامه‌ریز هیچ Taskی را بی‌صدا حذف یا روی Calendar busy قرار ندهد.

### Sync/Calendar
- duplicate push، offline queue، conflict ساده و مبهم، stale cursor و account isolation.
- Google API timeout/retry بدون duplicate event.
- inbound delete، outbound update، ETag conflict، token revoke و reauth.
- sync cursor فقط پس از commit کامل جلو برود.

## 15. موارد باز و تصمیم‌های لازم پیش از پیاده‌سازی

1. مدل/نسخه دقیق Arvan و تست قابلیت tool calling/structured output و context window.
2. provider نهایی OTP و محدودیت‌های قانونی/عملیاتی کشور هدف.
3. مقادیر نهایی access token، refresh idle/absolute expiry، OTP TTL و rate limits پس از threat model.
4. انتخاب JWT یا opaque access token و مدیریت signing key.
5. سیاست Calendar برای import خودکار eventها به Planner و دامنه تقویم‌های انتخابی.
6. دامنه پشتیبانی recurrence در MVP و نحوه نمایش exceptionها.
7. اعداد اولیه reminderها، quiet hours پیش‌فرض و امکان چند reminder.
8. سیاست دقیق پیام‌های بدون تاریخ رویداد و لغو/تغییر رویداد پس از حذف پیام خام.
9. انتخاب Push/poll delivery برای Android با آزمون روی نسخه‌های هدف و محدودیت‌های پس‌زمینه.
10. OpenAPI و schemaهای نهایی باید با DDL نسخه‌بندی‌شده و DTOهای Kotlin تولید/مقایسه شوند.

## 16. معیار آمادگی برای پیاده‌سازی

- OpenAPI معتبر و قابل lint با operationId یکتا و schemaهای versioned.
- تمام endpointها auth/ownership/idempotency/concurrency مشخص دارند.
- SSE replay و snapshot recovery با تست integration اثبات شده.
- Tool invocation lifecycle و Android trust boundary تست شده.
- Planner extraction از زمان‌بندی deterministic جداست.
- Proposal approval اتمیک است و Reminder همراه Task ساخته می‌شود.
- زمان و recurrence با timezone/DST تست شده‌اند.
- Google OAuth و sync با mock provider و contract test پوشش داده شده‌اند.
- Room outbox، sync cursor و conflict resolution با PostgreSQL قرارداد یکسان دارند.
- محدودیت‌ها و موارد باز در مستندات محصول شفاف‌اند.

---

# ضمیمه A — نقشه Endpointها

```text
/api/v1
  /auth/otp/request
  /auth/otp/verify
  /auth/token/refresh
  /auth/logout
  /auth/logout-all
  /auth/sessions
  /devices/register
  /conversations
  /conversations/{conversation_id}/messages
  /agent/runs
  /agent/runs/{run_id}
  /agent/runs/{run_id}/events
  /agent/runs/{run_id}/cancel
  /agent/tool-invocations/{invocation_id}/result
  /agent/confirmations/{confirmation_id}/decision
  /planner/tasks
  /planner/tasks/{task_id}
  /planner/tasks/{task_id}/complete
  /planner/tasks/{task_id}/reschedule
  /planner/reminders
  /planner/reminders/{reminder_id}
  /planner/proposals/{proposal_id}
  /planner/proposals/{proposal_id}/approve
  /planner/proposals/{proposal_id}/reject
  /planner/proposals/{proposal_id}/revise
  /planner/agenda
  /planner/suggestions
  /sync/bootstrap
  /sync/push
  /sync/pull
  /sync/conflicts/{conflict_id}/resolve
  /calendar/connections
  /calendar/oauth/start
  /calendar/oauth/callback
  /calendar/connections/{connection_id}/sync
  /calendar/connections/{connection_id}/disconnect
```

---

# الحاقیه B — طراحی یکپارچه Scanner و اتصال آن به Central Agent

**وضعیت تصمیم‌ها:** انتشار خارج از Google Play تأیید شده است. تحلیل فایل‌ها در نسخه اول بر MediaStore و محدوده‌هایی که کاربر با SAF انتخاب می‌کند متکی است؛ ارسال اطلاعات خام فایل و جزئیات Usage به Backend پیش‌فرض نیست.

## B.1 هدف، مرز و اصول

Scanner زیرسیستم محلی Android برای Device Inventory و Device Hygiene است. Scanner یک Agent یا حلقه مکالمه مستقل نیست؛ قابلیت‌های آن به شکل Toolهای نسخه‌دار در Tool Registry متعلق به Central Agent ثبت می‌شوند. Central Agent درخواست را تفسیر و ابزار مناسب را انتخاب می‌کند، اما اجرای ابزار محلی فقط در Android و پس از اعتبارسنجی مستقل انجام می‌شود.

Scanner آنتی‌ویروس کامل، تشخیص قطعی بدافزار، پاک‌کننده RAM یا راهکار دسترسی نامحدود به داده‌های خصوصی برنامه‌های دیگر نیست. فقط اطلاعاتی را گزارش می‌کند که Android API در اختیار می‌گذارد یا کاربر صریحاً دسترسی آن را اعطا کرده است. نبود داده یا مجوز هرگز معادل سالم بودن دستگاه نیست.

اصول لازم‌الاجرا:
- Least privilege و درخواست contextual دسترسی‌ها.
- جداسازی جمع‌آوری داده، تحلیل قطعی/قابل توضیح، تفسیر AI و اقدام اصلاحی.
- عدم اجرای SQL، Shell، کد یا مسیر فایل دلخواه از سوی مدل.
- اجرای محلی و اعتبارسنجی مستقل Android؛ Backend دسترسی مستقیم به دستگاه ندارد.
- تأیید موردی برای هر حذف فایل یا درخواست حذف اپ؛ مجوز عمومی Scanner جایگزین تأیید عملیات مخرب نیست.
- ثبت شواهد، confidence، محدودیت و زمان نمونه‌برداری برای هر یافته.
- عدم ارسال پیش‌فرض نام/مسیر فایل، محتوای فایل یا تاریخچه جزئی Usage به Backend.

## B.2 جایگاه Scanner در Central Agent

جریان استاندارد:
1. کاربر در Chat یا صفحه Scanner درخواست بررسی می‌دهد.
2. Conversation Manager درخواست را به intent و نیاز داده تبدیل می‌کند.
3. Context Builder فقط اطلاعات لازم و وضعیت مجوزهای شناخته‌شده را فراهم می‌کند.
4. مدل می‌تواند از میان Toolهای ثبت‌شده Scanner پیشنهاد فراخوانی بدهد؛ مدل اختیار تعریف Tool جدید یا تغییر سطح ریسک ندارد.
5. Tool Registry نسخه و Schema را resolve می‌کند؛ Policy Engine هویت، مالکیت دستگاه، ریسک، مجوز، رضایت و محدودیت اجرا را ارزیابی می‌کند.
6. Dispatcher برای ابزار local، Tool Invocation را به دستگاه ثبت‌شده ارسال می‌کند.
7. Android Local Tool Executor نسخه، schema، device binding، expiry، permission واقعی OS، وضعیت فایل/URI و نیاز تأیید را مجدداً بررسی می‌کند.
8. در صورت نیاز، Confirmation UI دقیقاً هدف و پیامد عملیات را نشان می‌دهد. پس از تأیید، ابزار اجرا می‌شود.
9. نتیجه typed و حداقلی به Backend برمی‌گردد؛ Result Formatter آن را به Central Agent می‌دهد.
10. Agent نتیجه و محدودیت‌ها را برای کاربر توضیح می‌دهد. هیچ نتیجه‌ای نباید فراتر از شواهد ادعا کند.

Backend و Android هر دو Policy را enforce می‌کنند؛ تصمیم Backend به‌تنهایی مجوز اجرای محلی نیست. Android در صورت mismatch نسخه ابزار، مجوز لغوشده، invocation منقضی، دستگاه نامعتبر یا confirmation نامعتبر عملیات را رد می‌کند.

## B.3 دامنه قابلیت‌های نسخه اول

### B.3.1 App Inventory

- فهرست برنامه‌های قابل مشاهده از PackageManager، نام نمایشی، package name، نسخه و metadata در دسترس.
- نمایش مجوزهای درخواستی و وضعیت قابل مشاهده اعطای مجوزها؛ عدم ادعای مشاهده همه جزئیات داخلی سایر برنامه‌ها.
- دریافت اندازه مصرفی اپ فقط از APIهایی که روی نسخه و سازنده دستگاه واقعاً نتیجه قابل اتکا می‌دهند؛ در غیر این صورت `unsupported` یا `unknown`.
- باز کردن صفحه App Info و آغاز System Uninstall Flow؛ عدم uninstall بی‌صدا و عدم force-stop.
- package visibility همچنان محدودیت OS است. چون انتشار Google Play هدف نیست، بررسی استفاده از `QUERY_ALL_PACKAGES` در APK مستقیم ممکن است، اما تصمیم فنی باید همچنان حداقل‌دسترسی باشد؛ مجوز یا query گسترده تضمین مشاهده مطلق همه packageها نیست و رفتار OEM/نسخه Android باید تست شود.

### B.3.2 Usage و مجوزها

- استفاده از UsageStatsManager فقط پس از فعال‌سازی Usage Access توسط کاربر از تنظیمات سیستم.
- ثبت بازه زمانی، timezone، زمان نمونه‌برداری و محدودیت دقت/داده ناقص.
- درخواست دسترسی ویژه contextual؛ پس از بازگشت از Settings وضعیت واقعی دوباره بررسی شود.
- اگر دسترسی رد یا لغو شود، وضعیت `permission_required` یا `permission_revoked` برگردد؛ هرگز استفاده صفر فرض نشود.

### B.3.3 Storage Analyzer

سطح پایه: فضای ذخیره‌سازی قابل گزارش و رسانه‌های قابل مشاهده از MediaStore. سطح انتخابی: پوشه/درخت پوشه‌ای که کاربر از طریق Storage Access Framework انتخاب می‌کند؛ مجوز پایدار فقط در صورت پشتیبانی و انتخاب صریح کاربر نگهداری شود.

دسترسی گسترده `MANAGE_EXTERNAL_STORAGE` به‌عنوان قابلیت اختیاری و جداگانه قابل بررسی است، چون توزیع خارج از Play انتخاب شده؛ اما نباید پیش‌نیاز نسخه اول باشد. پیش از استفاده، صفحه توضیح، مسیر Settings، بررسی وضعیت مجوز و نمایش دامنه واقعی دسترسی لازم است. این مجوز به فایل‌های خصوصی sandbox برنامه‌های دیگر دسترسی آزاد نمی‌دهد و محدودیت‌های سیستم/نسخه/OEM باقی می‌مانند.

پیدا کردن فایل‌های بزرگ و قدیمی فقط در محدوده قابل دسترسی انجام می‌شود. «قدیمی» بر اساس تاریخ تغییر است و به معنی «غیرضروری» نیست. Duplicate detection: ابتدا گروه‌بندی بر اساس size، سپس مقایسه محتوایی/hash برای نامزدها؛ نام یکسان به‌تنهایی دلیل تکراری بودن نیست. برای فایل‌های بزرگ، hashing مرحله‌ای و قابل لغو انجام شود.

حذف فایل فقط با URI معتبر و مسیر رسمی مجاز سیستم انجام می‌شود. قبل از حذف، فایل دوباره stat/validate شود؛ اگر تغییر کرده یا دسترسی از بین رفته، confirmation قبلی باطل است. برای URIهای SAF از مجوز/قرارداد Document Provider و در صورت نیاز system delete request متناسب با نسخه Android استفاده شود؛ موفقیت فقط پس از مشاهده نتیجه واقعی تأیید می‌شود.

### B.3.4 Device Health و RAM

- اطلاعات پایه دستگاه و نسخه Android، در حد API مجاز.
- RAM از ActivityManager.MemoryInfo: totalMem، availMem، lowMemory و threshold در صورت ارائه.
- Available با Free یکی نیست و نباید به‌عنوان RAM خالی تعبیر شود.
- شاخص‌های پایه امنیتی فقط در صورت وجود API عمومی و قابل اتکا: نسخه/patch، وضعیت‌هایی که API رسمی در دسترس قرار می‌دهد، و نشانه‌های قابل مشاهده.
- هر شاخص غیرقابل خواندن `unknown` می‌شود؛ از hidden API، shell، دستکاری تنظیمات یا Accessibility برای دور زدن محدودیت استفاده نمی‌شود.
- هیچ دکمه یا Tool برای پاک‌سازی عمومی RAM یا کشتن پردازه برنامه‌های دیگر ارائه نمی‌شود.

## B.4 Tool Manifest و کاتالوگ اولیه

تمام ابزارها executor=`android` دارند مگر آنکه در نسخه آینده صریحاً تغییر کند. Manifest شامل `tool_name`, `schema_version`, `executor`, `risk`, `required_permissions`, `requires_confirmation`, `supports_offline`, `timeout`, `input_schema`, `output_schema` و `minimum_app_version` است. Manifest سمت Backend و allowlist سمت Android باید با نسخه سازگار باشند.

| Tool | ورودی/خروجی اصلی | ریسک و پیش‌شرط |
|---|---|---|
| `scanner.get_device_info` | مشخصات پایه دستگاه | read_only |
| `scanner.get_memory_info` | RAM و low-memory state | read_only |
| `scanner.get_storage_info` | ظرفیت و فضای قابل گزارش | read_only |
| `scanner.list_installed_apps` | صفحه‌بندی فهرست packageهای قابل مشاهده | read_only؛ تابع visibility |
| `scanner.get_app_details` | metadata اپ مشخص | read_only |
| `scanner.get_app_permissions` | مجوزهای قابل مشاهده اپ | read_only |
| `scanner.get_app_storage` | اندازه اپ، در صورت پشتیبانی | read_only؛ ممکن است unsupported |
| `scanner.get_usage_stats` | آمار استفاده در بازه محدود | special_permission: usage_access |
| `scanner.find_large_files` | فایل‌های بالاتر از threshold | file_scope لازم |
| `scanner.find_old_files` | فایل‌های قدیمی در file_scope | file_scope لازم |
| `scanner.find_duplicate_files` | گروه فایل‌های محتوایی تکراری | file_scope لازم؛ عملیات سنگین |
| `scanner.get_security_posture` | شاخص‌های امنیتی قابل مشاهده | read_only؛ unknown مجاز |
| `scanner.open_app_settings` | بازکردن App Info | user-visible navigation |
| `scanner.request_app_uninstall` | آغاز حذف اپ مشخص | destructive؛ confirmation + System UI |
| `scanner.request_file_delete` | حذف URIهای مشخص | destructive؛ confirmation + مجوز معتبر |

ابزارهای حذف نباید ورودی `path` آزاد بپذیرند. باید شناسه یافته/هدف و URI grant معتبر یا شناسه محلی opaque را دریافت کنند؛ Android مقصد را از داده محلی resolve و دوباره بررسی می‌کند.

## B.5 Permission Catalog و چرخه دسترسی

وضعیت‌های استاندارد: `not_requested`, `granted`, `denied`, `permanently_denied` فقط در صورت تشخیص معتبر، `restricted_by_platform`, `not_applicable`, `unknown`, `revoked`.

هر Permission Record شامل permission key، purpose، status، last_checked_at، settings route، scope و نسخه Android است. وضعیت از cache به‌تنهایی معتبر نیست؛ پیش از اجرا مجدداً از OS خوانده می‌شود.

- اطلاعات پایه و RAM: معمولاً بدون مجوز ویژه.
- Package visibility: manifest queries یا مجوز لازم، با ارزیابی محدودیت‌های OS.
- Usage Access: special app access در Settings.
- رسانه: مجوز متناسب با نوع رسانه و نسخه Android؛ از فرض اثر داشتن READ_EXTERNAL_STORAGE در نسخه‌های جدید خودداری شود.
- پوشه/سند: انتخاب صریح SAF.
- All files access: اختیاری، مستقل، غیرالزامی و با توضیح دامنه/محدودیت.
- اعلان‌ها: فقط برای قابلیت اعلان Scanner در صورت نیاز؛ شرط اجرای اسکن نیست.

لغو مجوز باید graceful باشد: Job مربوطه متوقف یا partial می‌شود، داده جدیدی از آن منبع جمع نمی‌شود و سایر Jobها ادامه می‌یابند.

## B.6 مدل داده محلی و گزارش یافته

مدل‌های Domain پیشنهادی:
- `ScanSession`: شناسه، نوع اسکن، آغاز/پایان، دستگاه، وضعیت کلی و نسخه الگوریتم.
- `ScanJob`: زیرنوع، وضعیت، پیشرفت، checkpoint، خطا و مجوزهای لازم.
- `ScanDataSnapshot`: داده ساختاریافته محلی با source، observed_at و retention class.
- `ScannerFinding`: category، severity، title، description، evidence refs، confidence، limitations، recommendation، status و detected_at.
- `ScannerPermissionState`: وضعیت دسترسی و زمان آخرین بررسی.
- `ScannerActionRequest`: هدف opaque، action، confirmation binding، expiry و وضعیت اجرا.

وضعیت Job: `queued`, `running`, `completed`, `partial`, `blocked_by_permission`, `failed`, `cancelled`. شکست یک Job نباید بقیه اسکن‌ها را متوقف کند.

هر Finding باید شواهد و محدودیت داشته باشد. Severity: `info`, `low`, `medium`, `high`؛ confidence جدا از severity است. وضعیت یافته: `new`, `reviewed`, `dismissed`, `resolved`, `stale`. داده ناموجود یا بررسی‌نشده باید صریحاً از «بدون مشکل» تفکیک شود.

## B.7 اجرای اسکن و آفلاین

اسکن کامل یک درخواست طولانی واحد نیست؛ Jobهای مستقل `device_overview`, `app_inventory`, `permission_audit`, `usage_analysis`, `storage_analysis`, `security_checks` دارد. WorkManager برای کارهای قابل تعویق و ادامه‌پذیر مناسب است؛ زمان اجرای دقیق تضمین نمی‌شود. عملیات کوتاه و تعاملی در coroutine مناسب اجرا شود و هیچ کار سنگینی روی Main Thread نباشد.

Job باید progress، cancellation، checkpoint و آزادسازی منابع داشته باشد. اسکن فایل batch-based و قابل توقف باشد. اجرای دوباره درخواست read-only می‌تواند نتیجه تازه تولید کند؛ عملیات مخرب با invocation id و client_operation_id idempotent و محافظت‌شده باشد. قطع اینترنت اسکن محلی را متوقف نمی‌کند؛ ارسال نتیجه در outbox صف می‌شود. عملیات حذف در زمان آفلاین به‌صورت queued اجرا نشود مگر تأیید تازه، هدف معتبر و بررسی مجدد وضعیت در زمان اجرا ممکن باشد؛ در حالت پیش‌فرض عملیات مخرب آفلاین ممنوع است.

اسکن دائمی یا جمع‌آوری پنهان طراحی نمی‌شود. اسکن کامل با اقدام کاربر آغاز می‌شود؛ بررسی‌های سبک دوره‌ای فقط در فاز بعد، با کنترل و رضایت روشن کاربر.

## B.8 Confirmation و Policy یکپارچه

سطح ریسک:
- `read_only`: بدون تأیید موردی؛ نیازمند مجوز OS همچنان برقرار است.
- `permission_grant`: توضیح هدف و رضایت کاربر برای رفتن به Settings و اعطای دسترسی.
- `destructive`: تأیید صریح همان عملیات، همان هدف و همان نسخه اطلاعات.

Confirmation payload برای حذف شامل action، target fingerprint، نام/نوع و اندازه قابل نمایش، دلیل، تعداد اقلام، invocation id و expiry است. hash payload به confirmation متصل می‌شود. تغییر target، URI، اندازه/metadata مؤثر، expiry، permission یا schema باعث invalidation می‌شود. Android قبل از اجرا policy و OS permission را دوباره بررسی می‌کند. System UI ممکن است تأیید نهایی دیگری بخواهد؛ هم‌سفر نباید آن را دور بزند.

مجوز دائمی محدود برای خواندن برخی داده‌ها ممکن است در سطح preference/grant ثبت شود، اما حذف فایل/اپ همیشه confirmation موردی می‌خواهد. لغو grant از صفحه Access Management امکان‌پذیر است.

## B.9 قرارداد خروجی Tool

Envelope مشترک با Tool Invocation موجود:
`invocation_id`, `tool_name`, `schema_version`, `device_id`, `status`, `result`, `error`, `started_at`, `completed_at`, `client_operation_id`.

Statusها: `succeeded`, `partial`, `permission_required`, `permission_revoked`, `unsupported`, `cancelled`, `failed`, `expired`, `rejected_by_policy`. خطاها کددار و قابل اقدام‌اند؛ stack trace یا داده خصوصی به Agent فرستاده نمی‌شود.

خروجی هر Tool محدود و صفحه‌بندی‌شده است. برای اسکن فایل، ابتدا summary و finding refs ارسال شود؛ metadata بیشتر فقط هنگام درخواست جزئیات. نام/مسیر کامل فایل یا package inventory به‌طور پیش‌فرض در telemetry و log قرار نمی‌گیرد.

## B.10 API Backend و اتصال به قرارداد Agent

Toolهای محلی Scanner از همان مسیر عمومی Agent Tool Invocation استفاده می‌کنند؛ endpoint اجرایی مستقل و مسیر دورزننده Policy ایجاد نمی‌شود. Endpointهای مدیریتی/خواندن Scanner پیشنهادی:
- `GET /api/v1/scanner/sessions` — تاریخچه خلاصه اسکن‌های syncشده.
- `GET /api/v1/scanner/sessions/{session_id}` — خلاصه و وضعیت Jobها.
- `GET /api/v1/scanner/findings` — یافته‌های مجاز برای sync، cursor pagination.
- `GET /api/v1/scanner/findings/{finding_id}` — جزئیات syncشده و redacted.
- `POST /api/v1/scanner/sessions` — ثبت metadata شروع/پایان یا خلاصه اسکن با idempotency.
- `POST /api/v1/scanner/sessions/{session_id}/sync` — همگام‌سازی incremental یافته‌ها و وضعیت.

این endpointها نباید امکان ارسال یا اجرای کد، query، path دلخواه یا دستور سیستمی فراهم کنند. هویت کاربر از access token استخراج می‌شود؛ device ownership از ثبت دستگاه احراز می‌شود. payloadها versioned، محدود از نظر اندازه و rate-limited هستند. اطلاعات خام محلی فقط با رضایت و نیاز مشخص ارسال می‌شود.

## B.11 حریم خصوصی و retention

Room منبع اصلی داده عملیاتی Scanner روی دستگاه است. Backend فقط خلاصه‌ها، findingهای انتخاب‌شده و invocation/audit metadata ضروری را نگه می‌دارد. raw file names، full paths، file contents و granular usage history پیش‌فرض local-only هستند. ارسال برای تحلیل AI باید purpose-bound، حداقلی و قابل توضیح باشد.

Retention دسته‌های داده مستقل است: snapshotهای خام محلی قابل پاک‌سازی با سیاست محلی؛ findingهای syncشده تابع کنترل کاربر و retention محصول؛ audit حداقلی بدون داده حساس. حذف حساب/داده باید Scanner data را نیز پوشش دهد. logها نباید شامل path، filename، محتوای فایل، token یا فهرست کامل برنامه‌ها باشند.

## B.12 UI Scanner

صفحات: Overview، Apps، Permissions، Storage، Device، Findings، Access Management. هر صفحه باید Loading، Empty، Success، Partial، Permission Required، Unsupported و Error را از هم متمایز کند. Dashboard فقط خلاصه یافته‌های مبتنی بر شواهد را نمایش می‌دهد؛ امتیاز امنیت کلی یا عبارت «دستگاه کاملاً امن» تولید نمی‌شود.

در Storage کاربر محدوده اسکن و فیلترها را می‌بیند؛ در Findings شواهد و محدودیت هر یافته را می‌بیند؛ در Access Management علت، وضعیت و مسیر لغو هر دسترسی مشخص است. قبل از هر حذف، preview دقیق اقلام نمایش داده می‌شود.

## B.13 تست و Definition of Done

- Package visibility در Android 9 و نسخه‌های جدید، OEMهای متفاوت و package install/uninstall هم‌زمان.
- Usage Access اعطا/رد/لغو و بازه‌های زمانی خالی/ناقص.
- MediaStore/SAF، URI grant پایدار/منقضی، پوشه حذف‌شده، فایل تغییرکرده، provider خطادار.
- الگوریتم duplicate با فایل‌های هم‌نام ولی متفاوت و فایل‌های محتوایی یکسان.
- تأیید حذف، انصراف، payload hash mismatch، expiry و System UI failure.
- RAM metrics و unknown fields روی دستگاه‌های مختلف.
- partial scan، cancellation، process death، WorkManager retry و offline outbox.
- تست عدم نشت path/name/usage در log و telemetry.
- contract test برای manifest/schema نسخه‌دار و Backend/Android mismatch.

Scanner زمانی آماده است که هر نتیجه به داده/منبع و زمان قابل ردیابی باشد؛ محدودیت‌ها آشکار باشند؛ نبود مجوز به‌عنوان سلامت گزارش نشود؛ عملیات مخرب بدون confirmation معتبر انجام نشود؛ و اجرای محلی مستقل از اتصال لحظه‌ای Backend ممکن باشد.

## B.14 تصمیم‌های تثبیت‌شده و موارد باز

**تثبیت‌شده توسط کاربر:**
1. انتشار از Google Play انجام نمی‌شود؛ مسیر APK مستقیم مبنای توزیع اولیه است.
2. نسخه اول برای تحلیل فایل‌ها به MediaStore و SAF اکتفا می‌کند؛ All Files Access جزء پیش‌نیازها نیست.
3. داده خام فایل و جزئیات Usage به‌صورت پیش‌فرض روی دستگاه می‌ماند و ارسال حداقلی و موردنیاز است.

**جهت‌گیری معماری:**
- امکان بررسی All Files Access در نسخه آینده محفوظ است، ولی قابلیت اجباری نیست.
- `QUERY_ALL_PACKAGES` برای APK مستقیم قابل ارزیابی است، اما رفتار واقعی و ضرورت آن باید روی دستگاه‌های هدف تست شود.
- مدل‌های Domain فوق باید هنگام طراحی Room/Sync به schema دقیق تبدیل شوند.

**باز برای طراحی بعدی:** retention دقیق snapshot/finding محلی و سروری؛ آستانه پیش‌فرض فایل حجیم/قدیمی؛ تعداد/حجم مجاز خروجی Tool؛ و ماتریس دقیق APIهای قابل استفاده برای هر نسخه Android/OEM.

---

# الحاقیه C — ترتیب طراحی بعدی

با تکمیل Central Agent، قرارداد API و Planner و یکپارچه‌سازی Scanner، طراحی بعدی باید **معماری داخلی Android و قرارداد اجرایی کلاینت** باشد؛ چون Planner و Scanner هر دو به زیرساخت محلی مشترک نیاز دارند.

دامنه مرحله بعد:
1. Gradle modules و dependency rules نهایی؛ Kotlin، Compose، DI، Coroutines/Flow و build variants.
2. لایه‌های App/Core/Feature/Platform و قرارداد Domain/Repository.
3. Room: entityها، DAOها، migration strategy، indexها و رابطه داده محلی Planner/Scanner/Agent.
4. Local Tool Registry، Android Tool Executor، schema validation، permission gateway، confirmation UI و result serialization.
5. Sync Engine: outbox/inbox، cursor، idempotency، optimistic concurrency، conflict resolution و offline queue.
6. SSE client: اتصال، Last-Event-ID، replay، reconnect/backoff، duplicate event handling و وضعیت foreground/background.
7. WorkManager، notification scheduling، process death، cancellation و محدودیت‌های Android background execution.
8. امنیت محلی: Android Keystore، رمزنگاری داده حساس، device binding، token storage و redaction.
9. UI navigation و state architecture برای Chat، Planner، Scanner و Extensions.
10. تست‌ها، observability و Definition of Done کلاینت.

پس از این مرحله، DDL نهایی PostgreSQL و OpenAPI کامل با مدل‌های واقعی Android تطبیق داده می‌شوند؛ سپس بازبینی سرتاسری معماری و دستورهای اجرایی OpenCode آماده خواهد شد. تا پیش از تکمیل این طراحی‌ها، پیاده‌سازی شروع نمی‌شود.


# الحاقیه D — معماری داخلی Android و قرارداد اجرایی کلاینت

**وضعیت:** طراحی مرجع پیشنهادی؛ تصمیم‌های محصولی تثبیت‌شده در متن مشخص شده‌اند. این الحاقیه مبنای طراحی پیاده‌سازی Android است، نه دستور کدنویسی. هر تغییری در قراردادهای Backend باید با این سند و OpenAPI هم‌نسخه شود.

## D.1 اصول معماری Android

اپلیکیشن Android یک کلاینت هوشمندِ دارای اختیار محدود است؛ نه محل اجرای مدل زبانی و نه یک Backend دوم. نقش آن شامل رابط کاربر، نگهداری داده محلی، اجرای ابزارهای محلی مجاز، مدیریت مجوزهای سیستم‌عامل، اعلان‌ها و همگام‌سازی است.

قواعد غیرقابل نقض:

1. **Central Agent فقط در Backend است.** Android مدل مستقل، Planner Agent مستقل یا Scanner Agent مستقل ندارد.
2. **Backend به Android API یا فایل‌های دستگاه دسترسی مستقیم ندارد.** فقط Tool Invocation نوع‌دار می‌فرستد.
3. **Android مرجع نهایی امکان اجراست.** قبل از اجرای هر Tool، هویت دستگاه، نسخه قرارداد، مجوز OS، سیاست محلی، expiry و confirmation را بررسی می‌کند.
4. **مدل زبانی اختیار اجرای کد یا دستور عمومی ندارد.** هیچ SQL، Shell، JavaScript، reflection command یا مسیر فایل دلخواه از مدل اجرا نمی‌شود.
5. **UI، Domain و Android Framework از هم جدا هستند.** منطق کسب‌وکار در Activity/Composable یا Service نوشته نمی‌شود.
6. **آفلاین یک حالت درجه‌یک است.** عملیات محلی Planner و اسکن‌های محلی مجاز بدون Backend کار می‌کنند؛ قابلیت AI و Sync به اینترنت وابسته‌اند.
7. **همه تغییرات قابل همگام‌سازی ابتدا محلی ثبت می‌شوند.** Outbox و idempotency از ارسال تکراری یا گم‌شدن تغییر جلوگیری می‌کنند.
8. **هیچ عملیات مخربی صرفاً به دلیل وجود Tool Grant دائمی اجرا نمی‌شود.** حذف فایل و درخواست حذف اپ همیشه تأیید موردی می‌خواهند.
9. **داده محلی به‌صورت پیش‌فرض به سرور ارسال نمی‌شود.** به‌خصوص نام و مسیر کامل فایل‌ها و تاریخچه جزئی Usage.
10. **حداقل Android نسخه 9 / API 28 است.** تفاوت APIها و رفتار OEMها باید در Runtime Capability بررسی شود، نه با فرض یکسان بودن همه دستگاه‌ها.

### D.1.1 پشته فنی پیشنهادی

| حوزه | انتخاب مرجع | قاعده |
|---|---|---|
| زبان | Kotlin | کد جدید Kotlin؛ Java فقط برای interop ضروری |
| UI | Jetpack Compose + Material 3 | UI declarative و مبتنی بر state |
| معماری UI | UDF / ViewModel | State یک‌طرفه، Event ورودی، Effect کنترل‌شده |
| هم‌زمانی | Coroutines + Flow | بدون Thread/Executor دستی مگر نیاز اندازه‌گیری‌شده |
| DI | Hilt | تزریق وابستگی در مرزهای مشخص؛ عدم استفاده از Service Locator عمومی |
| دیتابیس | Room | منبع اصلی داده عملیاتی محلی |
| تنظیمات کوچک | DataStore | فقط preferenceهای کوچک؛ نه جایگزین دیتابیس |
| HTTP | OkHttp + Retrofit | TLS، timeout، interceptorهای محدود و قابل تست |
| Serialization | kotlinx.serialization | DTOهای versioned و strict validation |
| Background | WorkManager | کارهای قابل تعویق/ادامه‌پذیر؛ نه تضمین اجرای فوری |
| Navigation | Navigation Compose | مقصدها و آرگومان‌های type-safe |
| تست | JUnit، kotlinx-coroutines-test، MockK یا Fakeها، Compose UI Test | تست قرارداد و رفتار، نه صرفاً تست کلاس |
| Build | Gradle Kotlin DSL + Version Catalog | نسخه‌ها متمرکز و reproducible |

نسخه دقیق dependencyها هنگام ایجاد پروژه با نسخه پایدار سازگار انتخاب و در Version Catalog قفل می‌شود؛ ارتقای عمده dependency بدون اجرای تست regression انجام نمی‌شود. انتخاب DI و کتابخانه‌ها جهت‌گیری معماری است و در مرحله bootstrap با وضعیت پایدار اکوسیستم Android تطبیق داده می‌شود.

## D.2 ماژول‌بندی Gradle و قواعد وابستگی

ساختار پیشنهادی یک اپلیکیشن واحد با ماژول‌های feature و core است؛ در نسخه اول micro-app یا چند APK مستقل ایجاد نمی‌شود.

```text
:app
:core:common
:core:model
:core:designsystem
:core:database
:core:datastore
:core:network
:core:security
:core:sync
:core:notifications
:core:tool-api
:core:tool-runtime
:core:permissions
:core:testing

:feature:chat
:feature:planner
:feature:scanner
:feature:extensions
:feature:settings
```

### D.2.1 مسئولیت ماژول‌ها

- `:app`: Application، Activity اصلی، DI composition root، navigation graph سطح بالا، ثبت Workerها و اتصال Featureها. منطق کسب‌وکار در این ماژول قرار نمی‌گیرد.
- `:core:common`: Result/Error مشترک، Clock، Dispatcher qualifiers، شناسه‌ها، ابزارهای خالص و primitiveهای عمومی.
- `:core:model`: مدل‌های عمومی و مستقل از UI/Android مانند UserId، DeviceId، SyncCursor و قراردادهای مشترک؛ مدل‌های خاص Planner و Scanner در Feature خود باقی می‌مانند.
- `:core:designsystem`: رنگ، typography، spacing، componentهای قابل استفاده مجدد و تم.
- `:core:database`: Room Database، Entityهای مشترک، DAOهای زیرساختی و Migrationها. Entityهای دامنه‌ای می‌توانند در ماژول مالک Feature تعریف شوند و از طریق تجمیع Database ثبت شوند.
- `:core:datastore`: تنظیمات غیرحساس، انتخاب‌های UI و preferenceها. Token یا secret در DataStore ساده ذخیره نمی‌شود.
- `:core:network`: Retrofit/OkHttp، DTOهای transport، auth interceptor، error mapping و SSE transport.
- `:core:security`: رمزنگاری، Keystore، token vault، redaction و بررسی integrityهای محلی قابل اتکا.
- `:core:sync`: Outbox/Inbox، cursor، idempotency، conflict engine و orchestration همگام‌سازی.
- `:core:notifications`: ساخت Notification Channel، اعلان Planner، deep link و مدیریت مجوز اعلان.
- `:core:tool-api`: قرارداد Tool Manifest، schema version، request/result envelope، executor interface و capability model.
- `:core:tool-runtime`: registry، dispatcher، validation، invocation lifecycle، confirmation coordination و ثبت audit محلی.
- `:core:permissions`: checker و launcher مجوزهای Android، وضعیت دسترسی و توضیح rationale؛ مالک هیچ منطق کسب‌وکار نیست.
- `:core:testing`: Fake Clock، test dispatcher، fake repositories و factoryهای داده تست؛ فقط dependency تست.
- `:feature:chat`: UI مکالمه، ذخیره پیام‌ها، نمایش stream و تأیید پیشنهادها؛ Central Agent را فقط از API فراخوانی می‌کند.
- `:feature:planner`: Task، Reminder، Proposal، Agenda، تقویم محلی و ابزارهای محلی Planner.
- `:feature:scanner`: UI و Domain اسکن، repositoryهای Scanner و ثبت Toolهای محلی Scanner در registry.
- `:feature:extensions`: فهرست اتصال سرویس‌ها، OAuth handoff و وضعیت اتصال؛ اسرار OAuth در token vault می‌مانند.
- `:feature:settings`: حساب، دستگاه‌ها، دسترسی‌ها، privacy controls، مجوزهای اعطاشده و خروج از حساب.

### D.2.2 جهت وابستگی

قواعد مجاز:

- `:app` می‌تواند Featureها و Coreهای لازم را به هم متصل کند.
- Feature به Core وابسته می‌شود؛ Core هرگز به Feature وابسته نمی‌شود.
- Featureها مستقیماً به یکدیگر وابسته نمی‌شوند؛ ارتباط از طریق قرارداد مشترک یا navigation event انجام می‌شود.
- `:core:tool-runtime` به `:core:tool-api` وابسته است؛ ابزارهای واقعی در Featureها interface را پیاده‌سازی می‌کنند و از طریق DI به Registry معرفی می‌شوند.
- Domain هر Feature نباید Android Context، Activity، Composable، Retrofit Response یا Room Entity را بشناسد.
- Data/Repository implementation به Domain همان Feature وابسته است؛ Domain فقط interface تعریف می‌کند.
- DTO شبکه و Entity دیتابیس مستقیماً به UI تحویل داده نمی‌شوند؛ Mapper آن‌ها را به Domain Model تبدیل می‌کند.
- هیچ وابستگی چرخه‌ای بین ماژول‌ها مجاز نیست.

ساختار درون هر Feature:

```text
feature/<name>/
  presentation/
    navigation/
    screen/
    component/
    viewmodel/
    state/
  domain/
    model/
    repository/
    usecase/
    policy/
  data/
    local/
    remote/
    mapper/
    repository/
  integration/
    tools/
```

در Featureهایی که نیاز ندارند، پوشه خالی ساخته نمی‌شود. هر کلاس باید مالکیت روشن داشته باشد؛ ساختار پوشه‌ای نباید به لایه‌بندی تشریفاتی تبدیل شود.

### D.2.3 Build variants و محیط‌ها

حداقل دو build type در نظر گرفته شود:
- `debug`: logging توسعه با redaction، endpoint محیط توسعه، StrictMode و ابزارهای تست.
- `release`: minify/shrink، حذف debug logs، عدم نمایش اطلاعات حساس، امضای release و تنظیمات production.

محیط‌های `dev`, `staging`, `production` با BuildConfig/manifest placeholder یا فایل تنظیمات غیرمحرمانه تفکیک می‌شوند. هیچ API key مربوط به AI Provider یا secret سرور داخل APK قرار نمی‌گیرد. امضای release خارج از Repository و در محیط امن نگهداری می‌شود. فایل APK باید با نسخه، versionCode، commit/build provenance و checksum قابل ردیابی باشد.

## D.3 قراردادهای لایه‌ای و جریان داده

هر Feature از سه مرز اصلی پیروی می‌کند:

1. Presentation: دریافت Event، فراخوانی UseCase و تبدیل خروجی به UI State.
2. Domain: قوانین کسب‌وکار، مدل‌های مستقل، interface مخزن و UseCase.
3. Data: پیاده‌سازی Repository، Room/Network source و Mapper.

الگوی استاندارد ViewModel:

- ورودی UI به شکل Eventهای مشخص و کوچک.
- خروجی پایدار به شکل `StateFlow<UiState>`.
- Effectهای یک‌باره مانند navigation یا بازکردن Settings از Flow جداگانه و با مصرف کنترل‌شده.
- ViewModel مستقیماً DAO، Retrofit یا Android Permission API را صدا نمی‌زند.
- خطا به پیام قابل اقدام تبدیل می‌شود؛ stack trace به UI نمایش داده نمی‌شود.
- state پس از process death فقط برای داده‌های کوچک و مناسب از SavedStateHandle بازیابی می‌شود؛ داده اصلی در Room است.

Repository ابتدا منبع محلی را برای نمایش سریع می‌خواند. Network source برای refresh یا sync استفاده می‌شود. نتیجه شبکه در transaction محلی ذخیره می‌شود و UI از Flow دیتابیس به‌روزرسانی می‌شود. UI نباید دو منبع حقیقت مستقل (یک state شبکه و یک state دیتابیس متناقض) داشته باشد.

### D.3.1 مدل خطا

خطاها در سطح Domain به گروه‌های پایدار تبدیل شوند:
`network_unavailable`, `unauthorized`, `forbidden`, `not_found`, `conflict`, `validation_failed`, `rate_limited`, `server_error`, `permission_required`, `permission_revoked`, `unsupported`, `storage_unavailable`, `cancelled`, `unknown`.

خطای شبکه retryable بودن را از قرارداد سرور دریافت می‌کند؛ خطای validation یا unauthorized به‌صورت خودکار retry نمی‌شود. متن فنی و جزئیات داخلی به کاربر نشان داده نمی‌شود، اما شناسه پیگیری `request_id` در صورت نیاز قابل مشاهده است.

## D.4 طراحی Room و مدل داده محلی

Room منبع اصلی داده عملیاتی آفلاین است. داده‌های سرور پس از دریافت در همان مدل محلی upsert می‌شوند؛ UI مستقیماً به API وابسته نیست.

### D.4.1 اصول schema

- کلیدهای موجودیت‌های syncشونده UUID هستند و در دستگاه تولید می‌شوند؛ تولید ID محلی امکان ثبت آفلاین را فراهم می‌کند.
- هر رکورد متعلق به `account_id` و در موارد لازم `device_id` است. بعد از logout، داده حساب قبلی نباید به حساب بعدی نشت کند.
- زمان‌ها در DB به UTC epoch یا ISO-8601 استانداردشده ذخیره می‌شوند؛ timezone IANA جداگانه نگهداری می‌شود. زمان محلی بدون offset به‌عنوان timestamp قطعی ذخیره نمی‌شود.
- رکوردهای syncشونده دارای `server_version`, `local_revision`, `sync_state`, `updated_at`, `deleted_at` یا معادل lifecycle مشخص هستند.
- حذف syncشونده ابتدا tombstone می‌سازد؛ حذف فیزیکی فقط پس از تأیید sync و پایان دوره نگهداری لازم انجام می‌شود.
- عملیات چندجدولی وابسته در Room transaction انجام می‌شوند.
- هیچ داده کاربر با کلید صرفاً نام/عنوان مشترک شناسایی نمی‌شود؛ UUID و مالکیت معیار است.
- مقادیر enum در DB به‌صورت string پایدار یا کد نسخه‌دار ذخیره می‌شوند؛ ترتیب ordinal enum هرگز قرارداد ذخیره‌سازی نیست.

### D.4.2 جداول محلی پیشنهادی

| جدول | داده‌های اصلی | مالک/کاربرد |
|---|---|---|
| `local_account_state` | account_id، active_device_id، auth_state، last_sync_at | وضعیت حساب جاری، بدون token خام |
| `local_conversations` | conversation_id، account_id، title، created_at، updated_at، server_version | مکالمه |
| `local_messages` | message_id، conversation_id، role، content، created_at، event_at، expires_at، delivery_state، server_version | پیام و lifecycle مستقل |
| `local_agent_runs` | run_id، conversation_id، status، last_event_id، started_at، completed_at | وضعیت اجرای Agent |
| `local_agent_events` | event_id، run_id، sequence، event_type، payload_redacted، received_at | replay و جلوگیری از پردازش تکراری؛ retention محدود |
| `local_tasks` | task_id، title، description، status، priority، due_at، timezone، all_day، version، sync_state | Task آفلاین |
| `local_reminders` | reminder_id، task_id، trigger_at، timezone، status، notification_id، version | یادآوری وابسته به Task |
| `local_planning_proposals` | proposal_id، state، payload، expires_at، server_version | پیشنهادهای AI پیش از تأیید |
| `local_scanner_sessions` | session_id، scan_type، status، started_at، finished_at، summary_json، sync_state | Job اسکن |
| `local_scanner_findings` | finding_id، session_id، category، severity، evidence_minimal، confidence، status، detected_at | یافته‌های Scanner |
| `local_tool_invocations` | invocation_id، tool_name، schema_version، status، risk، created_at، expires_at، result_redacted | اجرای ابزار |
| `local_pending_confirmations` | confirmation_id، invocation_id، payload_hash، target_fingerprint، expires_at، decision | تأییدهای در انتظار |
| `local_tool_grants` | grant_id، tool_name، scope_json، granted_at، expires_at، revoked_at | مجوز دائمی محدود؛ بدون جایگزینی OS permission |
| `sync_outbox` | operation_id، entity_type، entity_id، operation، payload، base_version، created_at، retry_count، state | ارسال تغییرات |
| `sync_cursors` | stream_name، cursor، updated_at | موقعیت pull/sync |
| `processed_server_events` | event_id، stream_id، processed_at | deduplication رویداد |
| `local_preferences` | key، value، updated_at | preferenceهای غیرحساس |
| `local_access_snapshot` | capability، status، checked_at، explanation_code | آخرین وضعیت دسترسی‌ها؛ وضعیت لحظه اجرا دوباره بررسی می‌شود |

این فهرست مدل منطقی اولیه است؛ schema نهایی با DDL و API یکسان‌سازی می‌شود. جداول Feature می‌توانند در ماژول مالک خود تعریف شوند، ولی در یک RoomDatabase واحد یا Databaseهای جدا فقط با دلیل فنی روشن تجمیع می‌شوند. برای نسخه اول یک RoomDatabase واحد با DAOهای ماژولار و Migration مرکزی پیشنهاد می‌شود.

### D.4.3 Index و Constraint محلی

Indexهای ضروری:
- `local_messages(conversation_id, created_at)`
- `local_tasks(account_id, status, due_at)`
- `local_reminders(status, trigger_at)`
- `local_scanner_findings(session_id, severity, detected_at)`
- `local_tool_invocations(status, created_at)`
- `sync_outbox(state, created_at)`
- `processed_server_events(event_id)` به‌صورت unique
- `local_agent_events(run_id, sequence)` به‌صورت unique

Foreign keyها با cascade/restrict آگاهانه تعریف شوند. حذف Task باید Reminderهای وابسته را طبق قانون Domain لغو کند؛ حذف پیام خام نباید Task یا Reminder استخراج‌شده را حذف کند. برای `sync_outbox` حذف رکورد اصلی نباید پیش از تعیین تکلیف عملیات در صف انجام شود.

### D.4.4 Migration و نگهداری

- `fallbackToDestructiveMigration` در release ممنوع است.
- هر schema change migration نسخه‌دار و تست migration از نسخه قبلی به نسخه جدید دارد.
- migrationهای مخرب باید backup/restore یا تبدیل مرحله‌ای داشته باشند.
- migration نباید داده حساب A را به حساب B نسبت دهد.
- پاک‌سازی با Worker دوره‌ای محدود و batch انجام می‌شود؛ عملیات پاک‌سازی در زمان اجرای فعال کاربر یا sync حساس با lock/transaction هماهنگ می‌شود.
- پیام خام دارای event date پس از تاریخ رویداد طبق تصمیم محصول حذف می‌شود؛ Task و Reminder مشتق‌شده lifecycle جدا دارند.
- retention پیام‌های بدون event date هنوز باید به سیاست محصولی نهایی تبدیل شود؛ تا آن زمان حذف خودکار آن‌ها با حدس زمانی انجام نمی‌شود.

### D.4.5 هم‌زمانی و transaction

Room transaction برای تغییرهای وابسته استفاده می‌شود؛ نمونه تأیید Proposal:
1. Proposal در وضعیت قابل تأیید و منقضی‌نشده بررسی شود.
2. Task و Reminderهای تأییدشده با شناسه‌های پایدار ایجاد شوند.
3. Proposal به approved تغییر کند.
4. Outbox mutationها ثبت شوند.
5. همه تغییرات در یک transaction commit شوند.

تأیید تکراری باید idempotent باشد و Task تکراری نسازد. برای تغییر Task با نسخه سرور قدیمی، `base_version` در Outbox ثبت می‌شود تا Backend conflict را تشخیص دهد.

## D.5 Local Tool Registry و Android Executor

### D.5.1 مرز اختیار

Tool Registry در Backend فهرست ابزارهای قابل درخواست را برای Agent فراهم می‌کند. Android Registry فقط ابزارهای محلی واقعاً نصب‌شده در همان build و مجاز در آن دستگاه را می‌شناسد. یک Tool تا وقتی در هر دو سمت manifest سازگار ندارد قابل اجرا نیست.

Manifest حداقل شامل:
`name`, `schema_version`, `executor`, `risk`, `required_capabilities`, `requires_confirmation`, `supports_offline`, `timeout_seconds`, `input_schema`, `output_schema`, `min_app_version`.

نام ابزار و schema version شناسه قراردادند؛ تغییر ناسازگار، نسخه جدید می‌خواهد. Android نباید schema ناشناخته را با حدس یا نادیده‌گرفتن فیلدها اجرا کند.

### D.5.2 اجزای Runtime

- `LocalToolRegistry`: ثبت ابزارهای مجاز و جست‌وجو با نام و نسخه دقیق.
- `ToolRequestValidator`: بررسی JSON schema/DTO، محدودیت اندازه و فیلدهای مجاز.
- `InvocationDispatcher`: ایجاد execution context، timeout، cancellation و انتخاب executor.
- `LocalPolicyEvaluator`: بررسی risk، user grant، وضعیت حساب، device binding و policy نسخه اپ.
- `PermissionGateway`: بررسی مجوز OS و درخواست آن فقط از مسیر UI قابل مشاهده.
- `ConfirmationCoordinator`: نمایش تأیید کاربر و تولید تصمیم مرتبط با payload hash.
- `ToolResultSanitizer`: محدودسازی حجم و redaction خروجی.
- `InvocationRepository`: نگهداری state و audit محلی و ارسال وضعیت به Backend.
- `ToolExecutor`: interface ابزار؛ پیاده‌سازی واقعی در Feature مالک ابزار قرار دارد.

### D.5.3 چرخه اجرای Tool

1. Backend یک invocation با شناسه یکتا، نام و schema version، input محدود، device target و expiry می‌فرستد.
2. Android دریافت را ثبت و تکراری بودن invocation را بررسی می‌کند.
3. ابزار و schema دقیق در Registry resolve می‌شود؛ نسخه ناسازگار `unsupported` برمی‌گرداند.
4. ورودی validate و اندازه/عمق/محدودیت فیلدها بررسی می‌شود.
5. Device/account binding، expiry و وضعیت اپ بررسی می‌شوند.
6. Local Policy risk و نیاز confirmation را تعیین می‌کند؛ مدل نمی‌تواند risk را پایین بیاورد.
7. Permission Gateway مجوزهای OS را بررسی می‌کند. اگر لازم باشد، اجرا به `permission_required` می‌رود و UI دلیل و مسیر Settings را نشان می‌دهد.
8. در عملیات حساس، ConfirmationCoordinator تأیید همان payload و target را می‌گیرد.
9. درست پیش از اجرا، مجوز، target fingerprint، expiry و confirmation دوباره بررسی می‌شوند.
10. Executor روی dispatcher مناسب اجرا می‌شود؛ UI thread هرگز محل I/O یا اسکن سنگین نیست.
11. نتیجه validate، sanitize و در Room ثبت می‌شود.
12. نتیجه به Backend ارسال یا در Outbox صف می‌شود؛ ارسال نتیجه به معنی اجرای مجدد نیست.

Stateهای invocation:
`received → validating → waiting_for_permission | waiting_for_confirmation → queued → running → succeeded | partial | failed | cancelled | expired | rejected_by_policy | unsupported`.

تغییر state باید monotonic و transitionها صریح باشند. terminal state بدون مسیر recovery معتبر دوباره اجرا نمی‌شود. نتیجه دیررس invocation منقضی‌شده پذیرفته نمی‌شود مگر قرارداد صریح recovery آن را مجاز کند.

### D.5.4 Idempotency و اجرای مخرب

- `invocation_id` شناسه یکتای اجرای سمت سرور است.
- `client_operation_id` شناسه یکتای عملیات محلی است.
- عملیات read-only می‌تواند با درخواست جدید تکرار شود؛ نتیجه قبلی صرفاً cache قطعی محسوب نمی‌شود.
- عملیات مخرب با تکرار همان شناسه نباید دوباره اثر بگذارد.
- حذف فایل قبل از اجرا، URI و metadata و target fingerprint را دوباره بررسی می‌کند.
- حذف اپ از طریق مسیر رسمی سیستم و با تعامل کاربر انجام می‌شود؛ باز شدن صفحه uninstall به معنی حذف موفق نیست.
- عملیات destructive در حالت آفلاین به‌طور پیش‌فرض اجرا نمی‌شود؛ confirmation قدیمی پس از تغییر وضعیت/زمان قابل استفاده مجدد نیست.

### D.5.5 Tool Result Envelope

```json
{
  "invocation_id": "uuid",
  "client_operation_id": "uuid",
  "tool_name": "scanner.get_memory_info",
  "schema_version": "1",
  "device_id": "uuid",
  "status": "succeeded",
  "result": {},
  "error": null,
  "started_at": "RFC3339 timestamp",
  "completed_at": "RFC3339 timestamp"
}
```

`result` فقط با schema همان Tool تفسیر می‌شود. خطاها کددار و بدون stack trace هستند. اگر بخشی از اسکن موفق و بخشی محدود باشد، `partial` و limitations/evidence در خروجی ثبت می‌شود؛ خطای یک آیتم نباید به‌صورت موفقیت کامل گزارش شود.

## D.6 Permission Gateway و Confirmation UX

### D.6.1 Permission Gateway

تمام درخواست‌های مجوز از یک درگاه مشترک عبور می‌کنند؛ Featureها نباید پراکنده و مستقیم permission flow مستقل بسازند.

هر capability شامل:
- شناسه capability
- توضیح هدف و قابلیت وابسته
- Android API levelهای پشتیبانی‌شده
- روش بررسی وضعیت
- روش درخواست (runtime dialog، Settings، SAF picker یا system intent)
- وضعیت‌های استاندارد
- مسیر بازگشت و re-check
- پیام rationale و راهنمای لغو

وضعیت‌ها:
`not_requested`, `granted`, `denied`, `permanently_denied` فقط در صورت قابل تشخیص بودن، `restricted_by_platform`, `not_applicable`, `unknown`.

مجوزهای special access مانند Usage Access یا All Files Access با runtime permission عادی اشتباه گرفته نمی‌شوند. پس از بازگشت از Settings، وضعیت واقعی دوباره query می‌شود؛ بازگشت از صفحه Settings به‌تنهایی grant محسوب نمی‌شود. در هر Tool execution مجوز لازم دوباره بررسی می‌شود، چون کاربر ممکن است آن را revoke کرده باشد.

### D.6.2 جریان UX مجوز

1. کاربر قابلیت را انتخاب می‌کند یا Agent نیاز آن را توضیح می‌دهد.
2. صفحه توضیح می‌دهد چه داده‌ای، برای چه هدفی و در چه محدوده‌ای استفاده می‌شود.
3. کاربر انتخاب می‌کند ادامه دهد یا انصراف دهد.
4. سیستم مجوز را از مسیر رسمی Android درخواست می‌کند.
5. اپ بعد از بازگشت وضعیت واقعی را بررسی می‌کند.
6. قابلیت فقط در صورت grant معتبر فعال می‌شود.
7. صفحه Access Management وضعیت، کاربرد و مسیر لغو را نشان می‌دهد.

درخواست گروهی و بی‌هدف همه مجوزها در شروع برنامه ممنوع است. هر permission در زمان استفاده از قابلیت مرتبط درخواست می‌شود.

### D.6.3 Confirmation UX

Confirmation با permission فرق دارد:
- Permission اجازه دسترسی OS به capability است.
- Confirmation اجازه انجام یک اقدام مشخص است.

برای هر عملیات حساس صفحه تأیید باید action، هدف دقیق، اثر، تعداد اقلام، داده قابل حذف و برگشت‌پذیری را نمایش دهد. تأیید به `confirmation_id`, `invocation_id`, `payload_hash`, `target_fingerprint`, `expires_at` و user decision متصل می‌شود.

تأیید مبهم مانند «همیشه اجازه بده» برای عملیات مخرب وجود ندارد. مجوز دائمی فقط برای Toolهای منتخب و scope محدود، قابل مشاهده و قابل لغو است. لغو grant اپ، مجوز OS را خودکار revoke نمی‌کند و برعکس؛ UI باید این دو را جدا نشان دهد.

## D.7 Sync Engine: Outbox، Pull، Conflict و Offline

### D.7.1 معماری

Sync Engine یک ماژول مشترک است؛ Planner و Scanner منطق ارسال اختصاصی تکراری نمی‌سازند. هر Feature فقط تغییر دامنه خود را در Outbox ثبت می‌کند و Sync Engine transport/retry/cursor را مدیریت می‌کند.

اجزا:
- `OutboxStore`: عملیات محلی آماده ارسال.
- `SyncScheduler`: زمان‌بندی sync بر اساس اتصال، foreground و محدودیت باتری.
- `SyncCoordinator`: ترتیب اجرای push/pull و جلوگیری از اجرای هم‌زمان ناسازگار.
- `SyncApi`: DTO و endpointهای versioned.
- `ConflictResolver`: merge خودکار موارد امن و ایجاد conflict قابل انتخاب.
- `InboxProcessor`: اعمال تغییرهای سرور به Room با deduplication.
- `SyncCursorStore`: نگهداری cursor برای هر stream.
- `SyncDiagnostics`: ثبت خطا/تلاش بدون محتوای حساس.

### D.7.2 Outbox

هر رکورد Outbox:
`operation_id`, `account_id`, `device_id`, `entity_type`, `entity_id`, `operation`, `payload_version`, `payload`, `base_server_version`, `created_at`, `attempt_count`, `next_attempt_at`, `state`.

Stateها:
`pending`, `in_flight`, `retry_wait`, `blocked_auth`, `blocked_conflict`, `completed`, `permanently_failed`, `cancelled`.

قواعد:
- ثبت Entity و Outbox در یک Room transaction.
- هر operation شناسه ثابت دارد؛ retry شناسه تازه نمی‌سازد.
- درخواست mutation از `Idempotency-Key` استفاده می‌کند.
- payload hash سمت سرور برای تشخیص استفاده مجدد از یک key با payload متفاوت بررسی می‌شود.
- خطای 401 به refresh flow کنترل‌شده می‌رود؛ refresh failure کاربر را به ورود مجدد هدایت می‌کند.
- 429 از `Retry-After` پیروی می‌کند.
- خطای 5xx و network timeout با exponential backoff و jitter و سقف تلاش/زمان retry می‌شود.
- 4xx validation/forbidden به‌صورت کورکورانه retry نمی‌شود.
- Outbox یک poison operation را از ارسال سایر entityها بازنمی‌دارد؛ خطا جداگانه ثبت و قابل اقدام می‌شود.

### D.7.3 Pull و Inbox

- هر stream cursor مستقل دارد؛ cursor تنها پس از commit موفق تمام تغییرهای صفحه جلو می‌رود.
- pull صفحه‌بندی‌شده و قابل ادامه است.
- هر رویداد با event_id یا entity/version deduplicate می‌شود.
- اعمال تغییر سرور و ثبت processed marker در یک transaction است.
- حذف سرور به tombstone تبدیل می‌شود؛ حذف محلی فقط بعد از سیاست retention و اطمینان از sync.
- اگر cursor منقضی یا نامعتبر باشد، سرور snapshot/re-sync لازم را اعلام می‌کند؛ کل دیتابیس بی‌دلیل پاک نمی‌شود.
- تغییرهای کاربر در زمان re-sync حفظ و دوباره با version بررسی می‌شوند.

### D.7.4 Conflict Resolution

تعارض عمومی با Last-Write-Wins حل نمی‌شود.

مواردی که می‌توانند merge خودکار شوند:
- تغییر فیلدهای مستقل و غیرمتعارض، مانند تغییر عنوان روی یک دستگاه و تغییر رنگ/برچسب روی دستگاه دیگر، در صورتی که معنای دامنه اجازه دهد.
- تغییر preferenceهای مستقل.
- افزودن رکوردهای جدید با UUIDهای متفاوت.

موارد نیازمند انتخاب کاربر:
- دو تغییر متفاوت در زمان یا تاریخ یک Task.
- تغییر recurrence یا timezone.
- حذف در یک دستگاه و ویرایش در دستگاه دیگر.
- تکمیل/لغو در برابر تغییر وضعیت متعارض.
- تغییر هم‌زمان Reminder به‌نحوی که زمان یا معنای آن متفاوت شود.
- هر conflict که merge خودکار بتواند تعهد زمانی کاربر را عوض کند.

Conflict record باید نسخه سرور، نسخه محلی، فیلدهای متعارض و گزینه‌های قابل فهم را نشان دهد. انتخاب کاربر یک mutation جدید با base version تازه ایجاد می‌کند؛ تاریخچه conflict برای audit حداقلی حفظ می‌شود.

### D.7.5 Offline Matrix

| قابلیت | آفلاین |
|---|---|
| مشاهده Task/Agenda ذخیره‌شده | بله |
| ساخت/ویرایش/تکمیل Task دستی | بله |
| ساخت/ویرایش Reminder محلی | بله |
| اجرای اعلان محلی زمان‌بندی‌شده | بله، با محدودیت‌های Android |
| اجرای اسکن محلی مجاز | بله |
| مشاهده یافته‌های محلی | بله |
| مکالمه با مدل و تحلیل AI | خیر |
| دریافت Tool Invocation جدید از Backend | خیر |
| همگام‌سازی با Calendar/Backend | خیر |
| حذف مخرب فایل از طریق Agent | خیر، در حالت پیش‌فرض |
| نگهداری تغییرهای قابل Sync | بله، در Outbox |

## D.8 SSE Client و ارتباط زنده با Central Agent

### D.8.1 مسئولیت‌ها

SSE فقط کانال دریافت eventهای Agent Run است؛ جایگزین APIهای query/mutation یا Sync Engine نیست. درخواست شروع Run از HTTPS انجام می‌شود و `run_id` برمی‌گرداند. سپس Android event stream همان Run را دریافت می‌کند.

SSE Client باید:
- احراز هویت و refresh کنترل‌شده داشته باشد.
- `Last-Event-ID` را برای replay ارسال کند.
- event ID و sequence را بررسی کند.
- heartbeat و timeout را مدیریت کند.
- reconnect با backoff و jitter داشته باشد.
- duplicate event را بی‌اثر کند.
- `replay_gap` را تشخیص دهد و snapshot Run را از endpoint status بگیرد.
- disconnect شبکه را با cancel کردن Run اشتباه نگیرد.
- terminal event را ثبت و stream را ببندد.

### D.8.2 پردازش Event

Eventهای شناخته‌شده شامل:
`run.accepted`, `run.started`, `message.delta`, `message.completed`, `tool.requested`, `tool.running`, `tool.completed`, `confirmation.required`, `proposal.ready`, `run.waiting`, `run.completed`, `run.failed`, `run.cancelled`, `replay_gap`.

قواعد:
- event با event_id/sequence یکتا ثبت می‌شود.
- event قدیمی یا تکراری دوباره به UI اعمال نمی‌شود.
- `message.delta` برای نمایش streaming است؛ پیام نهایی با `message.completed` به‌صورت canonical ذخیره می‌شود.
- بعد از process death، Runهای غیرterminal از endpoint status بازیابی می‌شوند.
- در صورت `replay_gap`، snapshot مرجع جایگزین بازسازی حدسی eventهای ازدست‌رفته می‌شود.
- Tool request از SSE مستقیماً اجرا نمی‌شود؛ فقط به Tool Runtime تحویل داده می‌شود تا همه Policyها را بررسی کند.

### D.8.3 Lifecycle و اتصال

- در foreground، SSE می‌تواند در طول Run فعال بماند.
- با رفتن اپ به background، سیستم می‌تواند stream را ببندد و بعداً از آخرین event ID ادامه دهد؛ اجرای دائمی socket در background هدف نیست.
- FCM در صورت استفاده فقط wake-up hint است، نه منبع حقیقت و نه حامل مجوز اجرای Tool.
- اعلان push نباید شامل محتوای خصوصی پیام یا جزئیات فایل باشد.
- برای Runهای طولانی، UI وضعیت انتظار/ادامه را نشان می‌دهد و polling status با backoff fallback است.
- کاربر می‌تواند Run را با endpoint cancel لغو کند؛ بستن صفحه یا قطع شبکه به معنی لغو نیست.

## D.9 WorkManager و Background Execution

WorkManager برای کارهایی است که باید پس از خروج Activity یا process death ادامه‌پذیر باشند و زمان دقیق شروع آن‌ها حیاتی نیست.

کاربردها:
- `OutboxSyncWorker`: ارسال mutationهای محلی.
- `InboxSyncWorker`: دریافت تغییرهای سرور.
- `ScannerJobWorker`: اسکن batch-based و قابل ادامه.
- `ReminderReconcileWorker`: تطبیق Reminderهای Room با Alarm/Notificationهای زمان‌بندی‌شده.
- `MessageRetentionWorker`: پاک‌سازی پیام‌های خام منقضی‌شده طبق policy.
- `UploadWorker`: در صورت افزودن upload فایل، ارسال chunked و قابل retry.
- `DiagnosticsCleanupWorker`: پاک‌سازی داده تشخیصی منقضی.

قواعد:
- هر Worker ورودی کوچک و versioned دارد؛ state واقعی در Room نگهداری می‌شود.
- Workerها idempotent و قابل retry هستند.
- unique work برای جلوگیری از اجرای موازی job یکسان استفاده می‌شود.
- constraints مانند network connected، charging یا battery-not-low فقط وقتی لازم‌اند اعمال می‌شوند.
- کار طولانی اسکن checkpoint و progress ثبت می‌کند.
- cancellation از WorkManager به coroutine و executor منتقل می‌شود.
- کارهای کوتاه و تعاملی داخل coroutine foreground اجرا می‌شوند، نه Worker بی‌دلیل.
- زمان اجرای دقیق WorkManager تضمین نمی‌شود؛ برای deadlineهای دقیق Reminder باید سازوکار زمان‌بندی جداگانه و محدودیت‌های exact alarm بررسی شود.
- Foreground Service فقط برای کار واقعاً قابل مشاهده و طولانی که نیاز به اطلاع کاربر دارد، با رعایت محدودیت‌های نسخه Android استفاده می‌شود؛ راه فرار عمومی از محدودیت background نیست.

### D.9.1 Reminder و اعلان

Room منبع حقیقت Reminder است؛ سیستم اعلان فقط زمان‌بندی مشتق‌شده را اجرا می‌کند. پس از reboot، تغییر timezone، تغییر ساعت، تغییر Reminder یا revoke شدن مجوز اعلان، ReminderReconcileWorker وضعیت را بازسازی می‌کند.

- Notification Channel مشخص و قابل تنظیم.
- Android 13+ مجوز `POST_NOTIFICATIONS` فقط هنگام فعال‌سازی اعلان درخواست می‌شود.
- اعلان بدون مجوز، Reminder را حذف نمی‌کند؛ UI وضعیت notification permission را نشان می‌دهد.
- `notification_id` پایدار از reminder_id مشتق می‌شود.
- لغو/تغییر Reminder، اعلان قبلی را cancel و زمان جدید را schedule می‌کند.
- تغییر timezone برای Reminderهای مطلق و محلی طبق semantics ذخیره‌شده تفسیر می‌شود.
- exact alarm فقط در صورت نیاز محصولی واقعی و پس از بررسی eligibility و سیاست Android درخواست می‌شود؛ نسخه اول باید با زمان‌بندی غیرexact هم رفتار قابل قبول داشته باشد.
- اعلان روی صفحه قفل محتوای حساس را به‌صورت پیش‌فرض مخفی می‌کند.

## D.10 امنیت محلی، Keystore و مدیریت نشست

### D.10.1 Token Vault

Access token و Refresh token:
- در فایل ساده، SharedPreferences، DataStore یا Room به‌صورت plaintext ذخیره نمی‌شوند.
- کلید رمزنگاری در Android Keystore تولید می‌شود.
- مقدار token با AES-GCM و nonce یکتا رمز می‌شود؛ ciphertext و metadata لازم ذخیره می‌شوند.
- کلید قابل export نیست.
- در صورت invalidation کلید یا خرابی ciphertext، نشست به‌صورت امن invalid می‌شود و ورود مجدد لازم است؛ fallback به ذخیره plaintext وجود ندارد.
- Refresh token rotation و reuse detection سمت سرور authoritative است.
- access token کوتاه‌عمر است و فقط در حافظه نگهداری می‌شود مگر نیاز عملی مشخصی ثابت شود.
- log، crash report و analytics هرگز token، Authorization header یا OTP را ثبت نمی‌کنند.

### D.10.2 رمزنگاری و داده محلی

- Android file-based encryption و sandbox سیستم‌عامل خط پایه حفاظت داده‌اند.
- داده‌های بسیار حساس مانند token، OAuth credential و secretهای محلی با Keystore-backed encryption محافظت می‌شوند.
- برای رمزنگاری کل Room DB می‌توان SQLCipher را پس از ارزیابی نگهداری dependency، عملکرد، migration و بازیابی کلید انتخاب کرد؛ تا قبل از تصمیم و تست، نباید ادعای encrypted database کامل مطرح شود.
- نام/مسیر فایل و جزئیات Usage در log، crash metadata و eventهای شبکه redacted می‌شوند.
- backup سیستم برای داده‌های حساس کنترل می‌شود؛ token vault و داده‌های حساس نباید به backup ناامن منتقل شوند.
- خروج از حساب، tokenها را revoke/پاک می‌کند، داده cache حساب را طبق سیاست خروج پاک یا قفل می‌کند و pending Outbox حساب قبلی را به حساب دیگر منتقل نمی‌کند.

### D.10.3 Device Binding و نشست

- device_id یک شناسه اپلیکیشن با چرخه عمر مشخص است، نه IMEI یا شناسه سخت‌افزاری ممنوع/حساس.
- ثبت دستگاه با Backend انجام می‌شود و مالکیت account/device بررسی می‌شود.
- حذف یا revoke دستگاه از سرور باید در درخواست‌های بعدی به 401/403 یا device_revoked منجر شود.
- در زمان logout، SSE و Workerهای مختص حساب متوقف یا به حالت امن منتقل می‌شوند.
- نشست یک‌ماهه هدف محصول است؛ expiry واقعی و rotation در Backend تعیین می‌شود، نه ساعت محلی دستگاه.
- OTP فقط برای احراز هویت است و هیچ‌گاه در log یا telemetry ذخیره نمی‌شود.

### D.10.4 دفاع در برابر ورودی مخرب

- Deep link و Intent ورودی validate می‌شوند؛ exported component حداقلی است.
- WebView برای احراز هویت حساس یا اجرای دستور استفاده نمی‌شود مگر با ضرورت مستند و تنظیمات امن.
- ورودی Tool و محتوى پیام untrusted data هستند؛ به‌عنوان کد اجرا نمی‌شوند.
- URIهای SAF فقط در scope grant شده استفاده می‌شوند.
- فایل‌های ناشناخته برای preview یا parse در sandbox کتابخانه‌های امن و با محدودیت حجم بررسی می‌شوند.
- TLS certificate validation استاندارد فعال است؛ trust-all و hostname verifier سفارشی ممنوع.
- logهای release فاقد محتوای پیام، فایل، package inventory، token و اطلاعات شخصی‌اند.

## D.11 Navigation، UI State و یکپارچه‌سازی Featureها

### D.11.1 سطح‌های اصلی UI

Navigation سطح بالا:
- Chat
- Planner
- Scanner
- Extensions
- Settings

Navigation graph سطح بالا در `:app` تعریف می‌شود و هر Feature مسیرهای داخلی خود را به‌صورت قرارداد قابل فراخوانی عرضه می‌کند. Featureها نباید مستقیماً یکدیگر را import کنند.

### D.11.2 قرارداد UI State

هر صفحه state صریح دارد؛ برای نمونه:
`Loading`, `Content`, `Empty`, `Partial`, `PermissionRequired`, `Offline`, `Error`.

این وضعیت‌ها با هم خلط نمی‌شوند:
- Empty یعنی بررسی/دریافت موفق بوده و داده‌ای وجود ندارد.
- PermissionRequired یعنی بررسی انجام نشده یا کامل نیست.
- Partial یعنی بخشی از داده موجود است و limitation مشخصی دارد.
- Offline یعنی داده محلی نمایش داده می‌شود اما refresh/sync در دسترس نیست.
- Error یعنی عملیات ناموفق بوده و علت/اقدام بعدی مشخص است.

Composableها pure و state-driven هستند. side effect مانند permission request، navigation، opening system Settings و scheduling notification در event handler/Effect کنترل‌شده انجام می‌شود؛ هنگام recomposition نباید دوباره اجرا شوند.

### D.11.3 اتصال Featureها به Agent

Chat فقط Run را آغاز و eventها را نمایش می‌دهد. Proposal مربوط به Planner در UI Chat یا Planner قابل نمایش است، اما تصمیم تأیید در Domain Planner ثبت می‌شود. تأیید کاربر باعث mutation محلی/سروری idempotent می‌شود. Toolهای Scanner نیز از همان Tool Runtime اجرا می‌شوند و صفحه Scanner صرفاً UI مشاهده و مدیریت نتایج است.

Extensions وضعیت اتصال را از منبع معتبر Backend/Android نشان می‌دهد. اگر سرویس متصل نیست، UI مسیر اتصال رسمی را ارائه می‌کند؛ مدل نباید اتصال فرضی یا داده ساختگی نمایش دهد.

### D.11.4 Accessibility و Localization

- متن‌ها از resource و string catalog می‌آیند؛ متن کاربر یا Agent hardcode نمی‌شود.
- layout با RTL/LTR سازگار است.
- تاریخ و ساعت با locale کاربر نمایش داده می‌شود ولی timezone IANA در Domain حفظ می‌شود.
- کنترل‌ها دارای content description، focus order و touch target مناسب‌اند.
- وضعیت‌های خطا، تأیید و دسترسی فقط با رنگ منتقل نمی‌شوند.

## D.12 Observability، Logging و Privacy

Telemetry حداقلی و purpose-bound است:
- app version، OS API level، نوع خطای فنی، زمان/مدت عملیات، نتیجه کلی و request_id.
- شناسه‌های تصادفی invocation/run در صورت نیاز برای عیب‌یابی.
- بدون متن پیام، token، OTP، نام فایل، full path، جزئیات Usage یا فهرست کامل برنامه‌ها.

Log level در release محدود است. redaction در لایه مرکزی انجام می‌شود و هر Feature مجاز به log کردن arbitrary payload نیست. خطاهای قابل مشاهده به کاربر باید action-oriented باشند. crash reporting در صورت افزودن، قبل از ارسال داده حساس را حذف می‌کند و باید در Privacy disclosure توضیح داده شود.

## D.13 تست و کیفیت Android

### D.13.1 Test pyramid

1. Unit tests برای Domain، policy، mapper، conflict resolver و state reducer.
2. Room DAO tests و migration tests با in-memory/temporary database.
3. Contract tests برای Tool Manifest، schema version، API DTO و SSE event.
4. Integration tests برای Repository، Outbox/Inbox، token refresh و Tool Runtime.
5. Instrumentation tests برای Permission Gateway، SAF، Notification و Android API differences.
6. Compose UI tests برای مسیرهای اصلی، confirmation و حالت‌های Empty/Partial/PermissionRequired.
7. End-to-end tests با Backend staging برای OTP، Agent Run، Tool Invocation، Planner approval و Sync.

### D.13.2 ماتریس دستگاه و نسخه

حداقل تست:
- API 28 به‌عنوان minimum supported.
- API 29/30 برای Scoped Storage transition.
- API 31/32 برای محدودیت‌های background و exact alarm.
- API 33 برای notification و media permissionهای جدید.
- APIهای جدیدتر پشتیبانی‌شده هنگام release.
- حداقل یک دستگاه/شبیه‌ساز از هر خانواده OEM هدف در صورت امکان؛ رفتار Settings و background محدودیت vendor-specific دارد.

### D.13.3 سناریوهای اجباری

- process death هنگام stream، Tool و اسکن.
- قطع اینترنت وسط push/pull و reconnect با cursor.
- refresh token هم‌زمان از چند درخواست و rotation.
- duplicate SSE event و replay gap.
- migration از همه نسخه‌های منتشرشده دیتابیس.
- تعارض ویرایش Task روی دو دستگاه.
- تأیید Proposal دوباره و ایجاد نشدن Task تکراری.
- permission revoke بین نمایش صفحه و اجرای Tool.
- target فایل تغییرکرده بعد از confirmation.
- کاربر لغو حذف اپ/فایل در System UI.
- Reminder پس از reboot/timezone change/permission revoke.
- logout و جلوگیری از نشت داده بین دو حساب.
- عدم وجود token، message body، filename/path و usage details در log.

### D.13.4 Definition of Done کلاینت

نسخه Android زمانی آماده ادغام است که:
- هیچ Feature به Backend یا Android API از لایه UI دسترسی مستقیم نداشته باشد.
- داده‌های اصلی Planner و Scanner در Room قابل استفاده آفلاین باشند.
- Outbox/Inbox پس از process death و قطع اینترنت بازیابی شوند.
- اجرای Tool از Registry، Policy، Permission و Confirmation عبور کند.
- Tool ناشناخته یا schema ناسازگار fail-closed شود.
- SSE با replay و duplicate handling درست کار کند.
- tokenها با Keystore محافظت شوند و هیچ secret سمت AI در APK نباشد.
- Reminderها پس از reboot و تغییر timezone reconcile شوند.
- تست migration و سناریوهای حیاتی سبز باشند.
- privacy redaction در log و telemetry با تست اثبات شود.
- محدودیت‌های Android/OEM به کاربر درست نمایش داده شوند.

## D.14 ترتیب پیاده‌سازی پس از تکمیل طراحی

این ترتیب فقط نقشه اجرایی آینده است و به معنی شروع کدنویسی نیست:

1. Bootstrap پروژه، Gradle convention، Version Catalog، build variants و CI.
2. Core common/model/designsystem و قواعد dependency.
3. Room schema پایه، migration، account isolation و repository pattern.
4. Token Vault، auth client و device registration.
5. API client، error mapping و SSE transport.
6. Sync Engine پایه با Outbox/Inbox و idempotency.
7. Tool API/Runtime و Permission/Confirmation framework.
8. Planner local-first و Reminder reconciliation.
9. Scanner local executors و scan jobs.
10. Chat/Agent Run UI و اتصال SSE.
11. Extensions و Google Calendar OAuth flow.
12. Settings، privacy/access management، analytics و hardening.
13. تست سرتاسری، release signing، APK packaging و rollout کنترل‌شده.

هر مرحله باید با تست و معیار پذیرش خودش تمام شود؛ مرحله بعد بر مبنای خروجی واقعی مرحله قبل شروع می‌شود.

## D.15 مواردی که هنوز باید پیش از پیاده‌سازی نهایی شوند

این موارد عمداً باز می‌مانند و نباید با حدس در کد تثبیت شوند:

1. نسخه دقیق Kotlin، AGP، Gradle، Compose BOM و dependencyها در زمان شروع.
2. تصمیم نهایی SQLCipher برای رمزنگاری کل Room؛ همراه benchmark، migration و recovery test.
3. سیاست backup/restore و انتقال امن داده محلی بین دستگاه‌ها.
4. سیاست retention پیام‌های بدون event date و retention دقیق snapshot/findingهای Scanner.
5. سقف اندازه و تعداد eventهای ذخیره‌شده و payloadهای Tool.
6. رفتار نهایی exact alarm و مجوزهای مربوطه برای نسخه‌های Android هدف.
7. قرارداد نهایی API/DDL برای Sync cursor، server_version، tombstone و conflict payload.
8. ماتریس capability واقعی روی دستگاه‌ها و OEMهای هدف.
9. مسیر امضای APK، مدیریت کلید release، به‌روزرسانی امن و کانال توزیع مستقیم.
10. تصمیم درباره crash reporting/analytics provider و تنظیمات privacy آن.

تا زمان بستن این موارد، طراحی معماری Android کامل در سطح component، مسئولیت، جریان داده و قراردادهای اصلی است؛ ولی برخی مقادیر پیکربندی و انتخاب‌های عملیاتی باید هنگام bootstrap و آزمایش روی دستگاه واقعی تثبیت شوند.

---

# الحاقیه E — وضعیت نقشه راه معماری

با اضافه شدن الحاقیه D، طراحی داخلی Android در سطح معماری انجام شده است. مرحله بعد دیگر طراحی عمومی Android نیست؛ باید قراردادهای Backend و Android را به یک مدل اجرایی واحد تبدیل و ناسازگاری‌ها را حذف کنیم.

ترتیب کار بعدی:
1. بازبینی تطبیقی OpenAPI با Tool Manifest، Room و Sync Engine.
2. تکمیل DDL PostgreSQL شامل constraint، index، tenant isolation، idempotency و retention.
3. نهایی‌سازی قراردادهای Tool schema و نسخه‌بندی دوطرفه.
4. بستن تصمیم‌های باز D.15 و موارد باز Scanner/Planner.
5. بازبینی امنیتی end-to-end و threat model.
6. آماده‌سازی معماری استقرار و CI/CD برای Backend، Worker، Redis، PostgreSQL و Object Storage.
7. تولید نقشه پیاده‌سازی مرحله‌ای و دستورهای دقیق OpenCode.

**قانون شروع پیاده‌سازی:** تا وقتی OpenAPI، DDL، Tool contracts و تصمیم‌های امنیتی/عملیاتی بحرانی با هم تطبیق داده نشده‌اند، OpenCode نباید شروع به ساخت Featureهای محصولی کند. پس از آن، کار به گام‌های کوچک و قابل بازبینی تقسیم می‌شود.


---

# الحاقیه F — بسته یکپارچه تحویل به OpenCode و قفل معماری

**نسخه الحاقیه:** 1.0  
**وضعیت:** مرجع اجرایی برای شروع کنترل‌شده پروژه از صفر  
**هدف:** تبدیل طراحی‌های پراکنده این سند به یک مسیر واحد، قابل آزمون و بدون اختیار معماری مستقل برای ابزار کدنویسی.

## F.1 مرجعیت و تقدم اسناد

این الحاقیه به‌همراه بخش‌های canonical مشخص‌شده در جدول زیر، مرجع کار است. اگر عبارت‌های قدیمی‌تر سند با این جدول تعارض داشتند، ترتیب تقدم زیر ملاک است:

1. تصمیم‌های صریح و جدیدتر کاربر در گفتگوهای پروژه.
2. این الحاقیه F برای ترتیب اجرا، محدوده اختیار OpenCode و معیار تحویل.
3. الحاقیه‌های ۳۳ تا ۴۵ برای دیتابیس، مالکیت، حذف، retention، sync و transaction.
4. بخش‌های ۵۵ تا ۷۶ برای Central Agent، Tool Registry، Policy و Confirmation.
5. بخش طراحی API/Planner و ضمیمه A برای HTTP، SSE، Planner و Calendar.
6. الحاقیه B برای Scanner.
7. الحاقیه D برای Android، Local Tool Executor، Permission Gateway و Sync Client.
8. بخش‌های قدیمی‌تر فقط در مواردی معتبرند که با موارد بالاتر تعارض نداشته باشند.

**قانون:** OpenCode حق ندارد تعارض را با انتخاب سلیقه‌ای یکی از متن‌ها حل کند. باید مورد را با شناسه `ARCH-CONFLICT`، ارجاع به دو محل متعارض، اثر فنی و پیشنهاد اصلاح گزارش کند و تا تصمیم معمار از اجرای بخش متأثر خودداری کند.

## F.2 تصمیم‌های قفل‌شده و غیرقابل تغییر توسط OpenCode

- محصول، Android Personal AI Agent با نام هم‌سفر است و توسعه از صفر انجام می‌شود.
- Backend یک Modular Monolith مبتنی بر FastAPI است؛ شکستن آن به microservice در محدوده این نسخه نیست.
- فقط یک Central Agent در Backend وجود دارد. Planner و Scanner ماژول/قابلیت/ابزار هستند، نه Agent مستقل.
- مدل هوش مصنوعی پیشنهاد می‌دهد؛ Registry، Schema Validator، Policy Engine، Confirmation Manager و Dispatcher کنترل قطعی اجرا را دارند.
- ابزارها فقط از allowlist ثبت‌شده، typed و versioned قابل اجرا هستند. اجرای SQL، Shell، Python یا کد دلخواه تولیدشده توسط مدل ممنوع است.
- Backend هیچ دسترسی مستقیم به Android ندارد. ابزار محلی فقط در Android، پس از بررسی مجوز سیستم‌عامل، مجوز برنامه، Policy، نسخه Schema و تأیید لازم اجرا می‌شود.
- Arvan Cloud ارائه‌دهنده اولیه AI است و از پشت Provider-neutral Gateway فراخوانی می‌شود. کلید و Secret فقط سمت سرور نگهداری می‌شوند.
- PostgreSQL مرجع حقیقت داده سرور است؛ Room وضعیت و عملیات محلی/آفلاین را نگه می‌دارد؛ Object Storage بایت فایل‌ها را نگه می‌دارد.
- HTTPS برای API و SSE برای رخدادهای زنده است. رخدادهای قابل replay باید durable باشند و از منبع پایدار خوانده شوند.
- Task حاصل از مکالمه ابتدا Proposal است. ایجاد Task و Reminderهای همان Proposal پس از تأیید کاربر و در یک transaction انجام می‌شود.
- حافظه صریح و استنباطی تفکیک می‌شوند. استنباط کم‌خطر با provenance، confidence و برچسب قابل مدیریت است؛ داده حساس نباید صرفاً از استنباط ساخته شود.
- عملیات حساس تأیید معتبر و متصل به همان invocation و hash ورودی می‌خواهد. Grant دائمی محدود، قابل مشاهده، قابل انقضا و قابل لغو است.
- سهمیه ذخیره‌سازی هر کاربر ۵ GiB (۵ × ۲³⁰ بایت) است.
- Messenger در نسخه اول پیاده‌سازی نمی‌شود؛ فقط مرزهای معماری لازم برای توسعه آینده حفظ می‌شوند.
- OpenCode مجری است، نه معمار؛ تغییر فناوری، قرارداد، دامنه قابلیت یا تصمیم محصولی بدون تأیید صریح ممنوع است.

## F.3 نمای واحد معماری و جریان اختیار

```text
Android App
  UI: Chat / Planner / Scanner / Extensions / Settings
  Local Data: Room + Outbox/Inbox + Sync Engine
  Local Security: Keystore + Session Vault + Permission Gateway
  Local Agent Runtime: Tool Registry + Policy check + Confirmation UX
  Local Tool Executor
          | HTTPS API + SSE
          v
FastAPI Modular Monolith
  Auth / Device Identity / API v1
  Central Agent Runtime
    Conversation + Context + Memory
    Provider Gateway (Arvan adapter)
    Tool Registry + Schema Validation
    Policy + Confirmation + Dispatcher
    Run State Machine + Durable Events + Audit
  Domain Modules: Planner / Scanner reports / Calendar / Storage
  PostgreSQL (system of record)
  Redis + Worker (durable async processing; conditional on verified hosting)
  Object Storage (file bytes)
```

**مسیر درخواست:** کاربر → API احراز هویت‌شده → ثبت پیام و Agent Run → ساخت Context → Provider → اعتبارسنجی پاسخ → Registry lookup → Schema validation → Policy → در صورت نیاز Confirmation → Dispatcher به Backend یا Android → اعتبارسنجی نتیجه → ثبت durable event/audit → پاسخ نهایی و SSE.

هیچ مرحله‌ای اجازه ندارد مرز اعتماد مرحله بعد را دور بزند. پاسخ مدل به‌تنهایی مجوز اجرا نیست.

## F.4 قراردادهای متقاطع که باید پیش از Feature implementation هم‌تراز شوند

OpenCode در فاز صفر باید این قراردادها را به‌صورت artifactهای مستقل تولید کند؛ هیچ‌کدام نباید نسخه‌ای موازی و ناسازگار از منطق دامنه ایجاد کند:

| شناسه | قرارداد / خروجی | منبع حقیقت | کنترل سازگاری |
|---|---|---|---|
| C-01 | PostgreSQL DDL و ERD نهایی | بخش‌های ۳۳ تا ۵۳ | Data Dictionary ↔ ORM ↔ Alembic ↔ تست DB |
| C-02 | OpenAPI 3.x و DTOهای HTTP | طراحی API و ضمیمه A | OpenAPI ↔ Pydantic ↔ Kotlin DTO |
| C-03 | Tool Manifest و JSON Schema ورودی/خروجی | بخش‌های ۵۵ تا ۷۶ و الحاقیه B | Backend Registry ↔ Android Registry |
| C-04 | Agent Run و Tool Invocation state machine | بخش‌های ۵۵ تا ۷۶ | state transition tests و recovery tests |
| C-05 | SSE event envelope، sequence، replay و gap recovery | بخش‌های ۲۵، ۶۸ و طراحی API | Backend event store ↔ Android SSE client |
| C-06 | Room schema و Sync protocol | بخش‌های ۳۸، ۴۶ تا ۵۳ و D.4/D.7 | Room ↔ PostgreSQL ↔ API sync DTO |
| C-07 | Permission/Confirmation contract | بخش‌های ۶۲ تا ۶۴ و D.5/D.6 | Policy decision ↔ Android OS permission ↔ UX |
| C-08 | Planner Proposal/Task/Reminder/Recurrence | بخش‌های ۳۷، ۴۶ تا ۵۳ و طراحی Planner | transaction ↔ timezone/DST ↔ notification |
| C-09 | Scanner capability/permission/report contract | الحاقیه B و D | capability matrix ↔ Android API level ↔ report schema |
| C-10 | Auth/session/device contract | بخش‌های ۳۵، ۵۹ و طراحی API | server auth ↔ token vault ↔ device binding |
| C-11 | Storage/quota/reservation contract | بخش‌های ۳۵، ۴۰، ۴۱ و ۴۷ | API ↔ DB transaction ↔ object provider |
| C-12 | Deployment/operations contract | بخش‌های ۲۷، ۲۹ و ۳۲ | hosting limits ↔ worker/DB/Redis/storage ↔ restore test |

برای هر قرارداد باید `version`، مالک، ورودی/خروجی، خطاها، stateها، idempotency، timeout، امنیت، تست قرارداد و سازگاری عقب‌رو مشخص باشد. قراردادهای C-01 تا C-10 برای شروع Featureهای وابسته باید تأیید شوند؛ C-11 و C-12 پیش از فعال‌سازی Storage و Production باید بسته شوند.

## F.5 قوانین قطعی هم‌ترازی داده و Sync

1. هر رکورد tenant-owned باید مالکیت سروری معتبر داشته باشد؛ شناسه user ارسالی کلاینت هرگز مبنای authorization نیست.
2. Room منبع حقیقت داده‌های محلیِ هنوز پذیرفته‌نشده در سرور و UI آفلاین است. پس از پذیرش mutation در سرور، نسخه سرور مرجع sync می‌شود.
3. هر mutation همگام‌شونده دارای operation/idempotency ID، client mutation ID، version یا base version و timestamp لازم است؛ retry نباید اثر تکراری بسازد.
4. Outbox تا دریافت acknowledgement پایدار پاک نمی‌شود. Pull cursor فقط پس از commit کامل batch جلو می‌رود.
5. تعارض ساده طبق قواعد canonical بخش ۳۸ merge می‌شود؛ تعارض معنایی/مبهم به کاربر ارائه می‌شود. انتخاب کاربر نیز باید به‌صورت mutation نسخه‌دار ثبت شود.
6. Tombstone و deletion propagation لازم است؛ حذف محلی نباید با pull بعدی بی‌صدا احیا شود.
7. Reminder محلی باید با server state reconciliation شود؛ اجرای تکراری notification و ثبت تکراری reminder باید idempotent باشد.
8. Calendar sync یک مرز خارجی مستقل است؛ ETag/provider ID، token revoke، retry و conflict باید از مدل داخلی Task تفکیک شوند.

## F.6 قوانین قطعی اجرای ابزار و امنیت

- Manifest شامل name، version، description، target، JSON Schema، risk، confirmation policy، permission requirements، timeout، idempotency، offline policy، data classification و enabled است.
- Tool name و version باید دقیقاً resolve شوند؛ unknown tool، version mismatch، schema mismatch یا tool disabled برابر deny است.
- Policy Engine سمت Backend تصمیم نهایی مجوز سمت سرور را می‌گیرد؛ Android دوباره OS permission و قابلیت واقعی دستگاه را بررسی می‌کند.
- تأیید به invocation ID، tool version، input hash، scope و expiry متصل است. تغییر ورودی، مقصد، scope یا نسخه، تأیید را باطل می‌کند.
- grant دائمی جای مجوز Android را نمی‌گیرد و بالعکس.
- عملیات retryپذیر باید idempotency semantics روشن داشته باشد. عملیات غیرقابل تکرار پس از timeout بدون بررسی وضعیت قبلی دوباره اجرا نمی‌شود.
- Tool output نیز با schema validate و از نظر حجم، حساسیت و secret پاک‌سازی می‌شود.
- محتوای پیام، token، API key، OAuth token، confirmation token و فایل خصوصی در log/telemetry ثبت نمی‌شود.
- Prompt injection در محتوای پیام/فایل/نتیجه ابزار، داده غیرقابل اعتماد محسوب می‌شود و نمی‌تواند policy یا system instruction را تغییر دهد.

## F.7 قوانین Planner، Scanner و Messenger

### Planner
- استخراج معنا از زمان‌بندی deterministic جدا باشد؛ AI پیشنهاد می‌دهد و سرویس دامنه زمان/قواعد را validate می‌کند.
- Proposal تا approval هیچ Task نهایی نسازد.
- Task و Reminderهای Proposal در یک transaction ساخته شوند؛ شکست هر بخش یعنی rollback همه.
- زمان در UTC با IANA timezone کاربر ذخیره شود؛ DST gap/fold، all-day، recurrence و تغییر timezone تست شوند.
- Calendar event و داخلی Task یک موجودیت واحد نیستند؛ mapping و ownership باید صریح باشد.
- رفتار آفلاین و sync طبق C-06 و قرارداد Planner اجرا شود.

### Scanner
- Scanner ابزار امنیتی/تحلیل وضعیت در محدوده API و مجوز Android است؛ ادعای آنتی‌ویروس کامل، پاک‌سازی RAM، حذف آزادانه فایل یا مشاهده داده خصوصی اپ‌های دیگر ممنوع است.
- هر finding باید منبع، زمان، سطح اطمینان، قابلیت مشاهده، محدودیت دسترسی و نسخه الگوریتم را داشته باشد.
- مجوزها contextual و کمینه‌اند؛ رد مجوز باید به نتیجه «نامشخص/غیرقابل بررسی» منجر شود، نه «سالم».
- معیارهای حجیم/قدیمی/تکراری و retentionهای باز باید به‌عنوان configurable policy یا blocker ثبت شوند؛ OpenCode عدد حدسی را hard-code نمی‌کند.

### Messenger
- خارج از نسخه اول. فقط extension boundary، connector identity، consent، ingestion API و queue boundary به‌گونه‌ای طراحی شود که آینده قابل افزودن باشد.
- هیچ scraping، notification listener یا دسترسی غیرمجاز به پیام‌رسان‌ها بدون تصمیم محصولی، بررسی سیاست سرویس و مجوز قانونی/کاربر پیاده‌سازی نشود.

## F.8 سیاست خطا، بازیابی و کارهای پس‌زمینه

- API synchronous برای عملیات کوتاه؛ کار طولانی با job/run ID و وضعیت قابل query.
- Worker باید delivery حداقل یک‌بار را فرض کند؛ handlerها idempotent باشند.
- retry محدود با exponential backoff و jitter؛ خطاهای دائمی به dead-letter/failed state منتقل شوند.
- Outbox برای انتشار رخدادهای مهم پس از commit DB؛ publish پیش از commit ممنوع.
- Agent Run دارای checkpoint، cancellation و recovery تعریف‌شده باشد. restart worker نباید Run را بی‌صدا گم کند.
- SSE یک کانال تحویل است، نه منبع حقیقت؛ بازیابی با GET snapshot و replay از durable event sequence انجام می‌شود.
- Redis منبع حقیقت state حیاتی نیست. اگر persistence/recovery سرویس‌دهنده اثبات نشد، قبل از Production باید broker/queue جایگزین مورد تأیید معمار انتخاب شود.
- timeout، retry و cancellation باید در Provider، Tool، HTTP، Worker و Android delivery هم‌راستا باشند.

## F.9 فاز صفر اجباری OpenCode — ممیزی و تولید قراردادها، بدون Feature implementation

**محدوده:** workspace `C:\Users\moham\Desktop\Hamsafar`. توسعه از صفر است. کد قدیمی، Git history، remote و ZIP قبلی خارج از محدوده‌اند.

OpenCode باید فقط این کارها را انجام دهد:

1. workspace و اسناد فعلی پروژه را فهرست کند؛ فایل ناشناخته یا کد قبلی را اجرا/بازیابی نکند.
2. همین سند را کامل بخواند و تمام تصمیم‌ها را به سه دسته `LOCKED`، `PROVISIONAL` و `BLOCKED` طبقه‌بندی کند.
3. تعارض‌های واقعی را با `ARCH-CONFLICT-###` و ارجاع دقیق ثبت کند؛ متن اصلی سند را بی‌اجازه بازنویسی نکند.
4. ماتریس ردیابی بسازد: هر requirement → قرارداد → ماژول → تست پذیرش.
5. C-01 تا C-12 را در یک نقشه وابستگی نمایش دهد و اختلاف نوع، نام، state، field، ID، timezone، error و version را گزارش کند.
6. فهرست دقیق تصمیم‌های مسدودکننده را با علت، اثر، گزینه‌های معتبر و آخرین زمان لازم برای تصمیم آماده کند. برای اطلاعات سرویس‌دهنده، محیط واقعی یا تصمیم محصولی حدس نزند.
7. پیشنهاد ساختار فایل و ترتیب ایجاد artifactها را ارائه دهد؛ تا تأیید معمار هیچ Feature یا زیرساختی نسازد.
8. خروجی فاز صفر: `docs/architecture/DECISION_REGISTER.md`، `docs/architecture/CONTRACT_TRACEABILITY.md`، `docs/architecture/CONFLICTS_AND_BLOCKERS.md` و `docs/architecture/IMPLEMENTATION_PLAN.md`.
9. پایان کار باید شامل گزارش فایل‌های خوانده‌شده، فایل‌های ایجاد/تغییریافته، تصمیم‌های باز، تست‌های اجراشده (در این فاز معمولاً هیچ تست برنامه‌ای) و مواردی باشد که به ورودی کاربر/سرویس‌دهنده نیاز دارند.

**ممنوع در فاز صفر:** ساخت اپلیکیشن، ایجاد اسکلت Featureها، نصب dependency، ایجاد migration اجرایی، اتصال به سرویس واقعی، ایجاد secret، اجرای deploy، تغییر نام/نسخه فناوری، تغییر معماری یا پر کردن blocker با فرض پنهان.

## F.10 فازهای اجرا پس از تأیید فاز صفر

| فاز | محدوده | خروجی قابل تحویل | شرط عبور |
|---|---|---|---|
| 0 | ممیزی و traceability | چهار سند معماری فوق | تمام conflictها و blockerها شفاف؛ تأیید معمار |
| 1 | قراردادهای canonical | DDL/ERD، OpenAPI، Tool JSON Schema، state machine، SSE envelope، Room/Sync DTO | lint و contract tests؛ تطبیق نام/نوع/state/version |
| 2 | Backend Foundation | FastAPI modular monolith، config، logging، DB session، migrations، health/readiness، test harness | build و tests سبز؛ بدون منطق Feature کامل |
| 3 | Android Foundation | Gradle baseline، Compose shell، core modules، Room، API/SSE client، token/permission abstractions | build روی دستگاه/شبیه‌ساز هدف؛ تست migration و transport |
| 4 | Trust & Agent Runtime | Provider interface/mock، Arvan adapter پس از تأیید پروتکل، Run lifecycle، Registry، Policy، Confirmation، durable events | تست‌های منفی امنیتی و recovery |
| 5 | Planner MVP | Proposal، approval، Task/Reminder transaction، local-first sync | timezone/DST، duplicate approval، offline/conflict tests |
| 6 | Google Calendar | OAuth، token encryption، mapping، bidirectional sync | mock/contract tests، revoke/reauth و ETag conflict |
| 7 | Scanner MVP | permission flow، app/device/storage inventory و findings | تست capability روی نسخه‌ها و OEMهای هدف |
| 8 | Storage & Workers | upload reservation، quota، object storage، worker jobs، retention | concurrent quota، retry، restore و idempotency tests |
| 9 | Hardening & Release | privacy controls، observability، backup/restore، signing، staged rollout | threat model، RPO/RTO، release checklist و تأیید انسانی |
| Future | Messenger | connector/integration مستقل | تصمیم محصولی و بررسی API/قوانین هر پیام‌رسان |

هر فاز باید دستور اجرایی جداگانه داشته باشد که محدوده فایل‌ها، رفتار مجاز، فایل‌های ممنوع، تست‌های لازم و معیار پذیرش را مشخص کند. عبور خودکار به فاز بعد ممنوع است.

## F.11 Definition of Ready و Definition of Done

### پیش از شروع هر فاز
- قرارداد ورودی/خروجی و نسخه آن مشخص است.
- مالکیت داده، authorization، policy و مرز اعتماد مشخص است.
- state machine و مسیرهای خطا/لغو/timeout/retry مشخص‌اند.
- idempotency و concurrency تعریف شده‌اند.
- تست‌های مثبت، منفی، امنیتی و بازیابی نوشته/تعریف شده‌اند.
- dependency و محدودیت سرویس خارجی یا دستگاه واقعی معلوم است.

### پایان هر فاز
- build/lint/type-check و تست‌های محدوده سبز هستند.
- migrationها از دیتابیس خالی و نسخه قبلی تست شده‌اند.
- قرارداد OpenAPI و DTOهای Android تطبیق داده شده‌اند.
- هیچ secret یا داده حساس در repository/log/test fixture نیست.
- تست cross-user/tenant و permission denial وجود دارد.
- گزارش OpenCode شامل تغییرات، دلیل هر تغییر، تست‌ها، محدودیت‌ها، blockerها و انحراف از سند است.
- تغییر معماری فقط پس از approval ثبت‌شده پذیرفته می‌شود.

## F.12 فهرست Blockerهای واقعی که نباید جعل یا حدس زده شوند

این موارد به معنی ناقص بودن معماری کلان نیستند؛ ورودی‌های محیطی/محصولی هستند که فقط در زمان مناسب قابل تثبیت‌اند:

1. مشخصات واقعی Arvan: model slug، محدودیت context/token، tool calling یا structured output، جزئیات streaming، rate limit و خطاها؛ با تست integration و اطلاعات حساب واقعی.
2. پلن و قابلیت واقعی میزبانی: منابع، commandهای worker، health check، شبکه خصوصی، volume، secrets، backup و محدودیت اتصال.
3. PostgreSQL/Redis/Object Storage واقعی: endpoint، TLS، connection limits، persistence، backup، restore، lifecycle و quota integration.
4. انتخاب ارائه‌دهنده SMS و threat model نهایی OTP؛ OTP در فاز پایانی است و مانع Foundation غیر OTP نیست.
5. Android package/application ID، نسخه‌های دقیق Kotlin/AGP/Gradle/Compose و dependency lock؛ هنگام bootstrap با بررسی سازگاری ابزارها تثبیت و در Version Catalog قفل شود.
6. پشتیبانی واقعی capabilityهای Scanner روی API level/OEM هدف؛ از دستگاه واقعی و permission flow سنجیده شود.
7. retention پیام‌های فاقد تاریخ/رویداد لغوشده یا تغییرکرده و retention دقیق snapshot/findingهای Scanner؛ تا تصمیم صریح hard-code نشود.
8. دامنه recurrence MVP، quiet hours و default reminder schedule؛ بخش‌های عمومی زمان/DST طراحی شده‌اند اما اعداد محصولی نیازمند تأییدند.
9. سیاست import تقویم و انتخاب تقویم‌های Google، push/poll delivery، exact alarm و محدودیت‌های پس‌زمینه Android.
10. SQLCipher، crash reporting/analytics provider، backup محلی، signing/release channel و RPO/RTO؛ انتخاب‌های امنیتی/عملیاتی باید با trade-off و تست ثبت شوند.
11. سیاست نهایی access/refresh token، rotation، expiry، JWT/opaque و rate limit پس از threat modeling؛ تا آن زمان مقادیر نباید به‌عنوان تصمیم قطعی محصول ثبت شوند.

هر blocker باید شناسه، مالک تصمیم، وابستگی، اثر عدم تصمیم و deadline فازی داشته باشد. موردی که برای فاز جاری لازم نیست، مانع فازهای مستقل قبلی نمی‌شود.

## F.13 روش کار مشترک و آموزش مرحله‌ای

- معمار/دستیار: طراحی، تحلیل تناقض، تولید دستور دقیق OpenCode، بازبینی کد و تست، تصمیم‌گیری با کاربر.
- OpenCode: اجرای محدوده تأییدشده، ساخت/ویرایش فایل، اجرای تست و گزارش شواهد.
- کاربر: تأیید تصمیم‌های محصولی/امنیتی/هزینه‌ای و اجرای اقداماتی که نیازمند حساب یا دستگاه شخصی است.

در هر مرحله ابتدا هدف و مفهوم فنی را به زبان ساده توضیح می‌دهم، سپس دستور دقیق قابل کپی برای OpenCode می‌سازم، خروجی و diff را بررسی می‌کنیم، خطاها را اصلاح می‌کنیم و فقط پس از عبور از معیار پذیرش به مرحله بعد می‌رویم. هیچ‌وقت از کاربر انتظار ندارم بدون توضیح، تصمیم فنی مبهم را اجرا کند.

## F.14 وضعیت تحویل

این نسخه برای تحویل به OpenCode جهت **فاز صفر ممیزی و بستن قراردادها** آماده است. این به معنی مجوز ساخت همه قابلیت‌ها یا deploy نیست. OpenCode ابتدا باید چهار خروجی فاز صفر را تولید کند؛ سپس قراردادهای canonical با هم تطبیق داده و blockerهای فازهای بعدی تعیین تکلیف می‌شوند. بعد از تأیید این نتایج، دستور اجرایی فاز ۱ صادر خواهد شد.

**قاعده نهایی:** هیچ فرض پنهان، تغییر معماری خودسرانه، اجرای زودهنگام Feature، دسترسی مستقیم Backend به Android، یا استفاده از داده/کد خارج از workspace مجاز نیست.
