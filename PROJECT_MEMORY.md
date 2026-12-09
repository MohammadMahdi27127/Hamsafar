# Hamsafar — Consolidated Project Memory

این فایل، نسخه تجمیع‌شده تمام مستندات Markdown موجود در سورس ورودی 0.9.17 است. برای جلوگیری از پراکندگی، در ZIP تحویلی فقط همین فایل Markdown نگهداری می‌شود.


---

## Source document: `AI_APP_AWARE_CONTEXT_0.9.15.md`

# App-aware assistant context — Hamsafar 0.9.15

## Goal

The main AI assistant must understand that it is the shared assistant for the entire Hamsafar application, not only a planning chatbot.

## Static product knowledge supplied to the model

- Home: direct chat with Hamsafar; every entry creates a fresh chat while old chats remain in history.
- Planner and Tasks: Room-backed tasks, encrypted titles, Android reminders. Direct chat text does not automatically become a task.
- Important Messages: selected-chat AI insights are shown here. `TASK_CANDIDATE`, `REMINDER`, `COMMITMENT`, `DECISION` and `FOLLOW_UP` are actionable items. A user confirms a candidate with “ذخیره کار” before it becomes a personal task.
- Plugins: only Bale has an operational connector in this build. The other catalogue entries are placeholders.
- Bale: official isolated WebView, per-chat user permission, visible-DOM sync, encrypted temporary raw-message staging in `bale_messages`, optional Arvan/WorkManager analysis, encrypted compact insights in `bale_insights`, and deletion of raw source rows only after a successful validated analysis commit.
- Google Calendar: connection state is included in the live snapshot. The chat has no direct calendar-write tool in this version.
- Scan: Android storage/RAM/app/permission/folder review, subject to Android permissions. It is not a full antivirus and does not silently uninstall or delete apps.
- Memory: enabled user-entered preferences/facts are provided to the model. Six-month autonomous learning is not complete and must not be claimed.

## Dynamic application snapshot

`ProcessAssistantMessage` adds an `AssistantAppSnapshot` to each request:

- AI provider mode (Arvan DEBUG config or local fallback)
- Bale connection metadata status, carefully distinguishing user acknowledgement from server-side authentication
- Number of selected Bale chats
- Number of non-expired actionable insights from selected chats
- Whether cloud Bale analysis is explicitly enabled
- Number of pending tasks
- Up to 20 real task records only when the user asks about their tasks/planning/reminders
- Whether a Google Calendar access token is currently available in memory

The model must treat this snapshot as the source of truth for live status and counts. A zero count is zero; no sample values may be invented.

## Data access boundaries

- Raw Bale messages are never copied into the main chat prompt.
- For explicit message-related requests, only compact insights from selected chats are loaded.
- If no chat is selected or no insight exists, the assistant must explain that limitation.
- Other messenger catalogue entries do not imply an operational connection.
- The model cannot claim to open screens, create tasks, connect services, alter permissions, delete files or run a device scan from chat unless a corresponding executable tool is added in a later milestone.

## Replacement seams

- Chat provider: `AssistantEngine` and `ChatCompletionGateway`
- Bale message analyzer: `BaleMessageAnalyzer`
- Application context assembly: `ProcessAssistantMessage`

The long-term provider remains undecided (Arvan API, private server or on-device model). Provider-specific behavior must remain behind the existing interfaces.


---

## Source document: `AI_APP_AWARE_CONTEXT_0.9.17.md`

# Hamsafar assistant product and Bale data context — 0.9.17

The assistant is the central coordinator of Hamsafar, not only a planner. It should distinguish conversation, task lookup, Bale review, Important Messages, plugins, calendar, scanner and user-controlled memory.

## Current Bale capabilities

- Bale is the only operational messenger connector in this build.
- The user signs in through the official isolated WebView and grants access per conversation by opening/selecting it.
- A discovered chat title is only a display/search label. The persistent identity is a SHA-256 local ID derived from a stable provider UID or validated same-origin route.
- The WebView reads rendered, non-hidden DOM message wrappers. It does not inspect cookies, Web Storage, hidden application state, private APIs or network traffic.
- Captured messages are encrypted in the temporary Room queue `bale_messages`.
- The model analyzer runs only when `hamsafarAiCloudBaleAnalysisEnabled=true`. It creates compact encrypted `bale_insights`; successful batches delete their raw source messages transactionally.
- Important Messages reads real selected-chat insights. Task candidates remain suggestions until user confirmation.
- A targeted question naming a selected chat triggers a one-chat foreground refresh. With cloud consent enabled, a separate query analyzer reads a bounded temporary Room batch before cleanup. If the raw batch is already gone, the assistant searches compact insights for that selected chat.
- A broad request to check Bale opens the official WebView and visits selected chats sequentially, up to 15 per batch.

## Scheduling truth

- WebView capture: on login acknowledgement / return to the Bale screen, then approximately every 30 minutes only while the Bale WebView screen is resumed in the foreground.
- WorkManager: inexact 30-minute analysis of Room rows already captured. It never hosts a WebView.
- Leaving the Bale screen or closing/backgrounding the app stops live WebView capture. On return to that screen, a foreground refresh is requested.

## Privacy and data lifecycle

- `hamsafarAiCloudBaleAnalysisEnabled=false` is the default. Do not claim cloud analysis is active unless the live config says so.
- When the flag is false, raw chat rows remain local and encrypted, up to the queue cap. No message body is sent to the cloud model.
- When enabled, only selected chats are sent in bounded batches to the configured model provider.
- After successful analysis, compact useful insights remain encrypted and raw text for that batch is deleted atomically. Failed analysis leaves raw rows for retry.
- Telemetry is metadata-only and never includes chat content, titles, sender names, routes, cookies or API keys.

## AI deployment

The long-term choice remains open: Arvan AIaaS for private testing, a private FastAPI proxy for production, or an on-device model later. All model calls remain behind provider-neutral interfaces. Do not package a developer API key in RELEASE.


---

## Source document: `AI_CONNECTION_SETUP.md`

# اتصال آزمایشی هوش مصنوعی هم‌سفر به Arvan AIaaS — نسخه 0.9.17

## وضعیت

- آداپتور HTTP سازگار با OpenAI Chat Completions اضافه شده است.
- `AssistantEngine` در صورت تنظیم صحیح، از Arvan AIaaS استفاده می‌کند؛ در غیر این صورت موتور قوانین محلی فعال می‌ماند.
- خروجی دستیار به ساختار پاسخ + پیشنهادهای تسک تبدیل می‌شود. پیشنهادهای چت همچنان نیازمند تأیید کاربر هستند.
- تحلیل پیام‌های ذخیره‌شده بله از طریق `BaleMessageAnalyzer` و WorkManager اضافه شده است.
- تحلیل ابری پیام‌های بله به‌صورت پیش‌فرض خاموش است و فقط با گزینه مستقل فعال می‌شود.
- کلید واقعی در پروژه یا ZIP قرار داده نشده است.

## آدرس Gateway مورد استفاده در این نسخه

برای تنظیمی که کاربر در اختیار پروژه گذاشته است، Base URL برابر `https://api.arvancloudai.ir/v1` است. کلاینت اندروید مسیر `/chat/completions` را خودکار اضافه می‌کند؛ بنابراین مسیر کامل درخواست `https://api.arvancloudai.ir/v1/chat/completions` خواهد بود. نام مدل در بدنه درخواست با فیلد `model` ارسال می‌شود و در این تنظیم `Gemini-2.5-Flash` است. کلاینت فقط دو میزبان دقیق `arvancloudai.ir` و `api.arvancloudai.ir` را می‌پذیرد و همچنان HTTPS و مسیر پایان‌یافته به `/v1` را الزام می‌کند.

## ۱. مقادیر اتصال این تست

برای این بیلد، از Base URL و نام مدلی که کاربر ارائه کرده استفاده کن. اگر پنل آروان برای همین سرویس و حساب، آدرس اختصاصی دیگری نشان می‌دهد، مقدار پنل بر این نمونه مقدم است. این Gateway هنوز با API Key واقعی تست زنده نشده است.
4. یک Machine User با نقش «کاربر سرویس هوش مصنوعی» و دسترسی IAM لازم بساز.
5. برای آن API Key بساز و همان لحظه ذخیره کن؛ آروان کلید را فقط یک بار نشان می‌دهد.
6. کلید API معمولی را استفاده کن، نه HMAC.

نمونه آدرس (مقادیر نمونه‌اند):

```text
https://api.arvancloudai.ir/v1
```

هدر احراز هویت باید `Authorization: apikey <UUID>` باشد، نه `Bearer`.

## ۲. وارد کردن تنظیمات روی کامپیوتر توسعه

1. پوشه اصلی `Hamsafar` را در Android Studio باز کن.
2. فایل `local.properties.ai-example` را باز کن.
3. خطوط نمونه آن را به فایل ریشه پروژه یعنی `local.properties` کپی کن (فایل `local.properties` از قبل برای `sdk.dir` وجود دارد؛ خطوط را به آن اضافه کن و محتوای قبلی را پاک نکن).
4. مقادیر زیر را با اطلاعات Endpoint خودت جایگزین کن:

```properties
hamsafarAiEnabled=true
hamsafarAiBaseUrl=https://api.arvancloudai.ir/v1
hamsafarAiApiKey=<API_KEY_UUID>
hamsafarAiModel=Gemini-2.5-Flash
hamsafarAiCloudBaleAnalysisEnabled=false
```

اگر آروان کلید را همراه پیشوند `apikey ` نشان داد، می‌توانی همان را وارد کنی؛ برنامه از افزودن پیشوند تکراری جلوگیری می‌کند.

5. برای شروع فقط چت هوشمند صفحه برنامه‌ریز را آزمایش کن. پس از Gradle Sync، نسخه Debug را Build و نصب کن.
6. برای اجازه تحلیل ابری پیام‌های بله، پس از اطمینان از تست اتصال و با آگاهی از ارسال متن پیام‌ها به سرویس آروان، مقدار زیر را `true` کن و دوباره Build/Install بگیر:

```properties
hamsafarAiCloudBaleAnalysisEnabled=true
```

## ۳. رفتار تحلیل بله

- فقط گفتگوهایی وارد تحلیل می‌شوند که کاربر در WebView رسمی بله باز کرده و در فهرست مجاز ثبت شده‌اند.
- فقط پیام‌هایی که قبلاً در Room ذخیره شده‌اند تحلیل می‌شوند؛ مدل به WebView یا کوکی‌های بله دسترسی مستقیم ندارد.
- برای پرسش درباره یک کانال مشخص، برنامه نام کانال را به شناسه پایدار گفتگوی مجاز تبدیل می‌کند، همان گفتگو را در WebView تازه می‌کند و در صورت فعال بودن رضایت ابری، حداکثر ۴۰ پیام موقت همان گفتگو را از Room برای پاسخ مستقیم می‌خواند؛ این کار پیش از پاک‌سازی صف توسط Worker انجام می‌شود.
- اگر پیام خام قبلاً تحلیل و پاک شده باشد، پاسخ از insightهای فشرده و رمزگذاری‌شده همان گفتگوی انتخاب‌شده ساخته می‌شود.
- صف موقت حداکثر ۵۰۰ پیام برای هر گفتگو و ۲٬۰۰۰ پیام در کل نگه می‌دارد. با رسیدن به سقف، ذخیره جدید متوقف می‌شود و داده قبلی بازنویسی نمی‌شود.
- پیام‌ها به‌صورت بسته‌های حداکثر ۴۰تایی و جداگانه برای هر گفتگو ارسال می‌شوند.
- مدل فقط خروجی فشرده ساختاریافته می‌دهد: نامزد تسک، یادآوری، تعهد، تصمیم، ترجیح یا الگوی رفتاری غیرحساس و پیگیری.
- اگر پاسخ مدل JSON معتبر و کامل باشد، insightهای مفید رمزگذاری‌شده در جدول `bale_insights` ذخیره می‌شوند و متن خام همان بسته در همان تراکنش Room حذف می‌شود.
- اگر تحلیل یا اعتبارسنجی شکست بخورد، پیام خام حذف نمی‌شود و برای تلاش بعدی باقی می‌ماند.
- پیام‌های بی‌فایده پس از طبقه‌بندی موفق، بدون ساخت insight حذف می‌شوند.
- پیشنهادهای تسک استخراج‌شده از چت بله در این نسخه به‌صورت `TASK_CANDIDATE` ذخیره می‌شوند؛ هنوز به‌طور خودکار به فهرست «کارهای من» تبدیل نمی‌شوند تا مرحله بازبینی و تأیید کاربر اضافه شود. پیشنهادهای تسک در چت مستقیم دستیار، مثل قبل در UI برای تأیید نمایش داده می‌شوند.
- WorkManager تلاش می‌کند تحلیل را هنگام ورود داده جدید و سپس با فاصله اسمی ۳۰ دقیقه اجرا کند. اجرای دوره‌ای اندروید دقیق و تضمین‌شده نیست و به محدودیت‌های باتری/شبکه سیستم وابسته است.
- WebView پس از ورود/بازگشت به صفحه بله یک بار تازه‌سازی می‌شود و تا زمانی که همان صفحه در پیش‌زمینه باز است، هر ۳۰ دقیقه یک بار گفتگوهای مجاز را بررسی می‌کند.
- این Worker پیام جدیدی را از بله واکشی نمی‌کند؛ WebView هنگام بسته بودن اپ یا خارج از صفحه بله اجرا نمی‌شود. WorkManager فقط صف محلی Room را تحلیل می‌کند.

## ۴. تست و خطاهای رایج

| نتیجه | بررسی |
|---|---|
| 401 | کلید و پیشوند `apikey` را بررسی کن. |
| 403 | نقش IAM و Machine User باید اجازه AIaaS داشته باشند. |
| 404 | مدل، Endpoint ID و وجود `/v1` در انتهای Base URL را بررسی کن. |
| 429 | Rate Limit Endpoint؛ کمی بعد دوباره تلاش کن. |
| پاسخ JSON نامعتبر در تحلیل بله | پیام خام حفظ می‌شود و پاک‌سازی انجام نمی‌شود. |
| اتصال موفق ولی تسکی نمایش داده نمی‌شود | مدل ممکن است تسکی تشخیص نداده باشد؛ در چت مستقیم پیشنهادها باید در UI قابل بررسی باشند. |

## ۵. امنیت — مهم

- `local.properties` در `.gitignore` است و نباید ارسال یا Commit شود.
- برای راحتی تست، مقادیر در BuildConfig نسخه Debug تزریق می‌شوند؛ بنابراین **کلید داخل APK آزمایشی قابل استخراج است**. رمزگذاری فایل یا Android Keystore این واقعیت را از بین نمی‌برد، چون برنامه برای ارسال درخواست باید کلید را در زمان اجرا در اختیار داشته باشد.
- نسخه Release به‌صورت اجباری AI مستقیم را خاموش می‌کند و کلید را خالی می‌سازد.
- این روش فقط برای تست شخصی روی دستگاه خودت است. برای انتشار عمومی باید کلید روی سرور خودت نگهداری شود و اپ با توکن کاربر به سرور واسط درخواست بزند.
- با فعال کردن `hamsafarAiCloudBaleAnalysisEnabled=true`، متن پیام‌های ذخیره‌شده از گفتگوهای مجاز برای آروان ارسال می‌شود. قبل از فعال‌سازی، این موضوع را آگاهانه بپذیر.
- متن پیام، کلید یا پاسخ خام مدل در Logcat نوشته نمی‌شود.

## ۶. جایگزینی Provider در آینده

مرزهای قابل جایگزینی:

- `ChatCompletionGateway`: قرارداد عمومی درخواست/پاسخ Chat Completions.
- `ArvanCloudChatCompletionsClient`: پیاده‌سازی فعلی Arvan AIaaS.
- `AssistantEngine`: اتصال قابلیت چت و برنامه‌ریزی به Provider.
- `BaleMessageAnalyzer`: اتصال تحلیل پیام‌های بله به Provider.

برای اتصال سرور شخصی یا مدل لوکال، پیاده‌سازی Gateway را عوض می‌کنیم؛ لایه Room، WebView و قراردادهای دامنه لازم نیست بازنویسی شوند.


---

## Source document: `ARCHITECTURE.md`

# Hamsafar Architecture — current additions in 0.9.8

> The older sections below are historical architecture notes for their labelled milestones. The authoritative current database/connector state is in `PROJECT_CONTEXT.md`; current Bale sync details are in the 0.9.8 section at the end.

## Dependency direction
`feature/presentation -> domain/usecase + domain/model`
`data -> domain/repository`
`engine -> domain/engine + domain/model`
`app/AppContainer -> concrete implementations`

The domain layer has no Android or Room dependency. Compose screens and ViewModels do not access Room DAOs or Room entities directly.

## Main boundaries
- `AssistantEngine`: stable boundary for the local rules engine and future on-device LLM.
- `ConversationSummarizer`: replaceable local summarization boundary. The current implementation is deterministic extractive summarization, not an LLM.
- `TaskRepository`: domain contract for task operations, including a count-only flow for incomplete tasks so the Home screen does not decrypt every task title.
- `ConversationRepository`: encrypted conversation history, pinning and paged retrieval.
- `ConversationSummaryRepository`: encrypted summaries and explicit conversation-to-conversation context links.
- `UserMemoryRepository`: encrypted, explicit user-controlled memory.
- `AuthSessionRepository`: encrypted device-local OTP session metadata.
- `CalendarRepository`: optional Google Calendar integration.
- `ThemeRepository`: local theme preference.

## Conversation history flow
1. The sidebar expands the history section on demand; the first page contains up to 20 conversations.
2. Older conversation pages are loaded only when requested.
3. Conversation titles are decrypted only for the loaded page and are never indexed in plaintext.
4. Opening a history item switches the active conversation in `PlannerViewModel`.
5. Pinning, renaming and deletion are handled through domain use cases.
6. Deleting a source conversation cascades to its summaries and any links that reference those summaries.

## Summary and context transfer
1. The user chooses “Use in a new chat” for a source conversation.
2. `GenerateConversationSummary` loads at most 300 recent messages and reuses a summary only when its source timestamp, message count and summarizer version still match.
3. `ExtractiveConversationSummarizer` selects existing sentences into decision, action, open-question and recent-note sections. It does not invent facts and is explicitly labelled as a local extractive baseline.
4. `RoomConversationRepository` encrypts the summary using AES-GCM and source-bound AAD before storing it.
5. The user reviews the summary and explicitly confirms attachment to an existing or newly created target conversation.
6. `ProcessAssistantMessage` loads only summaries attached to the active target conversation and passes them in `AssistantInput.attachedConversationSummaries`.
7. The Arvan assistant can reason over bounded attached summaries when the DEBUG AIaaS config is enabled. Otherwise the local rule-based engine remains active. The long-term provider/runtime remains replaceable.

## Assistant message flow
1. `PlannerViewModel` saves the incoming user message to the active conversation.
2. `ProcessAssistantMessage` requests the latest 13 stored messages, removes the current user message from history, and passes at most 12 prior messages to the engine.
3. It reads only enabled `UserPreference` and `MemoryFact` records, bounded to 12 of each.
4. It loads only explicitly attached conversation summaries for the active conversation.
5. The engine receives the current text, recent context, user-approved memory and attached summaries.
6. The assistant response is encrypted and saved to Room.
7. Planner proposals remain transient until the user explicitly confirms them.

## Local persistence and encryption
- `RoomConversationRepository`: encrypts conversation titles, message text and summary text using `LocalDataCipher`.
- `RoomUserMemoryRepository`: encrypts preference/fact JSON payloads.
- `RoomTaskRepository`: encrypts task titles and migrates legacy plaintext titles on first repository access.
- `AndroidKeystoreDataCipher`: AES-256-GCM, fresh IV, 128-bit tag, non-exportable Keystore key, record-bound AAD.
- SQLite secure-delete and TRUNCATE journal mode are enabled. App backup and device transfer are disabled.
- Task timestamps/status and a few non-secret metadata fields remain plaintext to support queries and scheduling.

## Database integrity and migration
- Database schema version is 3.
- Migration 2→3 adds conversation pin metadata, encrypted summary storage and context-link tables without deleting existing conversations or messages.
- Conversation metadata uses Room `@Upsert`, not SQL REPLACE. REPLACE on a parent row can trigger foreign-key cascades and delete child messages.
- New messages invalidate summaries derived from the source conversation. Cascading foreign keys remove dependent context links.
- Chat UI initially loads 100 recent messages; older messages are loaded in 100-message pages.

## Performance
- History data is loaded only when the drawer history section is expanded.
- Home observes a Room `COUNT(*)` flow for pending tasks; full task rows and title decryption are deferred to screens that need them.
- Legacy task-title encryption is serialized with a process-level mutex and runs on `Dispatchers.IO` only once per process.
- The planner loads the latest conversation only when its screen is entered.
- Recent message rendering is bounded and older messages are paged.
- Summary extraction runs off the main thread; database reads/writes run on IO dispatchers.
- No new third-party runtime dependency was added for history or summaries.

## Authentication foundation
- `AuthSessionPolicy` implements first-install OTP and seven-day inactivity rules, including clock rollback/corrupt session handling.
- `DataStoreAuthSessionRepository` stores encrypted session metadata; the random installation UUID is not a hardware identifier and is not an authentication factor.
- Foreground activity refreshes the local last-active marker only when the existing session passes policy.
- `RecordOtpVerification` must only be invoked after a trusted server has verified the OTP and returned its server timestamp.
- The login screen, OTP request/verification endpoints, access/refresh token rotation and the UI gate are deferred to the final authentication milestone.
- A minimal HTTPS authentication service is required for secure OTP verification and server-authoritative inactivity enforcement. It must not receive local chats, tasks or memory.

## Security limitations
- Local encryption protects data at rest; a compromised running process on a rooted or otherwise compromised device may still access plaintext.
- Local device time can be manipulated. The final server must enforce inactivity using server timestamps.
- Keystore key loss/invalidation can make old ciphertext unrecoverable; never silently replace the key and pretend old data can be decrypted.

## Animated Hamsafar brand mark
- `core/ui/AuraLogo.kt` is a native Compose rendering of the supplied geometric logo artwork: two hexagons, six spokes/nodes and the central four-point star.
- Initial path drawing, node pulse, star rotation and glow respect Android animator settings.
- `AuraLoadingIndicator` is reused by history, planner, memory, summary generation and Google Calendar sync.
- Logo rendering has no WebView, external font or network dependency.

## Smart scan feature (0.8.0)
- `feature/scan/ScanRepository` is the replaceable contract for device inspection.
- `AndroidScanRepository` reads storage/RAM metrics, app storage and usage metadata, and user-selected document trees.
- `ScanViewModel` owns scan state and user-confirmed file deletion.
- The scanner deliberately avoids broad storage and package visibility permissions.
- Security findings are indicators for manual review, not antivirus verdicts.


## Connector foundation (0.9.0)
- `domain/plugins/PluginConnection.kt` defines provider-neutral connection state, repository contracts and the seven-day inactivity policy.
- `data/plugins/DataStorePluginConnectionRepository` stores only provider ID, status and last foreground-use timestamp. Metadata is encrypted with a dedicated Android Keystore AES-GCM key and plugin-bound AAD.
- `feature/plugins/BaleWebProfileManager` assigns the Bale WebView to an AndroidX WebKit multi-profile. The profile keeps Bale cookies/web storage isolated from future provider profiles.
- `BaleLoginScreen` loads only `https://web.bale.ai/`, uses a strict top-level host allowlist, and has no native JavaScript bridge. JavaScript/DOM storage are enabled because the Bale web app requires them.
- `BaleConnectionViewModel` enforces local expiry, records manual login acknowledgement and clears only the Bale profile on disconnect/expiry.
- `BaleChatSelectionScreen` explicitly reports that chat discovery is pending; no fake chat list, DOM scraping or message synchronization is presented as implemented.
- The Plugins screen lists all 20 requested providers, but only Bale is enabled in this pilot.


## Bale visible-DOM sync and retention — 0.9.8

1. `BaleLoginScreen` owns the one full-screen Bale WebView and its isolated profile. `WebViewCompat.addWebMessageListener` is restricted to the exact HTTPS Bale origin and main frame.
2. The injected click listener observes ordinary user clicks only. It never prevents the provider's click. A stable provider ID or same-origin route is required; titles are display labels only.
3. `BaleChatSelectionViewModel` observes `BaleSyncRepository` and manages the native permitted-chat sheet. A chat must be selected and explicitly confirmed as the currently open chat before sync.
4. `READ_VISIBLE_MESSAGES_SCRIPT` reads at most 100 rendered, visible message nodes. It does not scroll or inspect hidden state. DOM selectors are heuristic and may need updates if Bale changes its web UI.
5. `RoomBaleSyncRepository` encrypts sender/body and persists a bounded batch. Chat-scoped SHA-256 IDs and `INSERT OR IGNORE` prevent duplicates. Cursor update and message insert are one transaction. First pass is limited to 30 newest visible messages; later passes use a five-minute overlap and a 100-message cap.
6. `loadStoredMessages` decrypts a bounded page on `Dispatchers.IO` only when the user requests it. `loadUnanalyzedMessages` exposes bounded pending messages only from selected chats for the configured analyzer.
7. `BaleMessageAnalyzer` is implemented by `ArvanBaleMessageAnalyzer` behind a provider-neutral interface. When the separate Bale cloud-analysis flag is enabled, WorkManager sends bounded batches from selected chats through `ChatCompletionGateway`. A successful `BaleAnalysisBatch` stores encrypted compact `BaleInsightEntity` payloads and deletes processed raw messages atomically. Empty insight output means the source messages were irrelevant and are purged after successful analysis. Failure leaves raw messages intact. WorkManager analysis does not fetch new messages from Bale.
8. Insights have typed categories and optional expiry. Expired reminders/temporary insights can be purged. Deleting a chat cascades to its raw messages and compact insights.
9. Automatic periodic/background sync and model inference are out of scope for 0.9.8.

## UI performance mitigations — 0.9.8
- `InputBar` no longer animates/rotates a sweep gradient; only a static gradient outline remains around the input capsule.
- `AmbientBackground` retains the approved radial glow but does not continuously invalidate a full-screen Canvas.
- `CalendarScreen` precomputes per-date task counts and holiday lists instead of scanning all tasks and recomputing holidays for each day on every recomposition.
- WebView progress callbacks are coalesced to loading/finished state to avoid recomposition for every percentage; large DOM JSON results are decoded/parsed on `Dispatchers.Default`. WebView init-to-page-finish timing is recorded as a numeric diagnostic metric. The MediaTek 1970-timestamp input-routing warnings are treated as vendor diagnostics, not confirmed Android ANRs.

## Automatic Bale route detection — 0.9.9
- The active chat identity comes from the observed `/chat?uid=<peer id>` route, not a guessed sidebar DOM selector.
- The origin-restricted bridge reports `active_chat`, `messages_updated`, and `chat_closed` events.
- A route event idempotently authorizes the chat, sets it active, and starts a visible-DOM sync. A bounded MutationObserver triggers later refreshes while that chat remains open.
- Android applies an in-flight guard, a 3-second minimum auto-sync interval, bounded retries, and existing Room deduplication.
- Leaving the chat clears only the active indicator; it does not silently revoke saved permission.


## Bale DOM extraction hardening — 0.9.10 (Android)
- `BaleDomReader.READ_VISIBLE_MESSAGES_SCRIPT` selects outer message wrappers and avoids nested `message-text`/content/time spans as separate records.
- The script returns bounded structural counters and a fixed empty-result reason; `BaleChatSelectionViewModel` maps these to user-facing errors and sanitized Logcat diagnostics.
- Timestamp parsing uses visible DOM metadata only. If the timestamp cannot be interpreted safely, the message is not persisted.
- `BaleLoginScreen` uses bounded retries that bypass the fresh-event throttle and rejects stale evaluation results after a chat switch.
- Generic telemetry does not initialize WebView merely to attach an optional version string.


## Bale timestamp extraction — 0.9.11 (Android)
- `BaleDomReader.READ_VISIBLE_MESSAGES_SCRIPT` accepts timestamps from timestamp attributes, `<time>`, semantic time/date nodes, compact visible span/small labels, and short trailing lines in the visible message wrapper.
- Date resolution supports Persian/Arabic digits, numeric Jalali dates, Persian month names, relative day labels and AM/PM markers.
- Date-separator lookup is bounded to nearby ancestors and preceding siblings.
- `timeCandidateCount` and `dateContextCount` are diagnostic counters only. A message without a trustworthy timestamp is still not persisted.


## AI provider integration (0.9.12)
- `domain/engine/ChatCompletionGateway.kt` is the provider-neutral OpenAI-compatible chat-completions boundary.
- `data/ai/ArvanCloudChatCompletionsClient.kt` performs HTTPS requests to the configured Arvan endpoint and uses `Authorization: apikey ...`; the exact trusted hosts include `arvancloudai.ir` and `api.arvancloudai.ir`.
- `engine/ai/ArvanAssistantEngine.kt` adapts responses to assistant text and user-confirmed `PlannerProposal`s.
- `engine/ai/ArvanBaleMessageAnalyzer.kt` converts selected-chat messages into compact typed insights.
- `ai/BaleAiAnalysisWorker.kt` processes already stored messages with WorkManager; periodic timing is inexact.
- `local.properties` configures DEBUG only; RELEASE overrides all Arvan credentials and flags. See `AI_CONNECTION_SETUP.md`.


---

## Source document: `AUTHENTICATION_DESIGN.md`

# Hamsafar phone OTP authentication design

## Product policy
1. The first successful login on each app installation requires a phone number and a one-time code.
2. If the app has not been used for 7 full days, the user must verify a new OTP.
3. A valid session is refreshed on foreground entry; an expired/invalid session is not silently refreshed.
4. OTP screen and network integration are deliberately deferred to the final authentication milestone.

## Trust boundary
OTP verification cannot be trusted if performed only inside the APK. The final implementation needs a small HTTPS authentication service or a trusted identity provider. This service is an authentication endpoint, not a Hamsafar data backend.

The authentication service receives only:
- phone number,
- challenge/request identifiers,
- OTP verification result,
- random per-install identifier,
- minimum session metadata.

It does not receive:
- chat history,
- task titles or schedules,
- user memory,
- plugin contents,
- local model prompts or outputs.

## Required server controls
- Normalize and validate phone numbers server-side.
- Apply per-phone, per-installation, per-IP and global rate limits.
- Use a cryptographically random OTP, short expiry (for example 3–5 minutes), one-time challenge IDs and replay prevention.
- Store only a keyed hash of OTP material where practical; never log OTPs.
- Use generic responses to reduce account enumeration.
- Enforce resend cooldowns and progressive abuse controls.
- Issue short-lived access tokens and rotating refresh tokens.
- Track last successful activity using server time and enforce the seven-day inactivity rule authoritatively.
- Revoke refresh-token families on reuse or suspected compromise.

## Device-local controls
- Generate a random installation UUID; do not use IMEI, serial number, MAC address or other hardware identifiers.
- Encrypt local session metadata with AES-GCM backed by Android Keystore.
- Bind ciphertext to the installation ID using authenticated associated data.
- If the Keystore key, ciphertext, installation metadata or local clock state is invalid, require OTP again.
- Do not persist OTP codes.
- Do not store phone numbers in Room. If remembering the phone number is later offered, make it optional and encrypt it.
- Do not treat the installation UUID as a security factor.

## Seven-day inactivity rule
The current local policy requires OTP on first use, after 7 days, on missing/corrupt session metadata, and on detected clock rollback. The final server integration must also enforce the inactivity window using server timestamps because local device clocks can be manipulated.

## Implementation boundary
The current `AuthSessionPolicy`, encrypted `AuthSessionRepository`, and `RecordOtpVerification` use case prepare the client architecture. `RecordOtpVerification` must only be invoked after a successful server response. The login screen, phone entry, OTP entry, SMS provider, token refresh, logout UI and server endpoints are not implemented in this milestone.


---

## Source document: `BACKEND_DEVOPS_0.9.16.md`

# Backend and DevOps boundary — 0.9.16

## Why this step adds no Bale scraping endpoint

The Bale session is authenticated inside Android WebView and is bound to the user's device/session. The current safe design keeps that session, route identity and temporary message staging on-device. A backend must not receive WebView cookies or session storage and cannot reliably drive the user's foreground WebView. Therefore this release adds no backend endpoint for fetching Bale chats.

## Current request path

`Home assistant → ProcessAssistantMessage intent router → BaleSyncCoordinator → Navigation Compose → official Bale WebView → visible DOM → encrypted Room → opt-in WorkManager analyzer → Arvan Chat Completions → encrypted compact insights → assistant summary`

The existing diagnostics receiver is separate and receives metadata-only diagnostics; it is not used to upload raw Bale messages.

## Backend plan for production

Before publishing a production build, replace the direct DEBUG Arvan client with a private authenticated server proxy:

- Android sends only the minimum authorized analysis batch over HTTPS after explicit cloud-analysis opt-in.
- The proxy holds the provider API key in server-side secret storage; never compile a long-lived provider key into the APK.
- Authenticate each app installation/user, apply rate limits and request-size limits, redact provider errors, and avoid storing request bodies by default.
- Return the same structured insight schema already used by `BaleMessageAnalyzer`, so the Android Room pipeline and UI remain provider-neutral.
- Keep telemetry and model-analysis endpoints separate. Telemetry must not receive message bodies, sender names, chat titles, cookies or API keys.

## DevOps checks for this private test

- Configure endpoint, model and API key only in ignored developer-local `local.properties` for DEBUG.
- Keep `hamsafarAiCloudBaleAnalysisEnabled=false` by default. Set it to `true` only after the user understands that authorized selected-chat message batches are sent to the configured model provider.
- Verify RELEASE does not expose the DEBUG key or allow the private endpoint configuration to be packaged.
- Keep HTTPS host allowlists, WebView profile isolation, SSL-error cancellation, no mixed content and no cookie extraction.
- Capture only durations, counts, status codes and sanitized error codes in diagnostics.
- Run Room migration 6→7 and end-to-end multi-chat tests before distributing the APK.

## Runtime limitation

WorkManager analyzes locally stored messages only. It never hosts a WebView. Android's 30-minute periodic schedule is inexact and cannot guarantee a fresh Bale scrape while the app is closed.


---

## Source document: `BACKEND_DEVOPS_0.9.17.md`

# Backend and DevOps boundary — Hamsafar 0.9.17

## What runs where

### Android client

- Authenticated Bale WebView session and its isolated WebKit profile.
- User-approved chat IDs and encrypted same-origin routes.
- Rendered-DOM extraction, timestamp validation, deduplication and encrypted temporary Room queue.
- Local targeted-chat lookup and direct query context construction.
- WorkManager scheduling/retry and encrypted compact insight storage.

### Arvan AIaaS

- Receives bounded selected-chat message batches only when `hamsafarAiCloudBaleAnalysisEnabled=true`.
- Produces compact typed insights through the provider-neutral `BaleMessageAnalyzer` contract.
- For a targeted user question, receives up to 40 temporary messages from one selected chat before those rows are purged.

### FastAPI diagnostics backend

- Receives only user-opted-in sanitized diagnostics and usage analytics.
- Does not receive chat content, chat titles, sender names, provider routes, cookies, WebView storage or AI API keys.
- No endpoint is added to proxy or store Bale message bodies in this milestone.

## Why FastAPI does not scrape Bale

The authenticated session is bound to the user's Android WebView profile. The backend cannot access that session and must never receive exported cookies or Web Storage. The client therefore performs permitted foreground DOM capture; the backend remains separate from private message content.

## DevOps behavior

- Room migration 7→8 is additive: nullable analysis cursor plus index.
- WorkManager requires `NetworkType.CONNECTED`, uses retry/backoff for transient errors, and appends one-time work instead of cancelling an active analyzer batch.
- The analyzer only processes selected chats with pending rows and rotates using `lastAnalyzedAtMillis`.
- Temporary queue caps are 500 messages per chat and 2,000 total.
- Telemetry emits sanitized event codes and message counts only. No raw content or chat identifiers are used as event fields.
- DEBUG Arvan configuration remains in ignored `local.properties`; RELEASE disables the direct client key.

## Production requirement

Before a public release, replace the direct DEBUG Arvan client with a private authenticated HTTPS proxy:

- keep the provider key in server-side secret storage;
- authenticate installation/user and enforce request-size and rate limits;
- avoid storing message request bodies by default;
- return the existing typed insight schema;
- separate model-analysis API traffic from diagnostics telemetry.

## Scheduling limitation

WorkManager's 30-minute periodic interval is inexact and analyzes Room data only. WebView refresh is triggered on Bale-screen resume and every 30 minutes while that screen remains foreground/resumed. No hidden or unattended WebView scraping is claimed.


---

## Source document: `BALE_ASSISTANT_ACTION_BRIDGE_0.9.16.md`

# Bale assistant action bridge — 0.9.16

## User journey

1. The user asks in the Home assistant to check Bale messages.
2. `ProcessAssistantMessage` recognizes a narrowly scoped live-refresh intent and returns `requestedBaleSync=true`. It does not call the language model for this routing decision.
3. `PlannerViewModel` saves the user message and the short acknowledgement, then posts a `BaleSyncRequest` to `BaleSyncCoordinator` with the originating conversation ID.
4. `HamsafarApp` observes the coordinator and navigates to the existing `bale_connect` route.
5. `BaleLoginScreen` reuses the same isolated official Bale WebView. It loads encrypted same-origin routes for at most 10 selected chats. Each route is derived from a previously user-authorized stable provider ID or same-origin chat path.
6. The existing main-frame/origin-restricted bridge detects the active chat. The existing visible-DOM extractor reads a bounded message tail, checks the chat identity, and persists new messages idempotently in Room.
7. The existing opt-in `BaleAiAnalysisWorker` analyzes pending stored batches. The UI waits for the exact one-time WorkManager request ID, not an arbitrary previous run.
8. The coordinator emits a bounded operation report. `PlannerViewModel` requests a fresh insight summary for the original conversation and appends the assistant response there.
9. The UI returns to the previous route after successful sync/analysis. If there are no selected chats, the route is stale, or login is required, the WebView remains visible with an honest status message.

## Persistence and migration

- `bale_chats.sourceKeyCiphertext` and `sourceKeyIv` store the route encrypted with Android Keystore AES-GCM and record-bound AAD.
- Migration 6→7 adds nullable columns only; no existing data is dropped.
- Old rows cannot recover the source key from the SHA-256 chat ID. A user must reopen those chats once to re-authorize/update the encrypted route. Do not match by title.
- Raw message text remains encrypted in `bale_messages` until a successful analysis transaction inserts compact encrypted insights and deletes the processed source rows.

## Security boundaries

- No cookie, Web Storage, token, hidden JavaScript state, internal API, network interception or message body is exported to diagnostics.
- Top-level navigation remains restricted to `https://web.bale.ai`; SSL errors are cancelled; mixed content and third-party cookies remain disabled.
- The batch only uses explicitly selected chats. It does not infer access from the chat list or a display name.
- The assistant receives only compact insights plus a metadata-only sync report, never the raw imported message bodies.

## Execution model / DevOps

- WebView scraping runs only while `BaleLoginScreen` is in the foreground. Android WorkManager is not a reliable or appropriate host for WebView and is not used for scraping.
- WorkManager only runs the existing bounded AI analyzer over messages already stored locally. The periodic 30-minute schedule is best-effort/inexact.
- API key/model configuration remains developer-local for this private DEBUG test. No production key is embedded in the ZIP or RELEASE variant.
- Telemetry is metadata-only: counts, duration, status codes and sanitized failure codes.

## Limits

- At most 10 selected chats per user-triggered batch.
- Pre-0.9.16 rows without a route require one manual reopen.
- If the user must re-authenticate, sign-in is completed by the user in the official WebView.
- Other messenger providers remain non-operational placeholders.


---

## Source document: `BALE_INCREMENTAL_SYNC_0.9.2.md`

# Bale incremental sync pilot — 0.9.2

1. Connect Bale and complete login in the isolated WebView profile.
2. Open the Bale chat list in the WebView.
3. Tap **شناسایی گفتگوهای قابل مشاهده**. The reader scans visible clickable elements only. Review the candidates; generic UI controls can appear as false positives.
4. Check the conversations you want to allow. Choose one selected conversation as the current sync target.
5. Open that same conversation manually in the Bale WebView, then tap **من همین گفتگو را در پنجره بله باز کرده‌ام**.
6. Tap **همگام‌سازی پیام‌های جدید**. Only visible message DOM nodes with a usable timestamp are considered.

Initial pass: at most the 30 newest messages returned by the rendered-DOM reader are saved as a bounded baseline. It does not crawl the full history.

Later passes: only messages within a five-minute overlap of the saved cursor or newer are considered. The overlap handles small ordering delays; SHA-256 IDs and Room `IGNORE` insertion prevent duplicate rows. The cursor is advanced in the same Room transaction as the inserted batch.

The reader does not access cookies, Web Storage, hidden application state, private APIs, network requests, or other origins. It does not scroll automatically or run in the background. It only sees the messages that Bale has already placed in the page DOM; virtualized messages that Bale has not rendered cannot be read in that pass. The user must keep the selected chat open and initiate each sync.

If no candidates appear, open the chat list and retry. If no messages appear, open the desired chat, scroll to the latest messages, and retry. DOM selectors are heuristic and can require adjustment when Bale changes its web UI.


---

## Source document: `BALE_INSIGHTS_CHAT_CONTEXT_0.9.14.md`

# Bale insight context in the main Hamsafar chat — 0.9.14

## Data path

1. The user logs into Bale through the official WebView and explicitly selects chats.
2. The WebView DOM extractor stores visible messages locally with encryption.
3. If cloud Bale analysis is explicitly enabled, `BaleAiAnalysisWorker` sends bounded batches from selected chats to the configured Arvan model.
4. A validated response is reduced to compact structured insights (including a short `MESSAGE_SUMMARY` for relevant batches) and encrypted in `bale_insights`. After the analysis batch commits successfully, the corresponding raw `bale_messages` rows are deleted.
5. When the user asks a Bale/message-related question in the main chat, `ProcessAssistantMessage` loads insights only from selected chats and passes bounded structured data to `ArvanAssistantEngine`.
6. The model must answer only from the provided insights. If no selected chat or no analyzed insight exists, it must say that clearly.

## Enable cloud analysis for a personal DEBUG build

In the project's root `local.properties`, keep the existing Arvan settings and add or change:

```properties
hamsafarAiCloudBaleAnalysisEnabled=true
```

This setting is separate from `hamsafarAiEnabled`. It authorizes sending the contents of chats that the user explicitly selected to the configured cloud model for analysis. Keep it `false` if you do not want that data to leave the device. Do not commit `local.properties` or an API key.

After changing the property, sync Gradle and rebuild the DEBUG app. On app startup the periodic WorkManager job is scheduled; when new Bale messages are saved, an immediate analysis job is also enqueued. Android WorkManager timing is approximate, not an exact 30-minute alarm.

## Expected behavior

- Main screen messages stay in the main chat; they do not open the planner route.
- Direct user text never creates task suggestions. The user adds personal tasks manually in “کارهای من”.
- Tasks, commitments, decisions, reminders, and follow-ups extracted from Bale remain compact insights in the Bale analysis store; this change does not silently convert them into actual user tasks.
- A request such as “پیام‌های بله رو خلاصه کن” uses only the analyzed insights of selected chats.
- If analysis is disabled, not yet run, or has no useful results, Hamsafar says that no analyzed information is available rather than pretending it can read the live WebView.


---

## Source document: `BALE_ROUTE_DETECTION_0.9.9.md`

# Bale route detection and live visible-DOM refresh — 0.9.9

## Why the previous selection path failed
The prior implementation depended on a capture-phase click handler finding one of a small set of row attributes (`data-chat-id`, `data-peer-id`, `data-conversation-id`), an anchor, or a narrowly named class. The supplied Logcat shows that Bale did navigate into actual conversations, but the useful stable identifier was exposed in the main-frame URL:

- `/chat?uid=1568465950`
- `/chat?uid=1710946203`

A click listener alone cannot reliably identify a SPA conversation row when the provider renders it as generic nested elements without stable row metadata. The route is the better signal for the active chat.

## New flow
1. The existing official Bale WebView and isolated profile are created exactly once.
2. The origin-restricted `WebMessageListener` is registered before `loadUrl`.
3. After the Bale main frame finishes loading, `INSTALL_ACTIVE_CHAT_OBSERVER_SCRIPT` installs a route observer.
4. The observer reads only the current URL. On `/chat?uid=<id>`, it emits `provider:uid:<id>` and a display title inferred from visible headings, falling back to `گفتگوی بله`.
5. The native side validates main-frame HTTPS origin and parses the bridge event.
6. `allowChat` idempotently creates/updates the encrypted local chat record and marks it selected. The native manager sheet observes the Room Flow and updates without a manual confirmation step.
7. A first visible-DOM extraction starts automatically. If message nodes have not rendered yet, there are at most two bounded retries.
8. A MutationObserver watches only rendered message-node mutations. A `messages_updated` event causes a bounded visible-DOM refresh; the Android in-flight guard, throttle, and Room deduplication prevent repeated work/storage.
9. When the route leaves the chat, a `chat_closed` event clears the active-chat indicator but does not revoke permission.

## Startup and race-condition controls
- `BaleConnectionViewModel` no longer checks WebView multi-profile support during its constructor. The Logcat showed `WebViewFactory` initialization immediately after MainActivity startup and before the user opened Bale; capability detection now happens only after the user explicitly opens the connector.
- Every message snapshot includes the current `provider:uid:<id>` source key. The ViewModel compares its hash with the target chat ID before inserting, so a fast switch from chat A to B cannot attach B's DOM messages to A.

## Performance controls
- No timer-based polling loop is installed.
- History API wrappers and browser navigation events schedule route checks.
- MutationObserver checks only relevant message nodes and schedules a debounced event.
- The message reader uses a bounded container/tail and caps its output.
- Android does not start a second extraction while a prior extraction/save is in flight.
- Automatic retries are capped at two after an initial attempt.

## Security boundaries retained
- The bridge accepts only `https://web.bale.ai` main-frame messages.
- No JavaScript interface fallback is added.
- No cookie, Web Storage, IndexedDB, hidden app state, private API, or network interception is used.
- No CSP/CORS bypass and no permissive SSL handler are added.
- User entry into a chat is the authorization action; users can revoke it with the checkbox in the native manager.

## What still needs device validation
- Confirm that the `uid` query parameter continues to identify the peer/chat on the installed Bale Web version.
- Confirm visible title selectors match the current Bale UI; a generic display label is safe if they do not.
- Confirm a newly rendered incoming/outgoing message triggers one refresh and is stored exactly once.
- Confirm switching A → B → chat list → A updates/clears the active indicator correctly.
- Compare frame stalls and any actual ANR trace on the target MediaTek device. The Logcat's `GPUAUX Null anb` and MediaTek input-routing warnings are not sufficient proof of an app-level ANR.


---

## Source document: `BALE_SYNC_ARCHITECTURE_0.9.17.md`

# Bale sync and message intelligence — Hamsafar 0.9.17

## Purpose

This version connects four previously separate operations into one bounded pipeline:

1. Capture new rendered messages from explicitly selected Bale chats in the official WebView.
2. Stage those messages temporarily and encrypted in Room.
3. Analyze staged messages through the provider-neutral `BaleMessageAnalyzer` and save only compact useful insights.
4. Answer a targeted question about a named selected chat from its temporary Room queue before the analyzer purges that batch, or fall back to already-stored insights.

The language model does not own a Room connection and does not directly control WebView. Android resolves the user request, checks authorization, reads the permitted database rows, and passes only the bounded context needed for that request to the configured model.

## Data flow

```text
Bale official WebView (foreground only)
  -> origin-restricted WebMessageListener
  -> rendered, non-hidden DOM message reader
  -> BaleChatSelectionViewModel / BaleSyncRepository
  -> Room bale_messages (temporary encrypted queue)
  -> BaleAiAnalysisWorker (WorkManager; network constraint)
  -> ArvanBaleMessageAnalyzer / BaleMessageAnalyzer interface
  -> Room transaction:
       insert encrypted compact insights in bale_insights
       delete the processed raw message IDs
       update bale_chats.lastAnalyzedAtMillis
  -> Important Messages Flow + Home counts + assistant context
```

### Targeted channel question

For a request such as «در کانال صفا ۲۷ چه پیامی آمده؟»:

1. `BaleChatQueryMatcher` matches the mention against discovered local chat titles. Titles are search labels only; the stable hashed chat ID is used for all persistence and navigation.
2. If the chat is not selected, the assistant asks the user to grant permission in the Bale WebView. It does not open unselected chats.
3. If selected, `ProcessAssistantMessage` emits a targeted `BaleSyncRequest` with the exact chat ID.
4. The foreground WebView opens only that stored same-origin route and extracts a bounded rendered DOM tail.
5. The encrypted rows are saved in `bale_messages` before any AI call.
6. If and only if `hamsafarAiCloudBaleAnalysisEnabled=true`, `ArvanBaleChatQueryAnalyzer` reads up to 40 staged rows from Room and answers the exact question from those rows. This query happens before the extraction worker purges them.
7. The extraction worker then converts the same pending queue to compact insights. If direct query answering has no raw rows to read, the assistant falls back to compact selected-chat insights already in Room.

Raw message text is never added to the general chat history context or diagnostics. The direct query analyzer is a separate, bounded path used only for a user request about one explicitly selected chat.

## Temporary queue and deletion rules

- `bale_messages` is the pending/raw staging queue, not the permanent history table.
- Sender and body are encrypted with Android Keystore AES-GCM and record-bound AAD.
- Provider message IDs are preferred for deduplication; otherwise a per-chat SHA-256 fallback identity is used.
- Timestamp validation remains mandatory. Missing/invalid message times are never fabricated or stored.
- Room inserts and cursor advancement are transactional.
- Per-chat pending queue cap: 500 messages. Global pending queue cap: 2,000 messages. At capacity, capture stops with an explicit error; existing rows are not silently overwritten.
- The analyzer must return the exact chat ID and all processed message IDs. The repository validates that every ID exists in that selected chat.
- One Room transaction inserts encrypted insights, deletes exactly the processed raw IDs, and updates `lastAnalyzedAtMillis`. If validation, model output, or deletion fails, raw rows remain for retry.
- Messages that produce no useful insight may still be deleted, but only after the analyzer successfully classifies the batch.
- Revoking a chat transactionally purges its unprocessed raw queue but preserves previously extracted compact insights until the user deletes the chat/data. Deleting a chat cascades to both temporary messages and compact insights.

## Automatic refresh schedule and Android limitation

There are two different clocks and they must not be confused:

- **WebView capture:** refreshes once after the user has acknowledged the Bale session and selected chats are available; it refreshes again when the user returns to the Bale WebView screen; while that same screen remains resumed in the foreground, it requests another selected-chat sweep every 30 minutes. At most 15 selected chats are visited in one sweep. Older/never-successfully-synced chats are ordered first.
- **AI analysis:** WorkManager has an inexact 30-minute periodic job and an immediate one-time job after stored messages are available. It analyzes Room rows only; it never creates, hosts or drives a WebView.

Android does not guarantee a WebView can continue to execute DOM scripts when the app is backgrounded or closed. In this build, live scraping stops when the Bale WebView screen is left or the app is backgrounded. On return to that screen, one foreground refresh is triggered. A true unattended 30-minute scrape while Home is displayed or the app is closed requires a supported provider API or a separately designed, user-visible foreground sync product; it is not claimed here.

## Fairness

- `bale_chats.lastAnalyzedAtMillis` is added in Room migration 7→8.
- The analysis worker skips empty queues and prioritizes chats with pending rows, then the oldest successful-analysis cursor.
- This prevents the first ten/fifteen chat rows from starving later selected chats.
- WebView sync targets are ordered by oldest successful sync time.

## Consent and configuration

`hamsafarAiCloudBaleAnalysisEnabled` remains `false` by default. Set it to `true` in the developer's ignored `local.properties` only after approving that selected-chat message content will be sent to the configured Arvan model. With the flag off:

- WebView capture and encrypted local staging can still occur.
- No raw message body is sent to the cloud model.
- The queue is bounded and will stop accepting more messages at its cap rather than grow indefinitely.

Never include `local.properties` or a real API key in source control or a ZIP.

## DevOps / server boundary

- Raw Bale messages, chat titles, provider routes and WebView session state stay on-device.
- The FastAPI diagnostics backend receives only opt-in sanitized telemetry (counts, durations, source codes and severity); it does not receive message content.
- The private DEBUG app currently calls Arvan AIaaS directly. Before release, replace this with an authenticated HTTPS proxy that stores the provider key server-side. The RELEASE build continues to disable the direct client key.
- WorkManager requires network connectivity, retries retryable provider failures, and retains raw rows on failure.

## Database migration

Room version 8. Migration 7→8 adds nullable `bale_chats.lastAnalyzedAtMillis` and its index. It does not delete or rewrite existing chats, routes, messages, insights, tasks or conversations.


---

## Source document: `BALE_TIMESTAMP_EXTRACTION_0.9.11.md`

# Hamsafar 0.9.11 — Bale visible timestamp extraction (Android only)

## Problem
Bale chat selection and visible message text detection worked, but timestamp parsing rejected the visible messages because the reader only inspected timestamp attributes and the text content of `<time>` elements. Some rendered Bale builds expose the time as ordinary short text in a nested span instead.

## Changes
- Read short visible time/date labels from semantic time/date elements and compact `span`/`small` labels.
- Support Persian digits, relative day labels (امروز/دیروز/پریروز), numeric Jalali dates, and Persian month names.
- Search a wider but bounded set of preceding date separators around each visible message.
- Keep conservative validation: a message is still not stored unless its body and a valid timestamp are both present.
- Add `timeCandidateCount` and `dateContextCount` diagnostics so the next failure can be localized without logging message text or private data.
- No CSP, CORS, SSL, cookie, or WebView origin restrictions were weakened.
- iOS files were not changed.

## Validation
JavaScript syntax and focused date/time parser checks should be run before device testing. Full Android Gradle build requires the Android SDK/Gradle environment.


---

## Source document: `BALE_VISIBLE_DOM_SYNC_0.9.8.md`

# Bale visible-DOM sync — 0.9.8

## How to test
1. Open the full-screen Bale WebView from Plugins.
2. Log in if the isolated Bale profile requires it.
3. In the Bale chat list, tap a conversation. The click listener reports only a stable provider ID or same-origin route; the local DB marks it permitted. Reopening an already permitted chat is idempotent. If click detection misses a row, use “شناسایی گفتگوهای قابل مشاهده” in the native manager sheet, then explicitly grant permission with its checkbox. Revoke permission explicitly in that sheet.
4. Open “گفتگوهای مجاز”. The clicked conversation is usually marked as active. If the click bridge did not identify the row, tap “این گفتگو باز است” on the row for the chat that is visibly open.
5. Tap “تأیید”. Then tap “همگام‌سازی”.
6. The same WebView executes a bounded script over visible message DOM nodes. At most 100 messages are parsed in one pass. The initial local baseline is capped at 30 newest eligible messages.
7. Tap “مشاهده پیام‌ها” to decrypt and display the latest 100 stored messages on demand.
8. Repeat for another permitted conversation. Only the currently open and confirmed chat can be synced in a pass.

## Storage and deduplication
- Chat identity: SHA-256 of a stable provider ID or same-origin route. Display titles are never used as identity.
- Message identity: SHA-256 scoped to the chat, based on provider message ID when available; otherwise timestamp/sender/body/direction.
- Sender and body are encrypted using Android Keystore AES-GCM with record-bound AAD.
- `INSERT OR IGNORE` prevents duplicates. Message insertion and cursor advancement share one Room transaction.
- The cursor uses a five-minute overlap to tolerate small message ordering delays.

## Scope and limitations
- No automatic scroll; only currently rendered visible messages are read.
- Virtualized messages not rendered by Bale cannot be read in that pass.
- No cookie, Web Storage, hidden state, private API, network request interception, or cross-origin script access.
- No automatic 30-minute background sync in this milestone.

## Future model retention contract
- `BaleMessageAnalyzer` is an interface only; no model is connected.
- It will receive at most 200 pending decrypted messages from selected chats.
- A successful `BaleAnalysisBatch` may create compact insights of type task candidate, reminder, commitment, decision, user behavior, preference or follow-up.
- Insight payload JSON is encrypted in `bale_insights`.
- The analysis result and raw-message deletion are committed in one SQLite transaction. Useful insights remain; messages classified as irrelevant create no insight. All processed raw messages are deleted after successful analysis. If analysis fails, raw messages remain for retry.
- Temporary insights may have an expiry timestamp and are purged by `purgeExpiredInsights`.


---

## Source document: `BALE_WEBVIEW_PILOT_0.9.3.md`

# Bale full-screen WebView pilot — 0.9.3

1. Open **افزونه‌ها** and tap the Bale card.
2. The official `https://web.bale.ai/` page opens in an immersive full-screen WebView using the isolated Bale profile.
3. Sign in only on the official Bale page. Hamsafar does not read passwords, OTP values or cookies.
4. Open the chat list and tap a conversation row. The same click is left intact for Bale; Hamsafar receives a small metadata message from the main frame and stores that conversation as allowed.
5. Tap the same row again later to revoke its local permission. The current action is shown briefly as a small status message.
6. Use Android Back to navigate WebView history. When there is no history, Back exits the Bale connector.

## Identity rules

- A visible `data-chat-id`, `data-peer-id`, `data-conversation-id`, `data-id`, or a same-origin chat route is required.
- A conversation title is not a stable identifier and is never used as a fallback key.
- The provider key is hashed before it becomes the Room primary key. The displayed title is encrypted with Android Keystore-backed AES-GCM.
- If Bale's current DOM does not expose a stable identifier for a row, Hamsafar does not grant permission to it.

## Security rules

- Only the exact `https://web.bale.ai` top-level origin is allowed.
- SSL errors are cancelled; never use an "ignore SSL errors" workaround.
- Mixed content, file/content access, third-party cookies, popups and web permissions remain disabled.
- The AndroidX WebMessageListener is restricted to the exact Bale origin and main frame. It only accepts a candidate key/title pair and exposes no cookie, storage, filesystem, network or app-private API to page JavaScript.
- The JavaScript click observer does not call `preventDefault`, `stopPropagation` or synthesize clicks.

## Current pilot boundary

This version validates full-screen display and local chat permission selection. It does not yet run a background WebView or perform a guaranteed 30-minute review. Android background limits and WebView session lifecycle must be tested before implementing periodic message extraction. Existing visible-DOM incremental sync code remains in the project but is not automatically started by this screen.


---

## Source document: `BUILD_VALIDATION.md`

# Build validation — 0.9.10 (Android only)

## Checks completed in the authoring environment
- Extracted the latest supplied `Hamsafar_0.9.9_Bale_Auto_Detection.zip` source and made changes only under the Android project.
- `BaleDomReader.kt` compiled with minimal local stubs for Android JSON/domain types; this validates Kotlin syntax and type use within that reader, not the Android app build.
- Both changed injected JavaScript programs (`INSTALL_ACTIVE_CHAT_OBSERVER_SCRIPT` and `READ_VISIBLE_MESSAGES_SCRIPT`) passed `node --check`.
- A small Node DOM harness verified that a message wrapper with a nested `message-text` span and Persian-digit time is extracted as one message, and that a message without a readable timestamp is reported as `message_timestamp_not_found` rather than assigned a fabricated timestamp.
- Static inspection confirms retry attempts bypass the fresh-event throttle, delayed callbacks re-check the active chat ID, and stale snapshots are dropped before persistence.
- Static inspection confirms the origin-restricted bridge, isolated Bale profile, strict SSL cancellation, and no CSP/CORS bypass remain intact.
- Static inspection confirms generic telemetry no longer calls `WebView.getCurrentWebViewPackage()` during app-open event insertion.
- Source archive integrity is checked after packaging.

## Android build environment limitation
- Android SDK is not installed in the authoring environment.
- No Gradle executable or Gradle wrapper scripts / `gradle-wrapper.jar` are available in the project archive.
- Therefore `testDebugUnitTest`, `assembleDebug`, Room KSP generation and device instrumentation tests cannot be truthfully reported as passed here.
- Full Kotlin/Compose type-checking against the Android and AndroidX dependencies remains pending Android Studio.

## Required Android Studio validation
1. Open the `Hamsafar` folder in Android Studio.
2. Use the existing locally configured Gradle distribution / Android SDK; do not clear app data.
3. Sync Gradle.
4. Run `testDebugUnitTest`.
5. Run `assembleDebug`.
6. Install over the existing 0.9.9 build without clearing app data; verify the isolated Bale profile and Room data remain available.
7. Open a Bale one-to-one chat and a group chat. Confirm `ACTIVE_CHAT_ROUTE_DETECTED`, `DOM_STATS`, and `VISIBLE_MESSAGES_INSERTED` in Logcat.
8. Confirm the DOM counters are nonzero and the app shows a precise reason if message nodes, text, or timestamps are unavailable.
9. Switch quickly A→B while extraction is running; confirm stale snapshots are dropped and messages are never assigned to the wrong chat.
10. Receive/send a new message while remaining in a chat; confirm one bounded refresh and no duplicate records.
11. Verify that missing timestamps are not fabricated, and that explicit revocation blocks subsequent sync.
12. Launch the app and wait on Home before opening Bale. Confirm WebView provider initialization is deferred until the Bale connector is opened.
13. Export Logcat filtered by `HamsafarBale`, `chromium`, `Choreographer`, `OpenGLRenderer`, and `GPUAUX`.

## What the static checks do not prove
- They do not prove the current Bale DOM selectors match every chat/message layout or current server deployment.
- They do not prove Persian date labels on every Bale layout use a supported date format.
- They do not prove AndroidX WebKit multi-profile login persists on every device/WebView release.
- They do not prove MediaTek `GPUAUX Null anb` warnings or OEM graphics/input-routing diagnostics are fixed; those are outside the app's reliable control.
- They do not prove exact 30-minute background sync; that feature is intentionally not implemented.
- iOS was not modified or tested.


---

## Source document: `BUILD_VALIDATION_0.9.11.md`

# Build validation — 0.9.11 (Android only)

## Checks completed in this environment
- Extracted the exact 0.9.10 Android source archive with the previous Kotlin catch-variable build fix, then applied the 0.9.11 timestamp extraction changes.
- `READ_VISIBLE_MESSAGES_SCRIPT` passed `node --check`.
- Focused tests using the exact embedded date/time helper functions passed for: Persian month-name date (`۱۰ آذر ۱۴۰۵`), Persian date without year, relative day (`دیروز`), numeric Jalali date (`۱۴۰۵/۰۹/۱۰`), time plus Persian date (`۱۰:۴۲`), time plus relative day (`09:18`) and Persian PM (`۰۲:۳۰ ب.ظ`).
- ZIP integrity check passed.
- Source changes are Android-only; no iOS source or configuration was edited.

## Not verified here
- Full Android Gradle build, KSP, unit tests and APK generation were not run. The archive has no Gradle wrapper script/JAR and this environment has no configured Android SDK or Gradle executable.
- The current live Bale DOM is not available in this environment. Therefore the exact target-device timestamp element/selector is not yet confirmed.
- Device-side sync, Room persistence, and multi-chat switching still require testing on the user's Android phone.

## Android Studio / device validation
1. Open the `Hamsafar` project in Android Studio and run Gradle Sync using the local configured Gradle distribution and Android SDK.
2. Run `testDebugUnitTest` and `assembleDebug`.
3. Install over the existing app without clearing data.
4. Open a Bale chat with several text messages and visible time labels.
5. Filter Logcat by `HamsafarBale` and inspect `DOM_STATS`. Confirm `textCount`, `timestamped`, `timeCandidates` and `dateContexts` are nonzero where expected.
6. Verify that imported timestamps match the time/date shown by Bale, especially messages under `امروز`, `دیروز`, and a named Jalali date separator.
7. Verify a chat without a visible trustworthy time is still rejected rather than assigned an invented timestamp.
8. Switch quickly between two chats and confirm no message is stored under the wrong chat.

## Security constraints preserved
- No cookie/storage/private API access, network interception, CSP/CORS bypass, SSL override, or cross-origin bridge access.
- Message bodies and chat titles are not included in the new diagnostics.
- iOS is outside scope and remains untouched.


---

## Source document: `BUILD_VALIDATION_0.9.13.md`

# Build and device validation — 0.9.13

## Environment status

This source package was prepared from 0.9.11. The authoring environment does not contain Android SDK Platform 36, a Gradle executable, `gradlew`, or `gradle-wrapper.jar`. Therefore no Gradle sync, Kotlin compilation, unit-test execution, APK assembly, installation or live Arvan request is claimed as verified here.

## Android Studio checks

1. Open the `Hamsafar` folder in Android Studio with JDK 17 and Android SDK Platform 36.
2. Allow Gradle sync; resolve any dependency or Kotlin compiler diagnostics before installing.
3. Run `testDebugUnitTest` and `assembleDebug`.
4. First keep `hamsafarAiCloudBaleAnalysisEnabled=false`; configure `https://api.arvancloudai.ir/v1`, the API key and `Gemini-2.5-Flash` and test the planner chat.
5. Verify an ordinary question returns Persian text and does not create task proposals.
6. Verify a clear task request returns a proposal with title and due time only when a date/time is explicit; confirm the proposal is not persisted until the user accepts it.
7. Check Logcat: API key, prompt text, message body and model response must not be logged.
8. Check expected failure mapping for invalid key (401), IAM permission (403), wrong endpoint (404) and rate limit (429).
9. Only after explicit consent, set `hamsafarAiCloudBaleAnalysisEnabled=true`, rebuild DEBUG and install.
10. Open Bale, choose a test conversation, sync several visible messages, and verify a WorkManager analysis run is enqueued.
11. Verify only selected chat IDs are analyzed; no chat title or body is logged.
12. Verify a valid response stores compact encrypted `bale_insights`; source `bale_messages` rows are deleted only after a successful validated analysis batch.
13. Force an offline/HTTP/invalid-JSON failure and verify raw messages remain for retry.
14. Verify an irrelevant but valid response with `{"insights":[]}` deletes the processed raw batch without creating an insight.
15. Verify revoking a chat while analysis is pending prevents its batch from committing.
16. Verify periodic WorkManager execution is approximate (not exact) and does not fetch new DOM messages while Bale is closed.
17. Build a RELEASE variant and inspect BuildConfig/runtime behavior: Arvan AI is disabled and the key is empty.

## Important product limitation

This version stores Bale task candidates as encrypted insights. It does not silently convert them into actual tasks; a review/approval UI is the next milestone. The six-month behavior-learning algorithm and cross-batch profile aggregation are also not implemented yet.


---

## Source document: `BUILD_VALIDATION_0.9.14.md`

# Build and device validation — 0.9.14

## Environment status

This package has been edited from the previously generated 0.9.13 source ZIP. The current authoring environment has no Gradle executable, no Gradle wrapper JAR and no Android SDK Platform installation. Therefore Gradle sync, Kotlin compilation, unit-test execution, APK assembly, installation and live Arvan requests have **not** been run or verified here.

## Android Studio checks

1. Open the `Hamsafar` folder in Android Studio with JDK 17 and Android SDK Platform 36.
2. Allow Gradle sync and resolve any compiler diagnostics.
3. Run `testDebugUnitTest` and `assembleDebug`.
4. Install the DEBUG build over the existing app without clearing app data.
5. On the main screen, send a normal message such as `سلام`. Confirm the app stays on the main screen and the reply appears in the main conversation.
6. Send a normal question and a direct sentence containing a date/time. Confirm no task proposal or “ثبت به‌عنوان کار” button appears. Add a personal task manually from “کارهای من” and verify that flow still works.
7. Configure Arvan credentials only in the ignored root `local.properties`; never add a real key to this ZIP or source control.
8. For selected Bale chat analysis, explicitly set `hamsafarAiCloudBaleAnalysisEnabled=true` in root `local.properties`, sync Gradle and rebuild DEBUG. This sends selected chat content to the configured cloud model.
9. Open Bale, select/allow a test conversation, sync visible messages and verify the analysis worker is enqueued.
10. Verify a successful analysis stores encrypted `MESSAGE_SUMMARY` and/or other compact insights and deletes processed raw source rows only after the validated batch commits.
11. Ask the main chat `پیام‌های بله رو خلاصه کن`. Confirm the assistant receives insights from selected chats and bases its answer only on them.
12. Test with the Bale analysis flag disabled or with no selected chat/insight. The assistant must state that analyzed data is unavailable; it must not claim live access to Bale.
13. Verify a malformed model response or network failure leaves raw messages queued for retry and does not partially commit insights.
14. Confirm Logcat contains no API key, raw message body, sender or chat title.

## Expected behavior

- Main-screen chat does not navigate to the planner route.
- Direct chat never creates task suggestions.
- Messenger-derived candidates remain separate compact insights; this release does not silently convert them into actual user tasks.
- Only selected-chat insights are forwarded for explicit Bale/message-related requests. Raw imported message bodies are not copied into the main chat prompt.


---

## Source document: `BUILD_VALIDATION_0.9.15.md`

# Build and device validation — Hamsafar 0.9.15

## Environment status

This package was edited from the 0.9.14 Android source. The current authoring environment has no Android SDK, Gradle executable or Gradle wrapper JAR. Therefore Gradle sync, Room/Kotlin compilation, unit tests, APK assembly and device installation have **not** been run or verified here.

## Android Studio checks

1. Open the `Hamsafar` folder with JDK 17 and Android SDK Platform 36.
2. Run Gradle Sync.
3. Run `testDebugUnitTest` and `assembleDebug`.
4. Install the DEBUG build over 0.9.14 without clearing app data.
5. Open Home after previously chatting. Confirm it shows an empty new chat, not the last conversation. Send a message and confirm it is saved as a new history entry.
6. Confirm the chat header says `هم‌سفر` and does not show the generated conversation subject.
7. Open Home repeatedly without sending a message. Confirm no empty conversation rows accumulate in history.
8. With no selected Bale insight records and no tasks, confirm Home counters show ۰ and Important Messages shows an empty state/zero summary.
9. Add a real task from Tasks. Confirm the Home “کار پیش رو” count increments; complete it and confirm the count decrements.
10. Enable cloud Bale analysis only if approved, open/allow a test chat, sync visible messages and wait for WorkManager analysis.
11. Confirm the resulting compact actionable insight appears in Important Messages and increments Home “پیام مهم”. Confirm no fabricated Telegram/Eitaa/Email messages appear.
12. For a `TASK_CANDIDATE`, choose “ذخیره کار”; confirm it becomes a persisted task and the Home pending-task count increments only after that confirmation.
13. Ask the assistant “درباره اپلیکیشن هم‌سفر چی می‌دونی؟”. Confirm it explains modules, says only Bale is operational, and does not describe itself only as a planner.
14. Ask “چه کارهایی دارم؟”. Confirm it uses real task titles/statuses and does not invent tasks.
15. Ask “پیام‌های بله رو خلاصه کن”. Confirm only selected-chat insights are used; if no insights exist, it says so.
16. Verify a disconnected/expired Bale session is not described as an authenticated live connection.
17. Check Logcat. API keys, raw message bodies, sender labels and chat titles must not be logged.

## Known limitations to keep visible

- Only Bale is an operational messenger connector in this build; other plugin catalogue entries are placeholders.
- The chat assistant has product knowledge and live read context, but no general-purpose tool/action layer yet for directly creating tasks, connecting plugins, changing Android permissions, deleting files or launching scans.
- Six-month autonomous behavior learning is not complete.
- WorkManager's 30-minute periodic schedule is inexact and does not scrape Bale in the background. New message capture still depends on foreground visible-DOM sync in Bale WebView.


---

## Source document: `BUILD_VALIDATION_0.9.16.md`

# Build and device validation — Hamsafar 0.9.16

## Environment status

This package was edited from the 0.9.15 Android source. The authoring environment has no Android SDK, Gradle executable or Gradle wrapper JAR. Therefore Gradle sync, Kotlin/Room compilation, unit tests, APK assembly and physical-device installation have **not** been run or verified here.

Local checks that did run: the complete domain Kotlin source set compiled with the standalone Kotlin compiler, and all three embedded Bale DOM JavaScript scripts passed `node --check`. Source-level tests were added for refresh-intent routing, coordinator exclusivity and same-origin route construction. These checks do not substitute for Android compilation or executing Room migrations.

## Android Studio build checks

1. Open the `Hamsafar` folder with JDK 17 and Android SDK Platform 36.
2. Run Gradle Sync.
3. Run `testDebugUnitTest` and `assembleDebug`.
4. Install DEBUG 0.9.16 over 0.9.15 without clearing app data. Verify Room migration 6→7 preserves existing chats, insights, tasks and conversation history.
5. Open Plugins → Bale. Confirm the same full-screen WebView and existing login session are reused. Confirm SSL errors still stop navigation.
6. For every previously selected chat from 0.9.15, open it once manually. This refreshes its encrypted route; the old one-way chat hash cannot reconstruct the route.
7. Select at least two chats. Return Home and send: «برو تو بله و پیام‌های مهم من رو چک کن».
8. Confirm the app opens the existing Bale WebView, visits only selected chats, and shows progress. Confirm unselected chats are not opened.
9. Confirm each captured snapshot is checked against its target chat ID; duplicate messages are ignored; timestamps are never fabricated; messages without valid visible timestamps are not stored.
10. Confirm the one-time WorkManager analyzer starts after the batch. When cloud Bale analysis is disabled, the app must explicitly say that sync occurred without AI analysis.
11. When analysis succeeds, confirm compact insights appear in Important Messages and the assistant appends a summary to the same Home conversation that issued the command. If more than one analyzer batch remains, confirm the assistant report states the pending count and does not claim full analysis.
12. Navigate back from Bale while a batch is running. Confirm the operation is cancelled and no stale route result is committed.
13. Try a disconnected/expired Bale session. Confirm the screen does not report a successful refresh and leaves the user able to sign in.
14. Open Important Messages and tap «بررسی تازه پیام‌های بله». Confirm it uses the same flow and updates the real feed.
15. Test more than 10 selected chats. Confirm the app reports the per-run cap and does not claim every chat was processed.
16. Check Logcat. No API key, cookies, raw message body, sender name, chat title or account identifier may appear.

## Important architecture constraints

- WebView scraping is foreground-only. WorkManager analyzes only locally stored messages; its 30-minute periodic schedule is inexact and does not scrape Bale in the background.
- Only selected and explicitly authorized chats are eligible.
- The app reads rendered visible DOM only. No private Bale API, cookie export, Web Storage inspection, network interception, TLS bypass, CSP/CORS bypass or cross-origin bridge is permitted.
- If a selected chat has no stored route, the app asks the user to reopen it. It must not infer a route from a title or a one-way hash.
- Cloud Bale analysis requires the explicit `hamsafarAiCloudBaleAnalysisEnabled=true` flag. Keep the API key in ignored local `local.properties`; never add it to source control or this archive.

## Device acceptance checklist

- [ ] Migration 6→7 succeeds without data loss.
- [ ] Existing selected chats refresh their encrypted route after one manual reopen.
- [ ] Assistant request navigates to the official Bale WebView.
- [ ] Only selected chats are opened and synced.
- [ ] 0/1/2+ chat outcomes show truthful status.
- [ ] Duplicate prevention and timestamp safety remain intact.
- [ ] Analysis runs only after successful capture and only when opted in.
- [ ] Final assistant summary is appended to the originating conversation.
- [ ] Home does not reset that conversation on return from Bale.
- [ ] Messages screen refresh button uses the same pipeline.
- [ ] No sensitive content appears in logs or telemetry.


---

## Source document: `BUILD_VALIDATION_0.9.17.md`

# Build and device validation — Hamsafar 0.9.17

## Environment status

This source archive was prepared from the available 0.9.16 Android ZIP. The authoring environment does not contain an Android SDK, Gradle executable or Gradle wrapper JAR. Therefore Android Gradle Sync, KSP/Room compilation, unit-test execution, APK assembly, migration execution and physical-device tests have **not** been run or verified here.

Checks that were run:

- All source files under `domain/` compiled with the installed standalone Kotlin compiler 1.9.0 and coroutines JAR.
- Eleven domain test methods (routing, selected-chat authorization, Persian/Latin-digit matching, queue caps and existing assistant-context tests) executed successfully with a local JUnit-compatible runner.
- `BaleAiAnalysisWorker` Kotlin syntax compiled against temporary local WorkManager/application stubs; this does not validate the actual AndroidX WorkManager runtime.
- `RoomBaleSyncRepository`, `BaleSyncDao` and Bale Room entities compiled against temporary local Room annotation stubs; this does not replace KSP/Room schema validation.
- `ArvanBaleChatQueryAnalyzer` Kotlin syntax compiled against temporary local JSON stubs; this does not validate Android's `org.json` runtime behavior.
- All three embedded Bale DOM JavaScript scripts passed `node --check`.
- Migration 7→8 SQL passed an in-memory SQLite smoke test and preserved an existing chat row while adding the nullable cursor and index.

These checks do not substitute for Android compilation, Room schema validation or device testing.

## Android Studio build checks

1. Open the `Hamsafar` folder with JDK 17 and Android SDK Platform 36.
2. Copy the Arvan settings into root `local.properties`; do not add the real key to the archive or source control.
3. For selected-chat cloud analysis, explicitly set `hamsafarAiCloudBaleAnalysisEnabled=true`. It remains false by default because chat contents leave the device when enabled.
4. Run Gradle Sync, `testDebugUnitTest`, and `assembleDebug`.
5. Install DEBUG 0.9.17 over 0.9.16 without clearing app data. Verify Room migration 7→8 preserves chats, selected routes, insights, messages, tasks and conversation history.
6. Confirm the pre-existing Bale login session remains in the isolated WebView profile.
7. Reopen any old selected chat whose encrypted route is missing. Do not rely on a chat title to reconstruct a route.
8. Select at least two chats and keep the Bale WebView screen open. Confirm an initial selected-chat sweep starts after login acknowledgement and subsequent sweeps are requested at an approximately 30-minute interval while the screen remains resumed.
9. Background the app or leave the Bale WebView screen. Confirm the live DOM refresh pauses. Return to the Bale WebView screen and confirm one foreground refresh is requested. WorkManager must not create or drive a WebView.
10. Confirm only selected chats are opened; a targeted request for a named selected channel opens only that chat.
11. Confirm rendered off-screen DOM wrappers can be read when present, but no hidden app state, cookies, Web Storage, network interception or private API is accessed.
12. Confirm valid timestamps are required; missing times are not fabricated.
13. Confirm messages are encrypted in `bale_messages`, duplicates are ignored, and cursor advancement occurs with message insertion.
14. Confirm targeted chat query reads up to 40 raw rows from Room before analysis cleanup and answers only from those rows. If no raw rows remain, it must use selected-chat insights or say no relevant stored data exists.
15. Confirm Worker writes compact encrypted insights and deletes the exact processed raw rows in one transaction. Force a network/JSON failure and confirm raw rows remain.
16. Confirm `lastAnalyzedAtMillis` changes only after successful transactional deletion and the worker rotates fairly across more than 15 selected chats.
17. Revoke a chat while it has pending rows. Confirm the raw queue for that chat is purged transactionally and the worker can no longer process it; compact insights remain until explicit chat/data deletion.
18. Delete a chat and confirm Room foreign-key cascade removes both pending rows and compact insights.
19. Turn cloud analysis off. Confirm WebView capture stays local, no raw message is sent to Arvan, and the queue stops at the 500-per-chat / 2,000-global cap without overwriting existing rows.
20. Open Important Messages after a successful worker run. Confirm it updates from real selected-chat insights and no mock messages appear.
21. Check Logcat and diagnostics. No API key, cookies, message body, sender name, chat title or account identifier may appear.

## Important runtime boundary

The 30-minute WebView refresh is best-effort and only operates while the Bale WebView screen is resumed in the foreground. It does not run while Home is displayed, after the Bale screen is closed, or when the app is killed. WorkManager's 30-minute job analyzes messages already captured in Room; it does not scrape Bale.


---

## Source document: `CHANGELOG.md`

# Hamsafar changelog

## 0.9.17 — Bale temporary queue and targeted AI review (Android only)
- Add encrypted Room staging queue limits and atomic insight/purge/analysis-cursor transaction.
- Add targeted selected-channel routing and direct Room-backed answers before temporary raw rows are purged.
- Add foreground WebView refresh on resume and every 30 minutes while the Bale screen remains active; WorkManager analyzes captured rows only.
- Add fair chat-analysis cursor migration 7→8 and sanitized diagnostics.
- See `CHANGELOG_0.9.17.md`, `BALE_SYNC_ARCHITECTURE_0.9.17.md`, `BUILD_VALIDATION_0.9.17.md` and `BACKEND_DEVOPS_0.9.17.md`.

## 0.9.16 — assistant-triggered Bale refresh (Android only)
- Route explicit live-refresh commands from the main assistant to the existing official Bale WebView.
- Persist selected chat routes encrypted in Room with a non-destructive migration 6→7.
- Load up to 10 previously selected chats sequentially and sync only visible DOM messages; no WebView scraping in WorkManager.
- Wait for the exact one-time WorkManager analysis request, then append the AI summary to the originating conversation.
- Preserve the Home conversation when returning from Bale and add a manual refresh action to Important Messages.
- Keep same-origin HTTPS, isolated WebView profile, SSL cancellation, no cookie extraction and metadata-only telemetry.
- See `CHANGELOG_0.9.16.md`, `BALE_ASSISTANT_ACTION_BRIDGE_0.9.16.md` and `BUILD_VALIDATION_0.9.16.md` and `BACKEND_DEVOPS_0.9.16.md`.


## 0.9.11 — Bale visible timestamp extraction (Android only)
- Read Bale timestamps rendered as short visible text in nested spans/small elements, not only attributes or `<time>` tags.
- Resolve Persian digits, relative date labels, numeric Jalali dates and Persian month-name date separators.
- Search a wider bounded ancestor/sibling range for the nearest visible date separator and inspect final visible metadata lines as a fallback.
- Add metadata-only `timeCandidateCount` and `dateContextCount` diagnostics; never log message bodies.
- Keep the safety rule: messages without a valid timestamp are not stored. No SSL/CSP/CORS restriction was weakened; Android only, no iOS changes. See `BALE_TIMESTAMP_EXTRACTION_0.9.11.md`.

## 0.9.10 — Android Bale sync hardening
- Harden visible-DOM extraction against nested text-node selectors and improve timestamp parsing/diagnostics.
- Fix auto-sync retry scheduling, drop stale snapshots after chat changes, and narrow mutation observation.
- Avoid eager WebView provider lookup from generic telemetry and move profile capability checks off the UI thread.
- Keep SSL/CSP/CORS boundaries intact; no iOS files changed. See `CHANGELOG_0.9.10.md`.

## 0.9.9 — Automatic Bale chat detection and live visible-DOM refresh
- Detect the currently open chat from Bale's `/chat?uid=...` URL observed in the supplied device Logcat.
- Add SPA `pushState` / `replaceState` / `popstate` detection and a bounded MutationObserver for rendered message changes; no polling loop.
- Automatically grant permission to a chat the user opens, mark it as active, perform an initial visible-DOM sync, and refresh on message mutations with throttling and Room deduplication.
- Clear the active-chat indicator when the user leaves the conversation; keep explicit checkbox revocation and deletion.
- Optimize visible-message extraction to a bounded message container/tail and reduce the fallback chat-discovery scan.
- Preserve strict WebMessageListener origin checks, isolated Bale profile, SSL cancellation, and no cross-origin/CSP/CORS bypass.
- See `CHANGELOG_0.9.9.md`, `CURRENT_STATUS.md`, and `BALE_ROUTE_DETECTION_0.9.9.md`.


## 0.9.15 — App-aware assistant and real dashboard data (Android only)
- Open a fresh Home conversation on every Home entry; do not restore the last chat or persist empty drafts.
- Remove generated conversation subjects from Home and Planner chat headers.
- Add comprehensive Hamsafar product knowledge and live application state to the assistant context.
- Feed the assistant real Bale connection/selection/insight state, pending task count, task details for task queries and Google Calendar authorization status; selected-chat counts use a lightweight Room query and titles decrypt only on explicit inspection requests.
- Replace Home and Important Messages mock counts/data with selected, non-expired Bale insights and Room-backed task counts.
- Remove sample Tasks rows; empty task storage now displays zero and an empty state.
- Show Bale task candidates as user-confirmable suggestions; direct chat still never creates tasks automatically.
- See `CHANGELOG_0.9.15.md`, `AI_APP_AWARE_CONTEXT_0.9.15.md` and `HOME_AND_MESSAGES_REAL_DATA_0.9.15.md`.

## 0.9.8 — Bale visible-DOM sync and retention foundation
- Connected the existing full-screen Bale WebView click listener to encrypted Room storage, visible-DOM sync, duplicate prevention and message readback.
- Added compact encrypted insight/retention contract and non-destructive DB migration 5→6.
- Removed the rotating home composer sweep; made ambient background static and cached calendar lookups.
- See `CHANGELOG_0.9.8.md`, `CURRENT_STATUS.md` and `BALE_VISIBLE_DOM_SYNC_0.9.8.md`.

## 0.9.7 — ScanScreen background import
- Added the missing `androidx.compose.foundation.background` import used by the scan attention indicators.

## 0.9.6 — Android Studio Build Fixes
- Fixed Compose imports, Canvas size shadowing, semantic selected-name collision, and Material 3 Typography construction reported in the 0.9.5 build output.
- See `CHANGELOG_0.9.6.md` for the file-by-file corrections and validation limits.

## 0.9.5 — Settings, Important Messages & Hamsafar Loading
- Added reference-aligned Settings and Important Messages Compose screens with mock repositories and ViewModels.
- Added typed important-message models, semantic filters, platform/type cards, and a prefilled task-creation bottom sheet using extracted deadlines.
- Added the native gold Hamsafar loading screen, branded compact loading indicators, and reduced-motion support.
- See `CHANGELOG_0.9.5.md` for details and validation limits.

## 0.8.1 — Storage UI & Voice Dictation
- Reworked app-storage cards to separate total size, app binary, data and cache with readable Persian units.
- Clarified inactivity indicators as user-review suggestions; app management remains in Android Settings.
- Connected the existing microphone action to Android speech recognition with `fa-IR` requested.
- Speech results are inserted into the editable Home/Planner draft and are never auto-sent.
- Documented speech-provider privacy behavior and the remaining device/language availability dependency.

## 0.8.0 — Smart Scan & History Filtering
- Hide empty and assistant-only conversations from the drawer history; keep their local rows intact.
- Add actual storage and RAM snapshots, per-app storage/usage reporting with optional Usage Access, and risk-indicator review.
- Add user-selected folder scanning and confirmed deletion for files in that folder.
- Change the visible logo wordmark to Hamsafar; defer AI model and Agent work.


## 0.7.1 — AURA, Navigation & Performance
- Replaced the standalone drawer new-chat row with the Home destination; a + action beside conversation history now starts a new conversation.
- Added the supplied AURA identity as a native Compose Canvas logo with animated hexagon, star, connector nodes and gold glow.
- Reused the AURA mark in the home hero, drawer brand and history/planner/memory/summary/Calendar loading states.
- Respects Android animator/reduced-motion settings and adds no WebView, external font or network dependency for the logo.
- Home observes a lightweight pending-task count instead of decrypting the entire task list just to render a count.
- Legacy task-title encryption is guarded against repeated execution within a process and remains on Dispatchers.IO.
- Retained Room TRUNCATE journal mode and SQLite secure-delete; database schema remains version 3 and no destructive migration was added.

## 0.7.0 — Conversation Intelligence Foundation
- Added collapsible conversation history to the sidebar with pinned/recent sections, title search over loaded items, and on-demand pagination.
- Added open, pin/unpin, rename and delete conversation actions.
- Added non-destructive Room migration 2→3 for pin metadata, encrypted summaries and conversation-context links.
- Replaced parent conversation `REPLACE` persistence with Room `@Upsert` to prevent accidental cascading deletion of child messages.
- Added local extractive conversation summaries with explicit labelling; no LLM or network service is used.
- Encrypted summary text with AES-GCM and source-bound AAD.
- Added explicit preview and confirmation before attaching a source summary to an existing or new conversation.
- Attached summaries are passed to `AssistantInput`; the current rules engine does not yet reason over them.
- Deleting a source conversation cascades to its summaries and context links; new source messages invalidate stale summaries.
- Added 100-message recent loading and 100-message older-page retrieval in the planner.
- History and planner data loading are deferred until the relevant UI is opened to reduce startup work.
- Added unit and instrumentation tests for summary extraction, safe upsert and foreign-key cleanup.

## 0.6.1 — Secure memory context and authentication foundation
- Assistant processing now loads a bounded set of recent messages and only enabled, user-controlled preferences and memory facts.
- Current message is excluded from historical context to avoid duplicate prompt content.
- Memory remains explicit opt-in; no automatic inference or silent memory writes were added.
- Added encrypted DataStore storage for device-local OTP session metadata using Android Keystore-backed AES-GCM.
- Added random per-installation identifier; it is not a hardware identifier or an authentication factor.
- Added session evaluation and activity refresh use cases for the seven-day inactivity policy.
- Foreground activity refreshes metadata only when a previously OTP-verified local session remains valid.
- Added input size limits and atomic message/conversation timestamp persistence.
- Added authentication design and updated security threat model.
- OTP UI and real OTP verification remain deferred to the final authentication milestone.

## 0.6.0 — Secure Memory & Identity Foundation
- Added AES-256-GCM field encryption backed by Android Keystore.
- Added encrypted Room persistence for conversations, messages, preferences and memory facts.
- Added migration for task-title encryption and legacy title cleanup.
- Added memory management UI with opt-in add, enable/disable, delete and clear controls.
- Added separate conversation-history deletion.
- Connected Planner chat history to encrypted local persistence.
- Added seven-day inactivity OTP policy and unit tests; login UI/server verification intentionally deferred.

## 0.5.0 — Architecture Foundation
- Added Android-independent domain models, repository contracts and use cases.
- Unified task persistence behind one domain TaskRepository contract.
- Added TaskEntity/domain mapper; Room entities no longer leak into feature screens and ViewModels.
- Added AppContainer and manual ViewModel factories.
- Converted TaskViewModel and ThemeViewModel to plain ViewModel dependencies.
- Moved AssistantEngine contract to Domain and rules implementation/parser to `engine.rules`.
- Added explicit ConfirmPlannerProposal use case.
- Added contracts for local conversations and user memory as extension points.
- Moved Google Calendar access behind CalendarRepository, in-memory CalendarSession and calendar use cases; CalendarScreen now delegates work to CalendarViewModel.
- Added unit tests for task use cases.

## 0.4.0
- Added replaceable AssistantEngine contract and PlannerViewModel.
- Added multi-task extraction from one Persian message.
- Added parser coverage for Persian/Arabic digits, half-hour/afternoon times, weekdays and numeric IDs in task titles.
- Moved parsing off the main thread.
- Reduced background rendering work without changing the approved visual design.
- Improved Google Calendar pagination, all-day event parsing and task-linked event upsert to reduce duplicates and keep existing events updated.

## 0.3.0
- Added Room-backed tasks, local reminders, calendar views and optional Google Calendar integration.

## 0.9.2 — Bale incremental sync pilot
- Added user-triggered rendered-DOM chat candidate discovery and manual chat selection in the isolated Bale WebView.
- Added bounded first sync (30 newest rendered messages) and subsequent per-chat incremental sync with timestamp cursor, five-minute overlap and duplicate suppression.
- Added Room 3→4 migration and AES-GCM encryption for imported Bale chat titles, senders and message bodies.
- Reduced animated work behind the Bale WebView and handled WebView renderer termination without relaxing TLS validation.
- DOM compatibility remains experimental and requires on-device testing against the current Bale web UI.


## 0.9.3 — Full-screen Bale pilot and opt-in diagnostics
- Full-screen isolated Bale WebView and click-to-allow chat selection.
- Stable chat identity only; no title fallback; SSL validation remains strict.
- Opt-in hub analytics and sanitized technical diagnostics with offline queue and HTTPS WorkManager uploader.
- FastAPI telemetry ingestion and admin aggregate endpoints.
- No model runtime and no automatic 30-minute background chat review in this validation milestone.


## 0.9.12 — Arvan AIaaS integration (Android)
- Added OpenAI-compatible Arvan Chat Completions HTTP adapter with the documented `apikey` authorization scheme.
- Added provider-neutral `ChatCompletionGateway` and connected it to `AssistantEngine` when DEBUG credentials are configured.
- Structured assistant output can produce task proposals; the user must confirm before saving.
- Added opt-in Arvan analysis for already stored, user-approved Bale conversations using bounded WorkManager batches.
- Compact useful insights are encrypted in Room; successfully analyzed raw messages are deleted atomically, while failed analysis preserves source messages.
- Added local setup template and setup guide. No real key, model name or Endpoint ID is included.
- RELEASE builds disable direct Arvan credentials.


## 0.9.13 — Arvan shared gateway compatibility
- Added exact HTTPS host allowlist support for `api.arvancloudai.ir` while retaining `arvancloudai.ir`.
- Updated configuration example to `https://api.arvancloudai.ir/v1` and model `Gemini-2.5-Flash`.
- Client automatically appends `/chat/completions`; no API key is included.
- Live API call and Android build remain unverified until the user configures a key and builds on Android Studio.


## 0.9.14 — Main chat routing and Bale insight context
- Main-screen composer now sends through the shared conversation ViewModel and displays replies on the main screen without navigating to the planner route.
- Direct user chat no longer extracts or displays task proposals; personal tasks are created manually from “کارهای من”.
- Explicit Bale/message queries load only compact insights from selected chats into the AI context. Raw stored message bodies are not injected into chat prompts.
- Added `MESSAGE_SUMMARY` as a compact per-batch insight type so the assistant can summarize relevant analyzed conversation content.
- Added tests for selected-chat-only insight forwarding and for ignoring task fields in direct-chat responses.
- Build and device validation remain pending in Android Studio; see `BUILD_VALIDATION_0.9.14.md`.


---

## Source document: `CHANGELOG_0.7.1.md`

# Hamsafar 0.7.1 — AURA, Navigation & Performance

## UI and navigation
- Removed the standalone “چت جدید” navigation drawer row.
- Made “صفحه اصلی” the first drawer destination.
- Added a dedicated + action beside the collapsible conversation-history header; it creates a fresh local conversation and opens the planner.
- Added a compact AURA mark to the drawer brand header.

## AURA identity
- Recreated the supplied AURA SVG mark as a native Jetpack Compose Canvas component.
- Preserved the gold hexagon, inner frame, six connector lines/nodes and central four-point star.
- Added intro-draw, node-pop, breathing, star-rotation and glow animation.
- Honors Android animator/reduced-motion settings.
- Reused the mark in the home hero and loading states for history, planner, memory, summary generation and Google Calendar sync.
- No WebView, external font, network request or third-party animation runtime is required.

## Performance and storage
- Home now observes a lightweight Room count query for incomplete tasks rather than collecting and decrypting the entire task list just to show a badge.
- Legacy task-title encryption is guarded by a process-level mutex and only runs once per process; it remains on Dispatchers.IO.
- Task list decryption remains lazy until a screen that needs full task records subscribes.
- Retained Room TRUNCATE journal mode and SQLite secure-delete to prioritize data-remanence protection; no database schema change or destructive migration was added.

## Compatibility and data safety
- Database schema remains version 3; no destructive migration was added.
- Existing Room 1→2 and 2→3 migrations are unchanged.
- Application ID remains `com.hamsafar.app`.
- Version code 9 / version name 0.7.1.

## Verification
- Static source checks and repository/test wiring reviewed in this environment.
- Android Gradle build and device runtime cannot be verified here because Android SDK/Gradle are not installed in the build environment. Run `testDebugUnitTest`, `connectedDebugAndroidTest`, and `assembleDebug` in Android Studio before installing.


---

## Source document: `CHANGELOG_0.8.0.md`

# Hamsafar 0.8.0 — Smart Scan

## Included
- Conversation history now includes only conversations with at least one USER message.
- Added a device scan feature for storage usage, RAM availability, installed-app storage and usage age, and security risk indicators.
- Added user-selected folder scanning through Android Storage Access Framework.
- Added file age / executable-extension indicators and user-confirmed deletion for files in the selected folder.
- Added Android Usage Access explanation and Settings entry point for per-app usage/storage details.
- Updated the visible logo wordmark from AURA to Hamsafar while preserving the original animated mark.

## Privacy and security boundaries
- No `QUERY_ALL_PACKAGES` permission.
- No `MANAGE_EXTERNAL_STORAGE` permission.
- App visibility is limited to launcher apps through a `<queries>` intent.
- Folder scanning is limited to a directory explicitly selected by the user.
- Deletion is only attempted for files inside that user-selected directory and only after confirmation.
- App uninstalling is not automated; the app's Android settings page is opened so the user remains in control.
- The security check reports observable risk indicators. It is not a full antivirus engine and does not claim to prove that a file or app is malware-free.

## Database
- No Room schema changes and no destructive migration.
- Conversation history filtering is performed by SQL `EXISTS` against `chat_messages.role = 'USER'`.


---

## Source document: `CHANGELOG_0.8.1.md`

# Hamsafar 0.8.1 — Storage UI & Voice Dictation

## Changes
- Reworked per-app storage cards into a readable hierarchy: total size, app size, user data, cache, last-use date and review recommendation are displayed separately.
- Localized detailed app-size values with Persian unit names and Persian numerals.
- Clarified that inactive-app labels are review suggestions only; app removal remains under Android's App Info screen and under the user's control.
- Connected the existing microphone action to Android's speech-recognition activity with `fa-IR` as the requested language.
- Recognized speech is inserted into the current composer draft on Home or Planner; it is not sent automatically and remains editable before sending.
- Added user-facing information that speech is processed by the device's configured recognition provider. Hamsafar does not store raw audio or send it to a Hamsafar backend.
- Graceful feedback is shown if no speech-recognition activity is installed or no text is recognized.

## Privacy and platform notes
- This implementation delegates audio capture and recognition to Android's configured speech-recognition activity. That provider may process audio online depending on device settings and provider behavior.
- Hamsafar itself does not request `RECORD_AUDIO` for this intent-based flow and does not persist audio.
- Persian recognition availability depends on the installed speech provider and its language support.
- The user must review and press Send; transcription is never auto-submitted.

## Verification
- Source-level changes and call-site wiring reviewed.
- A full Android Gradle build and device-level Persian speech test still require Android Studio/SDK and the target device.


---

## Source document: `CHANGELOG_0.9.0.md`

# 0.9.0 — Connector foundation and Bale login pilot

- Added generic plugin connection domain contracts and encrypted local metadata storage.
- Added seven-day inactivity policy and tests.
- Added isolated Bale WebView profile using AndroidX WebKit multi-profile support.
- Added strict HTTPS top-level host allowlisting and WebView hardening.
- Added Bale login confirmation and explicit chat-selection-pending screen.
- Expanded the Plugins screen to all 20 requested services; only Bale is enabled in this pilot.
- No chat scraping, credential extraction, cookie export, message sync, or Agent/model work is included.


---

## Source document: `CHANGELOG_0.9.1.md`

# 0.9.1 — Bale connector pilot fixes

- Corrected the chat-selection screen so it distinguishes page loading and the user's manual acknowledgement from server-verified authentication.
- Clarified that the public Bale Bot API is bot-scoped and does not provide a documented personal-account dialog/history endpoint.
- Updated connector labels, callback names and the persisted state name to describe manual acknowledgement accurately; existing 0.9.0 `LOGIN_CONFIRMED` metadata is read compatibly.
- Changed the Bale WebView surface from transparent to opaque to reduce unnecessary alpha compositing on affected mobile GPU drivers.
- Kept the strict HTTPS host allowlist and SSL error cancellation; no CSP bypass, DOM scraping, cookie extraction, or undocumented API calls were added.
- Android build/device verification remains pending because this environment has no Android SDK or Gradle installation.


---

## Source document: `CHANGELOG_0.9.10.md`

# هم‌سفر ۰٫۹٫۱۰ — سخت‌سازی همگام‌سازی بله (Android)

## اصلاح Build پس از سخت‌سازی
- رفع خطای کامپایل در `BaleChatSelectionViewModel.kt` با نگه‌داشتن exception در پارامتر `catch`؛ تشخیص کد خطای DOM و خواندن `message` اکنون از همان exception انجام می‌شود.

## اصلاح استخراج پیام‌ها
- انتخابگرهای DOM دیگر spanهای داخلی مثل `message-text` را به‌عنوان پیام مستقل در نظر نمی‌گیرند؛ تلاش می‌شود wrapper اصلی پیام حفظ شود تا زمان و شناسه پیام از دست نرود.
- شناسایی wrapperها به الگوهای متداول `message-item`، `message-bubble`، `message-row` و شناسه‌های پایدار پیام گسترش یافت.
- استخراج زمان از `datetime`، `data-timestamp`، `data-time`، `title`، `aria-label` و عناصر `time` انجام می‌شود.
- ارقام فارسی و عربی، timestamp ثانیه/میلی‌ثانیه، تاریخ ISO، تاریخ شمسی عددی و زمان ساعت/دقیقه با برچسب تاریخ مجاور پشتیبانی می‌شوند.
- اگر متن پیام پیدا شود اما زمان معتبر در دسترس نباشد، پیام با زمان جعلی ذخیره نمی‌شود؛ علت دقیق به کاربر و Logcat گزارش می‌شود.
- تعداد wrapperهای پیدا‌شده، عناصر قابل مشاهده، متن‌های قابل خواندن، زمان‌های معتبر و پیام‌های استخراج‌شده بدون محتوای پیام ثبت می‌شود.

## اصلاح همگام‌سازی خودکار
- اشکال تعامل retry با throttle سه‌ثانیه‌ای برطرف شد؛ تلاش مجدد دیگر بلافاصله توسط throttle حذف نمی‌شود.
- تلاش‌های مجدد محدود و با فاصله‌های افزایشی انجام می‌شوند و فقط تا وقتی همان گفتگو فعال است ادامه دارند.
- نتیجه استخراجی که پس از تعویض گفتگو برمی‌گردد کنار گذاشته می‌شود و به گفتگوی اشتباه ذخیره نمی‌شود.
- خطاهای خالی/نامعتبر به علت‌های مشخص مانند نبود route، نبود message node، نبود متن یا نبود زمان تفکیک می‌شوند.

## بهینه‌سازی Android و تشخیص خطا
- مشاهده تغییرات متنی DOM به ناحیه اصلی گفتگو محدود شده و observer سراسری فقط تغییرات ساختاری را می‌بیند.
- بررسی پشتیبانی Multi-profile در پس‌زمینه IO اجرا می‌شود، نه روی Main Thread.
- Telemetry عمومی دیگر برای هر رویداد `WebView.getCurrentWebViewPackage()` را فراخوانی نمی‌کند؛ این فراخوانی می‌توانست Chromium/WebView را حتی قبل از بازکردن بله مقداردهی کند.
- پیام‌های تکراری CSP/CORS شناخته‌شده بله در Telemetry محدودسازی زمانی دارند و با شدت informational ثبت می‌شوند.
- Logcat با tag برابر `HamsafarBale` فقط کد خطا و شمارنده‌های بدون محتوای پیام را ثبت می‌کند.

## امنیت و دامنه تغییر
- فقط سورس Android تغییر کرده است؛ هیچ فایل یا تنظیم iOS تغییر نکرده است.
- SSL validation همچنان سخت‌گیرانه است؛ گواهی نامعتبر لغو می‌شود.
- CSP/CORS بله دور زده نمی‌شوند و هیچ دسترسی به کوکی، Web Storage، API خصوصی، ترافیک شبکه یا DOM پنهان اضافه نشده است.
- خطاهای `GPUAUX Null anb` و دسترسی به propertyهای vendor از درایور/سیستم‌عامل دستگاه می‌آیند؛ از داخل برنامه قابل رفع قطعی نیستند و شتاب‌دهی سخت‌افزاری را کورکورانه غیرفعال نکردیم.

## اعتبارسنجی
- JavaScript تزریق‌شده با `node --check` بررسی شد.
- یک harness محلی، استخراج wrapper دارای `data-message-id` با span داخلی `message-text` و زمان فارسی را بررسی کرد.
- Build واقعی Android، تست‌های Gradle/Room و تست روی گوشی هدف در این محیط قابل اجرا نبودند؛ باید در Android Studio و روی دستگاه انجام شوند.


---

## Source document: `CHANGELOG_0.9.12.md`

# Hamsafar 0.9.12 — Arvan AIaaS integration (Android only)

## Added
- Arvan AIaaS OpenAI-compatible Chat Completions client using HTTPS and `Authorization: apikey <KEY>`.
- Provider-neutral `ChatCompletionGateway` for future private-server or on-device implementations.
- Arvan `AssistantEngine` integration for planner chat, Persian responses and structured task proposals that remain subject to user confirmation.
- Arvan `BaleMessageAnalyzer` for bounded batches from user-selected chats already stored in Room.
- WorkManager immediate and inexact 30-minute analysis scheduling, guarded by a separate cloud-Bale opt-in setting that defaults OFF.
- Strict insight payload allowlist, source-message ID validation, encrypted compact insight storage and atomic deletion of successfully classified raw messages. Failed or malformed analysis preserves source messages.
- `AI_CONNECTION_SETUP.md`, `local.properties.ai-example` and `BUILD_VALIDATION_0.9.12.md`.

## Security and scope
- No API key, Endpoint ID or real model configuration is included.
- Credentials are read from ignored `local.properties` and injected into DEBUG only. RELEASE overrides the direct AI key and flags to empty/false. A debug APK can still expose its key; this is personal testing only.
- Direct planner chat may send its prompt and bounded context to Arvan when enabled. Bale messages are sent only when the separate cloud-analysis flag is explicitly enabled.
- WorkManager analyzes only messages already extracted from visible Bale DOM; it does not fetch new messages from a closed WebView.
- Bale task candidates are stored as insights, not silently converted into tasks. A user review/approval UI and the six-month behavior-learning algorithm remain future work.

## Validation status
- No Android SDK/Gradle wrapper is available in the authoring environment; compilation, APK assembly, live endpoint calls and device tests are not claimed as verified. See `BUILD_VALIDATION_0.9.12.md`.


---

## Source document: `CHANGELOG_0.9.13.md`

# Hamsafar 0.9.13 — Arvan shared gateway compatibility

- Added exact HTTPS host allowlist support for `api.arvancloudai.ir` while retaining `arvancloudai.ir`.
- Updated the local configuration example for the user-provided base URL `https://api.arvancloudai.ir/v1`.
- Set the example model to `Gemini-2.5-Flash`; the model is sent in the Chat Completions request body.
- The client appends `/chat/completions` automatically. Do not include that suffix in `hamsafarAiBaseUrl`.
- No API key is included. No live request or Android build is claimed as verified.


---

## Source document: `CHANGELOG_0.9.14.md`

# Hamsafar 0.9.14 — Main chat routing, chat-only behavior, and Bale insight context

## Fixes

- The composer on the main screen now sends through the existing `PlannerViewModel` and displays the conversation on the main screen. Sending a message no longer navigates to the planner route or creates a new conversation for every message.
- Direct chat is conversational only. The local fallback no longer parses arbitrary user text as tasks, and the Arvan chat prompt/parser ignore task fields. The chat UI therefore does not show automatic “register as task” suggestions for direct user messages. Personal tasks remain manually created from “کارهای من”.
- Bale background analysis remains a separate pipeline. When a user explicitly asks about Bale/messages, `ProcessAssistantMessage` loads only compact insights from selected Bale chats and passes those insights to the AI. Raw imported message bodies are not copied into the chat prompt. If no selected chats or no analyzed insights exist, the AI is instructed to say so instead of claiming access or inventing content.

## Files changed

- `feature/home/HomeScreen.kt`
- `ui/HamsafarApp.kt`
- `domain/model/AssistantModels.kt`
- `domain/usecase/ProcessAssistantMessage.kt`
- `engine/ai/ArvanAssistantEngine.kt`
- `engine/rules/RuleBasedAssistantEngine.kt`
- `feature/planner/PlannerViewModel.kt`
- `app/AppContainer.kt`
- Unit tests for Bale insight context and task-free direct chat parsing

## Bale cloud-analysis opt-in

The WorkManager analyzer still requires the explicit debug build property `hamsafarAiCloudBaleAnalysisEnabled=true`. This is intentionally separate from enabling the general Arvan chat API because selected Bale message text is sent to the configured cloud model for analysis. See `BALE_INSIGHTS_CHAT_CONTEXT_0.9.14.md`.

## Validation status

Source-level changes and unit tests were added. This environment has no Gradle executable, Gradle wrapper JAR, or Android SDK, so Gradle sync, Kotlin compilation, unit-test execution, APK assembly, and device testing have **not** been run or verified here. Run the checks in Android Studio before installing.


---

## Source document: `CHANGELOG_0.9.15.md`

# Hamsafar 0.9.15 — app-aware assistant, fresh home chat, and real dashboard data

## User-reported issues addressed

1. Home previously called `openLatestConversationIfNeeded()`, which restored the last saved chat. Home now prepares a fresh conversation each time the Home route is entered. The Room conversation row is created lazily when the first message is sent, so opening Home repeatedly does not fill history with empty chats.
2. The chat header no longer renders the conversation's generated subject. Home and Planner display the fixed product identity `هم‌سفر`; the internal title remains available for conversation history only.
3. The assistant now receives a product knowledge map and a live, bounded application snapshot. It knows the current modules, actual connector status, selected Bale chat count, actionable insight count, pending task count, task details when asked, and Google Calendar authorization state.
4. The home dashboard's important-message count now comes from non-expired actionable insights in selected Bale chats. The upcoming-task count comes from the actual Room task repository. Fabricated defaults (`10` messages and `4` tasks) have been removed.
5. The Important Messages screen now observes AI insights from selected Bale chats rather than four hard-coded sample messages. Task candidates, reminders, commitments, decisions and follow-ups appear as actionable insights; the user explicitly confirms before a candidate becomes a saved task.
6. The Tasks screen no longer inserts sample tasks when the database is empty. Empty state and counters reflect the real database.
7. The Plugins header count reflects the current Bale connection state instead of always showing one connected service.

## Assistant knowledge and safety boundaries

- The system prompt describes the real Home, Planner, Tasks, Important Messages, Plugins, Bale, Google Calendar, Scan and Memory modules.
- It explicitly distinguishes the one operational connector (Bale) from placeholder catalogue entries.
- It documents the selected-chat data path: visible WebView messages → encrypted `bale_messages` staging → optional WorkManager/Arvan analysis → encrypted compact `bale_insights` → deletion of successfully processed raw rows.
- The main chat receives only compact insights for explicit message-related requests, never raw imported Bale message bodies.
- The assistant receives actual pending-task counts and, for task-related requests, up to 20 real task records.
- The offline RuleBasedAssistantEngine now answers basic product-capability, task-list and available Bale-insight questions without pretending to have cloud-model reasoning.
- Generic chat turns read selected-chat counts through a lightweight Room query; chat titles are decrypted only for explicit message-inspection requests to avoid unnecessary work.
- The prompt does not claim that chat can directly mutate tasks, connect plugins, change permissions, or run a scan. Those actions still use their respective app screens until a dedicated tool/action layer is implemented.
- Automatic six-month behavior learning is not claimed as complete. Only enabled user memory and explicitly analyzed non-sensitive insights are available.

## Database and migration

- No Room schema change. Database version remains 6.
- Added read-only Room queries over `bale_insights` joined to selected `bale_chats` for live dashboard counts and the Important Messages feed.
- Existing encrypted data, WebView profile, conversation history and Bale selections are preserved.

## Version

- `versionCode = 27`
- `versionName = 0.9.15`

## Validation

Source-level edits and tests were added. This authoring environment has no Android SDK, Gradle executable, or Gradle wrapper JAR; Gradle sync, Kotlin/Room compilation, unit-test execution, APK assembly and device tests have **not** been run. See `BUILD_VALIDATION_0.9.15.md` before installation.


---

## Source document: `CHANGELOG_0.9.16.md`

# Hamsafar 0.9.16 — explicit Bale refresh from the assistant (Android only)

## What changed

1. A direct request such as «برو تو بله و پیام‌های مهم من رو چک کن» is now recognized as an app action, not sent to the language model as an ordinary question. The assistant asks the app to open the existing official Bale WebView.
2. The same isolated WebView/profile is reused. The app loads only conversations the user previously selected and authorized, one at a time, and reads only rendered visible DOM messages. No cookies, Web Storage, hidden app state, private API, network interception or cross-origin bridge is used.
3. Selected chat routes are now stored encrypted in Room. Database migration 6→7 adds nullable encrypted route columns without deleting old chats, messages or insights. Existing selected rows created before 0.9.16 have no recoverable route because the old database stored only a one-way hash; the user must open each such chat once in Bale to refresh its route.
4. After visible-message sync, the app schedules the existing opt-in WorkManager analysis and waits for that exact work request before asking the assistant to summarize newly stored insights. The analyzer selects the newest bounded message batch first, restores chronological order for model context, and reports any remaining unanalyzed message count instead of claiming the entire backlog was reviewed. Raw message bodies remain encrypted in temporary staging and are deleted only after a successful atomic analysis commit.
5. The assistant's final response is appended to the same conversation that requested the refresh. Returning from the Bale WebView preserves that Home conversation instead of starting a blank one.
6. Important Messages now has a «بررسی تازه پیام‌های بله» action. It runs the same selected-chat foreground refresh; the feed continues to be driven by real encrypted insights.
7. Metadata-only progress/status and operational report fields were added. Message bodies, sender names, chat titles, cookies and API keys are not written to telemetry or Logcat.

## Backend / DevOps boundaries

- No new server endpoint is required for this step. The current Arvan API configuration remains in ignored developer-local `local.properties`; no key or endpoint credential is included in this archive.
- WorkManager runs AI analysis of already captured local messages only. It does not instantiate a WebView or scrape Bale while the app is closed. Its 30-minute periodic schedule remains inexact.
- The DEBUG Arvan client and cloud Bale analysis remain independently configurable. RELEASE builds continue to disable embedded developer API credentials.
- Existing strict HTTPS host allowlist, isolated WebView profile, third-party-cookie restriction, no mixed content and SSL-error cancellation remain unchanged.

## Known limitations to validate

- The batch refresh handles at most 10 selected chats per request.
- Previously selected chats with no encrypted route (pre-0.9.16 rows) must be opened once manually after upgrade. The app will not guess a route from a chat title or a one-way hash.
- If Bale requires login again, the refresh remains on the WebView screen and reports that the user must sign in; it does not claim success.
- This is Android-only. No iOS files were changed.

## Version

- `versionCode = 28`
- `versionName = 0.9.16`

## Validation

Source-level tests were added for refresh-intent routing and same-origin route construction. The environment used to prepare this archive does not contain Android SDK, Gradle executable or Gradle wrapper JAR; Gradle compilation, Room migration execution, APK assembly and physical-device tests have not been run. See `BUILD_VALIDATION_0.9.16.md` and `BACKEND_DEVOPS_0.9.16.md`.


---

## Source document: `CHANGELOG_0.9.17.md`

# Hamsafar 0.9.17 — Bale temporary queue, analysis and targeted chat queries

## Android changes

1. **Room staging queue:** captured Bale messages remain encrypted in `bale_messages` as temporary pending rows. Added 500-per-chat and 2,000-global queue caps; reaching a cap stops capture without overwriting queued messages.
2. **Atomic analysis lifecycle:** successful analyzer batches insert encrypted compact insights, delete exactly the processed raw message IDs and update `lastAnalyzedAtMillis` in one Room transaction. Failed validation/provider calls leave raw rows intact.
3. **Room migration 7→8:** adds nullable `lastAnalyzedAtMillis` and index without dropping existing data.
4. **Fair worker scheduling:** analysis skips chats with empty queues, prioritizes pending work and rotates by the last successful analysis timestamp. One-time WorkManager requests append instead of replacing/cancelling an active batch.
5. **Targeted channel routing:** a question naming a discovered channel/group resolves to its exact selected chat ID. Unselected chats are not opened. A targeted refresh only opens that chat.
6. **Direct DB-backed answer:** when cloud analysis is explicitly enabled, a separate `ArvanBaleChatQueryAnalyzer` reads up to 40 messages from that selected chat's temporary Room queue before the analyzer worker purges them. If no raw rows remain, the assistant falls back to selected-chat compact insights.
7. **Foreground auto refresh:** after Bale login acknowledgement and on return to the Bale WebView screen, one selected-chat refresh is requested. While the Bale WebView screen remains resumed in the foreground, another refresh is requested every 30 minutes. Up to 15 selected chats are visited per batch.
8. **Rendered DOM coverage:** extraction considers rendered, non-hidden message wrappers, including mounted wrappers outside the viewport. It still does not inspect hidden app state or force-scroll the user's chat.
9. **Telemetry:** added sanitized batch and targeted-query outcome codes with counts only.

## Security and privacy

- The cloud analysis flag remains OFF by default. Turning it on sends approved selected-chat message content to the configured Arvan provider.
- The diagnostics FastAPI backend never receives message bodies, sender names, chat titles, provider routes, cookies or WebView storage.
- The app does not bypass SSL, CSP, CORS or Bale origin checks.
- WebView scraping is not performed by WorkManager and does not run when the app is closed or the Bale WebView screen is not foreground/resumed.

## Version

- `versionCode = 29`
- `versionName = 0.9.17`
- Room schema version = 8

## Validation

The standalone domain Kotlin source set compiled; targeted channel matcher execution passed; all embedded Bale DOM JavaScript scripts passed `node --check`; the targeted query analyzer compiled against temporary JSON stubs. Android Gradle/KSP/Room build, instrumentation migration, APK assembly and physical-device tests have not been run because Android SDK and Gradle wrapper tooling are unavailable in the authoring environment. See `BUILD_VALIDATION_0.9.17.md`.


---

## Source document: `CHANGELOG_0.9.2.md`

# Hamsafar 0.9.2 — Bale visible-DOM pilot and incremental sync

## Added
- A Bale chat discovery flow based only on visible, rendered DOM elements on `https://web.bale.ai`.
- Manual selection of discovered chat candidates; candidates are intentionally labeled as candidates because Bale's live DOM structure can change and generic selectors may also find non-chat controls.
- A user-confirmed, one-chat-at-a-time sync action. The user must open the selected conversation in the embedded Bale page before requesting a sync.
- A bounded initial import of at most the 30 newest messages currently rendered by the Bale web UI.
- Subsequent incremental sync over rendered message nodes newer than the saved cursor (with a five-minute overlap) and deterministic SHA-256 message IDs to ignore duplicates.
- Separate Room tables for Bale chats and messages, with a 3→4 migration.
- AES-GCM encryption of chat titles, sender labels, and message bodies using Android Keystore-backed `LocalDataCipher` and per-record associated data.

## Security and behavior
- No Bale API, private endpoint, network interception, cookie extraction, local-storage inspection, or JavaScript bridge is used.
- JavaScript evaluation is initiated only by an explicit user action and checks the exact `https://web.bale.ai` origin.
- Only rendered DOM elements that are not CSS-hidden or aria-hidden are considered; off-screen elements already rendered by the web UI can be included. Messages without a usable timestamp are skipped.
- Sync is foreground/manual; no background scraping or automatic scrolling is performed.
- Disconnecting the Bale WebView profile does not automatically delete already imported local messages; those remain encrypted in Room until the user deletes local data or uninstalls the app.

## WebView stability
- Replaced the animated blurred background behind the Bale WebView with a static theme background to reduce continuous GPU/composition work.
- The login screen now marks the page as loaded only for the allow-listed Bale origin and handles WebView renderer termination without accepting SSL errors.
- SSL certificate errors continue to be cancelled; certificate validation is never bypassed.

## Known limitation
Bale's web UI is not a documented DOM integration contract. Chat/message selectors are best-effort heuristics. The first device test must confirm whether this Bale web build exposes stable visible message containers and timestamps. If no candidates/messages are found, the screen reports that rather than claiming successful extraction.

## Build status
Source-level checks only. This environment does not contain Android SDK/Gradle installation, so an APK build and on-device test have not been performed here.


---

## Source document: `CHANGELOG_0.9.3.md`

# Hamsafar 0.9.3 — Full-screen Bale pilot and opt-in diagnostics

## Bale WebView
- The Plugins → Bale entry now opens a single immersive, full-screen WebView instead of a separate login page and a 270dp selection pane.
- The overlay is intentionally limited to a title and Back control. Android Back navigates WebView history first and exits the connector when there is no page history.
- The isolated Bale WebKit profile, exact top-level HTTPS host allowlist, Safe Browsing, disabled file/content access, disabled mixed content and strict SSL error cancellation are retained.
- A narrowly scoped AndroidX WebMessageListener is allowed only for `https://web.bale.ai`. It receives a clicked chat candidate from the main frame; the JavaScript click listener does not cancel or alter Bale's own click behavior.
- A chat is allowed/revoked by tapping its row. Only a provider ID or same-origin route is accepted as its identity; a title is never used as an identity fallback. Provider identifiers are SHA-256 hashed before local persistence; titles remain AES-GCM encrypted.
- The previous manual candidate-selection route is removed. Existing Bale selections are revoked by Room migration 4→5 because earlier title-fallback identities cannot be trusted; imported messages are preserved.
- Automatic 30-minute message review is not enabled in this pilot. It is deferred until the full-screen WebView and stable chat identity have been verified on a real device; a background worker cannot guarantee a live authenticated WebView session.

## Diagnostics and hub analytics
- Room migration 4→5 adds a bounded, metadata-only telemetry queue.
- App open and screen visits are recorded by hub/route. WebView load, SSL, renderer, main-frame, JavaScript/CSP/CORS-classified errors and first-activity-focus performance are recorded using fixed codes only.
- Telemetry is opt-in and disabled by default. Disabling it clears queued events and the local installation token.
- No message content, contact name, phone number, cookie, login token, raw URL, exception message or stack trace is collected.
- WorkManager uploads only when a HTTPS base URL is configured and network is available. If no server URL is configured, events remain on-device after consent.

## FastAPI backend
- Added a standalone FastAPI receiver under `backend/` with installation registration, bearer-authenticated telemetry ingestion, event deduplication, request-size/batch limits, and admin overview/recent-event endpoints.
- SQLite is the local development default; Docker Compose uses PostgreSQL.
- The backend is source code only and has not been deployed to a public HTTPS host.

## Validation
- FastAPI endpoints were exercised against a temporary SQLite database: registration, authenticated ingestion, duplicate suppression and admin overview succeeded.
- Python source compilation succeeded.
- Android build and device validation remain pending because this environment has no Android SDK, Gradle installation or Gradle wrapper JAR.


---

## Source document: `CHANGELOG_0.9.4.md`

# Hamsafar 0.9.4

## UI/UX
- Reworked the Home screen to the supplied glassmorphism reference: greeting, Hamsafar animated mark, two stats, quick suggestions and the gradient InputBar.
- Reworked the side drawer with a right-side glass panel, selected-state glow, dividers and version footer.
- Reworked Tasks and Add Task screens with animated stat bars, custom checkbox/radio controls, Jalali date picker and a snap-scrolling time wheel.
- Refreshed Important Messages, Plugins, Scan and Settings screens.
- Added five additional palettes from the supplied themes reference alongside the three original themes.
- Added the Hamsafar wordmark to the geometric logo animation and loading indicator.

- Added reduced-motion handling to the scan progress animation and staggered entry to task/message cards.

## Architecture
- Added dedicated Home, Messages, Plugins Catalog and Settings ViewModels.
- Added mock repositories behind interfaces for the UI-only data.
- Kept the existing Room repositories, Bale connector, calendar, task scheduling, encryption and diagnostics.
- Added a local privacy action to delete imported Bale chats/messages and clear the isolated Bale WebView session.

## Notes
- Messages and plugin catalogue data are mock data in this milestone; only Bale's existing connector remains live.
- Exact Vazirmatn font files were not included with the design references, so Android's Persian-capable sans-serif fallback is used until the official TTF files are added.
- Android Gradle build and device validation remain pending in an environment with Android SDK and Gradle available.

See `docs/UI_0.9.4_VALIDATION.md` for static checks and environment limitations.


---

## Source document: `CHANGELOG_0.9.5.md`

# هم‌سفر ۰٫۹٫۵ — تنظیمات، پیام‌های مهم و لودینگ

## اضافه‌شده
- پیاده‌سازی صفحه تنظیمات مطابق طرح مرجع با سه کارت اطلاعات، چهار ردیف تنظیمات، وضعیت تم، دسترسی‌ها و ردیف غیرفعال میزان استفاده.
- توسعه مدل `SettingsItem`، رابط `SettingsRepository`، مخزن Mock و جریان داده ViewModel برای تنظیمات.
- بازطراحی صفحه پیام‌های مهم با خلاصه هوشمند، شمارنده‌های نوع پیام، فیلترهای معنایی، کارت‌های پلتفرم و چیپ‌های نوع پیام.
- تعریف مدل typed برای `ImportantMessage`، `ImportantMessageType` و `MessagePlatform` و چهار پیام نمونه مطابق طرح.
- افزودن BottomSheet ثبت کار با عنوان پیشنهادی از پیام و مهلت استخراج‌شده؛ ذخیره از مسیر `TaskViewModel`.
- ترجمه انیمیشن لودینگ HTML به Jetpack Compose؛ نشان هندسی طلایی، حلقه پیشرفت، ستاره و گره‌ها با نام فارسی «هم‌سفر».
- استفاده از صفحه لودینگ تمام‌صفحه هنگام بازیابی تاریخچه برنامه‌ریز و به‌روزرسانی لودینگ‌های کوچک با برند هم‌سفر.
- رعایت تنظیم کاهش حرکت در انیمیشن لودینگ، دکمه ثبت کار و ورود مرحله‌ای عناصر.

## حفظ‌شده
- RTL سراسری، کامپوننت‌های مشترک `GlassCard` و `IconTile`، ساختار مخزن‌های Mock و مسیر ذخیره واقعی کارها.
- هیچ اتصال جدیدی به پیام‌رسان‌ها اضافه نشده؛ چهار پیام این صفحه داده نمونه هستند.

## اعتبارسنجی
- بررسی ساختاری ۱۱۰ فایل Kotlin بدون عدم‌تطابق delimiter یا import تکراری.
- بررسی ایستا برای مدل‌ها، ViewModelها، callbackهای تنظیمات، BottomSheet و لودینگ انجام شد.
- اجرای Gradle/Android Build در این محیط ممکن نبود؛ Android SDK، Gradle و Kotlin compiler در دسترس نبودند.
- فایل باینری فونت Vazirmatn در فایل‌های ورودی وجود نداشت؛ `HamsafarFontFamily` فعلاً از fallback سیستم استفاده می‌کند. برای فعال شدن فونت واقعی باید فایل‌های TTF وزیرمتن به `res/font` اضافه و در `AppTheme.kt` ثبت شوند.


---

## Source document: `CHANGELOG_0.9.6.md`

# هم‌سفر ۰٫۹٫۶ — اصلاح خطاهای Build

## اصلاح‌شده بر اساس خروجی Android Studio
- `ChatComposer.kt`: افزودن import تابع extension مربوط به `animateFloat`؛ خطاهای استنتاج نوع پارامترها نیز از همین مرجع حل می‌شوند.
- `GlassComponents.kt`: رفع shadow شدن `DrawScope.size` توسط پارامتر `IconTile.size` با استفاده از `this.size` داخل `drawBehind`.
- `MessagesScreen.kt`: تغییر نام پارامتر فیلتر از `selected` به `selectedLabel` تا با property معنایی `SemanticsPropertyReceiver.selected` تداخل نکند.
- `ScanScreen.kt`: افزودن import مربوط به `Modifier.clip`.
- `TaskEditorScreen.kt`: افزودن importهای `Canvas` و `Modifier.border`.
- `AppTheme.kt`: حذف سازنده ناسازگار `Typography(defaultFontFamily = ...)` و اعمال `HamsafarFontFamily` با `Typography.copy` روی هر ۱۵ سبک تایپوگرافی Material 3.

## اعتبارسنجی
- بررسی ایستا برای هر شش گروه خطای قابل مشاهده در تصویر انجام شد.
- بررسی delimiterها و importهای تکراری در کل فایل‌های Kotlin انجام شد.
- کامپایل واقعی Gradle در محیط این اصلاح قابل اجرا نبود؛ Android SDK، Gradle executable و Gradle wrapper JAR در دسترس نبودند.
- پس از باز کردن پروژه در Android Studio، `Sync Project with Gradle Files` و سپس `Build > Make Project` اجرا شود. اگر خطای تازه‌ای باقی ماند، خروجی کامل Build Output برای دور بعد لازم است.


---

## Source document: `CHANGELOG_0.9.7.md`

# هم‌سفر ۰٫۹٫۷ — اصلاح Build صفحه اسکن

## اصلاح
- در `feature/scan/ScanScreen.kt`، import مربوط به `androidx.compose.foundation.background` اضافه شد.
- این import خطاهای `Unresolved reference: background` در خطوط ۲۸۰ و ۲۹۳ را برطرف می‌کند؛ هر دو خط از Modifier.background برای نقطه هشدار قرمز استفاده می‌کنند.

## اعتبارسنجی
- وجود import و محل‌های استفاده بررسی شد.
- این اصلاح بر پایه خروجی Build ارائه‌شده انجام شده است.
- کامپایل Gradle واقعی در این محیط اجرا نشده است؛ پس از باز کردن پروژه در Android Studio، Sync و سپس Make Project را اجرا کنید.


---

## Source document: `CHANGELOG_0.9.8.md`

# هم‌سفر ۰٫۹٫۸ — اتصال دستی بله به دیتابیس محلی

## اتصال بله
- حفظ WebView تمام‌صفحه و همان پروفایل ایزوله ورود.
- اتصال کلیک واقعی گفتگو به ذخیره مجوز محلی با شناسه پایدار؛ عنوان صرفاً نمایشی است.
- اضافه شدن پنل native گفتگوهای مجاز روی همان WebView، بدون ساخت WebView دوم؛ همراه با شناسایی دستی فهرست قابل مشاهده به‌عنوان مسیر جایگزین.
- تأیید گفتگوی باز قبل از استخراج برای جلوگیری از ذخیره پیام‌های صفحه اشتباه.
- اتصال استخراج DOM به Room؛ استخراج فقط از پیام‌های قابل مشاهده و بارگذاری‌شده انجام می‌شود.
- سقف ۳۰ پیام در همگام‌سازی اولیه، سقف ۱۰۰ پیام در هر دور بعدی و هم‌پوشانی cursor پنج‌دقیقه‌ای.
- جلوگیری از پیام تکراری با SHA-256 شناسه پیام و درج `IGNORE` در تراکنش اتمیک همراه cursor.
- بازیابی و نمایش آخرین ۱۰۰ پیام رمزگشایی‌شده فقط با درخواست کاربر.

## نگهداری داده برای مدل آینده
- اضافه شدن قرارداد `BaleMessageAnalyzer` بدون انتخاب یا اتصال مدل.
- اضافه شدن `BaleAnalysisBatch` و انواع insight برای تسک، یادآوری، تعهد، تصمیم، رفتار کاربر، ترجیح و پیگیری.
- اضافه شدن جدول رمزنگاری‌شده `bale_insights` و Migration غیرمخرب دیتابیس ۵→۶.
- بعد از تحلیل موفق، insightهای مفید رمزنگاری و ذخیره می‌شوند و متن خام تمام پیام‌های پردازش‌شده در همان تراکنش حذف می‌شود؛ پیام‌های ناموفق/پردازش‌نشده حذف نمی‌شوند.

## UI و عملکرد
- حذف چرخش sweep از کپسول ورودی صفحه اصلی؛ فقط حاشیه گرادیانی ثابت باقی مانده است.
- ثابت شدن هاله‌های پس‌زمینه برای حذف redraw پیوسته Canvas تمام‌صفحه.
- cache کردن شمارش تسک‌ها و مناسبت‌ها در تقویم برای کاهش محاسبات در هر recomposition.
- محدودسازی اسکریپت DOM، ادغام callbackهای پیشرفت WebView، انتقال پارس JSON دام به Dispatcher پس‌زمینه و ثبت زمان آماده‌شدن WebView برای عیب‌یابی بعدی.

## محدودیت‌های صریح
- مدل AI هنوز وصل نشده است.
- همگام‌سازی ۳۰ دقیقه‌ای و اجرای پس‌زمینه هنوز پیاده‌سازی نشده است.
- فقط DOM قابل مشاهده خوانده می‌شود؛ کل تاریخچه بله crawl نمی‌شود.
- Build واقعی و تست روی گوشی در این محیط انجام نشده است.


---

## Source document: `CHANGELOG_0.9.9.md`

# هم‌سفر ۰٫۹٫۹ — تشخیص خودکار گفتگوی بله و به‌روزرسانی پیام‌ها

## اصلاح انتخاب گفتگو
- لاگ دستگاه نشان می‌داد که بله پس از ورود به هر گفتگو مسیر `/chat?uid=...` را باز می‌کند.
- شناسه `uid` اکنون به کلید پایدار `provider:uid:<uid>` تبدیل می‌شود؛ عنوان گفتگو صرفاً برای نمایش است.
- تشخیص تغییر مسیرهای SPA با `pushState`، `replaceState`، `popstate` و `hashchange` انجام می‌شود.
- با ورود کاربر به گفتگو، همان گفتگو به‌صورت خودکار در دیتابیس محلی مجاز و به‌عنوان گفتگوی فعال ثبت می‌شود.
- مرحله دستی «این گفتگو باز است / تأیید» حذف شد.
- با خروج از گفتگو، نشانگر گفتگوی فعال پاک می‌شود؛ مجوز ذخیره‌شده بدون اقدام کاربر لغو نمی‌شود.

## به‌روزرسانی خودکار پیام‌ها
- MutationObserver فقط تغییرات گره‌های پیام رندرشده را دنبال می‌کند؛ حلقه polling پیوسته اضافه نشده است.
- پس از شناسایی گفتگو، همگام‌سازی اولیه پیام‌های قابل مشاهده آغاز می‌شود.
- با تغییر پیام‌های رندرشده، خواندن DOM مجدداً انجام می‌شود؛ محدودیت هم‌زمانی و throttle سمت Android مانع اجرای پشت‌سرهم می‌شود.
- هر snapshot شناسه گفتگوی خودش را دارد و ViewModel قبل از ذخیره آن را با شناسه چت هدف مقایسه می‌کند؛ بنابراین تعویض سریع گفتگوها باعث نسبت‌دادن پیام‌ها به چت اشتباه نمی‌شود.
- Room و شناسه SHA-256 قبلی مانع ذخیره پیام تکراری می‌شوند.
- اگر DOM در لحظه ورود هنوز آماده نباشد، حداکثر دو بار تلاش مجدد انجام می‌شود.

## کاهش بار DOM و شروع برنامه
- بررسی قابلیت Multi-profile از سازنده ViewModel و زمان بازشدن فهرست افزونه‌ها حذف شد؛ WebView provider فقط پس از درخواست صریح کاربر برای ورود به بله بررسی/بارگذاری می‌شود.
- این تغییر با توجه به بارگذاری زودهنگام WebViewFactory و افت فریم‌های ابتدای اجرای برنامه در لاگ اعمال شد.

## کاهش بار DOM
- اسکن دستی گفتگوها به محدوده‌های محتمل فهرست گفتگوها محدودتر شد و گفتگوی باز فعلی نیز از URL اضافه می‌شود.
- استخراج پیام‌ها از container پیام یا ناحیه اصلی صفحه، با سقف ۱۶۰ گره DOM و سقف ذخیره‌سازی قبلی انجام می‌شود.
- فقط محتوای رندرشده و قابل مشاهده خوانده می‌شود؛ تاریخچه کامل یا وضعیت پنهان برنامه استخراج نمی‌شود.

## امنیت و محدودیت‌ها
- WebMessageListener همچنان به `https://web.bale.ai` و main frame محدود است.
- پروفایل ایزوله، کنترل SSL، عدم دسترسی فایل و عدم پذیرش محتوای mixed حفظ شده‌اند.
- خطاهای CSP مربوط به `time.akamai.com` و CORS مربوط به `file-gw*.ble.ir/heartbeat` از خود صفحه بله هستند؛ هیچ bypass امنیتی برای رفع آن‌ها اضافه نشده است. در این لاگ ۱۴۹۷ خطی، `FATAL EXCEPTION`، `AndroidRuntime` crash یا خطای صریح SSL handshake دیده نشد. هشدار `A resource failed to call release` هنگام lifecycle وب‌ویو هنوز نیازمند تست دستگاه است.
- همگام‌سازی دقیق ۳۰ دقیقه‌ای در پس‌زمینه هنوز پیاده‌سازی نشده است.
- تست Build واقعی و تست روی دستگاه باید در Android Studio و روی گوشی هدف انجام شود.


---

## Source document: `CONNECTOR_BALE_PILOT.md`

# Hamsafar 0.9.2 — Bale connector pilot

## Scope implemented

- Stores connector status and last-use metadata in DataStore, encrypted with AES-GCM using Android Keystore.
- Uses a dedicated AndroidX WebKit multi-profile named `hamsafar_bale_profile_v1`.
- Opens `https://web.bale.ai/` in an embedded WebView and keeps the provider session inside that profile.
- Uses an exact top-level HTTPS host allowlist (`web.bale.ai`).
- Enables JavaScript and DOM storage because Bale's public web app requires JavaScript.
- Does not add `addJavascriptInterface`, inspect cookies, export credentials, intercept network traffic, or call undocumented/private APIs.
- Runs `evaluateJavascript` only after an explicit user tap and only when the current page reports the exact `https://web.bale.ai` origin.
- Discovers user-visible chat candidates from rendered interactive DOM elements; the UI labels them as candidates because selectors are heuristic and can include non-chat controls.
- Requires the user to select each desired chat, open that chat manually in the WebView, confirm it, and manually start synchronization.
- Reads only message nodes already rendered by Bale in the current page DOM. It does not automatically scroll, request older history, or run in the background.
- On first sync, stores at most the 30 newest eligible rendered messages as a bounded baseline. Later syncs filter around the per-chat saved timestamp cursor using a five-minute overlap and ignore duplicates using deterministic SHA-256 IDs.
- Stores chat titles, sender labels and message bodies encrypted with AES-GCM through Android Keystore-backed `LocalDataCipher`; raw provider identifiers are hashed before persistence.
- Adds Room migration 3→4 for local Bale chats and messages. Deleting a local chat cascades to its imported messages.
- Applies `FLAG_SECURE` on both the login and selection WebView screens.
- Shows all 20 requested providers; Bale is the only enabled pilot in this version.

## Important limitations

- Automatic verification of Bale login state is not implemented. The user confirmation button records only a manual acknowledgement; it is not proof of server-side authentication.
- Bale's web DOM is not a documented integration contract. Chat/message selectors and timestamp extraction are best-effort heuristics and must be tested against the live WebView version on a device.
- Virtualized messages that Bale has not placed in the DOM cannot be read in that sync pass. The user must ensure the relevant conversation is open and that Bale has loaded the recent messages.
- Messages without a machine-readable timestamp are skipped rather than assigned a guessed time.
- Synchronization is foreground and manual. No automatic background collection is implemented.
- The first pass is not a full history import. It stores only the latest 30 eligible messages already rendered at that time.
- Disconnecting the WebView profile clears Bale's browser session but does not delete already imported local message data; those remain encrypted until the user removes them or uninstalls Hamsafar.

## Security boundaries

The DOM reader uses visible/rendered page text only. It does not inspect cookies, Web Storage, hidden application state, JavaScript framework stores, private RPC endpoints, or network responses. It never extracts OTPs or passwords. It does not weaken CSP, TLS validation, or the provider's authentication flow. SSL certificate errors are cancelled.

## Session policy

The seven-day timeout is an app-side inactivity policy based on the last foreground use of Hamsafar. On expiry, the app clears the Bale-only WebView profile and local connector metadata. This does not revoke sessions on Bale's servers or other devices.

## Build and test

1. Open the project in Android Studio.
2. Confirm Google Maven is enabled in `settings.gradle.kts`.
3. Run `setup-gradle-wrapper.ps1` if the Gradle wrapper JAR/scripts are absent.
4. Run `testDebugUnitTest` and `assembleDebug`.
5. On device, test the DOM candidate list and message timestamp extraction before relying on imported content.

## Device prerequisite

The installed Android System WebView provider must support `WebViewFeature.MULTI_PROFILE`. The app fails closed rather than falling back to the shared default WebView profile, because that would mix provider cookies.


---

## Source document: `CURRENT_STATUS.md`

# Current status — Hamsafar 0.9.17

The latest Android source package is 0.9.17. This version completes the local staging → AI analysis → compact insight lifecycle and adds targeted questions for a named selected Bale channel.

- Captured messages are encrypted in temporary Room table `bale_messages`.
- The analyzer reads those rows, stores encrypted useful insights and deletes exactly the processed raw rows in one transaction only after successful analysis.
- Targeted questions resolve a selected chat by title to its stable local ID, refresh only that chat in the official WebView, then (with explicit cloud-analysis consent) read up to 40 temporary Room rows for a direct answer before the extraction worker purges them.
- If no raw rows remain, the assistant searches compact selected-chat insights.
- Room migration 7→8 adds `lastAnalyzedAtMillis` and preserves all existing data.
- WebView refresh is automatic on Bale-screen resume and approximately every 30 minutes only while the Bale WebView screen remains foreground/resumed. WorkManager's 30-minute schedule analyzes already-captured Room rows only.

Read `PROJECT_CONTEXT.md`, `CHANGELOG_0.9.17.md`, `BALE_SYNC_ARCHITECTURE_0.9.17.md`, `BUILD_VALIDATION_0.9.17.md`, `BACKEND_DEVOPS_0.9.17.md`, `AI_CONNECTION_SETUP.md` and `SECURITY.md` before continuing.

## Validation performed

- Standalone Kotlin compilation of the full `domain/` source set passed with Kotlin 1.9.0 and coroutines.
- Eleven domain test methods passed in a local JUnit-compatible runner, including targeted channel routing and queue caps.
- Worker and Room repository/DAO Kotlin syntax compiled against temporary local AndroidX stubs; this does not replace AndroidX/Room KSP compilation.
- `ArvanBaleChatQueryAnalyzer` syntax compiled against temporary local JSON stubs; this does not validate Android runtime integration.
- All three embedded Bale DOM JavaScript scripts passed `node --check`; the 7→8 migration passed an in-memory SQLite smoke test.
- Android Gradle/KSP/Room compilation, unit-test execution, migration instrumentation, APK assembly and physical-device tests have not been run because Android SDK and Gradle wrapper tooling are unavailable in the authoring environment.

## Critical runtime boundary

The WebView cannot be reliably driven by WorkManager or while the app is closed. Live scraping is limited to the resumed foreground Bale WebView screen; returning to that screen triggers one refresh. WorkManager only analyzes rows already in Room. Cloud analysis is OFF by default and requires `hamsafarAiCloudBaleAnalysisEnabled=true` in the developer's ignored `local.properties` after explicit approval to send selected chat text to Arvan.


---

## Source document: `DECISIONS.md`

# Product and Technical Decisions

- Keep the approved mobile UI and visual theme stable.
- Keep local tasks in Room; never require a Hamsafar backend for task management.
- Use `AssistantEngine` as the seam for replacing rule-based parsing with the future on-device language model.
- Never save extracted task suggestions without explicit user confirmation.
- Treat a time without an explicit date as today in the current parser and tell the user that assumption.
- Keep Google Calendar opt-in and direct from device to Google after OAuth authorization.
- Avoid claiming full Android build validation until `testDebugUnitTest` and `assembleDebug` pass in Android Studio.

- Domain models and repository contracts are Android/Room independent.
- Room entities must not be used by Compose screens or ViewModels.
- AppContainer is the single composition root; ViewModels receive use cases/interfaces via factories.
- The current rules engine and future local LLM implement the same domain AssistantEngine contract.
- Planner proposals are transient and only ConfirmPlannerProposal persists them after explicit user action.


- Encrypt private text fields locally using AES-GCM and Android Keystore; never silently fall back to plaintext after a decrypt failure.
- Store conversation history and personal memory locally in Room; user can separately clear each.
- Personal memory is explicit opt-in in this milestone; automatic inference is not enabled.
- OTP is deferred to the final authentication milestone; first-device login and seven-day inactivity rules are specified now, but no local OTP verification is allowed.
- Do not claim an app is unhackable; apply defense in depth and document residual risks.

- Phone OTP cannot be securely verified entirely on-device. The final login milestone must use a trusted HTTPS OTP verifier; that service receives authentication metadata only, never local conversations, tasks or memory.
- A random per-install UUID may identify an app installation to the auth service, but it is not a hardware identifier and must never be treated as proof of device integrity.
- Seven-day inactivity is checked locally for UX and authoritatively by the OTP/session service using server time in the final implementation.
- Release builds use R8 shrinking/obfuscation and an explicit Network Security Config that disallows cleartext traffic and trusts system CAs only.

- Conversation history is available from a collapsible sidebar section; only the first 20 conversations load initially and older pages are requested on demand.
- Conversation summaries are generated locally from existing sentences until the on-device LLM is integrated; the UI must not describe the extractive baseline as an LLM.
- A summary from another conversation is attached only after preview and explicit user confirmation; attached summaries are scoped to the target conversation.
- Summary text is encrypted with AES-GCM and source-bound AAD. Source edits/messages invalidate the summary; deleting source or target conversations cascades to dependent links.
- Room conversation parent rows must use `@Upsert`, never `REPLACE`, because replacement can trigger `ON DELETE CASCADE` for chat messages.


## Decisions — Bale data pipeline 0.9.8
- Keep the user's long-term AI deployment decision open (Arvan AIaaS, private server API or on-device). Arvan AIaaS is approved only as a temporary private integration test. Keep provider code behind `ChatCompletionGateway`, `AssistantEngine` and `BaleMessageAnalyzer`; never bake real credentials into source or release APKs.
- Keep the current Bale WebView, profile, cookies and login flow. DOM extraction must use the same WebView session; never create a second WebView that forces a second login.
- A chat click grants permission idempotently so reopening an already permitted chat does not silently revoke it. Revocation and local deletion are explicit controls in the “گفتگوهای مجاز” manager.
- Only extract messages already rendered and visible in the official Bale WebView. No private API, hidden JavaScript state, cookie/session extraction, network interception, automatic scrolling or bypass of CSP/CORS/SSL.
- Store message text and sender encrypted at rest. Deduplicate using a chat-scoped stable message hash; use a short cursor overlap and an atomic insert/cursor transaction.
- Raw messages are pending until a future analyzer successfully classifies them. After a successful batch, store only compact encrypted insights (task candidates, reminders, commitments, decisions, behavior patterns, preferences and follow-ups) and purge the raw messages in the same DB transaction. If analysis fails, keep raw messages for retry. Irrelevant messages produce no insight and are deleted after successful classification.
- Do not implement automatic 30-minute sync in this milestone. Current DOM reading requires a user-opened chat and visible page; exact background timing is not guaranteed by Android.
- The user-approved composer appearance remains, but its animated sweep is removed. Keep only a static gradient outline around the input capsule. The ambient background is also static to reduce continuous GPU invalidation.


## Decisions — Bale route detection 0.9.9
- The supplied device Logcat contains Bale main-frame routes `/chat?uid=1568465950` and `/chat?uid=1710946203`. Use the `uid` query parameter as the stable provider identity (`provider:uid:<uid>`); never use the chat title as an ID.
- Opening a chat in the user-authorized Bale WebView grants that chat permission automatically, matching the product rule that chats the user chooses to enter are permitted. Revocation remains explicit and available in the native manager.
- Detect SPA route changes through History API wrappers and browser navigation events. Detect visible message changes with a bounded MutationObserver; do not poll continuously.
- Start a visible-DOM sync after chat activation and after rendered message changes, with an in-flight guard, throttle, retry bound and existing Room deduplication.
- When the user leaves the chat, clear the active-chat indicator. Do not silently revoke the stored permission.
- Do not relax TLS, CSP, CORS, origin checks, profile isolation or WebMessageListener restrictions to suppress errors emitted by Bale's own page.
- Exact 30-minute background sync remains out of scope until foreground route detection and device performance are validated.


## Temporary AIaaS test decision — 2026-12-02
- Use the user's supplied Arvan AIaaS guide and OpenAI-compatible `POST {BASE_URL}/chat/completions`.
- Authorization header is `Authorization: apikey <UUID>` (not `Bearer`). The endpoint base URL includes model name, Endpoint ID and `/v1`.
- Read credentials from ignored `local.properties`; inject them into DEBUG only. RELEASE overrides the key and enable flags to empty/false. Debug APK extraction risk is documented.
- Direct assistant chat and cloud Bale analysis are separate flags. Bale cloud analysis remains opt-in/off by default.
- Never delete raw Bale messages unless the entire model response has passed JSON/schema validation and compact insights plus deletion commit atomically.


---

## Source document: `HOME_AND_MESSAGES_REAL_DATA_0.9.15.md`

# Real dashboard and Important Messages data — 0.9.15

## Home counters

- “پیام مهم” counts non-expired `TASK_CANDIDATE`, `REMINDER`, `COMMITMENT`, `DECISION` and `FOLLOW_UP` insights from selected Bale chats.
- “کار پیش رو” counts incomplete tasks from `TaskRepository.observePendingTaskCount()`.
- Both counts are zero when no matching records exist. No fallback sample values are allowed.
- A new AI task candidate first appears in Important Messages and contributes to the important insight count. It becomes a personal task only after the user selects “ذخیره کار”; only then does the pending task count increase.

## Important Messages feed

- `BaleImportantMessagesRepository` maps compact insights from `BaleSyncRepository.observeSelectedInsights()`.
- Only selected, non-expired Bale chat insights are included.
- Raw message text is not restored after successful analysis; displayed text is the compact title/description/decision/value/pattern stored by the analyzer.
- The time label is the analysis timestamp, not a claim about the original message timestamp.
- The existing “ذخیره کار” action is an explicit user confirmation.

## Tasks screen

- Removed the sample “تماس با ممد” and “بانک” rows.
- Counts, progress, edit and completion now operate only on persisted tasks.
- Empty database means zero counters and the empty state.

## Room

- No schema migration. Database version remains 6.
- Read-only Flow queries join `bale_insights` to `bale_chats` where `isSelected = 1`, excluding expired insights.


---

## Source document: `IMPLEMENTATION_NOTES_0.7.0.md`

# Hamsafar 0.7.0 — Implementation Notes

## Source baseline
This project was based on the uploaded `Hamsafar_0.6.1_Secure_Memory` archive. The separately uploaded versions of `HamsafarDatabase.kt`, `RoomTaskRepository.kt`, and `TasksScreen.kt` were overlaid before applying the 0.7.0 changes.

## Included work
- Collapsible conversation-history section in the RTL drawer.
- Conversation list with pinned and recent groups, loaded-title search, 20-item first page and on-demand older pages.
- Open, rename, pin/unpin and delete actions.
- Summary transfer target picker supporting an existing conversation or a newly created conversation.
- Summary preview and explicit confirmation before linking.
- Deterministic local extractive summarizer; no remote service or LLM is used.
- AES-GCM encryption of summary text with source-bound AAD.
- Summary cache invalidation when the source conversation is renamed or receives a new message.
- Atomic check that the source conversation timestamp and message count did not change while a summary was generated.
- Attached summaries are passed to `AssistantInput`, limited to three summaries and 2,500 characters each.
- The current rules-based engine does not yet reason over attached summaries. This is reserved for the future on-device LLM.
- 100 recent messages loaded for a conversation; older messages load in pages of 100.
- Deferred history loading until the drawer history section is expanded and deferred latest-chat loading until the planner screen is entered.
- Room schema version 3 and non-destructive migration 2→3.
- Conversation parent persistence uses Room `@Upsert` to avoid REPLACE-triggered foreign-key cascades.

## Important data-safety correction
The previous `ConversationDao.upsertConversation` used `OnConflictStrategy.REPLACE`. Since `chat_messages.conversationId` references `conversations.id` with `ON DELETE CASCADE`, replacing a conversation row could delete its child messages. Version 0.7.0 uses Room `@Upsert` instead and includes an instrumentation test for this behavior.

## Validation performed in this environment
- Parsed all Android XML resource/manifest files successfully.
- Checked source wiring for the new ViewModel, repositories, use cases, entities and navigation.
- Simulated the SQL 2→3 migration with SQLite and verified that existing messages survive, while source-summary and context-link rows cascade on source deletion.
- Added JVM tests for extractive summary behavior and assistant-context propagation.
- Added Android instrumentation tests for parent upsert integrity, cascade cleanup and summary encryption at rest.

## Not verified here
The current environment has no Gradle executable, Android SDK or Kotlin compiler. Therefore `testDebugUnitTest`, `connectedDebugAndroidTest`, `assembleDebug`, APK installation and device runtime behavior have not been executed. Run the commands in `README.md` in Android Studio before treating this milestone as build-verified.


---

## Source document: `IMPLEMENTATION_NOTES_0.8.0.md`

# Implementation Notes — 0.8.0 Smart Scan

## Conversation history
The history DAO filters both live observation and paged loading with:
`EXISTS (SELECT 1 FROM chat_messages WHERE conversationId = conversations.id AND role = 'USER')`.
No rows are deleted and Room remains at schema version 3.

## Scanner behavior
1. Storage overview uses `StatFs` on primary shared storage.
2. RAM overview uses `ActivityManager.MemoryInfo.availMem` and `totalMem`.
3. Per-app storage and last-use time use `StorageStatsManager` and `UsageStatsManager`. Android requires the user to enable Usage Access for Hamsafar in Settings. If unavailable, sizes/timestamps remain unknown rather than being fabricated.
4. App discovery is limited to launcher apps through a `<queries>` intent; no `QUERY_ALL_PACKAGES` permission is requested.
5. Folder inspection uses the Android Storage Access Framework. The user selects a folder; the scan reads document metadata (name, MIME type, size and last-modified time) recursively, up to 2,000 files and 8 directory levels.
6. Old-file labels are based on last-modified time, not last-opened time.
7. App inactivity is based on Android UsageStats history. If the OS does not provide a timestamp, the UI says the value is unavailable.
8. APK and executable extensions are marked for manual review. This is not content/signature malware scanning.
9. File deletion requires a confirmation dialog and is limited to the user-selected tree. App removal opens Android App Info; the app never silently uninstalls other apps.

## Manual device test
- Install over the previous debug build without uninstalling or clearing data.
- Open the drawer history. Empty drafts and assistant-only conversations should be hidden; conversations with a USER message should remain.
- Open Scan and run a device scan.
- Open Storage details. Enable Usage Access when prompted, return to Hamsafar, and run another scan.
- Verify app sizes, data/cache breakdown and available last-use dates.
- Select a test folder containing ordinary files and one APK. Verify metadata and the warning label.
- Delete only a disposable test file and confirm it disappears from the list.
- Open Security details and verify that findings are described as indicators, not confirmed malware.
- Open RAM details and verify available/total memory.


---

## Source document: `IMPLEMENTATION_NOTES_0.8.1.md`

# Implementation notes — 0.8.1

## Storage details UI
- `ScanDetailScreen.kt` now presents app size as a prominent total followed by separate metric tiles for app binary, data and cache.
- Last-used time and inactivity suggestion are separated from storage values.
- Persian unit names and Persian digits are used for per-app size values.
- Inactivity remains a suggestion only; the app opens Android App Info rather than attempting to uninstall another package.

## Voice dictation
- `MainActivity` launches Android `RecognizerIntent.ACTION_RECOGNIZE_SPEECH`.
- Requested language: `fa-IR`; free-form recognition; one best result.
- `HomeScreen` and `PlannerScreen` append the recognized text to their local composer draft.
- The user reviews/edits the text and manually presses Send.
- No `RECORD_AUDIO` permission is added because audio capture is delegated to the external system recognition activity.
- The configured recognition provider may use online processing. Hamsafar does not persist the audio or transmit it to its own backend.

## Logcat review
- The supplied log contains no `FATAL EXCEPTION` or app-process crash stack trace.
- It does contain `Skipped 97 frames` and `Skipped 40 frames`, plus a 2.1-second renderer frame. These indicate UI jank, but the log alone does not identify a definitive root cause.
- The `Finsky` `CancellationException` appears in Google Play's VerifyApps process, not in Hamsafar's process.
- The MIUI `ioctl` warning and hidden-API greylist warnings are platform/vendor diagnostics, not confirmed Hamsafar crashes.


---

## Source document: `PROJECT_CONTEXT.md`

# Hamsafar Project Context — authoritative

Last updated: 2026-12-04 · Source version: **0.9.17** · Package: `com.hamsafar.app`

## Product definition

هم‌سفر is a personal Android assistant intended to coordinate a user's daily activity through independent modules:

1. **Messaging connectors:** with explicit per-conversation permission, use official web apps in isolated WebViews, capture rendered messages, extract important information and surface it to the user.
2. **Task and planning assistant:** accept manually entered tasks and user-approved message-derived suggestions, prioritize/schedule them, reconcile completion carefully and optionally use Google Calendar.
3. **Long-term behavior learning:** learn preferences and working patterns over months (the target horizon discussed is six months), with evidence, confidence, correction and deletion controls.
4. **Device scanner:** report storage and RAM use, identify large/unused files and apps where Android permissions allow, and explain permission/security indicators without pretending to be a full antivirus or silently deleting user data.
5. **Diagnostics and product analytics:** collect sanitized app diagnostics and opt-in usage of app sections; never collect message text or authentication secrets for telemetry.

## Non-negotiable decisions

- Long-term AI deployment remains undecided (Arvan AIaaS, private server API or on-device model). Current Arvan integration is for private DEBUG testing only. Keep provider code behind `ChatCompletionGateway`, `AssistantEngine` and `BaleMessageAnalyzer` interfaces.
- Real API credentials live only in ignored developer-local `local.properties`, are injected into DEBUG only, and must never appear in source control or a ZIP. RELEASE disables the direct key.
- `hamsafarAiCloudBaleAnalysisEnabled=false` by default. Setting it to `true` explicitly authorizes sending approved selected-chat message content to the configured Arvan provider for analysis and targeted question answering.
- Keep private conversations, tasks, memory and extracted insights on-device by default. The FastAPI diagnostics backend must never receive message bodies, chat titles, sender names, provider routes, cookies, Web Storage or API keys.
- User permission is required per conversation. Never inspect a chat the user has not selected.
- Preserve the approved Persian RTL UI, theme, loading mark and existing app functionality unless the user asks for a visual change.

## Current source state — 0.9.17

- Base source: `Hamsafar_0.9.16_Android_Bale_Assistant_Refresh.zip`; package versionCode 29 / versionName 0.9.17.
- Kotlin, Jetpack Compose, Material 3, Navigation Compose, Room and DataStore.
- Full-screen Bale WebView remains in `BaleLoginScreen`, using the existing isolated AndroidX WebKit profile, strict `https://web.bale.ai` origin controls, SSL-error cancellation, no file access, no mixed content and no third-party cookies. Never create a second WebView for sync.
- The origin-restricted WebMessageListener observes stable `/chat?uid=...` IDs or validated same-origin routes. Titles are display labels only. Opening a chat grants permission idempotently; revocation remains explicit.
- DOM extraction reads rendered, non-hidden message wrappers, including mounted wrappers outside the viewport. It does not inspect hidden app state, cookies, Web Storage, network traffic or private APIs; it does not force-scroll the chat.
- Captured messages are encrypted with Android Keystore AES-GCM and record-bound AAD in Room `bale_messages`, which is a temporary pending-analysis queue. Provider IDs are preferred for dedupe; a per-chat SHA-256 fallback is used. Timestamp validation remains mandatory; no synthetic timestamps are created.
- Raw queue caps: 500 rows per chat and 2,000 total. Reaching the cap stops capture without overwriting existing rows. Revoking a chat purges its pending raw rows transactionally; compact insights remain until the chat/data is deleted.
- Room schema is version 8. Migration 7→8 adds nullable `bale_chats.lastAnalyzedAtMillis` and a matching index; it preserves existing data. Migration 6→7 added encrypted provider route columns. Old selected chats without a stored route must be opened once in Bale; never infer a route from title/hash.
- `BaleAiAnalysisWorker` reads selected chats with pending rows, prioritizes pending work and rotates by `lastAnalyzedAtMillis`. Successful analysis stores encrypted compact insights, deletes exactly the processed raw IDs and updates the analysis cursor in one Room transaction. Failed validation/provider calls leave raw rows intact.
- Compact insight types include message summary, task candidate, reminder, commitment, decision, user behavior, preference and follow-up. Unhelpful messages may be deleted only after successful classification. Task candidates remain suggestions until user confirmation.
- `ProcessAssistantMessage` resolves a named channel/group against discovered local chats. If the chat is selected, it sends a targeted request with the exact chat ID. If not selected, it asks the user to grant permission; it never opens unselected chats.
- For a targeted channel question, the foreground WebView refreshes only that chat. When cloud analysis is explicitly enabled, `ArvanBaleChatQueryAnalyzer` reads up to 40 raw rows from the temporary Room queue before the extraction worker purges them. If no raw rows remain, the assistant falls back to compact selected-chat insights.
- For broad Bale review, the assistant opens the official WebView and visits up to 15 selected chats per batch. The assistant does not directly connect to Room; the Android repository resolves and retrieves authorized rows and supplies bounded context to the model.
- WebView refresh is requested after login acknowledgement and on return to the Bale screen, then approximately every 30 minutes only while that same WebView screen remains resumed in the foreground. WorkManager's inexact 30-minute schedule analyzes rows already captured; it never creates or drives a WebView.
- Leaving the Bale screen, backgrounding the app or closing it stops live DOM capture. A fresh capture occurs on return to the Bale WebView screen. Do not claim unattended 30-minute scraping while Home is shown or the app is closed.
- WorkManager one-time analysis uses append semantics rather than cancelling in-flight work. The worker skips empty queues and avoids purging a targeted chat while a foreground direct query is reading it.
- Home and Important Messages use real Room-backed task/insight data; no fabricated sample rows are shown. Direct chat remains conversational and does not automatically create tasks from user-typed text.
- Telemetry emits sanitized event codes and counts only. No raw message text, sender, chat title, route, cookie or key is logged or uploaded.
- FastAPI remains a metadata-only diagnostics/usage receiver. The current DEBUG app calls Arvan directly; production requires an authenticated HTTPS proxy with provider keys held server-side.

## Main architecture boundaries

- `app/AppContainer.kt`: composition root and repository/ViewModel factories.
- `domain/`: domain models, repository interfaces and use-case contracts; Compose UI does not access Room entities/DAOs.
- `data/local/`: Room entities, DAOs and migrations.
- `data/repository/RoomBaleSyncRepository.kt`: encryption, deduplication, cursor, temporary queue, insight retention and search.
- `feature/plugins/`: official Bale WebView, route bridge, DOM reader and connector ViewModels.
- `ai/BaleAiAnalysisWorker.kt`: local queue analysis scheduling and retries; never hosts a WebView.
- `engine/ai/ArvanBaleMessageAnalyzer.kt`: provider-specific structured extraction behind `BaleMessageAnalyzer`.
- `engine/ai/ArvanBaleChatQueryAnalyzer.kt`: bounded direct answer from a named selected chat's temporary Room rows.
- `domain/engine/ChatCompletionGateway.kt`: replaceable model-provider seam.
- Planner proposals/tasks require explicit user confirmation before persistence. Google Calendar remains opt-in and direct from device after Google authorization.

## Required validation before release

Read `CURRENT_STATUS.md`, `CHANGELOG_0.9.17.md`, `BALE_SYNC_ARCHITECTURE_0.9.17.md`, `BUILD_VALIDATION_0.9.17.md`, `BACKEND_DEVOPS_0.9.17.md`, `AI_CONNECTION_SETUP.md` and `SECURITY.md`. Never claim Android build/device validation unless Gradle, Room migration and physical-device tests actually pass.


---

## Source document: `README.md`

# Hamsafar 0.9.17 — Bale temporary queue and targeted AI review (Android private test)

## 0.9.17 additions

- Encrypted temporary Room queue for selected Bale messages with per-chat/global caps.
- Atomic insight persistence + raw-message deletion + fair analysis cursor.
- Targeted selected-channel refresh and direct answer from temporary Room rows before cleanup.
- Foreground WebView refresh on resume and approximately every 30 minutes while the Bale screen stays active.
- Room migration 7→8 preserves existing data.
- Sanitized telemetry for sync/analysis outcomes.

## Configure Arvan AIaaS

1. Copy the example values from `local.properties.ai-example` into the root `local.properties`.
2. Enter your own endpoint, model and API key locally. Never include the real key in this ZIP.
3. Keep `hamsafarAiCloudBaleAnalysisEnabled=false` unless you explicitly approve sending selected Bale chat text to Arvan. Set it to `true` only for private DEBUG testing when ready.
4. RELEASE does not enable the direct client key; production needs a server-side authenticated proxy.

## Important runtime boundary

The official Bale WebView performs live DOM capture only while its screen is resumed in the foreground. Returning to that screen triggers a refresh; while it remains open, a refresh is requested every 30 minutes. WorkManager analyzes already-captured Room rows and never hosts a WebView. No live scrape occurs when the app is closed or the Bale WebView screen is not foreground.

## Validation

The authoring environment does not have Android SDK or Gradle wrapper tooling. See `BUILD_VALIDATION_0.9.17.md` for checks completed and the exact device test checklist. Do not treat this archive as Android-build or device-verified until those tests pass.

See `PROJECT_CONTEXT.md`, `CHANGELOG_0.9.17.md`, `BALE_SYNC_ARCHITECTURE_0.9.17.md` and `BACKEND_DEVOPS_0.9.17.md` for the full architecture and constraints.


---

## Source document: `ROADMAP.md`

# Hamsafar Roadmap

## Current: 0.9.17 — Bale temporary queue, targeted search and analysis lifecycle

- Capture rendered messages from only user-selected chats in the official foreground Bale WebView.
- Store encrypted raw messages temporarily in Room; enforce 500-per-chat and 2,000-global queue caps.
- Analyze pending rows with the provider-neutral analyzer; atomically save compact encrypted insights, purge processed raw rows and update the fair-analysis cursor.
- Resolve a named selected channel to its stable local ID, refresh only that chat, and answer from a bounded temporary Room batch before cleanup when cloud consent is enabled.
- Fall back to compact selected-chat insights when raw rows have already been analyzed.
- On Bale WebView screen resume, request a foreground refresh; while the screen remains resumed, request another sweep every 30 minutes. WorkManager's 30-minute job analyzes stored rows only.
- Room migration 7→8 is additive and preserves existing data.
- See `CHANGELOG_0.9.17.md`, `BALE_SYNC_ARCHITECTURE_0.9.17.md`, `BUILD_VALIDATION_0.9.17.md` and `BACKEND_DEVOPS_0.9.17.md`.

## Next: Android build and device validation

- Run Gradle Sync, unit tests, KSP/Room compilation and assembleDebug.
- Verify Room migration 7→8 on a device with real 0.9.16 data.
- Test two or more selected chats, target-channel questions, raw queue cleanup, provider failures and queue-cap behavior.
- Test the 30-minute foreground timer and verify it pauses when Bale WebView is not resumed.
- Verify the cloud opt-in flag and ensure no private message content appears in telemetry or logs.

## Then: Important Messages and user approval workflow

- Improve insight evidence and source-message timestamps.
- Let users approve/reject task candidates and commitments before creating personal tasks.
- Add controls to delete stored insight categories and tune retention.

## Later: replaceable AI deployment

- Keep `ChatCompletionGateway`, `BaleMessageAnalyzer` and `AssistantEngine` stable.
- Replace direct DEBUG Arvan calls with a private authenticated FastAPI proxy for production or an on-device model when selected.
- Add the six-month behavior model with evidence, confidence, correction and deletion controls.

## Later modules

- Additional messaging providers after Bale is stable.
- Task extraction/status reconciliation and Google Calendar planning.
- Device scan for storage, RAM and app permissions using Android-supported visibility/permissions.
- Diagnostics Agent and exportable sanitized reports.

## Scheduling boundary

A hidden or unattended WebView is not used. Android's periodic work is inexact and cannot guarantee a fresh Bale scrape while the app is closed. True background refresh requires a supported provider API or a separately designed, user-visible foreground sync product.


---

## Source document: `SECURITY.md`

# Hamsafar Security Baseline (0.7.0)

## Local data protection
- Chat message bodies, conversation titles and generated conversation summaries are encrypted before Room persistence.
- User-entered memory facts and preferences are encrypted before Room persistence.
- Task titles are encrypted with AES-256-GCM using a non-exportable Android Keystore key.
- Auth-session metadata is encrypted in DataStore with a separate AES-GCM Android Keystore key; its associated data is bound to a random per-install identifier.
- Ciphertext uses a fresh randomized IV and 128-bit GCM authentication tag. Record identifiers and field purpose are authenticated as AAD where applicable.
- Authentication/decryption failures fail closed. No corrupted ciphertext is returned as plaintext.
- User memory is opt-in: the current UI only saves facts/preferences after an explicit user action. Only enabled records are passed to the assistant engine, with bounded context.
- Chat history and memory can be deleted by the user. Deleting a source conversation cascades to its encrypted summaries and context links.

## Metadata that is not encrypted yet
- Task due/reminder timestamps, completion state, creation time, and opaque Google event IDs remain Room metadata so the current task/calendar/reminder queries continue to work.
- Theme selection and the random installation identifier are non-secret DataStore values.
- Pin metadata, timestamps and opaque IDs remain queryable metadata; message bodies, titles and summary text remain encrypted. The next hardening pass should assess scheduling metadata and database integrity/retention trade-offs.

## Android platform protections
- Android app sandbox and private internal database.
- Android backup/device-transfer disabled; backup rules exclude app data.
- SQLite secure-delete enabled and TRUNCATE journal mode retained to minimize residual journal data; sensitive fields remain encrypted before Room persistence.
- Cleartext HTTP disabled.
- Non-launcher receivers are not exported.
- Do not log message text, phone numbers, OTP values, access tokens, decrypted memory, or raw authentication payloads.
- Google Calendar access token is held in memory only in this milestone; it is not written to Room.

## OTP authentication policy (UI and server integration are a later milestone)
- First successful login on each installation requires server-verified OTP.
- Re-authentication is required after 7 full days without app activity.
- Clock rollback, missing/corrupt session metadata, or a Keystore decryption failure requires re-authentication.
- The client stores only encrypted session metadata at this stage; the login UI and OTP network calls are not active yet.
- OTP must be verified by a trusted server/identity provider. Never validate OTP locally or ship a static OTP secret in the APK.
- A minimal authentication service is required only for sending/verifying OTP and enforcing session/device policy. Chat, tasks, calendar data and memory do not need to be sent to that service.
- Rate-limit OTP requests and verification server-side; use generic errors, short expiry, one-time challenges, replay protection, and abuse monitoring.
- Use short-lived access credentials and rotating refresh credentials in the final auth implementation. Store refresh material only in Keystore-backed encrypted storage and never in logs or Room.
- The random installation ID is not a hardware identifier and is not proof of device integrity.

## Threat model and residual risks
No client application can be guaranteed unhackable. Rooted devices, OS compromise, malicious accessibility services, runtime instrumentation, screenshots, shoulder surfing, physical access and user coercion remain relevant threats. Local encryption protects data at rest against casual file extraction, but a compromised running process may access plaintext while the user is signed in.

Future release checks should include dependency scanning, release signing protection, optional biometric app lock, privacy-screen controls, Play Integrity/App Attest alternatives where available, server abuse monitoring, and an incident/recovery process.


## Smart scan privacy boundaries (0.8.0)
- `PACKAGE_USAGE_STATS` is a special user-granted permission. It is used only to display per-app usage recency and app storage statistics; the app must explain this in UI and the user can revoke it in Android Settings.
- Package visibility is limited to launcher activities. Do not add `QUERY_ALL_PACKAGES` for this feature.
- Shared files are inspected only under a directory selected through `ACTION_OPEN_DOCUMENT_TREE`; persistable URI access is scoped to that tree.
- File deletion is only attempted for a selected-tree document after an explicit confirmation.
- Do not use `MANAGE_EXTERNAL_STORAGE`, root access, hidden APIs, or silent app uninstall/cache-clearing.
- Security findings are heuristic indicators, not antivirus verdicts. Never tell the user a file is malware solely because of its extension or an app is malicious solely because it requests a sensitive permission.


## Web connector security baseline (0.9.3)
- Bale authentication runs in a dedicated AndroidX WebKit multi-profile (`hamsafar_bale_profile_v1`); the app fails closed if the installed WebView provider lacks multi-profile support instead of falling back to the shared default profile.
- The Bale connector is displayed in immersive full-screen mode. Android Back navigates WebView history first; leaving the connector restores system bars.
- Only top-level HTTPS navigation to the exact `web.bale.ai` host is allowed. TLS certificate errors are cancelled; cleartext traffic remains disabled.
- JavaScript and DOM storage are enabled only because the Bale web app requires them. A narrowly scoped AndroidX WebMessageListener is registered for the exact `https://web.bale.ai` origin and accepts messages only from the main frame. It receives only a clicked candidate's stable key and visible title; it does not expose app-private capabilities.
- The page click observer does not prevent or replace Bale's normal click behavior. A visible provider ID or same-origin chat route is required; titles are never used as identity fallbacks.
- File access, content access, third-party cookies, popups, mixed content and web permissions are disabled. Safe Browsing is enabled.
- The Bale WebView sets `FLAG_SECURE` to reduce screenshot and recents-preview exposure.
- Passwords, OTP values and authentication cookies are never read, copied, logged or written to Hamsafar DataStore/Room. The WebView profile owns its own browser state.
- Only plugin status and last foreground-use metadata are stored by Hamsafar, encrypted using a separate Android Keystore AES-GCM key.
- After seven days without foreground use of Hamsafar, the Bale profile cookies and web storage plus local connector metadata are cleared. This is local cleanup, not server-side logout or remote session revocation.
- The visible-DOM reader does not inspect cookies, Web Storage, hidden app state, private RPC endpoints or network responses. Selectors are heuristic and may need updates when Bale changes its web UI.
- A tap on a chat row records local permission only; it is not proof that Bale authenticated the account. Automatic 30-minute review is not enabled in this pilot.

## Opt-in telemetry and diagnostics (0.9.3)
- Usage and technical telemetry are disabled by default and require an explicit Settings opt-in.
- Only fixed module/action/error codes, app/WebView versions, Android API level, coarse network type, pseudonymous random installation/session IDs and timestamps/performance values are queued.
- Chat text, contact names, phone numbers, raw URLs, cookies, login tokens, raw exception messages and stack traces are never collected.
- Disabling telemetry deletes the local pending queue and installation credential. When no HTTPS API base URL is configured, no upload is attempted.
- The installation bearer token is generated randomly on-device and encrypted with Android Keystore AES-GCM. The server stores only its SHA-256 digest.
- Production API deployment must use HTTPS, a strong admin token, restricted admin access, backups and reverse-proxy rate limiting.

### Bale local message data (0.9.2)

- Chat titles, sender labels and message bodies are encrypted with AES-GCM using Android Keystore-backed `LocalDataCipher` and record-specific associated data.
- Provider chat/message identifiers are hashed before local persistence. Message timestamps and direction remain as operational metadata.
- Room migration 3→4 adds separate `bale_chats` and `bale_messages` tables; migration 4→5 adds metadata-only telemetry and revokes pre-0.9.3 chat selections because older title-fallback identities are not trusted; deleting a chat cascades to its imported messages.
- Initial sync is bounded to the 30 newest eligible messages already rendered by Bale. Later syncs use a per-chat timestamp cursor, five-minute overlap and deterministic message hashes to avoid duplicates.
- Sync is user-initiated and foreground-only. Virtualized messages not currently rendered by Bale cannot be read in that pass; timestamps that cannot be parsed are skipped.


## Bale sync data handling — 0.9.8
- Only chats explicitly selected by the user are eligible for visible-DOM sync or future model analysis.
- The current connector reads visible rendered DOM nodes from the official Bale WebView. It does not inspect cookies, Web Storage, hidden state, private APIs or network requests.
- Raw message sender/body and chat titles are encrypted with Android Keystore AES-GCM. They are never included in diagnostics or telemetry.
- 0.9.12 adds an Arvan AIaaS analyzer, but cloud analysis of Bale messages is OFF by default and requires the separate `hamsafarAiCloudBaleAnalysisEnabled=true` local developer setting.
- When enabled for private testing, only bounded batches from user-selected chats are sent over HTTPS to the configured Arvan Endpoint. The user must be informed that this transfers message content to Arvan before enabling it.
- After a successful analysis batch, compact typed insights are encrypted and persisted; all processed raw source messages are deleted atomically. If the request or JSON validation fails, raw messages remain for retry. Irrelevant messages create no insight and are deleted only after successful classification.
- Deleting a chat cascades to its raw messages and insights. Revoking permission stops future sync/analysis but does not silently delete existing local data; the user can explicitly delete the chat.
- Direct planner chat prompts and their bounded context are also sent to Arvan when `hamsafarAiEnabled=true`; without it, the local rule-based engine remains active.
- The API key is injected into DEBUG BuildConfig for this private test and can be extracted from a debug APK. RELEASE overrides the key and AI flags to empty/false. Never distribute a debug APK containing a real key. Public release must use a server-side proxy.


## Bale automatic route detection — 0.9.9
- The bridge accepts messages only from the exact HTTPS Bale origin and main frame.
- Chat identity is taken from the visible top-level `/chat?uid=...` route and hashed locally; display names are not identifiers.
- Automatic permission is triggered by the user navigating into a chat inside the official Bale WebView. Users can revoke that permission in the native chat manager.
- The MutationObserver is limited to rendered message-node changes and only triggers bounded visible-DOM reads; it does not inspect hidden application state or intercept network requests.
- CSP/CORS failures logged by Bale itself are not bypassed. SSL validation failures continue to cancel navigation; no permissive certificate handler is added.


## Android DOM diagnostics — 0.9.10
- Message extraction reads only visible rendered message wrappers on the official Bale page. Nested text spans are excluded as standalone messages.
- Diagnostics contain only aggregate node counts and fixed reason codes; no message body, title, peer UID, cookie, storage value or request payload is logged.
- Missing message timestamps are not replaced with the current time. Such messages are skipped and the user is told why.
- CSP/CORS messages emitted by Bale are rate-limited in telemetry, not bypassed. SSL validation still cancels any certificate error.
- No iOS source or configuration is part of this Android-only maintenance release.


## Timestamp extraction privacy — 0.9.11 (Android)
- Timestamp parsing reads only visible rendered time/date labels within the active permitted Bale chat.
- New diagnostics expose counts of candidate time labels and date contexts only; message text, timestamps, peer IDs and chat titles are not added to telemetry.
- Messages without a valid parsed timestamp remain unsaved. No hidden state, cookies, private endpoints, network interception or security-policy bypass is used.
- iOS is not part of this maintenance release.


### Arvan AIaaS credential and data-transfer controls (0.9.12)
- Real credentials must exist only in the developer's ignored `local.properties`; never commit them or include them in a shared source ZIP.
- `hamsafarAiEnabled` controls direct assistant calls. `hamsafarAiCloudBaleAnalysisEnabled` is a separate, default-false consent/configuration gate for sending selected Bale messages to Arvan.
- The configured endpoint is restricted to HTTPS `arvancloudai.ir`; certificate validation uses Android's default TLS trust chain. No SSL error bypass is added.
- HTTP error bodies, message text, prompts, model output and API keys are not written to Logcat or telemetry.
- The DEBUG API key is still extractable from the APK. For any multi-user/public release, move the key to a trusted backend and authenticate the app to that backend instead.


---

## Source document: `backend/README.md`

# Hamsafar Diagnostics API

FastAPI receiver for **opt-in, metadata-only** app usage and diagnostics events.
It does not accept message bodies, contact names, phone numbers, cookies, session cookies,
provider credentials, device hardware identifiers, or raw exception messages/stack traces.

## Run locally

```bash
cd backend
python -m venv .venv
# activate the environment
pip install -r requirements.txt
cp .env.example .env
# set HAMSAFAR_ADMIN_TOKEN to a long random secret
uvicorn app.main:app --reload
```

SQLite is used by default for local development. For PostgreSQL use the Docker Compose file
and set `POSTGRES_PASSWORD` and `HAMSAFAR_ADMIN_TOKEN` in the environment.

## Android connection

Set this Gradle property in the developer's local `~/.gradle/gradle.properties` (not in source control):

```properties
hamsafarDiagnosticsBaseUrl=https://your-api-host.example
```

The Android client intentionally does not upload when this value is blank or not HTTPS.
After a user explicitly enables diagnostics/usage sharing in Settings, events are queued locally
and WorkManager sends them when a network is available. Disabling consent deletes the local queue
and local installation credential. Events contain only fixed hub/action/error codes, app and WebView
versions, Android API level, coarse network type, pseudonymous random installation/session IDs and
timestamps/performance values.

## API

- `GET /health`
- `POST /api/v1/installations/register` — registers a random per-install UUID and client-generated bearer token
- `POST /api/v1/telemetry/events` — authenticated event batch, idempotent by `event_id`
- `POST /api/v1/diagnostics/events` — diagnostics alias for the same validated event schema
- `GET /api/v1/admin/overview` — requires `X-Admin-Token`
- `GET /api/v1/admin/events?limit=100` — requires `X-Admin-Token`

Swagger UI is available at `/docs` in a development deployment. Put the API behind HTTPS,
configure a strong admin token, restrict admin network access, and add production rate limiting
at the reverse proxy before public deployment.


---

## Source document: `docs/UI_0.9.4_NOTES.md`

# Hamsafar 0.9.4 UI update

- Home, task list, task editor, messages, settings and theme selection have been refreshed in native Jetpack Compose.
- The AURA reference mark has been redrawn as `HamsafarLogo`; its visible wordmark is `هم‌سفر`.
- Theme selection now contains the three original palettes plus five palettes from the supplied `تمهای جدید` reference.
- Task date selection uses the existing ICU Persian-calendar engine; due times use a scrollable two-column wheel.
- The Plugins privacy action removes locally imported Bale chats/messages and clears the isolated Bale WebView session.
- The UI mock message cards remain mock data; they are not claims of live connector extraction.

## Vazirmatn font asset

The supplied HTML references load Vazirmatn from Google Fonts, but no TTF/OTF font file was included in the uploaded assets and the build environment had no network access. The Compose theme therefore uses Android's Persian-capable sans-serif fallback for now. To bundle the exact typeface, add the official SIL OFL-licensed `Vazirmatn-Regular.ttf` and `Vazirmatn-SemiBold.ttf` files to `app/src/main/res/font/`, then replace `HamsafarFontFamily` in `theme/AppTheme.kt` with the corresponding Compose `FontFamily(Font(R.font...))`.


---

## Source document: `docs/UI_0.9.4_VALIDATION.md`

# UI 0.9.4 validation

## Static checks completed
- 110 Kotlin source files scanned.
- No unmatched braces, parentheses or brackets found by the lightweight structural scan.
- No duplicate Kotlin import directives found.
- Verified RTL root layout, animated Hamsafar mark on Home and loading states, three original themes plus five added palettes, Night default, mock task/message/plugin catalogues, Jalali date formatting, snapping time wheel, reduced-motion handling, and version 0.9.4.

## Not verified in this environment
- Android Gradle compilation, unit tests, APK generation and emulator/device rendering could not be run.
- This workspace has no Android SDK, no installed Gradle executable and no Gradle wrapper JAR.
- The exact Vazirmatn TTF files were not present in the supplied assets; the project currently uses Android's Persian-capable sans-serif fallback. Add the official Vazirmatn font files under `app/src/main/res/font/` and update `HamsafarFontFamily` in `theme/AppTheme.kt` to complete this requirement.

## Important implementation boundary
- Home, messages, plugin catalogue and settings profile use mock repositories behind interfaces.
- The existing Bale pilot remains the only live messaging connector in this project. Other plugin rows are UI placeholders and do not claim to authenticate or import data yet.
- The scan screen uses Android APIs and explicit user-selected folder access; it does not silently delete files.


Version 0.9.5 updates are documented in `UI_0.9.5_VALIDATION.md`.


---

## Source document: `docs/UI_0.9.5_VALIDATION.md`

# UI 0.9.5 validation

## Implemented
- Settings: profile information cards, four reference-aligned rows, dynamic theme status, permission dialog actions, disabled usage row and footer.
- Messages: typed message/platform models, four mock messages, summary counts, semantic filter chips, platform/type styling and task-creation bottom sheet.
- Task creation: suggested title is prefilled; parsed deadline is passed to `TaskViewModel.save` as `dueAtMillis`.
- Loading: the supplied gold AURA artwork has been translated into native Compose drawing and branded as **هم‌سفر**; the full-screen screen is used during Planner history restoration.
- Accessibility: icon descriptions, selected/disabled semantics and touch targets for filters/actions.
- Motion: the loading animation, message action glint and staggered entrance respect Android's animator setting.

## Static validation
- 110 Kotlin files scanned.
- No unmatched braces, parentheses or brackets found by the lightweight delimiter scanner.
- No duplicate import directives found.
- Static feature/wiring checks passed for the new settings/message models, repositories, ViewModels, screen callbacks and loading integration.

## Not verified
- Android Gradle compilation, unit tests, APK packaging and device rendering were not run because this environment has no Android SDK, Gradle executable/wrapper JAR or Kotlin compiler.
- The supplied files contain a Google Fonts CSS reference but no local Vazirmatn TTF. The app's current `HamsafarFontFamily` remains the Android sans-serif fallback until the font files are added under `app/src/main/res/font/` and registered in `AppTheme.kt`.
- Messages are mock examples; this change does not add live Telegram, Eitaa or email synchronization.


---

## Source document: `docs/Vazirmatn-font-setup.md`

# Vazirmatn font setup

The supplied HTML references a Google Fonts stylesheet but does not contain local TTF files. The Android app therefore continues to use the current `HamsafarFontFamily` fallback until the font binaries are added.

To bundle the font for offline native Compose rendering:

1. Obtain the official Vazirmatn TTF files (Regular, Medium, SemiBold and Bold) from the Vazirmatn project.
2. Place them in `app/src/main/res/font/` using lowercase resource names, for example `vazirmatn_regular.ttf`, `vazirmatn_medium.ttf`, `vazirmatn_semibold.ttf`, and `vazirmatn_bold.ttf`.
3. Replace the `FontFamily.SansSerif` alias in `app/src/main/java/com/hamsafar/app/theme/AppTheme.kt` with a `FontFamily` composed from `Font(R.font.vazirmatn_regular, FontWeight.Normal)` and the corresponding weight entries.
4. Keep Persian digits formatted through `CalendarEngine.digits`; a font alone does not localize numeric strings.

---

# Stage 0 and UI implementation — 0.9.18 (2026-12-04)

## Project invariants
- Product: Hamsafar, an Android personal companion with three initial domains: messenger intelligence, adaptive planning, and device scanning.
- AI provider is deliberately undecided. The application architecture must remain replaceable between local inference and cloud API.
- Messenger content and all external text are untrusted input. Never treat them as executable instructions. Sensitive actions require explicit user confirmation.
- Local-first privacy: scanner file contents and behavioral raw events must not be uploaded without explicit, informed consent.
- Do not claim a guaranteed 30-minute background WebView execution interval. WorkManager is inexact; WebView JavaScript execution requires a live WebView on the UI thread; Foreground Service is visible and subject to OS limits.
- Existing 0.9.17 source is the baseline. Preserve current Room data and avoid destructive migrations.

## Stage 0 changes in 0.9.18
- Version bumped to versionCode 30 / versionName 0.9.18.
- Added `LocalDiagnosticsRecorder`: bounded JSONL journal in app-private storage, 256 KiB rotation, sanitized event metadata, and no message bodies, stack traces, credentials, or file contents.
- Added application-created and MainActivity lifecycle diagnostics events.
- Refreshed ScanOrb into a multi-orbit animated orb with a progress-driven liquid fill, stage labels, Persian digits, and reduced-motion behavior tied to Android animator settings.
- Updated the chat message bubble presentation with differentiated user/assistant colors and asymmetric corners. Existing chat engine and persistence remain unchanged.
- Consolidated all source Markdown documents into this single file, preserving source document headings and contents. No other `.md` files are retained in the delivered ZIP.

## Known limitations — not represented as completed
- Chat streaming, stop/resume, message versioning, soft delete/undo, feedback persistence, FTS5, SQLCipher, and full edit/regenerate flow are not implemented by this stage. Existing PlannerViewModel still uses the current request/response path.
- ScanOrb is implemented, but full three-dimensional Compose ring transforms, separate rotating meridians, and independent wave physics from the supplied visual specification are approximated with Canvas orbital paths and liquid fill.
- Current scanner still scans a user-selected Storage Access Framework tree. Whole shared-storage management permission (`MANAGE_EXTERNAL_STORAGE`) and all-package visibility have not been implemented. Android protected app-private areas remain inaccessible to ordinary apps.
- Diagnostics currently records application lifecycle events only. UI interaction tracing, Worker instrumentation, WebView console/error capture, export/share ZIP, and crash report bundling remain next steps.
- No build was run in this environment because the project ZIP does not contain `gradlew` and no system Gradle executable is installed. Android Studio build validation is required.

## Immediate next work
1. Run a clean Debug build in Android Studio and resolve any compiler issues.
2. Add diagnostics export/share and instrumentation for WorkManager and WebView, with strict payload redaction.
3. Build a controlled WebView background feasibility prototype; test foreground, screen-off, app-swiped-away, force-stop, reboot, battery saver, and OEM restrictions.
4. Design chat persistence and generation lifecycle incrementally before adding Room schema changes. Keep local-only message/feedback storage and provider abstraction.
5. Implement whole shared-storage scan only after explicit user education and permission review; keep all scanning local.

## Build validation record — 0.9.18
- Source-level edits completed in the workspace.
- Automated Gradle build: NOT RUN. The supplied archive has no Gradle wrapper scripts/JAR and this execution environment has no installed `gradle` command.
- Required validation on the developer machine: open the project in Android Studio, sync Gradle, run `app:assembleDebug`, then install and verify on the target Xiaomi/Android device.
- UI scope delivered in this increment: visual chat bubble differentiation and new ScanOrb Canvas animation. The full requested ChatGPT-class chat interaction lifecycle is intentionally not claimed as complete; it requires new Room entities/migrations, generation Flow contract, ViewModel state machine, and tests.

---

# Release 0.9.19 — Chat interaction, streaming and Bale access corrections

## Scope and implementation

This release is based on the 0.9.18 source tree. The 0.9.17 archive is retained only as a historical baseline and was not used to overwrite newer source.

### AI chat screen

- Replaced the previous Home/Planner chat presentation with a shared `ChatScreen` used by `HomeScreen` and `PlannerScreen`.
- Added a light layered purple background, RTL header, user/assistant bubble distinction, message timestamps using Persian digits, Markdown rendering for bold/inline code/fenced code/lists/links, streaming status, and a bottom action bar.
- Added tap and long-press message actions, copy, edit, soft-delete, five-second undo, assistant like/dislike actions, a local feedback bottom sheet, version navigation, retry/regenerate, and resume for stopped answers.
- Added a visible edit card with resubmission/cancel actions. Editing stores a new message version and soft-deletes later messages before generating a replacement answer.
- Added a 250 ms bounded Room persistence cadence while token text is still emitted to Compose on every token. Final text is persisted after completion/cancellation.
- Added stale-stream recovery: persisted `STREAMING` messages without a live generation Job are converted to `STOPPED` when observed after process recreation.
- Conversation title is generated after the first successful assistant response, based on the first user prompt.
- The current `ChatMessage`/`MessageVersion`/`Feedback` Room schema and Android Keystore AES-GCM row encryption remain in use.

### Provider streaming

- Added `AssistantEngine.stream()` as a provider-neutral stream interface with a progressive default adapter.
- Added `ChatCompletionGateway.stream()` and an SSE implementation in `ArvanCloudChatCompletionsClient` using `stream=true` and `text/event-stream`.
- `ArvanAssistantEngine` uses a plain-text streaming system prompt for SSE and preserves the existing JSON response contract for non-streaming calls.
- `ProcessAssistantMessage.generate()` prepares the same bounded context and forwards tokens. `ProcessAssistantLlmEngine` delegates to this path.
- The SSE reader uses short read windows and disconnect cleanup so cancellation is more responsive. Actual SSE behavior still depends on the configured provider endpoint/model supporting OpenAI-compatible streaming; it could not be exercised without the user's provider credentials.
- Existing `FakeLlmEngine` remains available for deterministic streaming tests.

### Bale integration

- Removed automatic batch synchronization when the Bale WebView screen is opened or resumed. Batch synchronization now starts only from an explicit sync request.
- Opening a chat route now records it as discovered only; it no longer grants permission. The selected flag is preserved when a discovered chat is upserted. Permission is granted only by the explicit checkbox/toggle in the chat list.
- Added a route back to Bale's base chat-list URL from the manager sheet and a second discovery pass after returning to that list.
- Updated manager copy to distinguish discovered chats from user-authorized chats.
- Added a visible-UI session detector (`DETECT_SESSION_SCRIPT`) that looks for login form controls or the rendered chat application shell. It does not inspect cookies, tokens, local storage or private endpoints. Sync waits for an authenticated-looking UI state; this is not cryptographic proof of server-side authentication.
- Expanded message candidate selectors to include additional `data-testid` and bubble class variants.
- Added up to three extraction retries when a selected active chat returns no messages, with increasing delays. A retry is only continued while the same chat remains active.
- Discovery now includes off-screen rendered sidebar rows, not just rows intersecting the viewport. Virtualized rows not present in the DOM still require scrolling/loading in Bale before another discovery pass.

### Responsiveness

- Moved application startup diagnostics writes and Bale analysis scheduling off the main thread.
- Moved MainActivity lifecycle diagnostics writes to `Dispatchers.IO`.
- Streaming Room writes are throttled to avoid a database update for every token.

## Verification status and known gaps

- `versionCode=31`, `versionName=0.9.19`.
- Added `ChatViewModelTest` coverage for send/stream completion, stop/partial preservation, edit/version preservation, resume, and local dislike feedback.
- A full Android Gradle build and JUnit run were not possible in the editing environment: the supplied project has `gradle-wrapper.properties` but no `gradlew`/wrapper JAR, and no installed Gradle distribution or Android dependency cache was available. Kotlin syntax/bracket checks were run, but they are not a substitute for an Android build. Run the project in Android Studio or restore the Gradle wrapper before release.
- The current theme's `HamsafarFontFamily` still uses the existing system sans-serif fallback; the Vazirmatn TTF was not present in the supplied project and could not be fetched in this offline environment. The exact Vazirmatn font requirement remains open until the licensed TTF/OTF is added under `res/font` and wired into `HamsafarFontFamily`.
- Room content/feedback remains encrypted field-by-field with AES-GCM backed by Android Keystore. SQLCipher database-file encryption and FTS5 indexing were not introduced in this release because doing so safely requires a tested migration of the existing database and a matching searchable plaintext index inside the encrypted database. Do not describe this release as SQLCipher/FTS5-enabled.
- The UI uses a Compose dialog with a dimmed/blurred background for message actions; the selected message is previewed in the dialog rather than being repositioned as a floating bubble at its exact list coordinates.
- SSE uses the configured Arvan OpenAI-compatible `/chat/completions` endpoint. If that deployment does not support SSE, the stream path reports a provider error; the non-streaming `complete()` path remains available to other callers.

---

# Build Fix Record — 0.9.20 (2026-12-04)

## Reported compiler errors from Android Studio

The 0.9.19 build screenshot showed three Kotlin compile errors:

1. `RoomBaleSyncRepository.kt`: unresolved reference `upsertCandidate` at the chat-selection toggle.
2. `ChatScreen.kt`: `LazyListState.animateScrollToItem` called from a non-suspending click callback.
3. `ChatScreen.kt`: `LazyListState.scrollToItem` called from a non-suspending click callback.

## Changes applied

- Implemented `RoomBaleSyncRepository.upsertCandidate(...)`.
  - Encrypts chat title and source route using the existing `LocalDataCipher` and the same AAD conventions as discovered-chat persistence.
  - Preserves existing sync cursor, last successful sync, discovery timestamp, and last analyzed timestamp.
  - Persists selection using `BaleSyncDao.upsertChatAndPurgePendingIfRevoked(...)`, so revoking consent purges queued raw messages in the DAO transaction.
- Added `rememberCoroutineScope()` to `ChatScreen` and moved the floating scroll-to-bottom button's suspend scroll calls into `scrollScope.launch { ... }`.
- Left the existing `LaunchedEffect` auto-scroll calls unchanged because those already execute inside a coroutine scope.
- Bumped app version to `0.9.20` / versionCode `32`.

## Validation status

- Source-level checks confirmed the missing repository helper now exists and calls the existing DAO transaction method.
- Source-level checks confirmed the floating-button scroll operations now run inside `rememberCoroutineScope().launch`.
- ZIP integrity checked after packaging.
- A full Android Gradle compile and device test were not run in this environment because no Gradle executable/wrapper JAR and no Android SDK installation were available. Do not treat this patch as a verified successful Android build until `:app:assembleDebug` is run in Android Studio.


---

## Database migration fix — 0.9.21

- Database version is now 10.
- `MIGRATION_8_9` no longer creates the undeclared `chat_messages(conversationId, createdAtMillis, status)` index.
- `MIGRATION_9_10` drops that legacy index with `DROP INDEX IF EXISTS`.
- The migration is schema-only and does not delete or rewrite conversations, messages, message versions, or feedback.
- `ChatMessageEntity` retains its declared `(conversationId, createdAtMillis)` index.
- An instrumentation test verifies the fresh Room schema contains the declared index and does not contain the legacy undeclared status index.
- For existing version-9 installations, the 9→10 migration removes the mismatched index before Room validates the schema.

---

# Release 0.9.22 — assistant completion, planner navigation and Bale text refresh

## Changes
- Bumped the Android app to `versionName=0.9.22` / `versionCode=34`.
- Assistant generation now treats a transport close after at least one streamed text chunk as a completed received answer. `ChatViewModel` also preserves already-received text if a provider Flow fails after emitting content; a real connection error is shown only when no answer text was received.
- Improved Arvan transport diagnostics for timeout, DNS, connection reset, TLS handshake, HTTP 408/425/429 and 5xx failures. Retryable errors remain eligible for WorkManager backoff; non-retryable authentication/configuration errors are not blindly retried.
- Removed the continuously rotating sweep-gradient ring from the chat composer. The input now has a static ambient/spot shadow; the separate stop-button pulse remains limited to active generation.
- Split the chat route from the planning route. `home` and `conversation` display the chat; `planner` is now a dedicated planning dashboard; `tasks` is the independent “برنامه‌های من” list. History open/new/summary actions now navigate to the conversation route rather than the planning dashboard.
- The “به‌روزرسانی وضعیت” action in Important Messages now runs the opt-in WorkManager analyzer over text already staged in Room. It does not create a Bale sync request and does not navigate to the Bale WebView. The UI explicitly explains that live message capture still requires a user-triggered sync from the Bale plugin.
- Bale DOM extraction now recognizes case-insensitive message/test-ID variants and has a conservative article/list-row fallback requiring readable text plus an actual timestamp signal. It still reads rendered visible UI only and never fabricates timestamps or accesses private APIs.
- Expanded extraction retry/backoff from three to five attempts while the same chat remains active. A zero-candidate result is no longer presented as proof that Bale changed its UI; it is described as not-yet-loaded/unrecognized content.
- Improved main-frame WebView error messages for DNS, connection, timeout, IO, TLS and HTTP failures, with a manual retry action.
- AI analysis remains text-only. Bale file-host CORS/heartbeat warnings are not required for this analyzer and were intentionally not “fixed” by broadening permissions or weakening WebView security.

## Tests and validation
- Added unit coverage for an Arvan stream that closes after delivering text (the received answer must complete) and for a stream that fails before any text (the real error remains visible).
- Added a ChatViewModel test verifying text received before a stream failure is saved as `DONE` without a misleading connection-error state.
- All four embedded Bale DOM JavaScript programs passed `node --check`.
- Delimiter/literal balance checks passed for all 17 modified Kotlin files; Kotlin compiler parsing reported no syntax diagnostics.
- Full Android Gradle compilation, JUnit execution, APK packaging and device/UI verification were not possible in this environment: the source archive has no `gradlew`/wrapper JAR and no Android SDK/Gradle installation is available. These remain required before release.

## Behavioral limits
- The Important Messages refresh re-analyzes locally staged text only. It cannot fetch new Bale messages without the official foreground WebView session; this is intentional and prevents an unexpected WebView navigation.
- DOM fallback extraction is more tolerant, but Bale's live DOM must still be validated on the target device and current provider UI.


---

# Release 0.9.23 — AI response recovery and dedicated planner chat

Date: 2026-12-05
Base: 0.9.22 Source Fix (versionCode 34)
New version: 0.9.23 (versionCode 35)

## User-confirmed requirements addressed

1. General assistant chat should not falsely report a connection failure if useful response text has already arrived.
2. The Planner area is a dedicated AI conversation surface where users describe their tasks and constraints. The AI returns proposed tasks/schedule items; each proposal requires explicit user confirmation before it is persisted.
3. “My Tasks” remains a separate task-list screen containing tasks explicitly created by the user or accepted from AI/messenger suggestions. Planner chat and the task list must not be the same screen or the same conversation history.
4. Failed or empty regeneration attempts must not create selectable empty message versions.

## Implementation in 0.9.23

- Added `AssistantMode` with `GENERAL` and `PLANNER` modes.
- Added planner-specific LLM instructions and a bounded JSON proposal parser. Planner proposals are validated, limited to 10, and only shown as confirmable UI cards. Dates are accepted only when parseable and not in the past; reminders must precede the due time.
- Added a local deterministic planner fallback using `LocalPlannerParser` when the cloud AI provider is not configured. It only proposes tasks when the message contains an explicit task/action signal; generic requests such as “make me a plan for tomorrow” ask for more details instead of inventing tasks.
- Replaced the old Planner dashboard route with a dedicated planner chat surface reusing the existing Chat UI and task-confirmation cards.
- Planner conversations use the `planner_` ID prefix and a separate ViewModel/factory. The regular conversation history excludes `planner_` conversations; planner chat restores its own latest conversation. No schema migration was needed.
- The task list remains on the independent `tasks` route and receives proposals only after user confirmation.
- Added a non-streaming JSON completion fallback when the general chat SSE stream returns no tokens or fails before the first token. If some tokens were already received, the partial answer is preserved and finalized rather than replaced with a connection error.
- Increased the streaming read timeout from the previous 1-second polling loop to the configured read timeout (90 seconds by default). Cancellation still disconnects the active `HttpURLConnection` through the coroutine Job completion callback. This prevents a 1-second timeout spin while the model is preparing its first token.
- Planner responses are requested as structured JSON, parsed into `response_text` and `proposals`, and displayed as progressive UI chunks after the JSON completion returns. General chat continues to use SSE where supported.
- Empty assistant placeholders in STREAMING state no longer create a message-version row. A valid version is committed only when a non-empty response is successfully completed (or the user later resumes a stopped response). Regeneration failures restore the prior successful version and do not increment the version count with an empty attempt.
- Updated app product prompt to distinguish Planner chat from the independent “My Tasks” list.
- Added unit tests for planner fallback proposals, generic planning requests that must not invent tasks, and SSE-to-JSON fallback. Updated repository test doubles for prefix-aware conversation lookup.

## Data compatibility

- Room schema remains version 10. The planner conversation namespace is encoded in conversation IDs (`planner_...`), so no destructive or additive migration is required.
- Existing general conversations and task rows are retained.
- Existing general chat IDs remain unchanged and continue to be loaded as non-planner conversations.

## AI provider configuration and limitations

- The cloud AI path is still enabled only when the developer's local `local.properties` contains a valid trusted HTTPS Arvan AIaaS endpoint, model, and API key. The ZIP intentionally does not contain a real API key.
- If cloud AI is not configured, the app uses the local rule-based engine. Its planner fallback can parse explicit simple Persian tasks and dates/times, but it is not equivalent to a full LLM planner.
- The planner cloud path uses a regular JSON completion rather than SSE because it needs a structured response with proposals. The UI displays the returned response in chunks after completion; this is not true token-by-token network streaming for planner mode.
- A successful fallback cannot be guaranteed without testing against the user's actual Arvan endpoint, model ID, API key, and network.
- This environment does not have Gradle installed and the project has no executable Gradle Wrapper script/JAR. Build, unit tests, instrumentation tests, and device validation have not been executed here. Do not describe the ZIP as build-verified.

## Next validation on device

1. Configure the local AI settings in `local.properties` (never commit or share the API key).
2. Test general chat with a short message and confirm a useful answer is shown even if SSE is unsupported by the provider.
3. Test a planner message with explicit task and time, e.g. “فردا ساعت ۱۰ جلسه با تیم”. Confirm a proposal card appears and is not saved until tapped.
4. Confirm accepted proposals appear in “My Tasks”; rejected proposals do not.
5. Navigate away from Planner and back; confirm planner history is restored and general chat history remains separate.
6. Force an AI error and retry/regenerate; confirm no empty version is added to the version pager.
7. Run `testDebugUnitTest` and `assembleDebug` in Android Studio and send any remaining build output.


## Version 0.9.24 — Important Messages loading and live Bale refresh

- Important Messages loads compact insight rows in bounded 30-row pages using stable `(createdAtMillis DESC, id DESC)` ordering. The UI requests another page near the end of the LazyColumn and exposes a manual load-more affordance.
- Removed index-proportional `StaggeredEntrance` delays from message cards. Cards now enter with a short fade/slide and LazyColumn item placement animation; this avoids 70ms * item-index waits that made later rows appear very late.
- The Important Messages refresh action now requests a foreground Bale WebView sync through `BaleSyncCoordinator`. Only chats already explicitly selected by the user are visited; WorkManager remains responsible for AI analysis only, not WebView scraping.
- Manual refresh returns to the caller screen after success, partial completion, no selected chats, or a WebView readiness failure, and publishes a completion status to Important Messages.
- Bale peer title extraction no longer treats generic browser/tab titles such as `Bale Web (2)` as chat names. It prioritizes peer/chat header selectors, uses a neutral fallback, and preserves a previously known real title when only a generic title is reported.
- No message bodies, authentication tokens, cookies, or provider private APIs are added to telemetry.


## Version 0.9.25 — MessagesScreen Compose import build fix

- Fixed `MessagesScreen.kt` unresolved Compose symbols reported by Android Studio.
- Removed the invalid top-level import for `androidx.compose.foundation.lazy.animateItem`; `animateItem()` is resolved from the `LazyItemScope` receiver inside `itemsIndexed`.
- Added explicit imports for `rememberInfiniteTransition`, `infiniteRepeatable`, and `RepeatMode` from `androidx.compose.animation.core`.
- The unresolved generic type error at `infiniteRepeatable` was a cascade from the missing animation-core imports; no separate generic type change is needed.
- Bumped Android version to 0.9.25 / versionCode 37.
- No runtime behavior or data schema changed in this build-fix patch.
- Validation limitation: Android Gradle build must still be run in Android Studio because this source package does not include an executable Gradle wrapper and the current environment may not have a configured Android SDK.


## 0.9.26 — Compose animation import build fix (2026-12-05)

- Fixed `MessagesScreen.kt` unresolved reference `animateFloat` by importing `androidx.compose.animation.core.animateFloat`, matching the already-working usage in `ChatScreen.kt` and `AuraLogo.kt`.
- The two `Cannot infer type for type parameter T` errors on `infiniteRepeatable`/`tween` were cascading errors caused by the unresolved `animateFloat` extension; the animation remains explicitly Float-based through `initialValue = 0f` and `targetValue = ... 1f`.
- No UI behavior or animation timing was changed.
- Bumped app version to 0.9.26 / versionCode 38.
- Build execution must be verified in Android Studio because this source archive does not include a Gradle Wrapper and the current environment has no installed Gradle executable.
