# راهنمای استقرار هم‌سفر — احراز هویت OTP و Faraz SMS

> **هشدار:** این راهنما تنها پس از merge شدن شاخه `feature/arvan-ai-integration` به `main` و تأیید pull request اجرا می‌شود.
> **تا پیش از merge به main، هیچ قدمی از این راهنما روی سرور Production اجرا نشود.**

---

## ۰. پیش‌نیاز: تهیه نسخه پشتیبان (الزامی)

```bash
# روی سرور Production — قبل از هر تغییر دیگری
sudo -u postgres pg_dump hamsafar > /backup/hamsafar_$(date +%Y%m%d_%H%M%S).sql
# تأیید کنید که فایل بکاپ کامل است (حجم آن منطقی است):
ls -lh /backup/hamsafar_*.sql
```

> هیچ migration ای بدون بکاپ تأیید‌شده اجرا نشود. بکاپ خودکار وجود ندارد.

---

## ۱. تأیید Git قبل از استقرار

```bash
git branch --show-current   # باید main باشد (بعد از merge)
git log --oneline -3         # تأیید commit مورد نظر
git status --short           # باید تمیز باشد
```

---

## ۲. دریافت تغییرات از GitHub

```bash
cd /srv/hamsafar   # (یا مسیر واقعی پروژه روی سرور)
git fetch origin
git checkout main
git pull origin main
```

---

## ۳. نصب وابستگی‌های Python

```bash
cd /srv/hamsafar/backend
source .venv/bin/activate
pip install -e ".[dev]"
```

---

## ۴. تنظیم متغیرهای محیطی روی سرور

فایل تنظیمات سرور: **`/etc/hamsafar/hamsafar.env`**

> **این فایل را ویرایش کنید، نه فایل دیگری.**
> مقادیر موجود (DATABASE_URL, AI_API_KEY, AI_BASE_URL, AI_MODEL و ...) را **تغییر ندهید**.
> فقط بخش‌های جدید زیر را **اضافه** کنید:

```ini
# --- OTP / phone authentication (اضافه کنید) ---
HAMSAFAR_OTP_HMAC_SECRET=<base64 از ۳۲ بایت تصادفی>
# برای تولید: python3 -c "import secrets,base64; print(base64.b64encode(secrets.token_bytes(32)).decode())"
# این مقدار باید ثابت بماند — در هر restart تغییر نکند

OTP_TTL_SECONDS=120
OTP_MAX_ATTEMPTS=5
OTP_RESEND_COOLDOWN_SECONDS=60

# --- Faraz SMS (اضافه کنید) ---
SMS_PROVIDER=faraz
FARAZ_API_KEY=<کلید API پنل فراز — از پنل ایران‌پیامک>
FARAZ_ORIGINATOR=<شماره خط ارسال از پنل>
FARAZ_PATTERN_CODE=<UID الگوی OTP>
FARAZ_BASE_URL=https://api.iranpayamak.com
FARAZ_TIMEOUT_SECONDS=15

# --- محیط (تأیید کنید این مقادیر موجود هستند) ---
# HAMSAFAR_ENV=production
# HAMSAFAR_DEV_AUTH_ENABLED=false
```

---

## ۵. تأیید تنظیمات (قبل از Migration)

```bash
cd /srv/hamsafar/backend
source .venv/bin/activate
export $(grep -v '^#' /etc/hamsafar/hamsafar.env | xargs)
python -c "
from app.core.config import Settings
s = Settings()
s.validate_for_startup()
print('Config OK')
print('SMS provider:', s.sms_provider)
print('OTP ephemeral:', s.otp_hmac_secret_ephemeral)
"
```

> اگر `otp_hmac_secret_ephemeral: True` نشان داد، یعنی `HAMSAFAR_OTP_HMAC_SECRET` تنظیم نشده — این اشتباه است و باید اصلاح شود.

---

## ۶. اجرای Migration پایگاه داده

```bash
cd /srv/hamsafar/backend
source .venv/bin/activate
export $(grep -v '^#' /etc/hamsafar/hamsafar.env | xargs)
alembic upgrade 0013_otp_challenges
# تأیید:
alembic current   # باید 0013_otp_challenges نشان دهد
```

> **توجه:** اگر شاخه `feature/search-research-engine` هم قبلاً merge شده باشد، باید ابتدا یک migration merge بین `0012_research_engine` و `0013_otp_challenges` ایجاد شود.
> دستور: `alembic merge -m "merge_search_and_otp" 0012_research_engine 0013_otp_challenges`

---

## ۷. ریستارت سرویس

```bash
# نام سرویس واقعی — قبل از اجرا با 'systemctl list-units --type=service | grep hamsafar' تأیید کنید
sudo systemctl restart hamsafar-api
sudo systemctl status hamsafar-api   # باید 'active (running)' باشد
```

---

## ۸. بررسی سلامت API

```bash
curl -s https://hamsafar.aigrant.ir/health/live  | python3 -m json.tool
curl -s https://hamsafar.aigrant.ir/health/ready | python3 -m json.tool
```

---

## ۹. تست endpoint احراز هویت OTP

```bash
# با یک شماره تست واقعی
curl -X POST https://hamsafar.aigrant.ir/api/v1/auth/otp/request \
  -H "Content-Type: application/json" \
  -d '{"phone_number":"09XXXXXXXXX","installation_id":"00000000-0000-0000-0000-000000000001","platform":"test"}'
# انتظار: پاسخ با correlation_id و بدون OTP در پاسخ
```

---

## ۱۰. تأیید دریافت پیامک Faraz

پس از درخواست موفق، پیامک را روی دستگاه تست بررسی کنید.

---

## ۱۱. تست Android

۱. APK جدید را نصب کنید.
۲. اپ را باز کنید — باید صفحه ورود شماره موبایل نشان دهد.
۳. شماره موبایل تست را وارد کنید.
۴. کد OTP را وارد کنید.
۵. تأیید کنید که وارد صفحه اصلی می‌شوید.
۶. یک پیام در Chat ارسال کنید و پاسخ Arvan را تأیید کنید.

---

## ۱۲. روش Rollback (در صورت مشکل)

```bash
# برگشت Migration
alembic downgrade -1
# توجه: downgrade جدول otp_challenges را DROP می‌کند.
# اگر داده‌ای در این جدول وجود دارد، قبل از downgrade تصمیم بگیرید.

# برگشت کد
git checkout <commit قبلی>

# ریستارت سرویس
sudo systemctl restart hamsafar-api
```

---

## چک‌لیست کامل تنظیمات سرور

| متغیر | الزامی | توضیح |
|-------|--------|-------|
| `HAMSAFAR_OTP_HMAC_SECRET` | ✅ بله | base64 از ۳۲ بایت — باید ثابت بماند |
| `OTP_TTL_SECONDS` | — | پیش‌فرض: ۱۲۰ |
| `OTP_MAX_ATTEMPTS` | — | پیش‌فرض: ۵ |
| `OTP_RESEND_COOLDOWN_SECONDS` | — | پیش‌فرض: ۶۰ |
| `SMS_PROVIDER` | ✅ بله | مقدار: `faraz` |
| `FARAZ_API_KEY` | ✅ بله | از پنل ایران‌پیامک |
| `FARAZ_ORIGINATOR` | ✅ بله | شماره خط |
| `FARAZ_PATTERN_CODE` | ✅ بله | UID الگو |
| `FARAZ_BASE_URL` | — | پیش‌فرض: `https://api.iranpayamak.com` |
| `HAMSAFAR_ENV` | ✅ | مقدار: `production` |
| `HAMSAFAR_DEV_AUTH_ENABLED` | ✅ | مقدار: `false` |
