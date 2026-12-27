# راهنمای استقرار هم‌سفر — احراز هویت OTP، Faraz SMS و آمادگی Production

> **وضعیت فعلی:** PR #1 (`feature/arvan-ai-integration`) در `main` ادغام شده است؛ مبنای استقرار همان `main` تأییدشده است.
> این سند «روش آینده استقرار» است: **هیچ دستوری از آن در این مرحله اجرا نشده است.**

## جدول تفکیک دستورها (الزامی)

| نوع دستور | محل اجرا | نیاز به تأیید صریح شما |
|---|---|---|
| بررسی git / بکاپ‌گیری | سرور Production | خیر (فقط خواندنی، به‌جز فایل بکاپ) |
| ویرایش `/etc/hamsafar/hamsafar.env` | سرور Production | ✅ بله |
| `alembic upgrade` (تغییر داده/اسکیما) | سرور Production | ✅ بله |
| `systemctl restart` | سرور Production | ✅ بله |
| تست OTP/Chat روی Production | سرور + دستگاه تست | ✅ بله (پیامک واقعی ارسال می‌شود) |
| Rollback | سرور Production | ✅ بله |

---

## ۱. بررسی‌های پیش از استقرار (سرور، فقط خواندنی)

```bash
# نام سرویس‌های واقعی را ثبت کنید (خروجی را در گزارش استقرار نگه دارید):
systemctl list-units --type=service | grep -i hamsafar
# فایل تنظیمات واقعی:
ls -l /etc/hamsafar/hamsafar.env
```

تایید کنید: سرویس API و سرویس worker/scheduler (در صورت وجود) شناخته شده‌اند و `REDIS_URL` در فایل تنظیمات موجود است (برای OTP rate limiting الزامی است).

## ۲. تهیه نسخه پشتیبان تأییدشده (الزامی، قبل از هر تغییر)

```bash
sudo -u postgres pg_dump hamsafar > /backup/hamsafar_$(date +%Y%m%d_%H%M%S).sql
ls -lh /backup/hamsafar_*.sql        # حجم منطقی و غیرصفر
tail -n 2 /backup/hamsafar_$(date +%Y%m%d_%H%M%S).sql  # پایان فایل باید کامل باشد
```

> بکاپ خودکار وجود ندارد. تا زمان تأیید فایل بکاپ، به مرحله بعد نروید.

## ۳. تأیید شاخه و کامیت تأییدشده

```bash
cd /srv/hamsafar          # مسیر واقعی پروژه روی سرور
git fetch origin
git checkout main
git log --oneline -3       # کامیت merge تأییدشده main را ثبت کنید
git status --short         # باید تمیز باشد
git pull origin main
```

> هرگز شاخه feature روی ProductionPull/checkout نمی‌شود؛ مبنای استقرار فقط `main` است.

## ۴. نصب ایمن وابستگی‌ها

```bash
cd /srv/hamsafar/backend
source .venv/bin/activate
pip install -e ".[dev]"
```

## ۵. تنظیم متغیرهای محیطی — فایل `/etc/hamsafar/hamsafar.env`

مسیر دقیق: `/etc/hamsafar/hamsafar.env`

> مقادیر موجود (DATABASE_URL، `AI_BASE_URL/AI_MODEL/AI_API_KEY` و ...) را **تغییر ندهید**؛ فقط بلوک‌های زیر را اضافه کنید. هیچ مقدار سری را در گزارش/چت کپی نکنید.

```ini
# --- OTP / احراز هویت شماره (جدید) ---
HAMSAFAR_OTP_HMAC_SECRET=<base64 از ۳۲ بایت؛ تولید: python3 -c "import secrets,base64;print(base64.b64encode(secrets.token_bytes(32)).decode())">
# این مقدار باید بین restartها ثابت بماند؛ در صورت تغییر، همه OTPها و اثرانگشت‌های شماره نامعتبر می‌شوند.
OTP_TTL_SECONDS=120
OTP_MAX_ATTEMPTS=5
OTP_RESEND_COOLDOWN_SECONDS=60

# --- OTP rate limiting (جدید؛ Redis-backed و fail-closed) ---
REDIS_URL=<مقدار موجود سرور را حفظ کنید — الزامی>
OTP_RATE_LIMIT_PHONE_MAX=5
OTP_RATE_LIMIT_PHONE_WINDOW_SECONDS=600
OTP_RATE_LIMIT_IP_MAX=30
OTP_RATE_LIMIT_IP_WINDOW_SECONDS=600
OTP_RATE_LIMIT_INSTALL_MAX=10
OTP_RATE_LIMIT_INSTALL_WINDOW_SECONDS=600
OTP_RATE_LIMIT_VERIFY_IP_MAX=60
OTP_RATE_LIMIT_VERIFY_IP_WINDOW_SECONDS=600

# --- Faraz SMS (جدید) ---
SMS_PROVIDER=faraz
FARAZ_API_KEY=<کلید API پنل ایران‌پیامک>
FARAZ_ORIGINATOR=<شماره خط ارسال>
FARAZ_PATTERN_CODE=<UID الگوی OTP>
FARAZ_BASE_URL=https://api.iranpayamak.com
FARAZ_TIMEOUT_SECONDS=15

# --- محیط (تأیید موجود بودن؛ تغییر ندهید مگر ناقص باشد) ---
HAMSAFAR_ENV=production
HAMSAFAR_DEV_AUTH_ENABLED=false
```

## ۶. تأیید پیکربندی قبل از Migration (بدون چاپ سری‌ها)

```bash
cd /srv/hamsafar/backend
source .venv/bin/activate
export $(grep -v '^#' /etc/hamsafar/hamsafar.env | xargs)
python - <<'PY'
from app.core.config import Settings
s = Settings()
s.validate_for_startup()
print("Config OK")
print("sms_provider =", s.sms_provider)
print("otp_hmac_ephemeral =", s.otp_hmac_secret_ephemeral)   # باید False باشد
print("otp_rate_limits(phone/ip/install/verify) =",
      s.otp_rate_limit_phone_max, s.otp_rate_limit_ip_max,
      s.otp_rate_limit_install_max, s.otp_rate_limit_verify_ip_max)
print("redis_configured =", s.redis_configured)              # باید True باشد
print("dev_auth_enabled =", s.dev_auth_enabled)              # باید False باشد
PY
```

هر مقداری که با انتظار نخواند، قبل از ادامه اصلاح کنید (startup در production به هر حال fail-closed است).

## ۷. بررسی Alembic و اجرای Migration (نیازمند تأیید شما)

```bash
cd /srv/hamsafar/backend
source .venv/bin/activate
export $(grep -v '^#' /etc/hamsafar/hamsafar.env | xargs)
alembic heads        # باید فقط 0013_otp_challenges باشد (تک‌head)
alembic current      # وضعیت فعلی پایگاه قبل از تغییر
alembic upgrade 0013_otp_challenges
alembic current      # باید 0013_otp_challenges گزارش کند
```

> ادغام آتی شاخه Search: در صورت حضور هم‌زمان `0012_research_engine` و `0013_otp_challenges`، ابتدا یک migration merge بسازید و کامیت کنید:
> `alembic merge -m "merge_search_and_otp" 0012_research_engine 0013_otp_challenges` سپس `alembic upgrade head`.

## ۸. ریستارت سرویس‌ها (نیازمند تأیید شما؛ فقط پس از موفقیت Migration)

```bash
sudo systemctl restart hamsafar-api            # نام واقعی را از گام ۱ جایگزین کنید
sudo systemctl status  hamsafar-api --no-pager
# در صورت وجود سرویس worker/scheduler (نام واقعی را جایگزین کنید):
sudo systemctl restart hamsafar-worker 2>/dev/null || true
sudo systemctl status  hamsafar-worker --no-pager 2>/dev/null || true
```

## ۹. بررسی سلامت API

```bash
curl -s https://hamsafar.aigrant.ir/health/live  | python3 -m json.tool
curl -s https://hamsafar.aigrant.ir/health/ready | python3 -m json.tool
```

## ۱۰. بررسی امن لاگ‌ها (بدون افشای سری)

```bash
sudo journalctl -u hamsafar-api -n 100 --no-pager | grep -E "otp_|faraz_|sms_provider|redis" | head -30
```

انتظار: خطوطی مانند `otp_rate_limiter=redis` و `sms_provider=faraz configured`.
ممنوع: هیچ OTP، شماره کامل، توکن یا API key نباید در خروجی ظاهر شود؛ اگر ظاهر شد، گزارش را همان‌جا پاک کنید و موضوع را ثبت کنید.

## ۱۱. تست endpoint احراز هویت OTP (نیازمند تأیید؛ پیامک واقعی)

```bash
curl -s -X POST https://hamsafar.aigrant.ir/api/v1/auth/otp/request \
  -H "Content-Type: application/json" \
  -d '{"phone_number":"09XXXXXXXXX","installation_id":"00000000-0000-0000-0000-000000000001","platform":"test"}'
```

انتظار: HTTP 200 با `correlation_id` و بدون هیچ OTP در پاسخ. سپس تست مرزی: درخواست فوری دوم باید `429` (OTP_TOO_SOON یا RATE_LIMITED) برگرداند.

## ۱۲. تأیید تحویل واقعی پیامک Faraz (دستگاه تحت کنترل شما)

دریافت پیامک، قالب اعداد انگلیسی و تأخیر را روی شماره تست بررسی کنید.

## ۱۳. تست Android (پذیرش کاربر)

۱. نصب APK تأییدشده؛ اجرای اپ باید صفحه ورود شماره موبایل را نشان دهد.
۲. درخواست کد، ورود کد، ورود موفق به صفحه اصلی.
۳. بستن و بازکردن اپ: نشست باید بدون ورود مجدد بازیابی شود (session restoration).
۴. ارسال یک پیام در Chat و تأیید پاسخ Arvan (pipeline احراز هویت‌شده).
۵. خروج (logout) و تأیید بازگشت به صفحه ورود.

## ۱۴. روش Rollback (نیازمند تأیید؛ با احتیاط داده)

```bash
# ۱) بازگشت کد به کامیت قبلی main
cd /srv/hamsafar && git checkout <کامیت_قبلی>
# ۲) ریستارت API (سرویس با اسکیمای موجود سازگار است؛ otp_challenges روی می‌ماند)
sudo systemctl restart hamsafar-api
```

> حذف جدول `otp_challenges` تنها در صورت تصمیم صریح درباره داده‌های آن:
> `alembic downgrade -1` جدول را DROP می‌کند؛ ابتدا محتوا را بررسی و سپس اقدام کنید. بازگردانی کامل داده از فایل بکاپ گام ۲ انجام می‌شود، نه از طریق downgrade.

## ۱۵. تأیید پس از استقرار (Post-deployment)

- تکرار فراخوانی‌های سلامت (گام ۹) پس از چند دقیقه.
- یک چرخه کامل request→verify OTP موفق روی شماره تست.
- تأیید بازیابی نشست Android و یک پاسخ موفق Chat.
- ثبت SHA مستقرشده، تاریخ بکاپ استفاده‌شده و نتایج هر گام در گزارش استقرار.

---

## چک‌لیست متغیرهای سرور

| متغیر | الزامی | توضیح |
|-------|--------|-------|
| `HAMSAFAR_OTP_HMAC_SECRET` | ✅ بله | base64 از ۳۲ بایت؛ ثابت بین restartها |
| `OTP_TTL_SECONDS` | — | پیش‌فرض ۱۲۰ |
| `OTP_MAX_ATTEMPTS` | — | پیش‌فرض ۵ |
| `OTP_RESEND_COOLDOWN_SECONDS` | — | پیش‌فرض ۶۰ |
| `REDIS_URL` | ✅ بله (به‌دلیل rate limiting fail-closed) | مقدار موجود سرور را حفظ کنید |
| `OTP_RATE_LIMIT_PHONE_MAX` / `_WINDOW_SECONDS` | — | ۵ / ۶۰۰ |
| `OTP_RATE_LIMIT_IP_MAX` / `_WINDOW_SECONDS` | — | ۳۰ / ۶۰۰ |
| `OTP_RATE_LIMIT_INSTALL_MAX` / `_WINDOW_SECONDS` | — | ۱۰ / ۶۰۰ |
| `OTP_RATE_LIMIT_VERIFY_IP_MAX` / `_WINDOW_SECONDS` | — | ۶۰ / ۶۰۰ |
| `SMS_PROVIDER` | ✅ بله | `faraz` (fake در production ممنوع/رد می‌شود) |
| `FARAZ_API_KEY` | ✅ بله | پنل ایران‌پیامک |
| `FARAZ_ORIGINATOR` | ✅ بله | شماره خط ارسال |
| `FARAZ_PATTERN_CODE` | ✅ بله | UID الگو |
| `FARAZ_BASE_URL` | — | `https://api.iranpayamak.com` |
| `FARAZ_TIMEOUT_SECONDS` | — | ۱۵ |
| `HAMSAFAR_ENV` | ✅ بله | `production` |
| `HAMSAFAR_DEV_AUTH_ENABLED` | ✅ بله | `false` |
| `AI_BASE_URL` / `AI_MODEL` / `AI_API_KEY` | موجود | تنظیمات Arvan فعلی را دست نزنید |
