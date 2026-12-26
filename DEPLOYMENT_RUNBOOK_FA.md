# راهنمای استقرار هم‌سفر — احراز هویت OTP و Faraz SMS

> **هشدار مهم:** قبل از هر مرحله، از پایگاه داده Production **نسخه پشتیبان** بگیرید.
> Migration ها را پیش از تهیه بکاپ اجرا نکنید.

---

## ۱. پیش‌نیازها: بکاپ از پایگاه داده

```bash
# روی سرور Production
pg_dump $DATABASE_URL > /backup/hamsafar_$(date +%Y%m%d_%H%M%S).sql
# تأیید کنید که فایل بکاپ کامل و خواندنی است
ls -lh /backup/hamsafar_*.sql
```

---

## ۲. بررسی وضعیت Git

```bash
git branch --show-current        # باید: feature/arvan-ai-integration یا main (بعد از merge)
git log --oneline -5              # تأیید کامیت مورد نظر
git status --short                # باید تمیز باشد
```

---

## ۳. دریافت تغییرات از GitHub

```bash
git fetch origin
git checkout feature/arvan-ai-integration   # یا main اگر merge شده
git pull origin feature/arvan-ai-integration
```

---

## ۴. نصب وابستگی‌های Python

```bash
cd backend
source .venv/bin/activate   # یا python3 -m venv .venv && source .venv/bin/activate
pip install -r requirements.txt
```

---

## ۵. تنظیم متغیرهای محیطی روی سرور

فایل `/etc/hamsafar/env` یا در systemd unit:

```ini
# احراز هویت
HAMSAFAR_AUTH_SIGNING_KEY=<base64 of 32 bytes - generate with: python3 -c "import secrets,base64; print(base64.b64encode(secrets.token_bytes(32)).decode())">
HAMSAFAR_OTP_HMAC_SECRET=<base64 of 32 bytes - مستقل از کلید بالا>

# OTP
OTP_TTL_SECONDS=120
OTP_MAX_ATTEMPTS=5
OTP_RESEND_COOLDOWN_SECONDS=60

# Faraz SMS
SMS_PROVIDER=faraz
FARAZ_API_KEY=<کلید API پنل فراز>
FARAZ_ORIGINATOR=<شماره خط ارسال>
FARAZ_PATTERN_CODE=<UID الگوی OTP در پنل فراز>
FARAZ_BASE_URL=https://api.iranpayamak.com
FARAZ_TIMEOUT_SECONDS=15

# محیط
HAMSAFAR_ENV=production
HAMSAFAR_DEV_AUTH_ENABLED=false
SMS_PROVIDER=faraz
```

> **نکته امنیتی:** `HAMSAFAR_OTP_HMAC_SECRET` باید کاملاً مستقل از `HAMSAFAR_AUTH_SIGNING_KEY` باشد.

---

## ۶. اجرای Migration پایگاه داده

```bash
cd backend
alembic upgrade 0012_otp_challenges
# تأیید:
alembic current   # باید 0012_otp_challenges نشان دهد
```

> **هشدار:** Migration فقط بعد از تأیید بکاپ اجرا شود.

---

## ۷. ریستارت سرویس‌ها

```bash
sudo systemctl restart hamsafar-api
sudo systemctl status hamsafar-api  # تأیید active (running)
```

---

## ۸. بررسی سلامت API

```bash
curl -s https://hamsafar.aigrant.ir/health/live | python3 -m json.tool
curl -s https://hamsafar.aigrant.ir/health/ready | python3 -m json.tool
```

---

## ۹. تست endpoint احراز هویت OTP

```bash
# درخواست OTP
curl -X POST https://hamsafar.aigrant.ir/api/v1/auth/otp/request \
  -H "Content-Type: application/json" \
  -d '{"phone_number":"<شماره تست>","installation_id":"<UUID>","platform":"android"}'

# تأیید: باید correlation_id در پاسخ باشد
```

---

## ۱۰. تأیید دریافت پیامک Faraz

پس از درخواست OTP موفق:
- بررسی دریافت پیامک روی دستگاه تست
- تأیید قالب و اعداد انگلیسی

---

## ۱۱. تست ورود Android

۱. نصب APK جدید روی دستگاه
۲. ورود با شماره موبایل تست
۳. دریافت و وارد کردن کد OTP
۴. تأیید رفتن به صفحه اصلی
۵. ارسال یک پیام تست در Chat
۶. تأیید پاسخ از Arvan AI

---

## ۱۲. روش Rollback

در صورت بروز مشکل:

```bash
# برگشت Migration
alembic downgrade -1

# برگشت کد
git checkout <کامیت قبلی>

# ریستارت سرویس
sudo systemctl restart hamsafar-api
```

---

## چک‌لیست تنظیمات سرور (کامل)

| متغیر | الزامی | توضیح |
|-------|--------|-------|
| `HAMSAFAR_AUTH_SIGNING_KEY` | ✅ | base64 از ۳۲ بایت تصادفی |
| `HAMSAFAR_OTP_HMAC_SECRET` | ✅ | base64 از ۳۲ بایت تصادفی (مستقل) |
| `OTP_TTL_SECONDS` | — | پیش‌فرض: ۱۲۰ |
| `OTP_MAX_ATTEMPTS` | — | پیش‌فرض: ۵ |
| `OTP_RESEND_COOLDOWN_SECONDS` | — | پیش‌فرض: ۶۰ |
| `SMS_PROVIDER` | ✅ | مقدار: `faraz` |
| `FARAZ_API_KEY` | ✅ | کلید API پنل فراز (محرمانه) |
| `FARAZ_ORIGINATOR` | ✅ | شماره خط ارسال |
| `FARAZ_PATTERN_CODE` | ✅ | UID الگوی OTP |
| `FARAZ_BASE_URL` | — | پیش‌فرض: `https://api.iranpayamak.com` |
| `HAMSAFAR_ENV` | ✅ | مقدار: `production` |
| `HAMSAFAR_DEV_AUTH_ENABLED` | ✅ | مقدار: `false` |
| `DATABASE_URL` | ✅ | URL اتصال PostgreSQL |
