# DECISION REGISTER - Phase Zero

## LOCKED Decisions (Fixed/Explicit)

| # | Decision | Category | Source/Reference |
|---|---|---|---|
| L-01 | شروع پروژه از صفر؛ کد، ZIP و Git history قدیمی مبنا نیستند و نباید بررسی یا بازیابی شوند. | LOCKED | 전반 ۰، ۱۹، ۵۲ |
| L-02 | هسته هوش مصنوعی: یک Central Agent در Backend؛ Planner و Scanner عامل مستقل ندارند. | LOCKED | 전반 ۰، ۱۹، ۵۲ |
| L-03 | مرز اجرا: Backend تصمیم و درخواست ابزار را صادر می‌کند؛ Android ابزار lokale را با مجوز و کنترل سیستم‌عامل اجرا می‌کند. | LOCKED | 전반 ۰، ۱۹، ۵۲ |
| L-04 | ساخت Task از پیام: ابتدا Proposal؛ Task نهایی فقط پس از تأیید کاربر ساخته شده (`approve`). | LOCKED | 전반 ۰، ۱۹، ۵۲ |
| L-05 | زمان Reminder: AI زمان را پیشنهاد می‌دهد و کاربر می‌تواند بپذیرد یا تغییر دهد (`hybrid`). | LOCKED | 전반 ۰، ۱۹، ۵۲ |
| L-06 | عملیات حساس: مجوز دائمی محدود برای ابزارهای منتخب + تأیید موردی برای سایر عملیات (`hybrid`). | LOCKED | 전반 ۰، ۱۹، ۵۲ |
| L-07 | قطع اینترنت: عملیات قابل صف‌بندی ذخیره و پس از اتصال مجدد ادامه داده شده (`queue`). | LOCKED | 전반 ۰، ۱۹، ۵۲ |
| L-08 | Planner آفلاین: مشاهده و مدیریت محلی Task و Reminder آفلاین فعال؛ AI و Sync نیازمند اینترنت‌اند. | LOCKED | 전반 ۰، ۱۹، ۵۲ |
| L-09 | حافظه: حافظه ترکیبی explicit و inferred با منبع، confidence و وضعیت تأیید و امکان مدیریت توسط کاربر. | LOCKED | 전반 ۰، ۱۹، ۵۲ |
| L-10 | فضای هر کاربر: ذخیره‌سازی کشسان (elastic storage) و سهمیه منطقی اختیاری؛ `quota_bytes` قابل NULL است (NULL یعنی سهمیه ثابت اختصاص نیافته)، و مصرف فیزیکی فقط با آپلود واقعی رشد می‌کند. هیچ سهمیه ثابت 5 GiB به‌صورت پیش‌فرض تخصیص نمی‌یابد. | LOCKED | 전반 ۰، ۱۹، ۵۲ |
| L-11 | پیام مرتبط با رویداد: پیام منبع تا تاریخ رویداد نگهداری می‌شود. política cleavage subsequently (after event date) was preliminary designation before Section 32 finalization; see L-14 for locked decision. | LOCKED | 전반 ۰، ۱۹، ۵۲ Section 32 finalization |
| L-12 | حداقل Android: API 28 / Android 9 به بالا. | LOCKED | 전반 ۰، ۱۹، ۵۲ |
| L-13 | OTP: در فاز پایانی؛ مدل هویت و نشست از ابتدا آماده باشد. | LOCKED | 전반 ۰، ۱۹، ۵۲ |
| L-14 | حذف پیام پس از تاریخ رویداد: حذف پس از موعد پایدار؛ Task و Reminder مستقل می‌مانند. | LOCKED | بخش ۳۲ |
| L-15 | تعارض ترکیبی Sync: merge خودکار موارد ساده؛ انتخاب کاربر برای موارد مبهم. | LOCKED | بخش ۳۲ |
| L-16 | تأیید Reminder همراه Task: Reminderهای Proposal همراه Task و در همان تراکنش تأیید می‌شوند. | LOCKED | بخش ۳۲ |
| L-17 | فعال‌سازی خودکار حافظه استنباطی کم-risk: ترجیحات کم-risk خودکار، با برچسب استنباطی، منبع، confidence و امکان اصلاح/رد. | LOCKED | بخش ۳۲ |

**Unique Decision Count: 17** (L-01 through L-17)

## PROVISIONAL Decisions (Design Suggestions Needing Finalization)

| # | Decision | Category | Source/Reference |
|---|---|---|---|
| P-01 | Android: جهت‌گیری فعلی؛ جزئیات داخلی باز. | PROVISIONE | بخش ۵ فناوری‌ها |
| P-02 | ORM / Migration: SQLAlchemy 2.x + Alembic (پیشنهادی). | PROVISIONE | بخش ۵ فناوری‌ها |
| P-03 | Background Jobs: Redis + Celery (مشروط به تست persistence و recovery). | PROVISIONE | بخش ۵ فناوری‌ها |
| P-04 | Object Storage: MinIO / S3-compatible (نامorado فعلی). | PROVISIONE | بخش ۵ فناوری‌ها |
| P-05 | API Transport: HTTPS + SSE (انتخاب فعلی). | PROVISIONE | بخش ۵ فناوری‌ها |
| P-06 | Local Android DB: Room (انتخاب فعلی؛ قواعد sync باز). | PROVISIONE | بخش ۵ tecnologia |

## BLOCKED Decisions (Need External Input/Product Decision)

| # | Decision | Category | Cause | Effect if Unresolved |
|---|---|---|---|---|
| B-01 | PostgreSQL DBaaS: Planck، endpoint، TLS، connection limit و PITR بررسی شود. | BLOCKED | Planck actual plan confirmation needed | DB architecture indeterminate |
| B-02 | Redis: persistence، backup، restore، eviction و شبکه در Planck واقعی_test شود. | BLOCKED | Redis actual plan testing needed | Job reliability indeterminate |
| B-03 | MinIO/Object Storage: volume، backup، restore، TLS، quota integration و lifecycle_test شود. | BLOCKED | Object storage actual config needed | Storage architecture indeterminate |
| B-04 | Arvan Cloud AIaaS: model slug واقعی، tool calling، limits و error details تأیید شود. | BLOCKED | Provider actual info needed | AI integration indeterminate |
| B-05 | Darkube: limits CPU/RAM/disk/network، health checks، worker command و secrets_confirm شود. | BLOCKED | Darkube panel/test needed | Deployment architecture indeterminate |
| B-06 | Google OAuth: project، consent screen، scopes و redirect URI هنگام integration تنظیم شوند. | BLOCKED | OAuth setup needed | Auth integration indeterminate |
| B-07 | SMS: provider، قیمت، محدودیت ارسال و الگوی ضد سوءاستفاده انتخاب شود. | BLOCKED | SMS provider selection needed | Messaging capability indeterminate |
| B-08 | Android identity: package/application ID و نسخه‌های هدف دقیق‌تر تعیین شوند. | BLOCKED | AGP/Gradle/Compose versions needed | Android build indeterminate |
| B-09 | RPO/RTO: هدف بازیابی و retention backup برای Production مشخص شود. | BLOCKED | Recovery goals needed | Production readiness indeterminate |
| B-10 | Permanent grants: فهرست ابزارهای مجاز، scope و سقف زمان باید مشخص شود. | BLOCKED | Tool grant definition needed | Tool execution policy indeterminate |
| B-11 | Recurrence: مدل recurrence و timezone rules باید طراحی شود. | BLOCKED | Design needed | Scheduling capability indeterminate |
| B-12 | سیاست نهایی access/refresh token، rotation، expiry، JWT/opaque و rate limit پس از threat modeling؛ تا آن زمان مقادیر نباید به‌عنوان تصمیم قطعی محصول ثبت شوند. | BLOCKED | Threat modeling needed | Security policy indeterminate |

## Confirmed per Section 32 (Reclassification from Provisional to LOCKED)

| # | Decision | Original Category | Section | Resolution Note |
|---|---|---|---|---|
| L-14 | حذف پیام پس از تاریخ رویداد: حذف پس از موعد پایدار؛ Task و Reminder مستقل می‌مانند. | Provisional | ۳۲ | Finalized per Section 32 table; "source messages permanently deleted after event date; Task/Reminder remain independent" |
| L-15 | تعارض ترکیبی Sync: merge خودکار موارد ساده؛ انتخاب کاربر برای موارد مبهم. | Provisional | ۳۲ | Finalized per Section 32; simple conflicts auto-merged, ambiguous presented to user |
| L-16 | تأیید Reminder همراه Task: Reminderهای Proposal همراه Task و در همان تراکنش تأیید می‌شوند. | Provisional | ۳۲ | Finalized per Section 32; Reminder and Task created in same transaction |
| L-17 | فعال‌سازی خودکار حافظه استنباطی کم-risk: ترجیحات کم-risk خودکار، با برچسب استنباطی، منبع، confidence و امکان اصلاح/رد. | Provisional | ۳۲ | Finalized per Section 32; low-risk inferred preferences with provenance, confidence, edit capability |

**Note on L-11**: L-11 ("پیام مرتبط با رویداد: پیام منبع تا تاریخ رویداد نگهداری شود؛ سیاست پس از آن vacío باز است") was the original preliminary designation from overall sections 0, 19, 52. Per Section 32 finalization, this was resolved as L-14: source messages are permanently deleted after the event date, with Task and Reminder remaining independent. No actual contradiction - L-11 described the preliminary state before Section 32 resolution; L-14 is the finalized locked decision.

## Summary Statistics

| Category | Count | Notes |
|---|---|---|
| LOCKED decisions | 17 | L-01 through L-17; each canonical ID used exactly once |
| PROVISIONAL decisions | 6 | P-01 through P-06; need finalization |
| BLOCKED decisions | 12 | B-01 through B-12; require external input |
| **Total unique decisions** | **35** | Including reclassified L-14 to L-17 from provisional |
| Duplicate decisions removed | 4 | L-18 through L-21 removed (exact duplicates of L-14 through L-17) |
| Decisions with single canonical ID | 17 | L-01 through L-17; no duplicates |

## Reference Coordination

All decision IDs in this register use canonical numbering L-01 through L-17. References in other files (CONTRACT_TRACEABILITY.md, CONFLICTS_AND_BLOCKERS.md, IMPLEMENTATION_PLAN.md) use these canonical IDs. No decision ID reused in non-canonical contexts.