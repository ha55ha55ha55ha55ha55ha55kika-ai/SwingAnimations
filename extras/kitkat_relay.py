#!/usr/bin/env python3
"""HTTP-реле для ClientLink (когда на сервере нельзя поставить плагин). Версия 3: значки и музыка, косметика, дневник
и ДРУЗЬЯ (/friend, /pronoob, метки друзей): работает между разными серверами, потому что реле общее для всех.
Друзья хранятся в friends.json рядом со скриптом (путь можно задать FRIENDS_DB=/путь/friends.json; если хостинг стирает
диск при перезапуске, укажи путь к постоянному месту). Запросы, метки и «кто онлайн» живут только в памяти.

Запуск:   python3 swing_relay.py
При старте сам печатает ссылку для мода и токен (готовые строки для вставки в ClientLinkModule.java).
Переменные (все необязательные): PORT (если нет, берётся SERVER_PORT панели, иначе 8765), KITKAT_TOKEN или SWING_TOKEN (общий секрет;
если не задан, берётся из swing_token.txt / kitkat_token.txt рядом со скриптом, а если их нет, создаётся случайный и запоминается
в swing_token.txt), PUBLIC_URL (если ссылку не удалось определить сама), TRUST_PROXY=1 (если хостинг стоит за прокси).
Токен принимается в заголовке X-KitKat-Token (новый клиент) или X-Swing-Token (старый): обновлять токен не нужно.
Хранит только в памяти: кто сейчас с клиентом на каком сервере, что слушает и какую косметику носит. Записи живут 90 секунд.
"""
import hmac
import json
import math
import os
import re
import secrets
import threading
import time
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

# --- Настройки (можно поменять тут или задать переменными окружения хостинга) ---
# Порт: PORT, иначе SERVER_PORT (его выставляют панели Pterodactyl/Wispbyte: это тот порт, который открыт снаружи), иначе 8765.
PORT = int(os.environ.get("PORT") or os.environ.get("SERVER_PORT") or "8765")
TOKEN = os.environ.get("KITKAT_TOKEN") or os.environ.get("SWING_TOKEN", "")   # общий пароль; если не задан, создаётся сам (см. load_token)
TRUST_PROXY = os.environ.get("TRUST_PROXY", "") == "1"  # 1, если хостинг стоит за прокси (берём IP из X-Forwarded-For)
TTL = 90                                          # запись живёт 90 с; клиент шлёт /hello каждые 30-45 с
MAX_SERVERS = 200
MAX_PER_SERVER = 500
UUID_RE = re.compile(r"^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
NAME_RE = re.compile(r"^[A-Za-z0-9_.]{1,32}$")
VERSION = 7
# Косметика: "id=1,размер,x,y,z;id2=1,..." (только надетые предметы). Лимиты те же, что в клиенте (CosmeticState).
COS_ID_RE = re.compile(r"^[a-z0-9_]{1,40}$")
COS_MAX_ITEMS = 16
COS_MAX_LEN = 1000
COS_SCALE = (0.3, 3.0)
COS_POS = (-20.0, 20.0)
MAX_BODY = 4096
# Дневник ("/l <текст>" в игре): построчный JSON-лог, независимо от DATA (не имеет TTL, не теряется).
DIARY_LOG = os.environ.get("DIARY_LOG") or os.path.join(os.path.dirname(os.path.abspath(__file__)), "diary.log")
DIARY_MAX_LEN = 400
DIARY_LOCK = threading.Lock()

# --- Выданные титулы (админ-панель). Выдавать может только владелец ADMIN_KEY (в моде его нет, он лежит только на реле) ---
GRANTS_DB = os.environ.get("TITLES_DB") or os.path.join(os.path.dirname(os.path.abspath(__file__)), "titles_grants.json")
GRANTS = {}   # ник в нижнем регистре -> {"name": ник, "uuid": "" или uuid владельца, "titles": [id, ...]}
MAX_GRANTS = 2000
MAX_TITLES_PER_PLAYER = 32
ADMIN_KEY = ""
ADMIN_FAIL_LIMIT = 5      # столько неверных ключей с одного IP за 10 минут, потом 429

DATA = {}   # server -> {uuid: entry}
HITS = {}   # ip -> [timestamps]
LOCK = threading.Lock()

# --- Друзья (v3). Протокол: см. FriendLink.java в моде ---
FRIENDS_DB = os.environ.get("FRIENDS_DB") or os.path.join(os.path.dirname(os.path.abspath(__file__)), "friends.json")
PRESENCE_TTL = 20        # «онлайн», если /sync был не старше 20 с (клиент шлёт каждые ~3 с)
PRESENCE_KEEP = 600      # дольше 10 минут запись о присутствии не храним
REQ_TTL = 120            # должно совпадать с REQ_TTL_S в клиенте
MARK_TTL = 1800          # метка живёт 30 минут (или пока игрок не уберёт)
HELP_TTL = 600           # метка помощи живёт 10 минут; должно совпадать с HELP_TTL_S в клиенте
MAX_FRIENDS = 100
MAX_MARKS = 8
MAX_REQS_PER_TARGET = 20
MAX_NOTICES = 20
MAX_PRESENCE = 5000
# --- Чат между друзьями (v4): реле работает как почтовый ящик, историю хранит клиент ---
CHAT_DB = os.environ.get("CHAT_DB") or os.path.join(os.path.dirname(os.path.abspath(__file__)), "chat_inbox.json")
CHAT_MAX_LEN = 300       # символов в сообщении
CHAT_MAX_INBOX = 200     # недоставленных сообщений на человека
CHAT_KEEP = 7 * 86400    # недоставленное сообщение живёт 7 дней
CHAT_SEQ = int(time.time() * 1000)   # растёт всегда, в том числе после перезапуска реле
CHAT = {}       # uuid получателя -> [{seq, from, name, text, ts}]   (хранится в файле, пока не доставлено)
FRIENDS = {}    # uuid -> {uuid друга: последний известный ник}   (хранится в файле)
EMOTE_ID_RE = re.compile(r"^[a-z0-9_]{1,24}$")
EMOTERS = {}    # uuid -> запись присутствия, у кого сейчас играет эмоция (чтобы не перебирать всех игроков)
PRESENCE = {}   # uuid -> {uuid, name, server, dim, share, x, y, z, ts}
REQS = {}       # uuid получателя -> {uuid отправителя: {name, ts}}
MARKS = {}      # uuid владельца -> [{id, owner_name, server, dim, x, y, z, label, ts}]
HELPS = {}      # uuid того, кто зовёт на помощь -> {id, owner_name, server, dim, anarchy, x, y, z, hp, max_hp, ts}. Одна метка на игрока: новый вызов заменяет прежний
NOTICES = {}    # uuid -> [{type, name}]  (отдаются один раз при следующем /sync)
RATE = {}       # (вид, ключ) -> [время запросов]


def rate(kind, key, now, limit, window=10):
    k = (kind, key)
    h = [t for t in RATE.get(k, []) if now - t < window]
    h.append(now)
    RATE[k] = h
    return len(h) > limit


def load_grants():
    try:
        with open(GRANTS_DB, encoding="utf-8") as f:
            data = json.load(f)
        for k, v in data.items():
            if not isinstance(v, dict) or not NAME_RE.match(str(v.get("name", ""))):
                continue
            uid = str(v.get("uuid", "")).lower()
            GRANTS[str(k).lower()] = {"name": v["name"], "uuid": uid if UUID_RE.match(uid) else "",
                                      "titles": [t for t in v.get("titles", []) if isinstance(t, str) and TAG_RE.match(t)][:MAX_TITLES_PER_PLAYER]}
    except FileNotFoundError:
        pass
    except Exception as e:
        print("  (не удалось прочитать %s: %s; выданные титулы начинаются с пустого списка)" % (GRANTS_DB, e))


def save_grants():
    try:
        tmp = GRANTS_DB + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(GRANTS, f, ensure_ascii=False)
        os.replace(tmp, GRANTS_DB)
    except OSError as e:
        print("  (не удалось сохранить %s: %s)" % (GRANTS_DB, e))


def load_admin_key():
    """Ключ админа: KITKAT_ADMIN, иначе admin_key.txt рядом со скриптом, иначе создаём случайный и сохраняем."""
    v = os.environ.get("KITKAT_ADMIN", "").strip()
    if v:
        return v
    path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "admin_key.txt")
    try:
        with open(path, encoding="utf-8") as f:
            t = f.read().strip()
        if t:
            return t
    except OSError:
        pass
    t = secrets.token_urlsafe(24)
    try:
        with open(path, "w", encoding="utf-8") as f:
            f.write(t + "\n")
    except OSError:
        print("  (не удалось сохранить админ-ключ в %s, при перезапуске он изменится; задайте KITKAT_ADMIN)" % path)
    return t


def load_friends():
    try:
        with open(FRIENDS_DB, encoding="utf-8") as f:
            data = json.load(f)
        for u, fr in data.items():
            if UUID_RE.match(u) and isinstance(fr, dict):
                FRIENDS[u] = {k: str(v)[:32] for k, v in fr.items() if UUID_RE.match(k)}
    except FileNotFoundError:
        pass
    except Exception as e:
        print("  (не удалось прочитать %s: %s; начинаю с пустого списка)" % (FRIENDS_DB, e))


def save_friends():
    try:
        tmp = FRIENDS_DB + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(FRIENDS, f, ensure_ascii=False)
        os.replace(tmp, FRIENDS_DB)
    except OSError as e:
        print("  (не удалось сохранить %s: %s)" % (FRIENDS_DB, e))


def load_chat():
    global CHAT_SEQ
    try:
        with open(CHAT_DB, encoding="utf-8") as f:
            data = json.load(f)
        for u, lst in data.items():
            if UUID_RE.match(u) and isinstance(lst, list):
                CHAT[u] = [m for m in lst if isinstance(m, dict) and isinstance(m.get("seq"), int)]
                for m in CHAT[u]:
                    CHAT_SEQ = max(CHAT_SEQ, m["seq"])
    except FileNotFoundError:
        pass
    except Exception as e:
        print("  (не удалось прочитать %s: %s; начинаю с пустого ящика)" % (CHAT_DB, e))


def save_chat():
    try:
        tmp = CHAT_DB + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(CHAT, f, ensure_ascii=False)
        os.replace(tmp, CHAT_DB)
    except OSError as e:
        print("  (не удалось сохранить %s: %s)" % (CHAT_DB, e))


def clean_chat(s):
    s = "".join(ch for ch in str(s) if (ord(ch) >= 32 or ch == " ") and ch != "\u00a7" and ord(ch) != 127)
    return s.strip()[:CHAT_MAX_LEN]


def purge_chat(now):
    changed = False
    for u in list(CHAT):
        keep = [m for m in CHAT[u] if now - m["ts"] <= CHAT_KEEP]
        if len(keep) != len(CHAT[u]):
            changed = True
        if keep:
            CHAT[u] = keep
        else:
            del CHAT[u]
    return changed


def purge_friends(now):
    for u in [u for u, p in PRESENCE.items() if now - p["ts"] > PRESENCE_KEEP]:
        del PRESENCE[u]
    for t in list(REQS):
        d = REQS[t]
        for f in [f for f, r in d.items() if now - r["ts"] > REQ_TTL]:
            del d[f]
        if not d:
            del REQS[t]
    for o in list(MARKS):
        MARKS[o] = [m for m in MARKS[o] if now - m["ts"] <= MARK_TTL]
        if not MARKS[o]:
            del MARKS[o]
    for o in [o for o, h in HELPS.items() if now - h["ts"] > HELP_TTL]:
        del HELPS[o]
    for k in list(RATE):
        if not any(now - t < 60 for t in RATE[k]):
            del RATE[k]


def online_by_name(name, now):
    low = name.lower()
    best = None
    for p in PRESENCE.values():
        if p["name"].lower() == low and now - p["ts"] <= PRESENCE_TTL:
            if best is None or p["ts"] > best["ts"]:
                best = p
    return best


def add_notice(uid, kind, name):
    lst = NOTICES.setdefault(uid, [])
    lst.append({"type": kind, "name": name})
    del lst[:-MAX_NOTICES]


def make_friends(a, a_name, b, b_name):
    FRIENDS.setdefault(a, {})[b] = b_name
    FRIENDS.setdefault(b, {})[a] = a_name
    save_friends()


def parse_ident(o):
    try:
        uid = str(o["uuid"]).lower()
        name = str(o["name"])
    except Exception:
        return None
    if not UUID_RE.match(uid) or not NAME_RE.match(name):
        return None
    return uid, name


def fnum(o, k):
    try:
        v = float(o.get(k, 0))
    except (TypeError, ValueError):
        return 0.0
    return v if math.isfinite(v) else 0.0



def parse_hp(o):
    """(hp, max_hp) из тела запроса; (None, None), если клиент не прислал здоровье."""
    if "hp" not in o:
        return None, None
    hp = max(0.0, min(2048.0, fnum(o, "hp")))
    mh = max(0.0, min(2048.0, fnum(o, "max_hp")))
    return hp, mh


def clean(s):
    s = "".join(ch for ch in str(s) if ord(ch) >= 32 and ch != "\u00a7" and ord(ch) != 127)
    return s.strip()[:80]


_SLD = {"co", "com", "org", "net", "gov", "edu", "ac"}


def net_key(server):
    """Сеть серверов по адресу: mc.holyworld.me и neo.holyworld.ru -> "holyworld" (должно совпадать с Network.key в моде).
    IP-адреса (вместе с портом) не склеиваются."""
    h = str(server).lower().strip()
    if h.startswith("["):
        return h
    host = h.rsplit(":", 1)[0] if re.search(r":\d+$", h) else h
    if re.match(r"^[0-9.]+$", host):
        return h
    parts = [x for x in host.split(".") if x]
    if len(parts) >= 3 and len(parts[-1]) == 2 and parts[-2] in _SLD:
        return parts[-3]
    if len(parts) >= 2:
        return parts[-2]
    return host


TAG_RE = re.compile(r"^[a-z0-9_]{1,24}$")


def sanitize_tag(raw):
    """Id надетого титула: только короткий латинский идентификатор, иначе пусто."""
    return raw if isinstance(raw, str) and TAG_RE.match(raw) else ""


def sanitize_cosmetics(raw):
    """Пересобирает строку косметики в безопасный канонический вид; всё лишнее и битое выбрасывает.
    Возвращает "" если нет ни одного корректного надетого предмета."""
    if not isinstance(raw, str) or not raw or len(raw) > COS_MAX_LEN:
        return ""
    out = []
    seen = set()
    for part in raw.split(";")[:COS_MAX_ITEMS]:
        item, eq, rest = part.partition("=")
        if not eq or not COS_ID_RE.match(item) or item in seen:
            continue
        f = rest.split(",")
        if len(f) != 5 or f[0] != "1":
            continue                      # не надет или не тот формат
        try:
            nums = [float(x) for x in f[1:]]
        except ValueError:
            continue
        if not all(math.isfinite(x) for x in nums):
            continue
        scale = min(max(nums[0], COS_SCALE[0]), COS_SCALE[1])
        x, y, z = (min(max(v, COS_POS[0]), COS_POS[1]) for v in nums[1:])
        out.append("%s=1,%.3f,%.2f,%.2f,%.2f" % (item, scale, x, y, z))
        seen.add(item)
    return ";".join(out)


def clean_diary(s):
    """Как clean(), но с лимитом длины дневниковой записи (он больше, чем у короткого текста трека)."""
    if not isinstance(s, str):
        return ""
    s = "".join(ch for ch in s if ord(ch) >= 32 and ch != "\u00a7" and ord(ch) != 127)
    return s.strip()[:DIARY_MAX_LEN]


def purge(now):
    for srv in list(DATA):
        d = DATA[srv]
        for u in [u for u, e in d.items() if now - e["ts"] > TTL]:
            del d[u]
        if not d:
            del DATA[srv]
    # Старые записи по IP не копим бесконечно.
    for ip in list(HITS):
        if not any(now - t < 10 for t in HITS[ip]):
            del HITS[ip]


def limited(ip, now):
    h = [t for t in HITS.get(ip, []) if now - t < 10]
    h.append(now)
    HITS[ip] = h
    return len(h) > 30


def load_token():
    """Токен из SWING_TOKEN; иначе из swing_token.txt; иначе создаём случайный и сохраняем (чтобы не менялся при перезапуске)."""
    if TOKEN:
        return TOKEN
    here = os.path.dirname(os.path.abspath(__file__))
    path = os.path.join(here, "swing_token.txt")
    for name in ("swing_token.txt", "kitkat_token.txt"):   # токен из прошлых версий, чтобы пароль не менялся
        try:
            with open(os.path.join(here, name), encoding="utf-8") as f:
                t = f.read().strip()
            if t:
                return t
        except OSError:
            continue
    t = secrets.token_urlsafe(18)
    try:
        with open(path, "w", encoding="utf-8") as f:
            f.write(t + "\n")
    except OSError:
        print("  (не удалось сохранить токен в %s, при перезапуске он изменится; задайте KITKAT_TOKEN)" % path)
    return t


def detect_public_url():
    """Адрес реле для мода: PUBLIC_URL, переменные популярных хостингов, иначе внешний IP хоста + порт."""
    for name in ("PUBLIC_URL", "RELAY_URL"):
        v = os.environ.get(name, "").strip().rstrip("/")
        if v:
            return v if v.startswith("http") else "https://" + v
    for name, tmpl in (("RAILWAY_PUBLIC_DOMAIN", "https://%s"), ("RENDER_EXTERNAL_URL", "%s"),
                       ("KOYEB_PUBLIC_DOMAIN", "https://%s"), ("FLY_APP_NAME", "https://%s.fly.dev")):
        v = os.environ.get(name, "").strip().rstrip("/")
        if v:
            return tmpl % v
    for svc in ("https://api.ipify.org", "https://ifconfig.me/ip", "https://icanhazip.com"):
        try:
            req = urllib.request.Request(svc, headers={"User-Agent": "swing-relay"})
            with urllib.request.urlopen(req, timeout=4) as r:
                ip = r.read().decode("utf-8").strip()
            if re.match(r"^[0-9a-fA-F:.]{3,45}$", ip):
                return "http://%s:%d" % (ip if ":" not in ip else "[%s]" % ip, PORT)
        except Exception:
            continue
    return ""


def print_banner(url, token):
    line = "=" * 62
    print(line)
    print(" KitKatRelay v%d запущен (порт %d), косметика и друзья включены" % (VERSION, PORT))
    print(line)
    if url:
        print(" Ссылка для мода:  " + url)
    else:
        print(" Ссылку определить не удалось (нет доступа в интернет?).")
        print(" Узнай адрес в панели хостинга и впиши его вместо ССЫЛКА ниже,")
        print(" либо задай переменную PUBLIC_URL и перезапусти.")
        url = "ССЫЛКА"
    print(" Токен:            " + token)
    print(" Админ-ключ:       " + ADMIN_KEY + "   (секрет! в игре: /kk admin <ключ>)")
    print("-" * 62)
    print(" Вставь в ClientLinkModule.java перед сборкой мода:")
    print('   private static final String DEFAULT_RELAY_URL = "%s";' % url)
    print('   private static final String DEFAULT_RELAY_TOKEN = "%s";' % token)
    print(" или (без пересборки) в config/kitkatvisuals_modules.json, модуль client_link:")
    print('   "relay_url": "%s", "relay_token": "%s"' % (url, token))
    print("-" * 62)
    if url.startswith("https://") and not TRUST_PROXY:
        print(" Похоже, хостинг стоит за прокси: задай TRUST_PROXY=1, иначе все игроки")
        print(" будут для реле одним IP и начнут получать 429.")
    print(" Проверка: открой ссылку в браузере, должно быть {\"ok\": true, ...}")
    print(line, flush=True)


class Handler(BaseHTTPRequestHandler):
    server_version = "KitKatRelay/3.0"

    def log_message(self, fmt, *args):
        pass

    def _send(self, code, obj=None):
        body = json.dumps(obj if obj is not None else {}).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _ip(self):
        if TRUST_PROXY:
            fwd = self.headers.get("X-Forwarded-For", "")
            if fwd:
                return fwd.split(",")[0].strip()[:64]
        return self.client_address[0]

    def _auth(self):
        if not TOKEN:
            return True
        # Новый клиент шлёт X-KitKat-Token, старый X-Swing-Token: принимаем оба.
        want = TOKEN.encode("utf-8")
        for h in ("X-KitKat-Token", "X-Swing-Token"):
            got = self.headers.get(h, "")
            if got and hmac.compare_digest(got.encode("utf-8"), want):
                return True
        return False

    def do_POST(self):
        now = time.time()
        if not self._auth():
            return self._send(403)
        path = urlparse(self.path).path
        if path == "/hello":
            return self._do_hello(now)
        if path == "/diary":
            return self._do_diary(now)
        if path == "/admin/grant":
            return self._do_admin_grant(now)
        routes = {"/sync": self._do_sync, "/friend/request": self._do_friend_request,
                  "/friend/respond": self._do_friend_respond, "/friend/remove": self._do_friend_remove,
                  "/mark": self._do_mark, "/mark/clear": self._do_mark_clear,
                  "/chat/send": self._do_chat_send, "/help": self._do_help}
        if path in routes:
            return routes[path](now)
        return self._send(404)

    # ---- титулы ----

    def _is_admin(self, now):
        """True только с верным X-KitKat-Admin. Ник тут ничего не значит: без ключа выдавать нельзя никому."""
        ip = self._ip()
        with LOCK:
            fails = [t for t in RATE.get(("adminfail", ip), []) if now - t < 600]
            RATE[("adminfail", ip)] = fails
        if len(fails) >= ADMIN_FAIL_LIMIT:
            self._send(429)
            return False
        got = self.headers.get("X-KitKat-Admin", "")
        if ADMIN_KEY and got and hmac.compare_digest(got.encode("utf-8"), ADMIN_KEY.encode("utf-8")):
            return True
        with LOCK:
            RATE.setdefault(("adminfail", ip), []).append(now)
        self._send(403)
        return False

    def _do_admin_grant(self, now):
        if not self._is_admin(now):
            return
        o = self._json()
        if o is None:
            return
        name = str(o.get("name", ""))
        tag = o.get("tag", "")
        uid = str(o.get("uuid", "")).lower()
        revoke = bool(o.get("revoke", False))
        if not NAME_RE.match(name) or not isinstance(tag, str) or not TAG_RE.match(tag) or (uid and not UUID_RE.match(uid)):
            return self._send(400)
        key = name.lower()
        with LOCK:
            e = GRANTS.get(key)
            if e is None:
                if revoke:
                    return self._send(200, {"ok": True, "titles": []})
                if len(GRANTS) >= MAX_GRANTS:
                    return self._send(503)
                e = GRANTS[key] = {"name": name, "uuid": "", "titles": []}
            if uid and not e["uuid"]:
                e["uuid"] = uid        # привязка к аккаунту: дальше титулы получит только он
            if revoke:
                e["titles"] = [t for t in e["titles"] if t != tag]
            elif tag not in e["titles"] and len(e["titles"]) < MAX_TITLES_PER_PLAYER:
                e["titles"].append(tag)
            titles = list(e["titles"])
            save_grants()
        self._send(200, {"ok": True, "titles": titles})

    def _do_admin_list(self, now):
        if not self._is_admin(now):
            return
        with LOCK:
            out = [{"name": e["name"], "uuid": e["uuid"], "titles": list(e["titles"])} for e in GRANTS.values()]
        self._send(200, out)

    def _do_titles_mine(self, now, query):
        """Игрок спрашивает, какие титулы ему выданы. Привязка к первому uuid, который их забрал (или к uuid из выдачи)."""
        uid = clean(query.get("uuid", [""])[0]).lower()
        name = clean(query.get("name", [""])[0])
        if not UUID_RE.match(uid) or not NAME_RE.match(name):
            return self._send(400)
        with LOCK:
            if limited(self._ip(), now):
                return self._send(429)
            e = GRANTS.get(name.lower())
            if e is None:
                return self._send(200, {"titles": []})
            if not e["uuid"]:
                e["uuid"] = uid
                save_grants()
            titles = list(e["titles"]) if e["uuid"] == uid else []
        self._send(200, {"titles": titles})

    def _do_hello(self, now):
        try:
            n = int(self.headers.get("Content-Length", "0"))
            if n <= 0 or n > MAX_BODY:
                return self._send(413)
            o = json.loads(self.rfile.read(n).decode("utf-8"))
            server = clean(o["server"]).lower()[:100]
            uid = str(o["uuid"]).lower()
            name = str(o["name"])
            if not server or not UUID_RE.match(uid) or not NAME_RE.match(name):
                return self._send(400)
            state = int(o.get("state", 0))
            entry = {"uuid": uid, "name": name, "state": state if state in (0, 1, 2) else 0,
                     "title": clean(o.get("title", "")), "artist": clean(o.get("artist", "")),
                     "cosmetics": sanitize_cosmetics(o.get("cosmetics", "")),
                     "tag": sanitize_tag(o.get("tag", "")), "ts": now}
        except Exception:
            return self._send(400)
        with LOCK:
            if limited(self._ip(), now):
                return self._send(429)
            purge(now)
            if server not in DATA and len(DATA) >= MAX_SERVERS:
                return self._send(503)
            d = DATA.setdefault(server, {})
            if uid not in d and len(d) >= MAX_PER_SERVER:
                return self._send(503)
            d[uid] = entry
        self._send(200)

    def _do_diary(self, now):
        """/l <текст> в игре: клиент шлёт сюда копию для постоянного лога (не влияет на DATA/TTL)."""
        try:
            n = int(self.headers.get("Content-Length", "0"))
            if n <= 0 or n > MAX_BODY:
                return self._send(413)
            o = json.loads(self.rfile.read(n).decode("utf-8"))
            server = clean(o["server"]).lower()[:100]
            uid = str(o["uuid"]).lower()
            name = str(o["name"])
            text = clean_diary(o.get("text", ""))
            if not server or not UUID_RE.match(uid) or not NAME_RE.match(name) or not text:
                return self._send(400)
        except Exception:
            return self._send(400)
        with LOCK:
            if limited(self._ip(), now):
                return self._send(429)
        line = json.dumps({"ts": now, "server": server, "uuid": uid, "name": name, "text": text}, ensure_ascii=False)
        try:
            with DIARY_LOCK:
                with open(DIARY_LOG, "a", encoding="utf-8") as f:
                    f.write(line + "\n")
        except OSError:
            return self._send(500)
        self._send(200)

    # ------------------------------------------------------------ друзья (v3)
    def _json(self):
        try:
            n = int(self.headers.get("Content-Length", "0"))
            if n <= 0 or n > MAX_BODY:
                self._send(413)
                return None
            o = json.loads(self.rfile.read(n).decode("utf-8"))
            if not isinstance(o, dict):
                raise ValueError("not an object")
            return o
        except Exception:
            self._send(400)
            return None

    def _do_sync(self, now):
        o = self._json()
        if o is None:
            return
        ident = parse_ident(o)
        server = clean(o.get("server", "")).lower()[:100]
        if ident is None or not server:
            return self._send(400)
        uid, name = ident
        share = o.get("share") is True
        hp, max_hp = parse_hp(o)       # здоровье клиент шлёт только пока у него висит метка помощи
        emote = None
        eo = o.get("emote")
        if isinstance(eo, dict) and EMOTE_ID_RE.match(str(eo.get("id", ""))):
            try:
                emote = {"id": str(eo["id"]), "seq": max(0, min(1000000, int(eo.get("seq", 0)))),
                         "age": max(0, min(600000, int(eo.get("age", 0))))}
            except (TypeError, ValueError):
                emote = None
        with LOCK:
            if rate("syncip", self._ip(), now, 300) or rate("sync", uid, now, 12):
                return self._send(429)
            purge_friends(now)
            if uid not in PRESENCE and len(PRESENCE) >= MAX_PRESENCE:
                return self._send(503)
            PRESENCE[uid] = {"uuid": uid, "name": name, "server": server, "dim": clean(o.get("dim", ""))[:60],
                             "anarchy": clean(o.get("anarchy", ""))[:30], "share": share, "x": fnum(o, "x"), "y": fnum(o, "y"), "z": fnum(o, "z"), "ts": now, "emote": emote,
                             "hp": hp, "max_hp": max_hp}
            if emote:
                EMOTERS[uid] = PRESENCE[uid]
            else:
                EMOTERS.pop(uid, None)
            changed = False
            my_friends = FRIENDS.get(uid, {})
            for fu in my_friends:                       # у друзей я записан под свежим ником
                if FRIENDS.get(fu, {}).get(uid) not in (None, name):
                    FRIENDS[fu][uid] = name
                    changed = True
            if changed:
                save_friends()
            friends = []
            for fu, fname in my_friends.items():
                p = PRESENCE.get(fu)
                on = p is not None and now - p["ts"] <= PRESENCE_TTL
                friends.append({"uuid": fu, "name": p["name"] if p else fname, "online": on,
                                "server": p["server"] if on else "",
                                "anarchy": p.get("anarchy", "") if on else ""})
            requests = [{"uuid": fu, "name": r["name"], "age": int(now - r["ts"])}
                        for fu, r in REQS.get(uid, {}).items() if now - r["ts"] <= REQ_TTL]
            marks = []
            for owner in [uid] + list(my_friends):
                for m in MARKS.get(owner, []):
                    if net_key(m["server"]) == net_key(server):      # одна сеть (разные адреса одного проекта) считается одним сервером
                        marks.append({"id": m["id"], "owner": owner, "owner_name": m["owner_name"], "server": m["server"],
                                      "dim": m["dim"], "anarchy": m.get("anarchy", ""), "x": m["x"], "y": m["y"], "z": m["z"],
                                      "label": m["label"]})
            helps = []                                   # метки помощи друзей этой сети серверов (анархию сверяет клиент)
            for owner in my_friends:
                h = HELPS.get(owner)
                if not h or now - h["ts"] > HELP_TTL or net_key(h["server"]) != net_key(server):
                    continue
                p = PRESENCE.get(owner)
                live = p is not None and now - p["ts"] <= PRESENCE_TTL and p.get("hp") is not None
                helps.append({"id": h["id"], "owner": owner, "owner_name": h["owner_name"], "server": h["server"],
                              "dim": h["dim"], "anarchy": h["anarchy"], "x": h["x"], "y": h["y"], "z": h["z"],
                              "age": int(now - h["ts"]),
                              "hp": p["hp"] if live else (h["hp"] or 0.0),
                              "max_hp": p["max_hp"] if live else (h["max_hp"] or 0.0)})
            notices = NOTICES.pop(uid, [])
            try:
                ack = int(o.get("chat_ack", 0))
            except (TypeError, ValueError):
                ack = 0
            chat = []
            box = CHAT.get(uid)
            if box:
                if ack > 0:                              # клиент подтвердил всё до ack включительно: удаляем
                    box[:] = [m for m in box if m["seq"] > ack]
                    if not box:
                        del CHAT[uid]
                    save_chat()
                    box = CHAT.get(uid, [])
                chat = [{"seq": m["seq"], "from": m["from"], "name": m["name"], "text": m["text"],
                         "age": int(now - m["ts"])} for m in box if m["from"] in my_friends]
            emotes = []                                  # у кого на этом сервере сейчас играет эмоция
            net = net_key(server)
            for p in list(EMOTERS.values()):
                e = p.get("emote")
                if PRESENCE.get(p["uuid"]) is not p or not e or now - p["ts"] > PRESENCE_TTL:
                    EMOTERS.pop(p["uuid"], None)
                    continue
                if p["uuid"] != uid and net_key(p["server"]) == net and len(emotes) < 100:
                    emotes.append({"uuid": p["uuid"], "name": p["name"], "id": e["id"], "seq": e["seq"],
                                   "age": int(e["age"] + (now - p["ts"]) * 1000)})
        self._send(200, {"friends": friends, "requests": requests, "marks": marks, "helps": helps, "notices": notices, "chat": chat, "emotes": emotes})

    def _do_friend_request(self, now):
        o = self._json()
        if o is None:
            return
        ident = parse_ident(o)
        target = str(o.get("target", "")).strip()
        if ident is None or not NAME_RE.match(target):
            return self._send(400)
        uid, name = ident
        with LOCK:
            if rate("act", uid, now, 10):
                return self._send(429)
            purge_friends(now)
            tp = online_by_name(target, now)
            if tp is None:
                return self._send(404, {"status": "offline"})
            tu, tname = tp["uuid"], tp["name"]
            if tu == uid:
                return self._send(409, {"status": "self", "name": tname})
            if tu in FRIENDS.get(uid, {}):
                return self._send(409, {"status": "already", "name": tname})
            if len(FRIENDS.get(uid, {})) >= MAX_FRIENDS or len(FRIENDS.get(tu, {})) >= MAX_FRIENDS:
                return self._send(409, {"status": "full", "name": tname})
            if tu in REQS.get(uid, {}):                 # он уже просил меня: считаем это согласием
                REQS[uid].pop(tu, None)
                if not REQS[uid]:
                    del REQS[uid]
                make_friends(uid, name, tu, tname)
                add_notice(tu, "accepted", name)
                return self._send(200, {"status": "accepted", "name": tname})
            incoming = REQS.setdefault(tu, {})
            if uid not in incoming and len(incoming) >= MAX_REQS_PER_TARGET:
                return self._send(429, {"status": "busy"})
            incoming[uid] = {"name": name, "ts": now}
        self._send(200, {"status": "sent", "name": tname})

    def _do_friend_respond(self, now):
        o = self._json()
        if o is None:
            return
        ident = parse_ident(o)
        if ident is None:
            return self._send(400)
        uid, name = ident
        frm = str(o.get("from", "")).strip()
        accept = o.get("accept") is True
        with LOCK:
            if rate("act", uid, now, 10):
                return self._send(429)
            purge_friends(now)
            reqs = REQS.get(uid, {})
            fu = None
            if frm:
                for k, r in reqs.items():
                    if r["name"].lower() == frm.lower():
                        fu = k
            elif reqs:
                fu = max(reqs, key=lambda k: reqs[k]["ts"])
            if fu is None:
                return self._send(404, {"status": "none"})
            rname = reqs[fu]["name"]
            if accept and (len(FRIENDS.get(uid, {})) >= MAX_FRIENDS or len(FRIENDS.get(fu, {})) >= MAX_FRIENDS):
                return self._send(409, {"status": "full", "name": rname})
            reqs.pop(fu, None)
            if not reqs:
                REQS.pop(uid, None)
            if accept:
                make_friends(uid, name, fu, rname)
                add_notice(fu, "accepted", name)
                return self._send(200, {"status": "accepted", "name": rname})
            add_notice(fu, "denied", name)
        self._send(200, {"status": "denied", "name": rname})

    def _do_friend_remove(self, now):
        o = self._json()
        if o is None:
            return
        ident = parse_ident(o)
        target = str(o.get("target", "")).strip()
        if ident is None or not NAME_RE.match(target):
            return self._send(400)
        uid, name = ident
        with LOCK:
            if rate("act", uid, now, 10):
                return self._send(429)
            mine = FRIENDS.get(uid, {})
            fu = next((k for k, v in mine.items() if v.lower() == target.lower()), None)
            if fu is None:
                return self._send(404, {"status": "none"})
            mine.pop(fu, None)
            FRIENDS.get(fu, {}).pop(uid, None)
            add_notice(fu, "removed", name)
            save_friends()
        self._send(200, {"status": "removed"})

    def _do_mark(self, now):
        o = self._json()
        if o is None:
            return
        ident = parse_ident(o)
        server = clean(o.get("server", "")).lower()[:100]
        if ident is None or not server:
            return self._send(400)
        uid, name = ident
        mark = {"id": secrets.token_hex(4), "owner_name": name, "server": server, "dim": clean(o.get("dim", ""))[:60],
                "anarchy": clean(o.get("anarchy", ""))[:30],
                "x": max(-3e7, min(3e7, fnum(o, "x"))), "y": max(-4096.0, min(4096.0, fnum(o, "y"))),
                "z": max(-3e7, min(3e7, fnum(o, "z"))), "label": clean(o.get("label", ""))[:40], "ts": now}
        with LOCK:
            if rate("act", uid, now, 10):
                return self._send(429)
            lst = MARKS.setdefault(uid, [])
            lst.append(mark)
            del lst[:-MAX_MARKS]
        self._send(200, {"id": mark["id"]})

    def _do_help(self, now):
        o = self._json()
        if o is None:
            return
        ident = parse_ident(o)
        server = clean(o.get("server", "")).lower()[:100]
        if ident is None or not server:
            return self._send(400)
        uid, name = ident
        hp, max_hp = parse_hp(o)
        h = {"id": secrets.token_hex(4), "owner_name": name, "server": server, "dim": clean(o.get("dim", ""))[:60],
             "anarchy": clean(o.get("anarchy", ""))[:30],
             "x": max(-3e7, min(3e7, fnum(o, "x"))), "y": max(-4096.0, min(4096.0, fnum(o, "y"))),
             "z": max(-3e7, min(3e7, fnum(o, "z"))), "hp": hp, "max_hp": max_hp, "ts": now}
        with LOCK:
            if rate("help", uid, now, 3):
                return self._send(429)
            HELPS[uid] = h             # новый вызов заменяет прежний, где бы тот ни был поставлен
        self._send(200, {"id": h["id"]})

    def _do_mark_clear(self, now):
        o = self._json()
        if o is None:
            return
        ident = parse_ident(o)
        if ident is None:
            return self._send(400)
        with LOCK:
            if rate("act", ident[0], now, 10):
                return self._send(429)
            MARKS.pop(ident[0], None)
        self._send(200, {"status": "cleared"})

    def _do_chat_send(self, now):
        global CHAT_SEQ
        o = self._json()
        if o is None:
            return
        ident = parse_ident(o)
        to = str(o.get("to", "")).lower()
        text = clean_chat(o.get("text", ""))
        if ident is None or not UUID_RE.match(to) or not text:
            return self._send(400)
        uid, name = ident
        with LOCK:
            if rate("chat", uid, now, 8) or rate("chatip", self._ip(), now, 60):
                return self._send(429, {"status": "slow"})
            if to not in FRIENDS.get(uid, {}) or uid not in FRIENDS.get(to, {}):
                return self._send(403, {"status": "not_friends"})
            box = CHAT.setdefault(to, [])
            CHAT_SEQ += 1
            box.append({"seq": CHAT_SEQ, "from": uid, "name": name, "text": text, "ts": now})
            del box[:-CHAT_MAX_INBOX]
            purge_chat(now)
            save_chat()
            p = PRESENCE.get(to)
            on = p is not None and now - p["ts"] <= PRESENCE_TTL
            srv = p["server"] if on else ""
        self._send(200, {"status": "sent", "online": on, "server": srv})

    def _do_online(self, now):
        with LOCK:
            if rate("syncip", self._ip(), now, 300):
                return self._send(429)
            purge_friends(now)
            out = []
            for p in sorted(PRESENCE.values(), key=lambda p: (p["server"], p["name"].lower())):
                if now - p["ts"] > PRESENCE_TTL:
                    continue
                e = {"name": p["name"], "uuid": p["uuid"], "server": p["server"], "dim": p["dim"], "coords": bool(p["share"]),
                     "anarchy": p.get("anarchy", "")}
                if p["share"]:
                    e.update({"x": int(p["x"]), "y": int(p["y"]), "z": int(p["z"])})
                out.append(e)
        self._send(200, out[:MAX_PRESENCE])

    def do_GET(self):
        now = time.time()
        u = urlparse(self.path)
        if u.path == "/":
            return self._send(200, {"ok": True, "service": "swing-relay", "version": VERSION, "features": ["cosmetics", "diary", "friends", "chat", "emotes", "titles"]})  # проверка, что сервис жив
        if not self._auth():
            return self._send(403)
        if u.path == "/online":
            return self._do_online(now)
        if u.path == "/titles/mine":
            return self._do_titles_mine(now, parse_qs(u.query))
        if u.path == "/admin/check":
            if self._is_admin(now):
                self._send(200, {"ok": True})
            return
        if u.path == "/admin/list":
            return self._do_admin_list(now)
        if u.path != "/peers":
            return self._send(404)
        server = clean(parse_qs(u.query).get("server", [""])[0]).lower()[:100]
        with LOCK:
            if limited(self._ip(), now):
                return self._send(429)
            purge(now)
            out = [{k: v for k, v in e.items() if k != "ts"} for e in DATA.get(server, {}).values()]
        self._send(200, out)


if __name__ == "__main__":
    TOKEN = load_token()
    ADMIN_KEY = load_admin_key()
    load_grants()
    load_friends()
    load_chat()
    httpd = ThreadingHTTPServer(("0.0.0.0", PORT), Handler)   # порт занят или закрыт: ошибка видна сразу
    print_banner(detect_public_url(), TOKEN)
    httpd.serve_forever()
