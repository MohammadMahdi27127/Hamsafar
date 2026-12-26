# هم‌سفر — سند جامع محصول، معماری و Search & Research Engine
**نسخه:** 1.2  
**تاریخ:** ۲۵ دسامبر ۲۰۲۶  
**وضعیت:** نسخه هم‌تراز‌شده با معماری v3.1 و وضعیت گزارش‌شده مخزن تا Commit `db24185`؛ سند محصول و طراحی اجرایی مرحله‌ای Search & Research. وضعیت عملیاتی هر قابلیت باید با تست و گزارش همان Commit/محیط تأیید شود.

> **قاعده نسخه 1.2:** این نسخه محتوای مفهومی و تحقیقاتی نسخه 1.1 را حفظ می‌کند، اما موارد متعارض یا قدیمی را با تصمیم‌های جدیدتر و وضعیت واقعی پروژه جایگزین می‌کند. در صورت تعارض، `Hamsafar_Technical_Architecture_v3_1_FA.md` و قراردادهای canonical فعلی (Database/OpenAPI/Data Dictionary/Decision Register/Traceability) مرجع بالادستی‌اند؛ این سند، مشخصات محصول و توسعه Search است و جایگزین معماری canonical نیست.

## راهنمای وضعیت تصمیم‌ها
- **تثبیت‌شده:** تصمیم صریح کاربر یا سند مرجع هم‌سفر.
- **مبنای طراحی:** جهت‌گیری فعلی که جزئیات قرارداد/آزمون آن باید تکمیل شود.
- **پیشنهاد مهندسی:** پیشنهاد برای ادامه طراحی، نیازمند تأیید.
- **نیازمند آزمایش:** بدون benchmark یا تست واقعی قطعی نیست.
- **باز:** تصمیم نهایی یا اطلاعات کافی موجود نیست.

## مرجعیت اسناد
سند `Hamsafar_Technical_Architecture_v3_1_FA.md` مرجع اصلی معماری است. گزارش‌های Perplexity منابع تحقیقاتی ماژول Search & Research هستند، نه مرجع بالادستی معماری هم‌سفر. تصمیم‌های صریح و جدیدتر کاربر مقدم‌اند. در تعارض‌ها باید `ARCH-CONFLICT` با محل تعارض، اثر فنی و پیشنهاد اصلاح ثبت شود؛ ابزار توسعه حق انتخاب سلیقه‌ای ندارد.

## وضعیت جاری پروژه و قواعد هم‌ترازی — افزوده نسخه 1.2

این بخش وضعیت گزارش‌شده/مشاهده‌شده در ۲۵ دسامبر ۲۰۲۶ را از طراحی تاریخی سند جدا می‌کند. وضعیت Commit و کد باید در هر اجرای OpenCode دوباره از Git و فایل‌های همان checkout خوانده شود؛ این پاراگراف مجوز فرض‌کردن وضعیت بدون بررسی نیست.

| حوزه | وضعیت مبنا | الزام برای Search |
|---|---|---|
| Repository | مخزن عمومی Hamsafar، شاخه `main`؛ آخرین baseline گزارش‌شده `db24185230451d6c29fecc6f46c5f296e526d3c8` (`db24185`) | ابتدا HEAD و working tree واقعی را ثبت کن؛ هرگز فرض نکن baseline هنوز تغییر نکرده |
| Architecture | `Hamsafar_Technical_Architecture_v3_1_FA.md` مرجع جاری | هر تعارض را با `ARCH-CONFLICT` ثبت کن؛ معماری را خودسرانه تغییر نده |
| Backend | FastAPI، Python 3.12، SQLAlchemy 2.x، Alembic، PostgreSQL | در Modular Monolith و ساختار package موجود توسعه بده |
| Database | Migrationهای جاری تا `0011_sms_intelligence` در baseline گزارش‌شده | قبل از migration جدید، head و مدل‌ها/DDL واقعی را بررسی کن؛ شماره migration را از وضعیت واقعی تعیین کن |
| Agent | Central Agent و composition root موجود | Research یک قابلیت/Tool تحت Central Agent است، نه Agent مستقل |
| Background work | PostgreSQL transactional outbox/job state، Redis 7.4.x، Celery، Worker و Scheduler | reuse زیرساخت و registry موجود؛ از ایجاد queue/job engine موازی پرهیز کن |
| AI | AI Provider Gateway سمت Backend؛ Arvan provider پایه و قابل تعویض | از Gateway موجود استفاده کن؛ هیچ کلید یا درخواست AI از Android |
| Chat | مسیر چت Android → Backend → Central Agent پیاده‌سازی شده | Search باید از همان Run/Conversation/Policy/Event الگو بگیرد |
| Planner / Calendar | Planner و زیرساخت Calendar پیاده‌سازی شده؛ برخی مراحل نهایی/تست واقعی باقی است | مدل‌ها و قراردادهای آنها را تغییر نده مگر نیاز اثبات‌شده و سازگار با قرارداد |
| Gmail | ماژول و OAuth/sync backend در کد وجود دارد؛ تکمیل end-to-end و OAuth عمومی وابسته به HTTPS عمومی | Search نباید OAuth/Gmail را بازطراحی یا به تأخیر بیندازد |
| SMS | Android local-first و مسیر intelligence/rules در Backend وجود دارد؛ محتوای خام SMS نباید آپلود شود | Search هیچ دسترسی به SMS خام یا مجوزهای Android نمی‌گیرد |
| Deployment | API، Worker، Scheduler، Redis و PostgreSQL روی سرور Ubuntu کاربر نصب/راه‌اندازی شده‌اند؛ health/readiness در آخرین گزارش سالم بوده | هیچ تغییر عملیاتی روی سرور از طریق کدنویسی انجام نده؛ deployment با دستورالعمل جدا و backup/approval |
| Public HTTPS | دامنه عمومی، Reverse Proxy و TLS هنوز وابسته به اقدام مدیر سرور است | Research MVP نباید برای اجرای داخلی/سروری به OAuth گوگل یا HTTPS عمومی وابسته شود؛ API عمومی release gate جداگانه دارد |
| Search | Research API/Tool در baseline بررسی‌شده ثبت نشده است | پیش از پیاده‌سازی، تمام مسیرهای احتمالی و کد جدیدتر را دوباره جستجو کن |

**نکته دقت:** این جدول baseline گزارش‌شده است، نه ادعای audit کامل تمام فایل‌ها یا تأیید نهایی اجرای زنده همه ماژول‌ها. OpenCode باید هر ردیف را با checkout و تست واقعی verify کند و وضعیت `confirmed / partial / not found / blocked` بدهد.

### اصلاحات قطعی نسبت به نسخه 1.1
1. مرجع معماری از v2 به `Hamsafar_Technical_Architecture_v3_1_FA.md` تغییر کرد.
2. سهمیه ثابت ۵ GiB حذف شد و سیاست Elastic / On-demand ذخیره‌سازی جایگزین آن شد.
3. Redis/Celery دیگر یک انتخاب باز یا جایگزین Job engine نیستند؛ زیرساخت موجود Outbox در PostgreSQL + Redis/Celery باید reuse و از نظر دوام برای workload جدید آزمایش شود.
4. میزبانی واقعی فعلی سرور Ubuntu کاربر است؛ Darkube دیگر فرض میزبانی جاری نیست.
5. Search Provider، مدل‌های AI تحقیق، Browser و Parser همچنان تصمیم‌های باز و نیازمند آزمایش‌اند؛ Tavily/Brave/Playwright/Trafilatura انتخاب قطعی نیستند.
6. وضعیت Gmail/SMS و HTTPS از هم جداست: وجود کد Integration به معنی تکمیل OAuth عمومی یا مجاز بودن ارسال SMS خام به Backend نیست.

---

سه گزارش تحقیقاتی Perplexity درباره سازوکار موتور پاسخ، طراحی تکمیلی و تصمیمات فنی باقی‌مانده بررسی شده‌اند. گزارش سوم حوزه‌های دیتابیس، Provider، Browser/Parser، مدل‌ها، هزینه، Memory، امنیت، API، زیرساخت و تست را پوشش می‌دهد. گزارش‌های Perplexity ممکن است ترکیبی از واقعیت عمومی، برداشت از معماری اختصاصی و پیشنهاد مهندسی باشند. جزئیات منتشرنشده Perplexity قطعی فرض نمی‌شوند. قیمت و SLA سرویس‌ها و کیفیت فارسی Providerها نیز پیش از انتخاب باید از منابع رسمی و benchmark عملی تأیید شوند.

---

# بخش اول — محصول هم‌سفر

## ۱. چشم‌انداز
هم‌سفر یک **Android Personal AI Agent** است که با اجازه و کنترل کاربر درخواست‌ها و اطلاعات را تحلیل می‌کند، برنامه‌ریزی انجام می‌دهد و از ابزارهای مجاز دستگاه و سرویس‌های متصل استفاده می‌کند. این محصول صرفاً چت‌بات نیست؛ بااین‌حال مدل هوش مصنوعی اختیار نامحدود ندارد. مدل پیشنهاد و تحلیل می‌دهد و اجرای عملیات فقط از مسیر ابزارهای ثبت‌شده، اعتبارسنجی Schema، Policy Engine، مجوزهای سیستم‌عامل و تأییدهای لازم انجام می‌شود.

## ۲. ماژول‌های محصول

### Chat و Central Agent
- رابط مکالمه و نقطه ورود درخواست‌ها.
- فهم درخواست، انتخاب ابزار، مدیریت Context و Session.
- اتصال به Memory و AI Provider Gateway.
- فراخوانی ابزارها از Tool Registry.
- مدیریت Run، رویداد، تأیید، لغو و نتیجه.

### Planner
- مدیریت Task، برنامه و Reminder.
- پیشنهاد برنامه توسط AI و یادگیری تدریجی ترجیحات.
- اتصال Google Calendar از OAuth رسمی.
- مشاهده و مدیریت محلی Task و Reminder به‌صورت آفلاین.
- Sync پس از اتصال مجدد.

قواعد تثبیت‌شده:
- Task استخراج‌شده از مکالمه ابتدا **Proposal** است؛ Task نهایی پس از تأیید کاربر ساخته می‌شود.
- Reminder به‌شکل Hybrid است: AI زمان را پیشنهاد می‌دهد و کاربر می‌تواند بپذیرد یا تغییر دهد.
- تأیید هم‌زمان یا retry نباید Task/Reminder تکراری بسازد.

### Scanner
- بررسی اپلیکیشن‌های قابل مشاهده، مجوزهای قابل دسترس و Usage Stats در صورت اعطای مجوز.
- بررسی فایل‌های قابل دسترس، حجیم، قدیمی یا تکراری.
- ارائه اطلاعات دستگاه فقط در محدوده APIهای مجاز Android.

محدودیت‌های قطعی:
- Scanner آنتی‌ویروس کامل یا ابزار دسترسی نامحدود به دستگاه نیست.
- دسترسی کامل به داده خصوصی برنامه‌های دیگر، همه فایل‌ها یا همه پیام‌ها قابل ادعا نیست.
- فایل‌ها از مسیرهای مجاز مانند MediaStore و Storage Access Framework بررسی می‌شوند.
- حذف اپلیکیشن یا فایل فقط از مسیر مجاز سیستم‌عامل و با تأیید مناسب انجام می‌شود.
- داده غیرقابل‌دسترسی نباید «سالم» گزارش شود؛ باید «بررسی‌نشده/غیرقابل‌دسترسی» نمایش داده شود.

### Messenger — آینده
در نسخه فعلی پیاده‌سازی نمی‌شود. معماری باید افزودن Connector/Toolهای پیام‌رسان‌ها را ممکن کند. هر پلتفرم تابع API رسمی، مجوز کاربر و سیاست مستقل خود است.

### Search & Research Engine — ماژول جدید
موتور جستجو و تحقیق وب که درخواست را تحلیل می‌کند، جستجوی دقیق یا چندمرحله‌ای انجام می‌دهد، صفحات واقعی را می‌خواند، شواهد را استخراج و ارزیابی می‌کند و پاسخ مستند را به Central Agent بازمی‌گرداند.

## ۳. پلتفرم و روش توسعه
- Android Native؛ حداقل Android 9 / API 28+ طبق سند مرجع.
- مبنای توسعه، کد فعلی مخزن `main` و قراردادهای canonical نسخه جاری است؛ کد حذف‌شده، ZIPهای قدیمی و Git history پیش از baseline فعلی نباید بدون درخواست صریح کاربر بازیابی شوند.
- چرخه کار: طراحی ← قرارداد دقیق ← دستور اجرایی محدود ← پیاده‌سازی ← تست و بازبینی.
- ابزار کدنویسی فقط مجری است و حق تغییر خودسرانه معماری، فناوری یا قابلیت‌ها را ندارد.

---

# بخش دوم — معماری کلان

## ۴. Central Agent واحد
**تثبیت‌شده:** تنها یک Central Agent در Backend وجود دارد. Planner، Scanner و Search & Research قابلیت/ماژول/ابزار هستند، نه Agentهای مستقل.

اجزای اصلی:
- Conversation Manager
- AI Provider Gateway
- Prompt / Context Manager
- Memory Manager
- Tool Registry و Tool Dispatcher
- Policy Engine و Confirmation Manager
- Agent Run / Event Manager
- Result Formatter
- Audit / Observability

مدل می‌تواند ابزار را پیشنهاد دهد؛ اما اجرای ابزار به اعتبارسنجی ساختاری و Policy وابسته است.

## ۵. مرز Android و Backend
**Backend:** احراز هویت، مالکیت داده، تحلیل درخواست، تصمیم‌گیری Agent، انتخاب ابزار، اجرای ابزار سروری، ثبت Run/Event/Audit و ارائه API/SSE.

**Android:** اجرای ابزار محلی، بررسی مجوز سیستم‌عامل و مجوز برنامه، اعتبارسنجی Tool Manifest و Schema، اخذ تأیید لازم، ذخیره محلی و آفلاین و ارسال نتیجه ساختاریافته.

Backend دسترسی مستقیم به دستگاه Android ندارد.

## ۶. فناوری‌های پایه

| حوزه | انتخاب/جهت‌گیری | وضعیت |
|---|---|---|
| Android | Native Android | انتخاب پلتفرم |
| Backend | Python + FastAPI | انتخاب معماری |
| سبک Backend | Modular Monolith | تثبیت‌شده؛ Microservice در محدوده فعلی نیست |
| Database | PostgreSQL | مرجع حقیقت داده سرور |
| ORM/Migration | SQLAlchemy 2.x + Alembic | مبنای طراحی |
| Local DB | Room | داده محلی/آفلاین |
| Background Jobs | PostgreSQL-backed Outbox/Job state + Redis 7.4.x/Celery transport | زیرساخت موجود؛ PostgreSQL مرجع حقیقت، Worker/Scheduler سرویس‌های مجزا |
| Object Storage | S3-compatible / MinIO adapter | مسیر ذخیره‌سازی در معماری موجود؛ ظرفیت و provider عملیاتی باید از config محیط تأیید شود |
| Hosting | سرور Ubuntu مدیریت‌شده توسط کاربر | محیط فعلی VPS؛ دامنه عمومی، HTTPS و Reverse Proxy در انتظار آماده‌سازی زیرساخت/مدیر سرور |
| Transport | HTTPS + SSE | انتخاب فعلی |
| AI Provider اولیه | Arvan Cloud AIaaS | انتخاب کاربر، پشت Gateway قابل تعویض |
| Search Provider | انتخاب نشده | انتخاب فقط پس از benchmark فارسی/دامنه‌های ایرانی و بررسی هزینه/شرایط رسمی |

API و Worker می‌توانند از یک image با commandهای مجزا استفاده کنند. PostgreSQL، Redis و Object Storage باید backup/restore، persistence، TLS و کنترل شبکه داشته باشند. صرفاً بالا بودن سرویس، Production-ready بودن را ثابت نمی‌کند.

## ۷. داده، ذخیره‌سازی و حافظه
- PostgreSQL منبع حقیقت داده سرور؛ Room برای داده محلی؛ Object Storage برای بایت فایل‌ها.
- شناسه‌ها UUID؛ UUIDv7 گزینه پیشنهادی.
- زمان‌ها UTC با `timestamptz`؛ timezone IANA کاربر نیز حفظ شود.
- Tenant isolation، FK، Unique/Check Constraint و Index الزامی‌اند.
- JSONB فقط برای داده انعطاف‌پذیر واقعی؛ Migration با Alembic.

**سیاست جاری ذخیره‌سازی:** Object Storage باید Elastic / On-demand باشد؛ برای هر کاربر فضای ثابت ۵ GiB از پیش تخصیص داده نمی‌شود. مصرف و رزرو اولیه کاربر از صفر آغاز می‌شود، اما مقدار صفر نباید به‌تنهایی مانع آپلود معتبر شود. هرگونه quota، reservation، commit و release باید با مدل مصرف واقعی، اتمیک، قابل بازیابی و سازگار با قرارداد Storage فعلی باشد.

**تفکیک مهم:** ظرفیت Object Storage معادل AI Memory نیست. Memory داده‌ای جدا با منشأ، اطمینان، نوع، دسترسی، retention و امکان مشاهده/اصلاح/حذف است.

**Memory تثبیت‌شده:** ترکیبی از اطلاعات صریح کاربر و ترجیحات/الگوهای استنباطی. منشأ و confidence ثبت شود؛ داده استنباطی حقیقت قطعی نمایش داده نشود؛ کاربر امکان مشاهده، اصلاح و حذف داشته باشد؛ داده حساس نباید از استنباط خودکار ذخیره شود.

## ۸. هویت و نشست
- ثبت‌نام با شماره تلفن و OTP از سمت سرور طراحی شده است.
- هدف نشست ماندگار حدود یک ماه است؛ expiry واقعی سمت Backend تعیین می‌شود.
- OTP و Token در Log ذخیره نمی‌شوند.
- Android Token Vault باید از Android Keystore استفاده کند.
- Refresh token rotation و reuse detection سمت سرور authoritative است.
- `user_id` ارسالی کلاینت مبنای مالکیت نیست؛ هویت از claims احراز هویت استخراج می‌شود.
- Provider پیامک، هزینه، rate limit و ضدسوءاستفاده هنوز نیازمند تصمیم است.

## ۹. Agent Run، Tool Registry و Policy
هر درخواست کاربر یک `run_id` ایجاد می‌کند. Run باید قابل بازیابی، دارای رویداد پایدار، مرتبط با پیام و Tool Invocation و قابل لغو باشد.

وضعیت‌های مفهومی Tool Invocation:
`pending`, `dispatched`, `awaiting_confirmation`, `running`, `succeeded`, `failed`, `rejected`, `cancelled`, `timed_out`

هر Tool باید نام یکتا، نسخه Schema، JSON Schema ورودی/خروجی، execution target، risk level، confirmation policy، مجوز، timeout، idempotency و وضعیت فعال/غیرفعال داشته باشد.

سطوح Policy:
- `Automatic`
- `Needs Confirmation`
- `Blocked`

تأیید به همان Invocation و ورودی دقیق متصل است؛ تغییر ورودی، تأیید قبلی را باطل می‌کند. مجوز دائمی محدود، قابل مشاهده و قابل لغو است.

مدل اجازه اجرای SQL، Shell، Python یا کد دلخواه تولیدشده را ندارد. ابزارها فقط از Allowlist ثبت‌شده، Typed و Versioned اجرا می‌شوند.

---

# بخش سوم — Search & Research Engine

## ۱۰. هدف و مرز اختیار
هدف ساخت موتور Answer/Research شبیه تجربه Perplexity است، با تأکید ویژه بر:
1. دقت منبع تعیین‌شده توسط کاربر.
2. تطبیق دقیق محصول، مدل، نسخه، آگهی یا صفحه.
3. پاسخ قابل ردیابی و مستند.

تنظیمات اولیه‌ای که کاربر انتخاب کرده:
- Domain: `search`
- Browser Location: `server`
- Authority Level: `read`

### Read-only
مجاز: جستجو، خواندن صفحه عمومی، استخراج محتوا، تحلیل، خلاصه‌سازی و ارائه لینک/شاهد.

غیرمجاز: Login، ثبت‌نام، پرکردن یا Submit فرم، ارسال پیام/نظر، افزودن به سبد، خرید، پرداخت، ثبت سفارش و تغییر اطلاعات حساب.

Browser سروری نباید Cookie یا Credential حساب شخصی کاربر را داشته باشد. Read-only باید در سطح ابزار، HTTP method، Browser policy و Egress enforce شود؛ صرفاً تکیه بر Prompt کافی نیست.

## ۱۱. اجزای داخلی پیشنهادی

| جزء | مسئولیت | ورودی/خروجی اصلی |
|---|---|---|
| Research Orchestrator | مدیریت کل Job | درخواست → وضعیت/نتیجه |
| Query Understanding | تشخیص Intent، زبان، موجودیت و محدودیت | Query → ساختار فهم |
| Query Planner | شکستن سؤال به زیرسؤال | Intent → Task Graph |
| Search Provider Gateway | انتخاب Provider، Rate Limit، Fallback | Query → نتایج نرمال |
| Search Service | اجرای جستجوها | Queryها → Candidate URLs |
| Web Fetcher | دریافت امن صفحه | URL → HTML/PDF |
| Page Parser | تبدیل خام به Document | HTML → Document |
| Content Extractor | استخراج متن، قیمت، تاریخ و فیلدها | Document → Passage/Fields |
| Document Processor | پاک‌سازی، Chunking و Metadata | محتوا → Chunks |
| Deduplication | حذف محتوای تکراری | Chunks → Unique Chunks |
| Ranking/Reranking | رتبه‌بندی ارتباط و کیفیت | Candidates → Ranked Evidence |
| Claim Extraction | استخراج ادعاهای factual | Draft → Claims |
| Evidence Extraction | اتصال ادعا به Span شاهد | Claim + Passage → Evidence |
| Citation Manager | ساخت Citation | Claim + Evidence → Citation |
| Citation Verifier | بررسی پشتیبانی ادعا | Claim + Evidence → Validity |
| Answer Generator | تولید پاسخ مبتنی بر شواهد | Evidence → Draft |
| LLM Provider Gateway | Routing و کنترل هزینه | Prompt → Completion |
| Research Job Manager | State، Lease، Checkpoint، Events | Job → وضعیت پایدار |
| Memory Integration | دسترسی مجاز به Memory | User/Session → Context |
| Result Formatter | خروجی API/Markdown | Answer → Result |
| Evaluation Service | سنجش کیفیت | Result → Metrics |
| Security/Observability | کنترل و پایش سراسری | همه مراحل |

این اجزا در MVP لزوماً Microservice مستقل نیستند؛ در معماری Modular Monolith می‌توانند Module/Serviceهای داخلی باشند.

### نمودار معماری

```mermaid
flowchart TB
 A[Android App] --> B[API Gateway / Auth]
 B --> C[Central Agent]
 C --> D[ResearchClient]
 D --> E[Research Orchestrator]
 E --> F[Query Understanding + Planner]
 F --> G[Search Provider Gateway]
 G --> H[Search Service]
 H --> I[Web Fetcher]
 I --> J[Parser + Extractor]
 J --> K[Dedup + Ranker]
 K --> L[Claim + Evidence]
 L --> M[Answer Generator]
 M --> N[Citation Verifier]
 N --> O[Result Formatter]
 E --> P[Job Manager / PostgreSQL]
 E --> Q[Queue / Workers]
 M --> R[LLM Gateway]
 E --> S[Memory API]
 N --> T[Evaluation]
```

## ۱۲. گردش کار دقیق تحقیق

### مثال: قیمت Xiaomi Redmi Note 10 فقط از دیجی‌کالا
درخواست: «قیمت گوشی Xiaomi Redmi Note 10 را در دیجی‌کالا بررسی کن و فقط قیمت واقعی همان محصول را از خود سایت به من اعلام کن.»

1. **Understanding:** `intent=price_check`، دامنه `digikala.com`، محصول دقیق، منبع محدود و Read-only.
2. **Planning:** ابتدا URL محصول، سپس Fetch همان URL. جستجوی خارج از دامنه به‌عنوان منبع قیمت ممنوع.
3. **Search:** Query محدود مانند `site:digikala.com Xiaomi Redmi Note 10`. نتیجه فقط Candidate است، نه حقیقت نهایی.
4. **Product Matching:** تطبیق عنوان، برند، مدل، ظرفیت/RAM، نسخه/رنگ در صورت اهمیت، شناسه و URL canonical.
5. **Fetch:** صفحه عمومی بدون Login/Cookie کاربر. اگر CAPTCHA، Login wall یا Block بود، محدودیت گزارش شود.
6. **Extraction:** قیمت، واحد پول، موجودی، فروشنده، زمان مشاهده و URL.
7. **Verification:** قیمت باید متعلق به همان صفحه و همان نسخه باشد؛ قیمت مشابه یا فروشنده دیگر جایگزین نشود.
8. **Answer:** قیمت تأییدشده با URL و زمان مشاهده؛ در غیر این صورت «قیمت قابل تأیید نیست».

اگر چند نسخه محتمل باشد و منظور کاربر روشن نباشد، سیستم سؤال روشن‌کننده می‌پرسد؛ حدس نمی‌زند. این معماری برای تحقیق چندمنبعی با Taskهای موازی، تحقیق علمی با اولویت مقاله اصلی، و سؤال عمومی با Search ساده نیز قابل استفاده است.

نمونه Schema (بدون ادعای وجود صفحه/قیمت واقعی):

```json
{
  "intent": "price_check",
  "constraints": {
    "site": "digikala.com",
    "exact_product": "Xiaomi Redmi Note 10",
    "read_only": true
  },
  "result": {
    "product_title": null,
    "price": null,
    "currency": "IRR",
    "availability": "unknown",
    "seller": null,
    "source_url": null,
    "observed_at": null,
    "verification_status": "unverified",
    "reason": "قیمت معتبر از صفحه دقیق محصول قابل تأیید نشد"
  }
}
```

## ۱۳. جستجوی فارسی و چندزبانه
- یکسان‌سازی `ي/ی` و `ك/ک`.
- مدیریت ZWNJ، نیم‌فاصله، فاصله و علائم.
- مدیریت اعداد فارسی/عربی/لاتین.
- حذف/یکسان‌سازی اعراب در صورت نیاز.
- غلط املایی، مترادف و صورت‌های رایج نوشتاری.
- تشخیص زبان و Cross-Language Retrieval.
- حفظ نام برند، مدل و اصطلاح لاتین در متن فارسی.

Query Expansion می‌تواند Query اصلی فارسی، نسخه دارای مترادف و Query انگلیسی بسازد؛ اما محدودیت دامنه/منبع/محصول کاربر نباید از بین برود.

کیفیت فارسی Providerها قطعی نیست. MIRACL فارسی و NoMIRACL می‌توانند منابع benchmark باشند، اما برای دیجی‌کالا، دیوار و صفحات ایرانی باید Dataset اختصاصی ساخت.

## ۱۴. Search Provider Gateway

Providerهای بررسی‌شده: Tavily، Brave Search API، Exa، Perplexity Search API و SearXNG. Bing Search API در گزارش تحقیقاتی به‌عنوان بازنشسته‌شده در ۱۱ آگوست ۲۰۲۵ معرفی شده؛ وضعیت هر سرویس هنگام تصمیم باید از منبع رسمی بازبینی شود.

| Provider | مزیت احتمالی | ریسک/محدودیت | نقش قابل بررسی |
|---|---|---|---|
| Tavily | مناسب کاربردهای AI/RAG و استخراج | کیفیت فارسی و URL دقیق تضمین نیست | نامزد اصلی MVP |
| Brave | ایندکس مستقل و API عمومی | کیفیت فارسی/صفحات خاص نیازمند تست | نامزد Fallback |
| Exa | بازیابی معنایی | قیمت و فارسی نیازمند benchmark | مکمل احتمالی |
| Perplexity Search API | Search API یک Answer Engine | وابستگی تجاری و بررسی قرارداد | گزینه آزمایشی |
| SearXNG | متن‌باز و قابل میزبانی | وابسته به upstream و بدون SLA ذاتی | توسعه/آزمایش |

**پیشنهاد، نه تصمیم قطعی:** Tavily و Brave را با Benchmark عملی مقایسه کنیم؛ Gateway از ابتدا Provider-neutral باشد. SearXNG برای محیط توسعه یا مسیر مکمل بررسی شود. انتخاب نهایی بر اساس کیفیت فارسی، صفحات محصول، قیمت رسمی، شرایط استفاده، نرخ خطا و پایداری انجام شود.

Gateway باید Adapter مشترک، نتیجه نرمال، Timeout، Retry محدود، Rate Limit، Circuit Breaker، Cache، Fallback و ثبت مصرف داشته باشد.

---

# بخش چهارم — Job، Citation، امنیت و دیتابیس

## ۱۵. Research Job Management

Job طولانی نباید فقط در حافظه Worker باشد. State، Checkpoint و Eventهای مهم در منبع پایدار ذخیره شوند.

### State Machine پیشنهادی

| وضعیت | معنی | انتقال‌های معمول |
|---|---|---|
| `QUEUED` | آماده اجرا | `PLANNING`, `CANCELLED`, `EXPIRED` |
| `PLANNING` | ساخت Plan | `RUNNING`, `FAILED` |
| `RUNNING` | اجرای مراحل | `WAITING_RETRY`, `PAUSED`, `COMPLETED`, `FAILED`, `CANCEL_REQUESTED` |
| `WAITING_RETRY` | انتظار Retry | `RUNNING`, `FAILED` |
| `PAUSED` | توقف کنترل‌شده | `QUEUED`, `CANCELLED` |
| `CANCEL_REQUESTED` | درخواست لغو | `CANCELLED` |
| `CANCELLED` | لغو نهایی | پایان |
| `COMPLETED` | پایان موفق | پایان |
| `FAILED` | شکست غیرقابل ادامه خودکار | Retry دستی در صورت مجاز بودن |
| `EXPIRED` | انقضا | پایان |

انتقال‌های دقیق باید در State Machine رسمی و تست‌پذیر شوند.

### Lease، Claim و Recovery
- Worker Job را در تراکنش و با قفل مناسب Claim کند.
- `lease_until` زمان انقضای مالکیت موقت است.
- `worker_id` ثبت شود.
- `fencing_token` با هر Claim جدید افزایش یابد.
- هر نوشتن Worker باید fencing token جاری را کنترل کند تا Worker قدیمی نتواند پس از انقضای Lease بنویسد.
- `FOR UPDATE SKIP LOCKED` می‌تواند برای انتخاب Job قابل Claim استفاده شود.

نمونه مفهومی SQL؛ نیازمند تطبیق با Schema نهایی:

```sql
WITH candidate AS (
  SELECT id
  FROM research_jobs
  WHERE status = 'QUEUED'
     OR (status = 'RUNNING' AND lease_until < now())
  ORDER BY created_at
  FOR UPDATE SKIP LOCKED
  LIMIT 1
)
UPDATE research_jobs j
SET status = 'RUNNING',
    worker_id = :worker_id,
    lease_until = now() + interval '90 seconds',
    fencing_token = j.fencing_token + 1,
    version = j.version + 1,
    updated_at = now()
FROM candidate
WHERE j.id = candidate.id
RETURNING j.*;
```

### Checkpoint و Idempotency
Checkpoint شامل مراحل تکمیل‌شده/در انتظار، آخرین Event ID، شناسه Evidenceها، هزینه مصرف‌شده و نسخه Plan باشد. هر Step/Tool Call Idempotency Key داشته باشد. یکتایی باید در Scope مناسب Tenant/User تعریف شود؛ Unique سراسری برای همه کاربران مناسب نیست.

### Pause / Resume / Cancel / Retry
- Pause ترجیحاً بین Stepها.
- Resume از Checkpoint پایدار.
- Cancel در DB ثبت و در مرزهای اجرا بررسی شود؛ Browser/Sandbox در صورت نیاز متوقف شود.
- Retry فقط برای خطاهای موقت و با سقف مشخص.
- پس از شکست‌های مکرر، انتقال به DLQ.
- Step تکمیل‌شده بدون علت و Idempotency کنترل‌شده دوباره اجرا نشود.

### Progress و SSE
`job_events` منبع پایدار رویدادها باشد؛ SSE صرفاً انتقال زنده است. Eventها شناسه، ترتیب، زمان، نوع، Progress و Step داشته باشند. Replay، Heartbeat، reconnect و replay gap در قرارداد تعریف شوند.

## ۱۶. Claim، Evidence و Citation
Citation تزئینی نیست؛ باید به شاهد واقعی و نسخه مشخص منبع متصل باشد.

موجودیت‌ها:
- **Source:** URL، دامنه، عنوان، تاریخ انتشار و زمان دریافت.
- **SourceVersion:** نسخه immutable محتوا با Hash و زمان مشاهده.
- **Passage:** بخش مشخص متن با Span و Metadata.
- **Claim:** ادعای factual پاسخ.
- **Evidence:** ارتباط Claim با Passage و Span دقیق.
- **Citation:** ارجاع قابل نمایش به Source و Evidence.

چرخه:
1. Claim Extraction.
2. بازیابی Passage مرتبط.
3. تعیین Span دقیق.
4. ارزیابی پشتیبانی.
5. تشخیص تناقض.
6. بررسی تازگی و تاریخ.
7. اعتبارسنجی URL و Source Version.
8. حذف/اصلاح ادعای بدون پشتوانه.

LLM می‌تواند Claim و Evidence را پیشنهاد و پاسخ را تولید کند؛ NLI/Reranker/Rules برای ارزیابی کمک می‌کنند. آستانه ثابت مثل `0.75` برای همه زبان‌ها و دامنه‌ها حقیقت عمومی نیست و باید کالیبره شود. مدل ارزیاب به‌تنهایی اثبات‌کننده صحت نیست. تناقض منابع معتبر باید آشکار شود.

معیارها: Answer Correctness، Faithfulness، Citation Precision/Recall، Source Quality، Coverage، Freshness، Latency و Cost per Job.

## ۱۷. امنیت و حریم خصوصی

همه محتوای وب و فایل‌ها **Untrusted Data** هستند؛ دستورهای داخل صفحه نباید دستور سیستم یا مجوز ابزار را تغییر دهند.

| تهدید | کنترل |
|---|---|
| Prompt Injection | محتوای وب فقط شاهد؛ Tool Allowlist؛ جداسازی دستور سیستم |
| SSRF | فقط HTTP/HTTPS؛ مسدودکردن private/loopback/link-local/metadata IP |
| DNS Rebinding | اعتبارسنجی نزدیک به اتصال و جلوگیری از TOCTOU |
| Redirect Abuse | اعتبارسنجی مجدد هر Hop |
| Malicious HTML | Parser ایزوله و محدودیت منابع |
| فایل مخرب | MIME sniff، محدودیت حجم، اسکن و Sandbox |
| Browser Escape | Container جدا، بدون شبکه داخلی، Read-only FS، seccomp و timeout |
| Tenant Leakage | tenant/user، Authorization و PostgreSQL RLS |
| API Key theft | Secret Manager؛ عدم ذخیره در APK/Git/Log |
| Log leakage | Redaction مرکزی و حذف متن/Token حساس |
| Provider abuse | Rate Limit، Quota، Budget و Circuit Breaker |

Read-only در سطح فنی:
- Fetcher فقط `GET` و در صورت نیاز `HEAD` بپذیرد.
- `POST/PUT/PATCH/DELETE` برای Browser تحقیقاتی مسدود باشد.
- Browser فاقد Cookie و Credential حساب کاربر باشد.
- فرم‌ها و دکمه‌های عملیاتی اجرا نشوند.
- اگر CAPTCHA/Login/Block مانع دسترسی شد، محدودیت گزارش شود؛ جعل نتیجه یا دور زدن کنترل دسترسی رفتار پیش‌فرض نیست.

Tenant isolation:
- `tenant_id` و `user_id` در جدول‌های مالکیت‌دار.
- RLS با Role و Context مشخص.
- FK مرکب برای جلوگیری از ارجاع بین Tenantها.
- Object Storage با Prefix/Policy جدا.
- کنترل مالکیت در API و Worker.
- تست Cross-tenant اجباری.

حذف داده باید Session، Job، Memory، فایل، Passage، Embedding، Cache و داده وابسته را پوشش دهد. Backup/Restore باید با Deletion Ledger هماهنگ شود؛ retention هر نوع داده جداگانه تعیین شود.

## ۱۸. مدل داده Search & Research

این مدل منطقی باید با Schema canonical هم‌سفر ادغام شود؛ برای User، Session، Memory یا File جدول موازی نسازیم مگر ضرورت و مالکیت آن روشن باشد.

| جدول پیشنهادی | مسئولیت و فیلدهای مفهومی |
|---|---|
| `research_jobs` | tenant/user/session، status، mode، query، budget/spent، checkpoint، lease، worker، fencing_token |
| `job_steps` | job، step_key، type، status، input_hash، output_ref، attempts، idempotency_key |
| `job_events` | job، event_id، event_type، progress، step، safe payload، created_at |
| `search_queries` | job، query، language، domain constraint، provider |
| `search_results` | query، provider، URL، rank، title، snippet |
| `sources` | canonical URL، domain، title، source type |
| `source_versions` | source، content_hash، fetched_at، published_at، http status، parser version |
| `passages` | source version، text/span، metadata، embedding reference |
| `claims` | job، claim text/type، importance، verification status |
| `evidence` | claim، passage، span، support score، relation |
| `citations` | claim، evidence، source version، display order |
| `research_reports` | job، format، content reference، created_at |
| `provider_usage` | job، provider، requests، tokens/credits، cost، status |
| `evaluation_results` | job، metric، score، evaluator version |
| `research_files` | ارجاع به File ID موجود در Storage هم‌سفر |

قواعد:
- Tenant/User ownership در تمام جدول‌های مالکیت‌دار.
- Idempotency در Scope مناسب مثل `(tenant_id, idempotency_key)`.
- FK مرکب برای enforce مالکیت در DB.
- Source Versionها immutable.
- حذف Job نباید Source مشترک یا فایل کاربر را ناخواسته حذف کند.
- Partitioning بر اساس حجم واقعی.
- pgvector برای MVP نامزد است؛ Qdrant تصمیم مرحله بعد/باز است.
- DDL نمونه Perplexity آماده Migration نیست؛ نمونه‌ها نیازمند اصلاح Tenant، Idempotency، روابط و ادغام با Schema canonical هستند.

## ۱۹. قرارداد API ماژول

ارتباط با Central Agent از طریق `ResearchClient`/API است؛ نوشتن مستقیم در DB داخلی Central Agent ممنوع.

Endpointهای مفهومی:
- `POST /v1/research-jobs` — ایجاد Job
- `GET /v1/research-jobs/{job_id}` — وضعیت
- `GET /v1/research-jobs/{job_id}/events` — SSE
- `POST /v1/research-jobs/{job_id}/cancel`
- `POST /v1/research-jobs/{job_id}/pause`
- `POST /v1/research-jobs/{job_id}/resume`
- `POST /v1/research-jobs/{job_id}/retry`
- `GET /v1/research-jobs/{job_id}/result`
- `GET /v1/research-jobs/{job_id}/sources`
- `GET /v1/research-jobs/{job_id}/report`

نمونه درخواست:

```http
POST /v1/research-jobs
Authorization: Bearer <access-token>
Idempotency-Key: <opaque-key>
Content-Type: application/json
```

```json
{
  "session_id": "session-id",
  "query": "قیمت محصول را فقط از صفحه مشخص بررسی کن",
  "mode": "targeted_search",
  "locale": "fa-IR",
  "constraints": {
    "allowed_domains": ["digikala.com"],
    "read_only": true
  },
  "limits": {
    "max_steps": 8,
    "max_sources": 10
  }
}
```

`tenant_id` و `user_id` از بدنه به‌عنوان هویت معتبر پذیرفته نشوند؛ از احراز هویت سمت سرور استخراج شوند.

نمونه نتیجه:

```json
{
  "job_id": "job-id",
  "status": "COMPLETED",
  "answer": "پاسخ تأییدشده",
  "citations": [
    {
      "citation_id": "citation-id",
      "source_url": "https://example.com/source",
      "title": "عنوان منبع",
      "observed_at": "2026-12-12T10:05:00Z",
      "evidence_id": "evidence-id"
    }
  ],
  "warnings": [],
  "usage": {
    "search_requests": 3,
    "fetch_requests": 2
  }
}
```

OpenAPI نهایی باید با Auth، Error Envelope، Pagination، Idempotency و SSE Replay کلی هم‌سفر سازگار شود.

## ۲۰. اتصال به اجزای هم‌سفر

| حوزه | مالک اصلی | تعامل Research Engine |
|---|---|---|
| Identity/Auth | Hamsafar API | دریافت هویت احراز‌شده |
| Session/Conversation | Central Agent | ارجاع به Session مجاز |
| Memory | Memory Manager | دسترسی از API و طبق Policy |
| User Files | Storage Module | استفاده از File ID و مجوز |
| Research Job | Research Engine | مالک وضعیت و Checkpoint |
| Agent Run | Central Agent | ارجاع به Job تحقیق |
| Citation | Research Engine | تولید/اعتبارسنجی |
| Usage/Cost | Analytics | ثبت مصرف و شناسه‌های قابل اتصال |
| Android UI | Android App | نمایش Progress، Answer، Sources و Warnings |

---

# بخش پنجم — زیرساخت، ارزیابی و نقشه راه

## ۲۱. زیرساخت و مقیاس
ظرفیت سخت‌افزاری بدون فرض تعداد کاربران هم‌زمان، Job در دقیقه، تعداد Fetch و طول پاسخ قابل اتکا نیست. اعداد CPU/RAM گزارش‌های تحقیقاتی را نباید مستقیماً مبنای خرید قرار داد.

**MVP:** FastAPI Modular Monolith، PostgreSQL، Worker محدود، Redis/Queue طبق معماری اصلی، Object Storage موجود، Providerهای Search و LLM خارجی، Observability پایه.

**GPU:** برای MVP در صورت استفاده از APIهای مدیریت‌شده برای LLM/Embedding/Reranking، GPU لازم نیست.

**رشد متوسط:** افزایش Replicaهای API/Worker، کنترل Connection Pool، صف‌های جدا در صورت نیاز، Cache، Rate Limit و Autoscaling بر اساس صف.

**مقیاس بزرگ:** Queue توزیع‌شده، Vector Cluster، جداسازی Workerهای Browser/Parser/Embedding/Report و GPU Pool فقط در صورت Self-host یا نیاز اثبات‌شده.

زیرساخت موجود پروژه از PostgreSQL-backed transactional outbox/job state، Redis و Celery برای dispatch/transport و سرویس‌های مستقل API، Worker و Scheduler استفاده می‌کند. PostgreSQL منبع حقیقت وضعیت Job است؛ Redis broker یا transport است و نباید تنها محل نگهداری وضعیت durable باشد. Search نباید صف یا Job engine موازی بسازد. موارد باز این بخش: ظرفیت واقعی Worker، RPO/RTO، Backup/Restore، جداسازی امن Browser runtime و محدودیت‌های واقعی سرور.

## ۲۲. تست و ارزیابی
- Unit: Parser، Normalizer، Dedup، URL validation، Claim/Evidence mapping.
- Integration: Search → Fetch → Extract → Answer → Verify.
- End-to-End: درخواست کاربر تا پاسخ و Citation در Android.
- Security: SSRF، DNS Rebinding، Redirect، Prompt Injection، فایل مخرب، Tenant Isolation.
- Load: Job هم‌زمان، Rate Limit و Worker Recovery.
- Regression: Citation و Benchmark.
- Crash Recovery: مرگ Worker، Lease expiry، Replay و Idempotency.
- Provider Failure: 429، 5xx، Timeout، خروجی خراب و Fallback.

Benchmark پیشنهادی: حداقل ۳۰۰ سؤال فارسی و انگلیسی با سطح آسان/متوسط/پیچیده؛ برای هر سؤال پاسخ طلایی، منابع طلایی، زیرسؤال‌ها و معیار پذیرش. علاوه بر آن، مجموعه اختصاصی صفحات محصول/آگهی و قیمت برای منابع ایرانی لازم است.

معیارها: Answer Correctness، Faithfulness، Citation Precision/Recall، Source Quality، Coverage، Freshness، p50/p95 Latency، Cost per Job، Crash Recovery و Cross-tenant leakage (باید صفر باشد). آستانه‌های عددی پس از Dataset و Baseline تعیین شوند؛ اعداد گزارش‌ها معیار قطعی محصول نیستند.

## ۲۳. نقشه توسعه یکپارچه

### Foundation و قابلیت‌های اصلی
1. تثبیت مرجع معماری، Data Dictionary و ERD.
2. تکمیل قرارداد Agent و Tool Registry.
3. تکمیل OpenAPI، Auth، SSE، Error Envelope و Idempotency.
4. Backend Foundation: FastAPI، Config، Logging، DB، SQLAlchemy، Alembic، Health/Readiness و تست پایه.
5. Android Foundation: Gradle modules، Design System، Navigation، Room، API/SSE Client، Permission Manager و Sync Engine.
6. Central Agent و Provider Gateway؛ اتصال Arvan اولیه از Gateway.
7. Planner: Proposal → Approval → Task، Reminder Hybrid و Offline-first.
8. Google Calendar OAuth و Sync.
9. Scanner: Local Tool Executors، Permission Gateway و گزارش محدود به APIهای مجاز.
10. Hardening، Backup/Restore، Monitoring و Release.

### فازهای Search & Research
| فاز | هدف | خروجی | معیار تکمیل |
|---|---|---|---|
| R0 | قرارداد و مرز معماری | ResearchClient، OpenAPI، Data Model، State Machine | تطبیق با Central Agent و DB canonical |
| R1 | Search MVP | یک Provider، Fetch، پاسخ و Citation | سؤال پایه و منابع قابل بازبینی |
| R2 | Job پایدار | Lease، Checkpoint، Idempotency، Cancel/Resume، SSE Replay | Crash Recovery |
| R3 | فارسی | Normalization، Query Expansion، Benchmark | اندازه‌گیری بهبود |
| R4 | Evidence پیشرفته | Claim، Evidence، Rerank، Contradiction | Citation Regression |
| R5 | امنیت | SSRF، Egress، Browser Sandbox، Prompt Injection | تست امنیتی و Fail-closed |
| R6 | Research پیشرفته | Multi-query، گزارش بلند و تحلیل چندمنبعی | Coverage، هزینه و زمان قابل قبول |
| R7 | مقیاس | Cache، Worker scaling و Cost controls | SLO بر اساس بار واقعی |

MVP کوچک اما قابل اعتماد باشد: Search + Fetch + پاسخ مستند + Session + Job پایدار + Read-only + امنیت پایه. Multi-agent موازی، Model Council، گزارش بسیار طولانی و Memory خودکار پیشرفته برای مراحل بعدی‌اند.

## ۲۴. ریسک‌ها

| ریسک | راهکار |
|---|---|
| کیفیت پایین فارسی | Benchmark و Provider fallback |
| URL محصول اشتباه | Exact Entity Matching و تأیید صفحه |
| CAPTCHA/Block | گزارش شفاف؛ عدم جعل نتیجه |
| Prompt Injection | محتوای وب فقط Data؛ Tool Allowlist |
| SSRF | Egress isolation و IP validation |
| Citation جعلی | Claim/Evidence verifier |
| منبع قدیمی | Source Version و Freshness |
| Job گیرکرده | Lease، Fencing، Timeout و Recovery |
| هزینه بالا | Budget، Quota، Cache و Routing |
| نشت Tenant | RLS، FK مرکب و تست |
| ناسازگاری DDL | ادغام با Schema canonical و تست Staging |
| ادعای دسترسی بیش از حد Android | Permission/Capability matrix و وضعیت Partial |

---

# بخش ششم — تصمیمات باز و قواعد اجرا

## ۲۵. موارد باز هم‌سفر
- نسخه دقیق PostgreSQL و محدودیت DBaaS.
- Roleهای RLS و Context Worker.
- Retention پیام خام، Agent Events، Tool Attempts، Audit، Sync History، Idempotency و Backup.
- سیاست حذف Attachment/Object مشترک و Reference Counting.
- Deletion Ledger برای حذف پس از Restore.
- Partitioning بر اساس حجم واقعی.
- Threshold و Retention نسخه‌دار Memory استنباطی.
- قرارداد API، SSE Replay و Sync Cursor.
- Conflict Policy برای Sync.
- Recurrence، Timezone و DST در Planner.
- Permissionها و قابلیت‌های واقعی Scanner در OEMها.
- Provider پیامک، OTP، سقف مصرف AI و RPO/RTO.

## ۲۶. موارد باز Search & Research
| موضوع | وضعیت | اقدام |
|---|---|---|
| Provider اصلی و Fallback | باز | Benchmark فارسی/انگلیسی و قیمت رسمی |
| Browser/Fetcher | Playwright در Container نامزد | تست امنیت و سازگاری |
| Parser | Trafilatura/Readability نامزد | تست صفحات فارسی، محصول و PDF |
| Job Engine | زیرساخت موجود PostgreSQL Outbox + Redis/Celery | بررسی قابلیت reuse و افزودن handlerهای typed/idempotent؛ ساخت Job engine موازی ممنوع |
| Queue | Outbox در PostgreSQL + Redis/Celery | reuse مسیر dispatch موجود؛ تست lease/retry/recovery در Research workload |
| Vector DB | pgvector نامزد MVP؛ Qdrant بعداً | Benchmark حجم و latency |
| LLM تحقیق | از AI Provider Gateway | انتخاب مدل بر اساس کیفیت/هزینه |
| Citation Policy | نیازمند نهایی‌سازی | تعریف Claim و threshold کالیبره |
| Budget per Job | باز | سقف محصولی و هزینه واقعی |
| Retention تحقیق | باز | هماهنگی با سیاست داده هم‌سفر |
| گزارش بلند/Deep Research | فاز بعد | پس از تثبیت MVP |

## ۲۷. قواعد غیرقابل مذاکره
1. یک Central Agent در Backend؛ Agent مستقل جدید ساخته نشود.
2. Backend فعلی Modular Monolith مبتنی بر FastAPI است؛ Microservice بدون تصمیم جدید مجاز نیست.
3. Search Engine فقط از طریق ResearchClient/API/Event با Central Agent ارتباط دارد.
4. Research Engine مستقیماً در DB داخلی Central Agent نمی‌نویسد.
5. ابزارها فقط از Allowlist ثبت‌شده، Typed و Versioned اجرا می‌شوند.
6. اجرای SQL، Shell، Python یا کد دلخواه مدل ممنوع است.
7. کلید AI و Search Provider فقط سمت سرور است.
8. Browser تحقیقاتی Read-only است؛ Login/Submit/Purchase/Mutation انجام نمی‌دهد.
9. محدودیت منبع تعیین‌شده توسط کاربر در کل چرخه حفظ می‌شود.
10. پاسخ بدون شاهد معتبر با قطعیت ارائه نمی‌شود.
11. محتوای وب و فایل Untrusted است.
12. `user_id` ارسالی کلاینت مبنای مالکیت نیست.
13. Tenant isolation در API، Worker، DB و Storage enforce می‌شود.
14. Jobها Durable و قابل بازیابی‌اند.
15. هر فاز تست و معیار پذیرش مستقل دارد.
16. ابزار توسعه حق تغییر خودسرانه معماری ندارد.
17. تعارض با `ARCH-CONFLICT` گزارش و تا تصمیم معمار متوقف می‌شود.

## ۲۸. معیار آمادگی پیاده‌سازی Search Engine
- [ ] معماری با Modular Monolith و Central Agent تطبیق داده شده.
- [ ] مرز ResearchClient مشخص است.
- [ ] State Machine و انتقال‌ها نهایی شده‌اند.
- [ ] OpenAPI با Auth، Idempotency، SSE، Replay و Error Model آماده است.
- [ ] مدل داده با Schema canonical ادغام شده.
- [ ] Tenant ownership، FK مرکب، RLS و retention بررسی شده.
- [ ] Provider پس از Benchmark انتخاب شده.
- [ ] Browser/Fetcher و Read-only از نظر امنیتی تست شده‌اند.
- [ ] Claim/Evidence/Citation و معیار ارزیابی تعریف شده‌اند.
- [ ] Budget و Quota اولیه تعیین شده‌اند.
- [ ] تست Unit، Integration، Security و Crash Recovery طراحی شده‌اند.
- [ ] Staging و عملیات پشتیبان مشخص شده‌اند.

## ۲۹. جمع‌بندی
هم‌سفر بر Central Agent واحد، Modular Monolith، جداسازی Android/Backend، Tool Registry، Policy/Confirmation، PostgreSQL، Room و Object Storage بنا شده است. Planner و Scanner قابلیت‌های تحت کنترل Central Agent هستند و Messenger برای آینده در نظر گرفته شده است.

Search & Research Engine در سطح تحقیق و طراحی اولیه قرار دارد. معماری پیشنهادی آن شامل Query Understanding، Planner، Search Gateway، Fetcher، Parser، Extractor، Ranking، Evidence، Citation، Answer Generator، Job Manager، Security و Evaluation است.

**این سند به معنی آماده بودن کد یا DDL نهایی نیست.** قدم بعدی تطبیق قراردادهای Search Engine با بخش‌های canonical هم‌سفر، به‌ویژه Identity، Session، Memory، Storage، Usage، Job/Event، RLS، API و SSE است. سپس تصمیم‌های باز با آزمایش و تأیید بسته شوند و توسعه به گام‌های محدود و قابل آزمون تقسیم شود.


---

# بخش هفتم — تکمیل اطلاعات و ارزیابی گزارش سوم تحقیقاتی

## ۳۰. وضعیت شناخت ماژول پس از سه گزارش

**نتیجه:** مرحله تحقیق و شناخت اولیه Search & Research Engine را می‌توان تکمیل‌شده دانست. برای طراحی کلی ماژول، اجزا، گردش کار، محدودیت Read-only، Jobهای پایدار، شواهد و Citation، امنیت، فارسی‌سازی و گزینه‌های فناوری، اطلاعات کافی برای ورود به مرحله نهایی‌سازی مهندسی داریم.

این نتیجه به معنی «آماده بودن برای کدنویسی مستقیم» نیست. هنوز باید قراردادها و تصمیمات اجرایی نهایی شوند و با سند معماری اصلی و DDL واقعی هم‌خوانی داده شوند.

| حوزه | وضعیت فعلی | اقدام باقی‌مانده |
|---|---|---|
| هدف و دامنه Search & Research | شناخته‌شده | حفظ محدوده و کنترل Scope |
| معماری داخلی و Workflow | طراحی اولیه کامل | تبدیل به قرارداد اجرایی |
| Job و Recovery | الگوی پیشنهادی مشخص | State Machine و تست نهایی |
| Evidence و Citation | مدل مفهومی مشخص | نهایی‌سازی روابط و معیارها |
| Search Provider | گزینه‌ها شناسایی شده‌اند | Benchmark و انتخاب |
| Browser/Fetcher/Parser | گزینه‌ها شناسایی شده‌اند | انتخاب و آزمون امنیتی |
| مدل‌های AI | تقسیم وظایف مشخص | انتخاب مدل و Routing |
| دیتابیس | مدل منطقی پیشنهادی | تطبیق با DDL canonical |
| API | Endpointهای مفهومی مشخص | OpenAPI کامل |
| امنیت | تهدیدها و کنترل‌ها شناسایی شده‌اند | Threat Model و آزمون |
| هزینه و زیرساخت | سناریوهای اولیه وجود دارد | محاسبه بر مبنای مصرف و محدودیت میزبان |
| تست و ارزیابی | حوزه‌ها مشخص شده‌اند | Dataset، baseline و معیار پذیرش |

## ۳۱. جمع‌بندی گزارش سوم: دیتابیس و مالکیت داده

گزارش سوم شکاف‌های مهمی را در مدل داده برجسته کرده است:

- هویت کاربر باید از Principal احراز هویت‌شده در سرور به دست آید؛ `user_id` ارسالی در Body نباید مبنای مالکیت باشد.
- Conversation ظرف مکالمه است؛ Session نشست/بازه فعال است و Agent Run اجرای پردازشی درخواست را ثبت می‌کند. این مفاهیم نباید در یک جدول یا وضعیت مبهم ادغام شوند.
- `agent_runs` و `tool_invocations` باید در مدل داده کل هم‌سفر دیده شوند، نه فقط Search.
- Research Job اجرای تخصصی تحقیق وب است و باید به Agent Run مرتبط شود؛ مالکیت وضعیت کلی مکالمه/اجرای Agent و وضعیت اجرای تحقیق باید روشن و بدون دو منبع حقیقت متعارض باشد.
- Memory و Storage دو Domain جدا هستند.
- Source باید نسخه‌های immutable داشته باشد تا محتوای تغییرکرده صفحه قابل ردیابی باشد.
- Tenant isolation باید در API، Worker، Database و Object Storage اعمال شود.

### تصمیمات طراحی داده که باید پیش از DDL بسته شوند

1. تعریف رابطه User و Tenant: عضویت هر کاربر در یک Tenant یا چند Tenant.
2. تعریف مالکیت و FKهای مرکب برای جلوگیری از ارجاع بین Tenantها.
3. تعریف ارتباط Agent Run با Research Job و Tool Invocation.
4. طراحی چندبه‌چند Claim، Evidence و Citation؛ یک ادعا می‌تواند چند شاهد داشته باشد و یک شاهد می‌تواند به چند ادعا مربوط شود.
5. تعیین Scope دقیق Idempotency؛ کلید idempotency نباید به‌صورت Unique سراسری برای تمام کاربران باشد.
6. تعیین سیاست حذف برای داده‌های وابسته، فایل‌ها، Embedding، Cache و Backup.
7. تعیین اینکه Embedding در pgvector و کنار داده‌ها نگهداری شود یا در سرویس/پایگاه جدا.

**هشدار:** جدول‌های پیشنهادی گزارش سوم، DDL نهایی نیستند. `ON DELETE CASCADE` عمومی، RLS با یک `current_setting` بدون تعریف Role و lifecycle، و retention ثابت ۳۰/۹۰ روز را نباید بدون تحلیل به همه جدول‌ها تعمیم داد.

## ۳۲. Search Provider: گزینه‌ها در برابر انتخاب قطعی

گزارش سوم پیشنهاد Tavily به‌عنوان نامزد اصلی MVP و Brave به‌عنوان Fallback را مطرح کرده است. این پیشنهاد فعلاً **فرضیه قابل آزمایش** است، نه تصمیم تثبیت‌شده.

| Provider | جایگاه فعلی | چه چیزی باید آزمایش شود؟ |
|---|---|---|
| Tavily | نامزد اصلی MVP | کیفیت فارسی، URL دقیق محصول، دامنه‌های ایرانی، هزینه واقعی هر نوع درخواست |
| Brave Search API | نامزد Fallback | پوشش صفحات ایرانی، کیفیت Query فارسی، QPS و هزینه |
| Exa | مکمل احتمالی Semantic Search | تطبیق موجودیت و کیفیت بازیابی |
| Perplexity Search API | گزینه مقایسه‌ای | کیفیت، وابستگی، هزینه و مجوز استفاده |
| SearXNG | ابزار توسعه/آزمایش یا مکمل | کیفیت upstream، پایداری، مجوز و نگهداری |

### Benchmark الزامی پیش از انتخاب

برای کاربردهای دقیق هم‌سفر، benchmark باید شامل حداقل این سناریوها باشد:

- جستجوی دقیق محصول در دیجی‌کالا.
- تشخیص مدل، ظرفیت، نسخه و مشخصات نزدیک به هم.
- بازیابی صفحه canonical محصول.
- استخراج قیمت، موجودی، فروشنده و زمان مشاهده.
- جستجوی آگهی در دیوار و تفکیک آگهی‌های مشابه.
- حفظ محدودیت دامنه‌ای که کاربر تعیین کرده است.
- سنجش نرخ خطا، زمان پاسخ، هزینه و پایداری.

مجموعه ۱۰۰ پرس‌وجو برای هر سایت می‌تواند نقطه شروع آزمایش باشد، نه معیار قطعی کفایت. Queryها باید برچسب طلایی و URL/فیلدهای صحیح داشته باشند. Provider فقط Candidate URL تولید می‌کند؛ حقیقت قیمت باید از صفحه قابل دسترسی و نسخه مشاهده‌شده استخراج و تأیید شود.

## ۳۳. Browser، Fetcher و Parser: جهت‌گیری اجرایی

ترکیب پیشنهادی برای نمونه اولیه:

- Playwright برای صفحات JavaScript-heavy.
- Trafilatura برای استخراج متن اصلی صفحات مقاله.
- BeautifulSoup یا parser ساختاریافته برای DOM، JSON-LD و Microdata.
- استخراج تخصصی فیلدهای محصول با قواعد سایت‌محور، در صورت مجاز بودن.
- PDF parser و OCR جداگانه برای فایل‌های PDF اسکن‌شده.

این ترکیب هنوز باید با صفحات واقعی آزمایش شود. Trafilatura به‌تنهایی parser محصول فروشگاهی نیست، CSS selectorها ممکن است با تغییر سایت بشکنند، و LLM extraction باید به span/شاهد واقعی متصل باشد.

### تقویت Read-only

فقط محدودکردن متدهای HTTP به GET/HEAD کافی نیست؛ بعضی سایت‌ها ممکن است حتی با GET رفتار جانبی داشته باشند. کنترل Read-only باید چندلایه باشد:

1. Browser بدون Cookie و Credential حساب شخصی کاربر.
2. عدم انجام Login، ثبت‌نام، فرم، ارسال پیام، خرید یا تغییر حساب.
3. مسدودکردن متدهای تغییردهنده در لایه Fetch/Egress.
4. ممنوعیت کلیک/اجرای دکمه‌ها و فرم‌های عملیاتی.
5. اعتبارسنجی DNS، IP و تمام Redirectها در نزدیکی اتصال.
6. مسدودکردن IPهای خصوصی، loopback، link-local و metadata endpoints.
7. جداسازی Browser در Container/Sandbox بدون دسترسی به شبکه داخلی.
8. محدودیت زمان، حافظه، حجم پاسخ و تعداد Redirect.
9. محتوای صفحه همیشه Untrusted Data تلقی شود؛ دستورهای داخل صفحه مجوز ابزار را تغییر نمی‌دهند.

در صورت CAPTCHA، Login wall یا Block، رفتار صحیح گزارش محدودیت و عدم ادعای استخراج موفق است.

## ۳۴. مدل‌های AI و Model Routing

گزارش سوم تقسیم وظایف بین مدل‌ها را پیشنهاد کرده است؛ این جهت‌گیری مناسب است اما مدل‌های واقعی و هزینه/کیفیت آنها هنوز انتخاب نشده‌اند.

| وظیفه | مسیر پیشنهادی برای آزمایش |
|---|---|
| Intent Detection | مدل کم‌هزینه و کم‌تأخیر |
| Query Understanding | مدل چندزبانه با benchmark فارسی |
| Query Planning | مدل استدلالی قوی‌تر برای کارهای پیچیده |
| Tool Calling | مدلی با خروجی ساختاریافته قابل اعتماد |
| Page Understanding | مدل با context مناسب و استخراج قابل استناد |
| Information Extraction | قواعد قطعی + مدل در موارد مبهم |
| Reranking | مدل تخصصی reranker در صورت اثبات ارزش |
| Claim Verification | ترکیب Rules، Evidence checks و مدل ارزیاب |
| Answer Generation | مدل با کیفیت زبانی و استنادپذیری مناسب |

**پیشنهاد:** AI Provider Gateway فعلی هم‌سفر حفظ شود و Model Routing درون آن انجام شود. برای MVP می‌توان تعداد مدل‌ها را محدود نگه داشت؛ مدل ارزان برای طبقه‌بندی/کارهای ساده و مدل قوی‌تر برای برنامه‌ریزی/پاسخ پیچیده. انتخاب نام و نسخه مدل باید پس از benchmark و بررسی تعرفه رسمی انجام شود.

مدل به‌تنهایی تضمین‌کننده صحت نیست. استخراج قیمت، موجودی و شناسه محصول باید تا حد امکان با قواعد ساختاریافته و شاهد صفحه تأیید شود.

## ۳۵. هزینه و Budget Control

اعداد گزارش سوم، برآورد سناریویی بر پایه فرض‌های آن گزارش‌اند؛ نه پیش‌بینی قطعی هزینه هم‌سفر. از جمله فرض‌های آن، تعداد سؤال ماهانه، سهم سؤال ساده/جستجو/تحقیق، هزینه ثابت فرض‌شده برای هر نوع درخواست، نرخ ذخیره‌سازی و هزینه زیرساخت است.

این اعداد نباید به‌عنوان قیمت قطعی، بودجه مصوب یا هزینه واقعی هر کاربر وارد سند اجرایی شوند.

پیش از برآورد نهایی باید برای هر نوع Job اندازه‌گیری شود:
- تعداد Search API calls و credits.
- تعداد صفحات Fetch‌شده و حجم پاسخ.
- Token ورودی/خروجی هر مدل.
- هزینه Embedding و Reranking.
- مدت CPU/RAM و زمان Browser Worker.
- حجم Storage و Egress.
- نرخ Retry و شکست Provider.

کنترل‌های پیشنهادی:
- سقف `max_steps`، `max_sources`، `max_fetches` و زمان Job.
- Budget بر اساس نوع درخواست و سطح کاربر.
- سقف هزینه و توقف امن در صورت عبور.
- ثبت Usage واقعی با Provider، Model، Token/Credit و Job ID.
- Cache برای درخواست‌ها و محتوای عمومی قابل Cache، با کنترل تازگی.
- Routing به مدل کم‌هزینه در کارهای بسيطة.
- عدم تشغيل Deep Research افتراضيًا لكل سؤال.

مقادیر بودجه و قیمت‌ها **باز** می‌مانند تا داده واقعی یا تعرفه رسمی در زمان تصمیم موجود باشد.

## ۳۶. Memory و چرخه عمر

طبقه‌بندی پیشنهادی گزارش سوم قابل استفاده است، اما نباید هر تعامل کاربر به Memory بلندمدت تبدیل شود.

| نوع | سیاست اولیه پیشنهادی |
|---|---|
| Explicit Memory | ذخیره در صورت درخواست/بیان روشن و طبق سیاست محصول |
| Inferred Memory | برچسب‌گذاری به‌عنوان استنباط؛ تأیید یا امکان اصلاح کاربر |
| Episodic Memory | نگهداری محدود و زمان‌دار از رویدادهای مفید |
| Semantic Memory | گزاره‌های پایدار با منشأ و confidence |
| Preferences | قابل مشاهده، اصلاح و حذف |
| Short-term Context | Context موقت Conversation/Session |
| Long-term Context | Memory پایدار با مجوز و چرخه عمر |

برای هر Memory باید حداقل نوع، منشأ، زمان ایجاد/به‌روزرسانی، confidence، مالکیت، حساسیت، وضعیت تأیید و retention مشخص باشد. دسترسی ماژول‌ها باید از Memory Manager/API و با حداقل مجوز انجام شود.

فضای Object Storage با Memory هوشمند یکی نیست. فایل خام، metadata، index و خلاصه‌های Memory سیاست نگهداری و سهمیه جداگانه دارند.

## ۳۷. API و ارتباطات

قرارداد مفهومی گزارش سوم با معماری فعلی سازگار است: Android درخواست را به Backend می‌دهد؛ Central Agent تصمیم می‌گیرد؛ ResearchClient کار تحقیق را به Research Engine می‌سپارد؛ Job به‌صورت Async اجرا می‌شود و وضعیت/نتیجه از API و SSE بازمی‌گردد.

مواردی که باید در OpenAPI نهایی مشخص شوند:
- Bearer Authentication و Principal سمت سرور.
- `Idempotency-Key` با Scope مناسب.
- Create، Get Status، Get Result، Cancel، Pause، Resume و Retry.
- SSE event schema، Event ID، reconnect و replay.
- Error envelope سازگار و قابل نسخه‌بندی.
- Pagination، timeout، rate limit و quota.
- Schema پاسخ نهایی شامل Answer، Sources، Citations، Warnings و Usage.
- ارتباط Agent Run با Research Job و شناسه‌های trace/correlation.

`tenant_id` و `user_id` از Body به‌عنوان هویت معتبر دریافت نشوند. API داخلی نیز باید service identity و مجوز محدود داشته باشد.

## ۳۸. زیرساخت سرور و مقیاس

ظرفیت‌های CPU/RAM و تعداد Replica که در گزارش سوم آمده‌اند صرفاً اعداد شروع بحث‌اند. بدون بار هم‌زمان، نرخ Job، مدت Browser، اندازه فایل، SLO و نوع DB/Storage نمی‌توان آنها را توصیه قطعی دانست.

پیش از انتخاب منابع باید این اطلاعات جمع‌آوری شوند:
- کاربران فعال روزانه و هم‌زمان.
- درخواست و Job در دقیقه.
- نسبت سؤال ساده به تحقیق چندمرحله‌ای.
- میانگین/صدک مدت Fetch و Job.
- تعداد صفحات و حجم داده در هر Job.
- RPO/RTO، Backup و Restore.
- سقف CPU/RAM، Disk، Network/Egress و امکان افزایش Replica روی سرور/ارائه‌دهنده واقعی.
- امکان و شرایط اجرای Containerهای Browser و محدودیت‌های امنیتی آنها.

برای MVP با LLM/Embedding API خارجی، GPU الزام اولیه نیست. GPU فقط با تصمیم Self-host یا benchmark هزینه/تأخیر قابل توجیه می‌شود.

## ۳۹. تست و معیار پذیرش

فهرست تست گزارش سوم حفظ می‌شود، اما اعداد خام آن تا زمان ساخت Dataset و Baseline، معیار قطعی نیستند.

حداقل Test Suite:
- Unit و Integration برای Query normalization، Parser، Extractor، URL policy و Citation.
- E2E از درخواست Android تا پاسخ و منابع.
- Persian retrieval benchmark.
- Product/Listing exact-match benchmark برای سایت‌های هدف.
- Citation precision/recall و claim support.
- Security tests برای SSRF، Redirect، DNS Rebinding، Prompt Injection و فایل مخرب.
- Tenant isolation و authorization tests.
- Worker crash، lease expiry، fencing، retry و idempotency.
- Provider timeout، 429، 5xx و fallback.
- Load test و اندازه‌گیری p50/p95 و هزینه هر Job.

معیار «بدون هیچ SSRF یا Prompt Injection شناخته‌شده» به‌تنهایی معیار قابل اثبات کامل نیست؛ باید threat model، test cases، severity و فرآیند رفع آسیب‌پذیری تعریف شود.

## ۴۰. ثبت تصمیمات باز

| تصمیم | وضعیت فعلی | شرط بستن تصمیم |
|---|---|---|
| Search Provider اصلی | باز؛ هیچ گزینه‌ای انتخاب قطعی نشده | Benchmark واقعی فارسی/ایرانی، قیمت و شرایط رسمی |
| Search Fallback | باز؛ هیچ گزینه‌ای انتخاب قطعی نشده | تست پوشش، هزینه و failover |
| LLM اصلی و نسخه مدل | باز | کیفیت فارسی، Tool Calling، هزینه و latency |
| Model Routing | پیشنهاد چندلایه | benchmark وظیفه‌محور |
| Browser | Playwright نامزد | تست سایت‌ها، Sandbox و محدودیت میزبان |
| Parser | Trafilatura + parser ساختاریافته نامزد | تست صفحات واقعی |
| Job Engine | reuse زیرساخت موجود Outbox + Redis/Celery | اثبات idempotency، lease، recovery و replay در مسیر Search |
| Vector Store | pgvector نامزد | benchmark؛ Qdrant فقط در صورت نیاز |
| Claim/Evidence schema | مدل مفهومی مشخص | ERD و DDL با روابط چندبه‌چند |
| Citation policy | نیازمند تصمیم | معیار پشتیبانی و نمایش منبع |
| Budget per Job | باز | داده مصرف و سقف محصولی |
| Retention | باز | سیاست محصول، حریم خصوصی و Backup |
| Server capacity | باز | اندازه‌گیری CPU/RAM/Disk/Egress و Load test روی سرور واقعی |
| Data residency | باز | تصمیم محصول/حقوقی/زیرساخت |
| Deep Research در MVP | پیشنهاد فاز بعد | تکمیل MVP پایه و سنجش هزینه |

## ۴۱. مراحل بعدی و معیار پایان مرحله تحقیق

مرحله تحقیق عمومی برای Search & Research کامل‌شده تلقی می‌شود. از این نقطه به بعد کار باید بر اسناد واقعی و آزمایش فنی متمرکز باشد:

1. دریافت/بازبینی سند اصلی معماری هم‌سفر و DDL واقعی PostgreSQL.
2. تهیه Data Dictionary و ERD canonical؛ ثبت و حل تمام `ARCH-CONFLICT`.
3. تعیین مرز `agent_runs`، `research_jobs` و `tool_invocations`.
4. نهایی‌سازی State Machine، Lease، Fencing، Checkpoint و Event/SSE.
5. تهیه OpenAPI کامل و قرارداد ResearchClient.
6. اجرای Benchmark Providerها و صفحات واقعی فارسی.
7. تثبیت Browser/Parser و آزمون امنیتی Read-only/SSRF.
8. انتخاب مدل‌ها و Budget پس از اندازه‌گیری.
9. تهیه Test Plan، Staging، Backup/Restore و Release Criteria.

### ترتیب اجرای جدید بر اساس وضعیت فعلی

**R0 — Audit و طراحی اجرایی بدون تغییر کد**
- ثبت Git HEAD، dirty files، تست‌ها و قراردادهای موجود.
- بررسی Central Agent composition/Tool Registry، Agent Run/Event/SSE، API auth، Outbox/Job/Worker/Scheduler، AI Gateway، migrations/DDL، Android navigation/search entry point و هر کد Search موجود.
- تهیه Gap Matrix با مسیر فایل/کلاس/جدول/endpoint واقعی و وضعیت `reuse / modify / create / blocked`.
- تعیین مدل داده و API بدون افزودن جدول یا endpoint تکراری.
- ثبت ریسک‌ها و تصمیمات باز، همراه با پیش‌فرض اجرایی ایمن؛ فقط مواردی که واقعاً نیازمند secret، تصمیم تجاری یا دسترسی بیرونی‌اند blocked بمانند.

**R1 — Search MVP**
- حالت Search عمومی و Targeted Search؛ Deep Research به‌صورت محدود و feature-flagged یا فاز بعد، بسته به نتیجه R0 و بودجه.
- Provider adapter قابل تعویض، normalized search result، safe fetcher، parser/extractor، dedup/ranking پایه، evidence و citations.
- Research Job durable با reuse Outbox/Worker موجود، idempotency، retry/backoff، cancellation، progress events و recovery.
- API/Tool در Backend و UI بومی Compose؛ Android فقط درخواست، progress، answer، sources و warnings را نمایش می‌دهد.

**R2 — کیفیت، امنیت و Deep Research**
- Benchmark فارسی و دامنه‌های ایرانی، citation verification، product/listing exact-match.
- SSRF/DNS rebinding/redirect/prompt injection hardening و sandboxing.
- چندمرحله‌ای‌سازی query، مقایسه منابع، budget/limits و گزارش جامع؛ فقط پس از قبولی R1.

**Release Gate**
- تست Unit/Integration/E2E/Security، tenant isolation، worker crash recovery، provider failure، load و هزینه.
- هیچ ادعای منبع/قیمت بدون evidence و timestamp؛ اگر منبع محدود شده، جستجو از آن خارج نشود.
- عدم اجرای Browser action یا هر نوع mutation؛ عدم نیاز به Google OAuth عمومی برای Search MVP.
- اجرای migration و deploy فقط با backup/restore و تأیید کاربر؛ OpenCode حق تغییر سرور یا انتشار خودکار ندارد.

**خروجی پایان این مرحله:** سند مشخصات فنی اجرایی Search & Research، ERD و DDL سازگار با هم‌سفر، OpenAPI، State Machine، Threat Model، Benchmark و برنامه پیاده‌سازی مرحله‌ای.

---


---

## پیوست A — واژه‌نامه
| اصطلاح | توضیح |
|---|---|
| Central Agent | هسته واحد تصمیم‌گیرنده و هماهنگ‌کننده |
| Tool Registry | فهرست ابزارهای مجاز با Schema و Policy |
| Tool Invocation | درخواست اجرای یک ابزار |
| Research Orchestrator | هماهنگ‌کننده مراحل تحقیق |
| Search Provider | سرویس جستجوی وب |
| Fetcher | دریافت صفحه از URL |
| Parser | تبدیل محتوای خام به ساختار قابل پردازش |
| Reranker | رتبه‌بندی دوباره نتایج |
| Claim | ادعای factual |
| Evidence | شاهد مشخص برای Claim |
| Citation | ارجاع به منبع و شاهد |
| Research Job | اجرای پایدار درخواست تحقیق |
| Lease | مالکیت موقت Worker |
| Fencing Token | شماره نسل برای جلوگیری از نوشتن Worker قدیمی |
| Checkpoint | وضعیت پایدار مراحل انجام‌شده/باقی‌مانده |
| Idempotency | اثر واحد در برابر درخواست تکراری |
| RLS | Row Level Security |
| SSE | انتقال رخداد زنده از سرور به کلاینت |
| Tenant Isolation | جداسازی داده کاربران/سازمان‌ها |

## پیوست B — منابع پایه
### اسناد داخلی
- `Hamsafar_Technical_Architecture_v3_1_FA.md` — مرجع بالادستی معماری و قراردادهای جاری.
- سه گزارش تحقیقاتی Perplexity درباره Answer Engine، طراحی Search & Research Engine و تکمیل تصمیمات فنی/زیرساختی.
- این سند مکمل محصول/Search است و در موضوعات canonical جایگزین سند معماری، DDL، OpenAPI و Decision Register جاری نمی‌شود.

### منابع عمومی معرفی‌شده در گزارش‌های تحقیقاتی
- Perplexity — How does Perplexity work: https://www.perplexity.ai/help-center/en/articles/10352895-how-does-perplexity-work
- Perplexity — Pro Search: https://www.perplexity.ai/help-center/en/articles/10352903-what-is-pro-search
- Perplexity — Deep Research: https://www.perplexity.ai/hub/products/deep-research
- Perplexity Search API: https://docs.perplexity.ai/docs/search/quickstart
- Perplexity Agent API Models: https://docs.perplexity.ai/docs/agent-api/models
- Perplexity Photon: https://www.perplexity.ai/hub/blog/photon
- Perplexity — AI-First Search API: https://www.perplexity.ai/hub/blog/architecting-and-evaluating-an-ai-first-search-api
- Perplexity — Search as Code: https://www.perplexity.ai/hub/blog/rethinking-search-as-code-generation
- Tavily API Credits: https://docs.tavily.com/documentation/api-credits
- Brave Search API: https://brave.com/search/api/
- Exa Pricing: https://exa.ai/pricing/
- Microsoft Bing Search APIs lifecycle: https://learn.microsoft.com/en-us/previous-versions/bing/search-apis/
- MIRACL paper: https://arxiv.org/html/2210.09984v1

> پیوندها برای مراجعه‌اند؛ قیمت، availability، endpoint، مجوز و lifecycle سرویس‌ها باید هنگام تصمیم اجرایی از منبع رسمی به‌روز تأیید شوند.


## پیوست C — تاریخچه نسخه
| نسخه | تاریخ | تغییر |
|---|---|---|
| 1.1 | ۱۲ دسامبر ۲۰۲۶ | تلفیق سه گزارش تحقیقاتی و طراحی اولیه Search & Research |
| 1.2 | ۲۵ دسامبر ۲۰۲۶ | هم‌ترازی با معماری v3.1، وضعیت مخزن db24185، زیرساخت Outbox/Redis/Celery، میزبانی Ubuntu، سیاست Elastic Storage و نقشه اجرای R0 تا Release Gate |
