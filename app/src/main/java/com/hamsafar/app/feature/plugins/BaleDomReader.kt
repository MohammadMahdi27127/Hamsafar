package com.hamsafar.app.feature.plugins

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import com.hamsafar.app.domain.plugins.BaleChatCandidate
import com.hamsafar.app.domain.plugins.BaleSyncIdentity
import com.hamsafar.app.domain.plugins.BaleVisibleMessage

/** A message sent only by the origin-restricted WebMessageListener installed in the Bale main frame. */
data class BaleBridgeEvent(
    val type: String,
    val candidate: BaleChatCandidate
)

data class BaleDomExtractionStats(
    val rootType: String = "unknown",
    val candidateCount: Int = 0,
    val visibleCandidateCount: Int = 0,
    val renderedCandidateCount: Int = 0,
    val textCount: Int = 0,
    val timestampedCount: Int = 0,
    val messageCount: Int = 0,
    val skippedNoTimestampCount: Int = 0,
    val timeCandidateCount: Int = 0,
    val dateContextCount: Int = 0,
    val reason: String? = null
)

data class BaleVisibleSnapshot(
    val sourceKey: String,
    val messages: List<BaleVisibleMessage>,
    val stats: BaleDomExtractionStats = BaleDomExtractionStats()
)

class BaleDomReadException(
    val diagnosticCode: String,
    override val message: String
) : IllegalStateException(message)

/**
 * Reads only rendered, non-hidden DOM nodes on the exact Bale web origin.
 * It does not inspect cookies, storage, hidden application state, network calls or private APIs.
 */
object BaleDomReader {
    /** Visible UI-only session check. It deliberately does not inspect cookies or storage. */
    val DETECT_SESSION_SCRIPT = """(() => {
      if (location.origin !== 'https://web.bale.ai') return JSON.stringify({state:'unknown',reason:'wrong_origin'});
      const clean = v => (v || '').replace(/\s+/g,' ').trim();
      const visible = el => {
        if (!el || el.closest('[hidden],[aria-hidden="true"]')) return false;
        const style = getComputedStyle(el);
        if (style.display === 'none' || style.visibility === 'hidden' || Number(style.opacity) === 0) return false;
        const r = el.getBoundingClientRect();
        return r.width > 0 && r.height > 0;
      };
      const inputs = Array.from(document.querySelectorAll('input,button,[role="button"]')).filter(visible);
      const loginInput = inputs.some(el => {
        const type = (el.getAttribute('type') || '').toLowerCase();
        const hint = clean([el.getAttribute('placeholder'),el.getAttribute('aria-label'),el.getAttribute('name'),el.innerText].join(' ')).toLowerCase();
        return ['tel','number','password'].includes(type) || /شماره|موبایل|تلفن|کد تایید|کد تأیید|رمز یکبار مصرف|phone|otp|verification code/.test(hint);
      });
      const bodyText = clean(document.body && document.body.innerText).slice(0,12000);
      const loginCopy = /ورود به حساب|شماره تلفن همراه|شماره موبایل|کد تایید|کد تأیید|تایید شماره|تأیید شماره|sign in|log in|verification code/i.test(bodyText);
      if (loginInput || (loginCopy && inputs.length > 0 && !document.querySelector('main,[role="main"]'))) {
        return JSON.stringify({state:'login_required',reason:'visible_login_form'});
      }
      const chatShell = Array.from(document.querySelectorAll('aside,[role="navigation"],[data-testid*="chat-list"],[class*="sidebar"],[class*="Sidebar"],[class*="ChatList"],[class*="chat-list"]')).some(visible);
      const conversationList = Array.from(document.querySelectorAll('[role="list"],[role="listitem"],[data-testid*="conversation"],[class*="conversation-list"]')).some(visible);
      const composer = Array.from(document.querySelectorAll('[contenteditable="true"],textarea,input')).some(visible);
      const appShell = chatShell || conversationList || (composer && /گفتگو|چت|پیام|chat|message/i.test(bodyText));
      const appCopy = /گفتگوها|گفتگو|پیام‌های اخیر|پیام جدید|جستجوی گفتگو|چت‌ها|چت|chats|recent chats/i.test(bodyText);
      if (appShell && appCopy) return JSON.stringify({state:'authenticated_ui',reason:'visible_chat_application'});
      return JSON.stringify({state:'unknown',reason:'no_stable_visible_signal'});
    })()"""

    /**
     * Manual fallback discovery. In addition to visible sidebar links, include the currently open
     * conversation when Bale exposes its selected peer as /chat?uid=... (observed in device logs).
     */
    val DISCOVER_CHATS_SCRIPT = """(() => {
      if (location.origin !== 'https://web.bale.ai') return JSON.stringify({error:'origin'});
      const clean = (v) => (v || '').replace(/\s+/g,' ').trim();
      const ignored = /^(جستجو|تنظیمات|پروفایل|تماس|بازگشت|ارسال|پیام جدید|گفتگوی جدید|new chat|search|settings|profile|bale|بله)$/i;
      const genericTitle = v => /^(?:bale(?:\s+web)?(?:\s*\(\d+\))?|web\s+bale(?:\s*\(\d+\))?|گفتگوی بله|پیام‌رسان بله|پیام رسان بله)$/i.test(clean(v));
      const readPeerTitle = () => {
        const headerRoots = Array.from(document.querySelectorAll(
          '[data-testid*="chat-header" i],[class*="chat-header" i],[class*="ChatHeader"],main header,[role="main"] header'
        ));
        const selectors = [
          'h1','h2','[role="heading"]','[data-testid*="chat-title" i]','[data-testid*="peer-title" i]',
          '[data-testid*="peer-name" i]','[class*="peer-title" i]','[class*="PeerTitle"]',
          '[class*="peer-name" i]','[class*="PeerName"]','[class*="chat-title" i]','[class*="ChatTitle"]'
        ];
        for (const root of headerRoots) {
          for (const selector of selectors) {
            for (const el of root.querySelectorAll(selector)) {
              const value = clean(el.innerText || el.getAttribute('aria-label') || el.getAttribute('title'));
              if (value.length >= 2 && value.length <= 120 && !ignored.test(value) && !genericTitle(value)) return value;
            }
          }
          const lines = String(root.innerText || '').split(/\n+/).map(clean).filter(Boolean);
          const peerLine = lines.find(line => line.length >= 2 && line.length <= 120 &&
            !ignored.test(line) && !genericTitle(line) &&
            !/^(online|last seen|typing|members?\s*\d*|آنلاین|آخرین بازدید|در حال نوشتن|اعضا\s*\d*)$/i.test(line));
          if (peerLine) return peerLine;
        }
        const doc = clean(document.title);
        return doc.length >= 2 && doc.length <= 120 && !ignored.test(doc) && !genericTitle(doc) ? doc : '';
      };
      const out = []; const seen = new Set();
      const uid = new URLSearchParams(location.search).get('uid');
      if (uid && /^[A-Za-z0-9_-]{1,120}$/.test(uid)) {
        const sourceKey = 'provider:uid:' + uid;
        const title = readPeerTitle() || 'گفتگوی بله';
        out.push({sourceKey,title,subtitle:'گفتگوی باز فعلی'}); seen.add(sourceKey);
      }
      const visible = (el) => {
        if (!el || el.closest('[hidden],[aria-hidden="true"]')) return false;
        const style = getComputedStyle(el);
        if (style.display === 'none' || style.visibility === 'hidden' || Number(style.opacity) === 0) return false;
        const r = el.getBoundingClientRect();
        // Include off-screen but rendered list rows so a scrollable sidebar can be indexed in one pass.
        return r.width > 140 && r.height > 34;
      };
      const scope = document.querySelector('aside,[class*="sidebar"],[class*="Sidebar"],[class*="chat-list"],[class*="ChatList"]') || document.body;
      const nodes = Array.from(scope.querySelectorAll('a[href],[data-chat-id],[data-peer-id],[data-conversation-id],[role="listitem"]')).slice(-160);
      for (const el of nodes) {
        if (!visible(el) || el.closest('header,nav,[role="navigation"],footer')) continue;
        const parts = (el.innerText || '').split('\n').map(clean).filter(Boolean);
        const title = clean(parts[0] || el.getAttribute('aria-label') || el.getAttribute('title'));
        if (title.length < 2 || title.length > 120 || ignored.test(title)) continue;
        let key = el.getAttribute('data-chat-id') || el.getAttribute('data-peer-id') || el.getAttribute('data-conversation-id');
        if (key) key = 'provider:' + key;
        const anchor = el.matches('a[href]') ? el : el.querySelector('a[href]');
        if (!key && anchor) {
          const u = new URL(anchor.href, location.href);
          if (u.origin === location.origin) {
            const peerUid = new URLSearchParams(u.search).get('uid');
            const route = (u.pathname + u.search + u.hash).replace(/\/$/, '');
            if (peerUid && /^[A-Za-z0-9_-]{1,120}$/.test(peerUid)) key = 'provider:uid:' + peerUid;
            else if (route.length >= 10 && !/^\/(?:home|settings|profile|contacts|calls)?$/i.test(u.pathname)) key = 'route:' + route;
          }
        }
        if (!key || seen.has(key)) continue;
        seen.add(key);
        out.push({sourceKey:key,title,subtitle:parts.slice(1,3).join(' • ')});
        if (out.length >= 100) break;
      }
      return JSON.stringify({origin:location.origin,candidates:out});
    })()"""

    /**
     * Detects the active chat from Bale's SPA route instead of guessing the clicked DOM element.
     * Device logs show that opening a chat changes the main-frame URL to /chat?uid=<peer id>.
     * A small MutationObserver only watches relevant rendered message nodes; it never polls or
     * walks the whole DOM on a timer. Messages are re-read with a 5-second throttle on Android.
     */
    val INSTALL_ACTIVE_CHAT_OBSERVER_SCRIPT = """(() => {
      if (location.origin !== 'https://web.bale.ai') return 'wrong-origin';
      if (window.__hamsafarBaleRouteObserverInstalled) return 'already-installed';
      window.__hamsafarBaleRouteObserverInstalled = true;

      const clean = (v) => (v || '').replace(/\s+/g,' ').trim();
      const ignored = /^(بله|bale|chats|گفتگوها|پیام‌رسان بله|پیام رسان بله)$/i;
      const genericTitle = v => /^(?:bale(?:\s+web)?(?:\s*\(\d+\))?|web\s+bale(?:\s*\(\d+\))?|گفتگوی بله|پیام‌رسان بله|پیام رسان بله)$/i.test(clean(v));
      const messageSelector = '[data-message-id],[data-mid],[data-testid*="message" i],[data-testid*="bubble" i],[class*="message" i],[class*="bubble" i]';
      let lastActiveSignature = '';
      let lastActiveKey = '';
      let lastActiveCandidate = null;
      let lastMessageNoticeAt = 0;
      let routeTimer = 0;
      let messageTimer = 0;

      function activeCandidate() {
        if (location.pathname !== '/chat' && !/^\/chat\/.+/i.test(location.pathname)) return null;
        const uid = new URLSearchParams(location.search).get('uid');
        let sourceKey = '';
        if (uid && /^[A-Za-z0-9_-]{1,120}$/.test(uid)) {
          sourceKey = 'provider:uid:' + uid;
        } else {
          const route = (location.pathname + location.search + location.hash).replace(/\/$/, '');
          if (route.length < 10 || route.length > 500 || route.startsWith('//')) return null;
          sourceKey = 'route:' + route;
        }
        let title = '';
        const headerRoots = Array.from(document.querySelectorAll(
          '[data-testid*="chat-header" i],[class*="chat-header" i],[class*="ChatHeader"],main header,[role="main"] header'
        ));
        const selectors = [
          'h1','h2','[role="heading"]','[data-testid*="chat-title" i]','[data-testid*="peer-title" i]',
          '[data-testid*="peer-name" i]','[class*="peer-title" i]','[class*="PeerTitle"]',
          '[class*="peer-name" i]','[class*="PeerName"]','[class*="chat-title" i]','[class*="ChatTitle"]'
        ];
        for (const root of headerRoots) {
          for (const selector of selectors) {
            for (const node of root.querySelectorAll(selector)) {
              const value = clean(node.innerText || node.getAttribute('aria-label') || node.getAttribute('title'));
              if (value.length >= 2 && value.length <= 120 && !ignored.test(value) && !genericTitle(value)) { title = value; break; }
            }
            if (title) break;
          }
          if (!title) {
            const lines = String(root.innerText || '').split(/\n+/).map(clean).filter(Boolean);
            const peerLine = lines.find(line => line.length >= 2 && line.length <= 120 &&
              !ignored.test(line) && !genericTitle(line) &&
              !/^(online|last seen|typing|members?\s*\d*|آنلاین|آخرین بازدید|در حال نوشتن|اعضا\s*\d*)$/i.test(line));
            if (peerLine) title = peerLine;
          }
          if (title) break;
        }
        if (!title) {
          const docTitle = clean(document.title);
          if (docTitle.length >= 2 && docTitle.length <= 120 && !ignored.test(docTitle) && !genericTitle(docTitle)) title = docTitle;
        }
        if (!title) title = 'گفتگوی بله';
        return {sourceKey, title:title.slice(0,120)};
      }

      function post(type, candidate) {
        try {
          if (!candidate || !window.HamsafarBaleBridge || !window.HamsafarBaleBridge.postMessage) return;
          window.HamsafarBaleBridge.postMessage(JSON.stringify({type,sourceKey:candidate.sourceKey,title:candidate.title}));
        } catch (_) { /* Bridge errors must never affect Bale's own UI. */ }
      }

      function detectActiveChat() {
        const candidate = activeCandidate();
        if (!candidate) {
          if (lastActiveCandidate) post('chat_closed', lastActiveCandidate);
          lastActiveSignature = ''; lastActiveKey = ''; lastActiveCandidate = null;
          return;
        }
        const signature = candidate.sourceKey + '|' + candidate.title;
        if (signature === lastActiveSignature) return;
        if (candidate.sourceKey !== lastActiveKey) lastMessageNoticeAt = 0;
        lastActiveSignature = signature;
        lastActiveKey = candidate.sourceKey;
        lastActiveCandidate = candidate;
        post('active_chat', candidate);
      }

      function scheduleActiveChat(delay) {
        if (routeTimer) clearTimeout(routeTimer);
        routeTimer = setTimeout(detectActiveChat, delay);
      }

      function notifyMessagesChanged() {
        const candidate = activeCandidate();
        if (!candidate || candidate.sourceKey !== lastActiveKey) return;
        const now = Date.now();
        if (now - lastMessageNoticeAt < 5000) return;
        lastMessageNoticeAt = now;
        post('messages_updated', candidate);
      }

      function isMessageMutation(record) {
        const target = record.target && (record.target.nodeType === 1 ? record.target : record.target.parentElement);
        if (target && target.closest && target.closest(messageSelector)) return true;
        if (record.addedNodes) {
          for (const node of record.addedNodes) {
            if (node.nodeType === 1 && node.matches &&
                (node.matches(messageSelector) || (node.querySelector && node.querySelector(messageSelector)))) return true;
          }
        }
        return false;
      }

      const originalPushState = history.pushState;
      history.pushState = function() {
        const result = originalPushState.apply(this, arguments);
        scheduleActiveChat(180);
        return result;
      };
      const originalReplaceState = history.replaceState;
      history.replaceState = function() {
        const result = originalReplaceState.apply(this, arguments);
        scheduleActiveChat(180);
        return result;
      };
      window.addEventListener('popstate', () => scheduleActiveChat(120));
      window.addEventListener('hashchange', () => scheduleActiveChat(120));
      document.addEventListener('click', () => scheduleActiveChat(350), true);

      const messageRootSelector = '[data-testid*="message-list" i],[data-testid*="chat-history" i],[class*="messages-list" i],[class*="chat-messages" i],[class*="message-history" i],[role="log"],[role="main"],main';
      let messageTextObserver = null;
      let observedMessageRoot = null;
      let rootAttachTimer = 0;
      function attachMessageTextObserver() {
        const nextRoot = document.querySelector(messageRootSelector);
        if (!nextRoot || nextRoot === document.body || nextRoot === observedMessageRoot) return;
        if (messageTextObserver) messageTextObserver.disconnect();
        observedMessageRoot = nextRoot;
        messageTextObserver = new MutationObserver((records) => {
          if (!records.some(isMessageMutation)) return;
          if (messageTimer) clearTimeout(messageTimer);
          messageTimer = setTimeout(notifyMessagesChanged, 1200);
        });
        messageTextObserver.observe(nextRoot, {subtree:true,childList:true,characterData:true});
      }
      function scheduleMessageRootAttach() {
        if (rootAttachTimer) clearTimeout(rootAttachTimer);
        rootAttachTimer = setTimeout(attachMessageTextObserver, 250);
      }
      // The document-level observer watches structure only. Character-data observation is limited
      // to the active chat area so unrelated page text changes do not continuously wake the reader.
      const observer = new MutationObserver((records) => {
        let headerChanged = false;
        let messageChanged = false;
        for (const record of records) {
          if (!messageChanged && isMessageMutation(record)) messageChanged = true;
          if (!headerChanged && record.target) {
            const target = record.target.nodeType === 1 ? record.target : record.target.parentElement;
            if (target && target.closest && target.closest('header,[role="banner"],[class*="chat-header"],[class*="ChatHeader"]')) headerChanged = true;
          }
          if (messageChanged && headerChanged) break;
        }
        if (headerChanged) scheduleActiveChat(300);
        if (messageChanged) {
          if (messageTimer) clearTimeout(messageTimer);
          messageTimer = setTimeout(notifyMessagesChanged, 1200);
        }
        scheduleMessageRootAttach();
      });
      if (document.documentElement) observer.observe(document.documentElement, {subtree:true,childList:true,characterData:true});
      attachMessageTextObserver();
      scheduleActiveChat(250);
      return 'installed';
    })()"""

    /**
     * Read a bounded tail of rendered message containers only. The reader deliberately prefers
     * outer message wrappers over nested text spans (Bale may mark both with "message" test IDs),
     * and returns structural counters so an empty result is diagnosable instead of ambiguous.
     */
    val READ_VISIBLE_MESSAGES_SCRIPT = """(() => {
      const origin = 'https://web.bale.ai';
      const empty = (reason, sourceKey = '') => JSON.stringify({
        origin: location.origin, sourceKey, messages: [], reason,
        stats: {rootType:'none',candidateCount:0,visibleCandidateCount:0,renderedCandidateCount:0,textCount:0,timestampedCount:0,messageCount:0,skippedNoTimestampCount:0,reason}
      });
      if (location.origin !== origin) return empty('wrong_origin');
      const isChatRoute = location.pathname === '/chat' || /^\/chat\/.+/i.test(location.pathname);
      const uid = new URLSearchParams(location.search).get('uid');
      const route = (location.pathname + location.search + location.hash).replace(/\/$/, '');
      const sourceKey = !isChatRoute ? '' :
        (uid && /^[A-Za-z0-9_-]{1,120}$/.test(uid) ? 'provider:uid:' + uid :
          (route.length >= 10 && route.length <= 500 && !route.startsWith('//') ? 'route:' + route : ''));
      if (!sourceKey) return empty('route_missing');

      const clean = (v) => (v || '').replace(/\s+/g,' ').trim();
      const normalizeDigits = (v) => String(v || '').replace(/[۰-۹]/g, d => String('۰۱۲۳۴۵۶۷۸۹'.indexOf(d)))
        .replace(/[٠-٩]/g, d => String('٠١٢٣٤٥٦٧٨٩'.indexOf(d)));
      const rendered = (el) => {
        if (!el || el.closest('[hidden], [aria-hidden="true"]')) return false;
        const style = getComputedStyle(el);
        if (style.display === 'none' || style.visibility === 'hidden' || Number(style.opacity) === 0) return false;
        const r = el.getBoundingClientRect();
        return r.width > 0 && r.height > 0;
      };
      const visible = (el) => {
        if (!rendered(el)) return false;
        const r = el.getBoundingClientRect();
        return r.bottom > 0 && r.top < innerHeight && r.right > 0 && r.left < innerWidth;
      };
      const jalaliToGregorian = (jy, jm, jd) => {
        jy += 1595;
        let days = -355668 + (365 * jy) + Math.floor(jy / 33) * 8 + Math.floor(((jy % 33) + 3) / 4) + jd + (jm < 7 ? (jm - 1) * 31 : (jm - 7) * 30 + 186);
        let gy = 400 * Math.floor(days / 146097); days %= 146097;
        if (days > 36524) { gy += 100 * Math.floor(--days / 36524); days %= 36524; if (days >= 365) days++; }
        gy += 4 * Math.floor(days / 1461); days %= 1461;
        if (days > 365) { gy += Math.floor((days - 1) / 365); days = (days - 1) % 365; }
        let gd = days + 1;
        const monthDays = [0,31,((gy % 4 === 0 && gy % 100 !== 0) || gy % 400 === 0) ? 29 : 28,31,30,31,30,31,31,30,31,30,31];
        let gm = 1;
        while (gm <= 12 && gd > monthDays[gm]) { gd -= monthDays[gm]; gm++; }
        return {year:gy, month:gm, day:gd};
      };
      const persianMonthNumbers = {
        'فروردین':1,'اردیبهشت':2,'خرداد':3,'تیر':4,'مرداد':5,'شهریور':6,
        'مهر':7,'آبان':8,'آذر':9,'دی':10,'بهمن':11,'اسفند':12
      };
      const currentJalaliYear = () => {
        try {
          const parts = new Intl.DateTimeFormat('fa-IR-u-ca-persian', {year:'numeric'}).formatToParts(new Date());
          const yearPart = parts.find(part => part.type === 'year');
          const year = Number(normalizeDigits(yearPart && yearPart.value));
          if (year >= 1200 && year <= 1600) return year;
        } catch (_) { /* Older WebView: use the approximate Persian year. */ }
        return new Date().getFullYear() - 621;
      };
      const makeDate = (year, month, day, jalali) => {
        if (jalali) {
          if (month < 1 || month > 12 || day < 1 || day > (month <= 6 ? 31 : (month === 12 ? 30 : 30))) return null;
          const converted = jalaliToGregorian(year, month, day);
          if (month === 12 && day === 30) {
            const nextYearStart = jalaliToGregorian(year + 1, 1, 1);
            if (converted.year === nextYearStart.year && converted.month === nextYearStart.month && converted.day === nextYearStart.day) return null;
          }
          const date = new Date(converted.year, converted.month - 1, converted.day);
          return Number.isNaN(date.getTime()) ? null : date;
        }
        if (year < 1900 || month < 1 || month > 12 || day < 1 || day > 31) return null;
        const date = new Date(year, month - 1, day);
        return date.getFullYear() === year && date.getMonth() === month - 1 && date.getDate() === day ? date : null;
      };
      const dateFromContext = (context) => {
        const value = normalizeDigits(clean(context)).toLowerCase().replace(/[\u200c\u200f]/g, ' ');
        if (!value) return null;
        const now = new Date();
        const relative = value.match(/\b(today|yesterday)\b|دیروز|امروز|پریروز/);
        if (relative) {
          const d = new Date(now.getFullYear(), now.getMonth(), now.getDate());
          if (/yesterday|دیروز/.test(relative[0])) d.setDate(d.getDate() - 1);
          if (/پریروز/.test(relative[0])) d.setDate(d.getDate() - 2);
          return d;
        }
        let match = value.match(/(\d{4})[\/\-.](\d{1,2})[\/\-.](\d{1,2})/);
        if (match) {
          const y = Number(match[1]), m = Number(match[2]), d = Number(match[3]);
          const date = makeDate(y, m, d, y >= 1200 && y <= 1600);
          if (date) return date;
        }
        match = value.match(/(\d{1,2})[\/\-.](\d{1,2})[\/\-.](\d{4})/);
        if (match) {
          const d = Number(match[1]), m = Number(match[2]), y = Number(match[3]);
          const date = makeDate(y, m, d, y >= 1200 && y <= 1600);
          if (date) return date;
        }
        const monthPattern = Object.keys(persianMonthNumbers).join('|');
        const persianDate = value.match(new RegExp('(\\d{1,2})\\s+(' + monthPattern + ')(?:\\s+(\\d{4}))?'));
        if (persianDate) {
          const day = Number(persianDate[1]);
          const month = persianMonthNumbers[persianDate[2]];
          const year = persianDate[3] ? Number(persianDate[3]) : currentJalaliYear();
          const date = makeDate(year, month, day, true);
          if (date) return date;
        }
        const absolute = Date.parse(value);
        if (Number.isFinite(absolute) && absolute > 0) {
          const date = new Date(absolute);
          return new Date(date.getFullYear(), date.getMonth(), date.getDate());
        }
        return null;
      };
      const dateContextFor = (el, root) => {
        let current = el;
        for (let depth = 0; current && current !== root && depth < 8; depth++, current = current.parentElement) {
          const attrs = [current.getAttribute('data-date'), current.getAttribute('aria-label'), current.getAttribute('title')];
          for (const attr of attrs) if (attr && dateFromContext(attr)) return attr;
          let sibling = current.previousElementSibling;
          for (let i = 0; sibling && i < 10; i++, sibling = sibling.previousElementSibling) {
            const attrs = [sibling.getAttribute && sibling.getAttribute('data-date'), sibling.getAttribute && sibling.getAttribute('aria-label'), sibling.getAttribute && sibling.getAttribute('title')];
            for (const attr of attrs) if (attr && dateFromContext(attr)) return attr;
            const text = clean(sibling.innerText || sibling.textContent);
            if (text.length <= 64 && dateFromContext(text)) return text;
          }
        }
        return '';
      };
      const parseTimestamp = (raw, context) => {
        const value = normalizeDigits(clean(raw));
        if (!value) return 0;
        if (/^\d{10,13}$/.test(value)) {
          const numeric = Number(value);
          return Number.isFinite(numeric) ? (value.length <= 10 ? numeric * 1000 : numeric) : 0;
        }
        const absolute = Date.parse(value);
        if (Number.isFinite(absolute) && absolute > 0) return absolute;
        const time = value.match(/(?:^|\D)([01]?\d|2[0-3]):([0-5]\d)(?::([0-5]\d))?/);
        if (!time) return 0;
        const contextDate = dateFromContext(context) || dateFromContext(value);
        const base = contextDate ? new Date(contextDate.getFullYear(), contextDate.getMonth(), contextDate.getDate()) : new Date();
        let hour = Number(time[1]);
        if (/ب\.?ظ\.?|\bPM\b/i.test(value) && hour < 12) hour += 12;
        if (/ق\.?ظ\.?|\bAM\b/i.test(value) && hour === 12) hour = 0;
        base.setHours(hour, Number(time[2]), Number(time[3] || 0), 0);
        if (!contextDate && base.getTime() > Date.now() + 120000) base.setDate(base.getDate() - 1);
        return base.getTime();
      };
      const messageSelector = '[data-message-id],[data-mid],[data-testid*="message" i],[data-testid*="bubble" i],[class*="message" i],[class*="bubble" i]';
      const excludedPart = /(text|content|time|date|sender|author|avatar|status|reaction|reply|attachment|icon|button|toolbar|composer|input|sidebar|header|footer|list|scroll|history)/i;
      const isMessageContainer = (el) => {
        const testId = el.getAttribute('data-testid') || '';
        const className = typeof el.className === 'string' ? el.className : '';
        const providerId = el.getAttribute('data-message-id') || el.getAttribute('data-mid');
        if (providerId) return true;
        return [testId, className].some(signal =>
          signal && /message|bubble/i.test(signal) && !excludedPart.test(signal.replace(/message|bubble/ig,''))
        );
      };
      const dedicatedRoot = document.querySelector('[data-testid*="message-list" i],[data-testid*="chat-history" i],[class*="messages-list" i],[class*="chat-messages" i],[class*="message-history" i]');
      const mainRoot = document.querySelector('[role="main"]') || document.querySelector('main');
      const root = dedicatedRoot || mainRoot || document.body;
      const rootType = dedicatedRoot ? 'dedicated' : (mainRoot ? 'main' : 'body');
      let rawNodes = Array.from(root.querySelectorAll(messageSelector)).filter(isMessageContainer).slice(-240);
      if (rawNodes.length === 0 && root !== document.body) {
        rawNodes = Array.from(document.body.querySelectorAll(messageSelector)).filter(isMessageContainer).slice(-240);
      }
      // Bale has shipped layouts where message wrappers no longer carry a stable class or test ID.
      // As a conservative fallback, inspect only rendered article/list-item rows in the chat main
      // area that contain both readable text and an actual visible timestamp signal. Navigation,
      // headers, composers and media-only cards are excluded; rows without a visible time/date signal are skipped.
      if (rawNodes.length === 0) {
        const fallbackSelector = 'article,[role="article"],[role="listitem"],li';
        const fallbackScopes = root === document.body ? [root] : [root, document.body];
        for (const scope of fallbackScopes) {
          const fallbackCandidates = Array.from(scope.querySelectorAll(fallbackSelector)).filter(el => {
            if (!rendered(el) || el.closest('aside,nav,header,footer,[role="navigation"],[role="banner"],[class*="sidebar" i],[class*="composer" i]')) return false;
            const text = clean(el.innerText || el.textContent);
            if (text.length < 2 || text.length > 8000) return false;
            const context = dateContextFor(el, scope);
            const timestampNode = Array.from(el.querySelectorAll('time,[datetime],[data-timestamp],[data-time]')).some(node => {
              const value = node.getAttribute('datetime') || node.getAttribute('data-timestamp') || node.getAttribute('data-time') || node.getAttribute('title') || node.getAttribute('aria-label') || node.innerText || node.textContent;
              return parseTimestamp(value, context) > 0;
            });
            const tailLines = text.split(/\n+/).map(clean).slice(-4);
            const visibleTimeText = tailLines.some(line =>
              /^(?:(?:امروز|دیروز|پریروز|today|yesterday)\s*[,،-]?\s*)?(?:[01]?\d|2[0-3]):[0-5]\d(?::[0-5]\d)?(?:\s*(?:ق\.?ظ\.?|ب\.?ظ\.?|AM|PM|✓|✔|✓✓))*$/i.test(normalizeDigits(line))
            );
            return timestampNode || visibleTimeText;
          });
          if (fallbackCandidates.length > 0) {
            // Prefer the most specific message row, not a parent that wraps the whole chat history.
            rawNodes = fallbackCandidates.filter(el =>
              !fallbackCandidates.some(other => other !== el && el.contains(other))
            ).slice(-240);
            if (rawNodes.length > 0) break;
          }
        }
      }
      const candidateSet = new Set(rawNodes);
      const isStrongMessageContainer = (el) => {
        const signal = (el.getAttribute('data-testid') || '') + ' ' + (typeof el.className === 'string' ? el.className : '');
        return Boolean(el.getAttribute('data-message-id') || el.getAttribute('data-mid')) ||
          /message[-_ ]?(item|bubble|row|wrapper|entry|outgoing|incoming)/i.test(signal);
      };
      const strongNodes = new Set(rawNodes.filter(isStrongMessageContainer));
      const hasStrongDescendant = new Set();
      for (const strongNode of strongNodes) {
        let parent = strongNode.parentElement;
        while (parent && parent !== root.parentElement) {
          hasStrongDescendant.add(parent);
          parent = parent.parentElement;
        }
      }
      // Keep the strongest message wrapper, not nested text spans or a generic message-list shell.
      const outerNodes = rawNodes.filter(el => {
        let parent = el.parentElement;
        while (parent && parent !== root.parentElement) {
          if (candidateSet.has(parent) && strongNodes.has(parent)) return false;
          parent = parent.parentElement;
        }
        if (hasStrongDescendant.has(el) && !strongNodes.has(el)) return false;
        return true;
      });
      // Include all rendered, non-hidden message wrappers, not only those currently inside the
      // viewport. Bale commonly keeps a bounded tail of recent messages mounted off-screen.
      const renderedNodes = outerNodes.filter(rendered);
      const visibleNodes = renderedNodes.filter(visible);
      const out = [];
      let textCount = 0, timestampedCount = 0, skippedNoTimestampCount = 0;
      let timeCandidateCount = 0, dateContextCount = 0;
      const timeTextPattern = /(?:^|\D)([01]?\d|2[0-3]):([0-5]\d)(?::([0-5]\d))?/;
      const compactTimeTextPattern = /^(?:(?:today|yesterday|امروز|دیروز|پریروز)\s*[,،-]?\s*)?(?:(?:\d{1,2}\s+(?:فروردین|اردیبهشت|خرداد|تیر|مرداد|شهریور|مهر|آبان|آذر|دی|بهمن|اسفند)(?:\s+\d{4})?|\d{4}[\/\-.]\d{1,2}[\/\-.]\d{1,2})\s*[,،-]?\s*)?(?:[01]?\d|2[0-3]):[0-5]\d(?::[0-5]\d)?(?:\s*(?:ق\.?ظ\.?|ب\.?ظ\.?|AM|PM|✓|✔|✓✓))*$/i;
      for (const el of renderedNodes.slice(-160)) {
        const context = dateContextFor(el, root);
        if (context) dateContextCount++;
        const timeSelector = 'time,[datetime],[data-timestamp],[data-time],[title],[aria-label],[class*="time"],[class*="Time"],[class*="timestamp"],[class*="Timestamp"],[class*="date"],[class*="Date"],[data-testid*="time"],[data-testid*="date"],small,span';
        const timeNodes = [el, ...Array.from(el.querySelectorAll(timeSelector)).slice(-64)];
        let timestamp = 0;
        for (const node of timeNodes) {
          const attrs = [
            node.getAttribute && node.getAttribute('datetime'),
            node.getAttribute && node.getAttribute('data-timestamp'),
            node.getAttribute && node.getAttribute('data-time'),
            node.getAttribute && node.getAttribute('title'),
            node.getAttribute && node.getAttribute('aria-label')
          ];
          for (const value of attrs) {
            if (!value) continue;
            timeCandidateCount++;
            timestamp = parseTimestamp(value, context);
            if (timestamp > 0) break;
          }
          if (timestamp > 0) break;
          const nodeText = clean(node.innerText || node.textContent);
          const className = typeof node.className === 'string' ? node.className : '';
          const testId = node.getAttribute && (node.getAttribute('data-testid') || '');
          const semanticTimeNode = /time|date|stamp|message-meta|message-info/i.test(className + ' ' + testId) || node.tagName === 'TIME';
          if (nodeText && nodeText.length <= 64 && timeTextPattern.test(normalizeDigits(nodeText)) &&
              (semanticTimeNode || compactTimeTextPattern.test(normalizeDigits(nodeText)))) {
            timeCandidateCount++;
            timestamp = parseTimestamp(nodeText, context);
            if (timestamp > 0) break;
          }
        }
        // Some Bale builds render the time as a plain final line in the message wrapper,
        // without a dedicated <time> element or a time-related class.
        if (timestamp <= 0) {
          const lines = String(el.innerText || '').split(/\n+/).map(clean).filter(Boolean).slice(-5).reverse();
          for (const line of lines) {
            const normalizedLine = normalizeDigits(line);
            if (!compactTimeTextPattern.test(normalizedLine)) continue;
            timeCandidateCount++;
            timestamp = parseTimestamp(normalizedLine, context);
            if (timestamp > 0) break;
          }
        }
        const bodyNode = el.querySelector('[data-testid*="message-text" i],[data-testid*="message-content" i],[class*="message-text" i],[class*="text-content" i],[class*="message-content" i]');
        let body = '';
        if (bodyNode) body = clean(bodyNode.innerText || bodyNode.textContent);
        else {
          const clone = el.cloneNode(true);
          clone.querySelectorAll('time,[class*="sender"],[class*="Sender"],[class*="avatar"],[class*="Avatar"],[class*="reaction"],[class*="Reaction"]').forEach(node => node.remove());
          body = clean(clone.innerText || clone.textContent);
        }
        if (body && body.length <= 8000) textCount++;
        if (timestamp > 0) timestampedCount++;
        if (!body || body.length > 8000) continue;
        if (!timestamp) { skippedNoTimestampCount++; continue; }
        const senderNode = el.querySelector('[data-testid*="sender"],[class*="sender"],[class*="Sender"],[class*="author"]');
        const sender = clean(senderNode ? senderNode.innerText : '');
        const providerMessageId = el.getAttribute('data-message-id') || el.getAttribute('data-mid') || el.getAttribute('data-id') || el.id || '';
        const classes = String(el.className || '').toLowerCase();
        const outgoing = el.getAttribute('data-outgoing') === 'true' || /outgoing|own-message|message-out|sent/.test(classes);
        out.push({providerMessageId,sender,body,timestampMillis:Math.floor(timestamp),isOutgoing:outgoing});
        if (out.length >= 100) break;
      }
      out.sort((a,b) => a.timestampMillis - b.timestampMillis);
      let reason = null;
      if (rawNodes.length === 0) reason = 'message_nodes_not_found';
      else if (renderedNodes.length === 0) reason = 'message_nodes_not_visible';
      else if (textCount === 0) reason = 'message_text_not_found';
      else if (timestampedCount === 0) reason = 'message_timestamp_not_found';
      else if (out.length === 0) reason = 'no_valid_messages';
      return JSON.stringify({
        origin:location.origin,sourceKey,messages:out,reason,
        stats:{rootType,candidateCount:rawNodes.length,visibleCandidateCount:visibleNodes.length,renderedCandidateCount:renderedNodes.length,textCount,timestampedCount,messageCount:out.length,skippedNoTimestampCount,timeCandidateCount,dateContextCount,reason}
      });
    })()"""

    fun decodeEvaluationResult(raw: String?): String? = runCatching {
        if (raw == null || raw == "null") return null
        when (val decoded = JSONTokener(raw).nextValue()) {
            is String -> decoded
            else -> decoded.toString()
        }
    }.getOrNull()

    fun parseSessionState(rawEvaluationResult: String?): String {
        val json = decodeEvaluationResult(rawEvaluationResult) ?: return "unknown"
        return runCatching { JSONObject(json).optString("state", "unknown") }
            .getOrDefault("unknown")
            .takeIf { it in setOf("authenticated_ui", "login_required", "unknown") } ?: "unknown"
    }

    fun parseClickedChat(json: String): BaleChatCandidate? {
        val root = JSONObject(json)
        val key = root.optString("sourceKey").trim()
        val title = root.optString("title").trim()
        if (!BaleSyncIdentity.isStableSourceKey(key) || title.length !in 2..120) return null
        // The script emits only provider IDs or same-origin /chat?uid routes; titles are display text only.
        return BaleChatCandidate(key, title)
    }

    fun parseBridgeEvent(json: String): BaleBridgeEvent? {
        val root = JSONObject(json)
        val type = root.optString("type", "active_chat")
        if (type !in setOf("active_chat", "messages_updated", "chat_closed")) return null
        val candidate = parseClickedChat(json) ?: return null
        return BaleBridgeEvent(type, candidate)
    }

    fun parseCandidates(json: String): List<BaleChatCandidate> {
        val root = JSONObject(json)
        require(root.optString("origin") == "https://web.bale.ai") { "صفحه فعلی دامنه بله نیست." }
        val array = root.optJSONArray("candidates") ?: JSONArray()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val key = item.optString("sourceKey").trim()
                val title = item.optString("title").trim()
                if (BaleSyncIdentity.isStableSourceKey(key) && title.length in 2..120) {
                    add(BaleChatCandidate(key, title, item.optString("subtitle").take(180)))
                }
            }
        }
    }

    fun parseVisibleMessageSnapshot(json: String): BaleVisibleSnapshot {
        val root = JSONObject(json)
        require(root.optString("origin") == "https://web.bale.ai") { "صفحه فعلی دامنه بله نیست." }
        val sourceKey = root.optString("sourceKey").trim()
        require(BaleSyncIdentity.isStableSourceKey(sourceKey)) { "شناسه گفتگوی باز در DOM پیدا نشد." }
        val array = root.optJSONArray("messages") ?: JSONArray()
        val messages = buildList {
            for (index in 0 until minOf(array.length(), 100)) {
                val item = array.optJSONObject(index) ?: continue
                val body = item.optString("body").trim().take(8_000)
                val timestamp = item.optLong("timestampMillis", 0L)
                if (body.isNotBlank() && timestamp > 0L) {
                    add(
                        BaleVisibleMessage(
                            providerMessageId = item.optString("providerMessageId").take(200).takeIf { it.isNotBlank() },
                            sender = item.optString("sender").take(100),
                            body = body,
                            timestampMillis = timestamp,
                            isOutgoing = item.optBoolean("isOutgoing", false)
                        )
                    )
                }
            }
        }
        val statsJson = root.optJSONObject("stats")
        val stats = BaleDomExtractionStats(
            rootType = statsJson?.optString("rootType", "unknown") ?: "unknown",
            candidateCount = statsJson?.optInt("candidateCount", 0) ?: 0,
            visibleCandidateCount = statsJson?.optInt("visibleCandidateCount", 0) ?: 0,
            renderedCandidateCount = statsJson?.optInt("renderedCandidateCount", 0) ?: 0,
            textCount = statsJson?.optInt("textCount", 0) ?: 0,
            timestampedCount = statsJson?.optInt("timestampedCount", 0) ?: 0,
            messageCount = statsJson?.optInt("messageCount", messages.size) ?: messages.size,
            skippedNoTimestampCount = statsJson?.optInt("skippedNoTimestampCount", 0) ?: 0,
            timeCandidateCount = statsJson?.optInt("timeCandidateCount", 0) ?: 0,
            dateContextCount = statsJson?.optInt("dateContextCount", 0) ?: 0,
            reason = root.optString("reason").takeIf { it.isNotBlank() && it != "null" }
                ?: statsJson?.optString("reason")?.takeIf { it.isNotBlank() && it != "null" }
        )
        return BaleVisibleSnapshot(sourceKey, messages, stats)
    }

    fun parseVisibleMessages(json: String): List<BaleVisibleMessage> = parseVisibleMessageSnapshot(json).messages
}
