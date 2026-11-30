package com.kitkatvisuals.link;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kitkatvisuals.KitKatVisualsClient;
import com.kitkatvisuals.module.ClientLinkModule;
import com.kitkatvisuals.module.ModuleManager;
import com.kitkatvisuals.music.MusicPlayer;
import com.kitkatvisuals.music.Track;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Реестр игроков «с нашим клиентом» и того, что они слушают. Два транспорта (можно оба сразу):
 * 1) канал kitkatvisuals:link через плагин-реле на сервере (extras/KitKatLinkRelay);
 * 2) HTTP-реле (extras/kitkat_relay.py), работает на любом сервере, где плагин поставить нельзя.
 * Только клиент; никакого геймплея. Всё, что пришло по сети, считается недоверенным: тексты чистятся и обрезаются,
 * а запись принимается только для игроков, которые реально есть в списке игроков сервера.
 */
public final class ClientLink {
    public static final Identifier ICON_FONT = Identifier.of("kitkatvisuals", "icons");
    /** Значок логотипа (глиф из шрифта icons). */
    public static final Text BADGE = Text.literal("\uE000").setStyle(Style.EMPTY.withFont(ICON_FONT));

    public static final int STATE_NONE = 0;
    public static final int STATE_PLAYING = 1;
    public static final int STATE_PAUSED = 2;

    private static final long TTL_MS = 100_000L;
    /** /hello шлём раз в 30-45 с (случайный разброс, чтобы клиенты не бились в реле одновременно). Запись на реле живёт 90 с. */
    private static final long HELLO_MIN_MS = 30_000L;
    private static final long HELLO_MAX_MS = 45_000L;
    /** Список игроков с клиентом запрашиваем чаще, чтобы значки у новых игроков появлялись быстро. */
    private static final long POLL_MIN_MS = 12_000L;
    private static final long POLL_MAX_MS = 18_000L;
    /** Смена трека отправляется сразу, но не чаще раза в 5 с. */
    private static final long CHANGE_THROTTLE_MS = 5_000L;
    private static final int MAX_TEXT = 80;
    /** Строка косметики («id=1,размер,x,y,z;...») длиннее обычного текста, поэтому свой лимит. */
    private static final int MAX_COSMETICS = 600;

    /** Запись об игроке: неизменяемая, заменяется целиком. */
    public record Peer(UUID id, String name, int state, String title, String artist, String cosmetics, String tag, long seen) {
        public boolean listening() { return state != STATE_NONE && !title.isEmpty(); }
    }

    private static final Map<UUID, Peer> PEERS = new ConcurrentHashMap<>();
    // диагностика последнего опроса реле (/kk debug)
    private static volatile int dbgFetched, dbgAccepted, dbgNotHere, dbgNameMismatch;
    private static volatile long dbgPollAt;
    private static volatile String dbgError = "";
    private static volatile ScheduledExecutorService http;
    private static volatile String lastSentKey = "";
    private static volatile long lastHelloAt;
    private static volatile long nextHelloAt;
    private static volatile long nextPollAt;
    private static volatile boolean firstSyncDone;
    private static volatile boolean warnedAuth;
    private static volatile boolean helloSent;
    private static volatile boolean httpBusy;
    private static volatile int curState;
    private static volatile String curTitle = "";
    private static volatile String curArtist = "";

    private ClientLink() {}

    // ---------------- инициализация ----------------

    public static void init() {
        try {
            PayloadTypeRegistry.playC2S().register(LinkPayloads.Up.ID, LinkPayloads.Up.CODEC);
            PayloadTypeRegistry.playS2C().register(LinkPayloads.Down.ID, LinkPayloads.Down.CODEC);
            ClientPlayNetworking.registerGlobalReceiver(LinkPayloads.Down.ID, (payload, ctx) -> {
                UUID id = payload.sender();
                byte[] body = payload.body();
                ctx.client().execute(() -> accept(id, body));
            });
            ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> reset());
            ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> reset());
        } catch (Throwable t) {
            KitKatVisualsClient.LOGGER.warn("ClientLink: канал недоступен ({})", t.toString());
        }
    }

    private static void reset() {
        PEERS.clear();
        helloSent = false;
        lastSentKey = "";
        lastHelloAt = 0L;
        nextHelloAt = 0L;
        nextPollAt = 0L;
        firstSyncDone = false;
    }

    private static long jitter(long min, long max) {
        return min + java.util.concurrent.ThreadLocalRandom.current().nextLong(max - min + 1L);
    }

    // ---------------- запросы ----------------

    private static ClientLinkModule module() {
        ClientLinkModule m = ModuleManager.clientLink;
        return m != null && m.isEnabled() ? m : null;
    }

    public static boolean isLinked(UUID id) {
        if (id == null || module() == null) return false;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player != null && id.equals(mc.player.getUuid())) return module().sharing();
        Peer p = PEERS.get(id);
        return p != null && System.currentTimeMillis() - p.seen() < TTL_MS;
    }

    public static Peer peer(UUID id) {
        Peer p = PEERS.get(id);
        return p != null && System.currentTimeMillis() - p.seen() < TTL_MS ? p : null;
    }

    public static Iterable<Peer> peers() { return PEERS.values(); }

    /** Если в начале текста сообщения упомянут ник игрока с клиентом: возвращает true. */
    public static boolean mentionsLinked(String text) {
        if (text == null || text.isEmpty() || PEERS.isEmpty()) return false;
        String head = text.length() > 64 ? text.substring(0, 64) : text;
        long now = System.currentTimeMillis();
        for (Peer p : PEERS.values()) {
            if (p.name().isEmpty() || now - p.seen() >= TTL_MS) continue;
            if (containsWord(head, p.name())) return true;
        }
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientLinkModule m = module();
        return m != null && m.sharing() && mc.player != null && containsWord(head, mc.player.getName().getString());
    }

    private static boolean containsWord(String s, String w) {
        if (w == null || w.isEmpty()) return false; // пустое слово давало бесконечный цикл
        int from = 0;
        while (true) {
            int i = s.indexOf(w, from);
            if (i < 0) return false;
            boolean l = i == 0 || !isNameChar(s.charAt(i - 1));
            int e = i + w.length();
            boolean r = e >= s.length() || !isNameChar(s.charAt(e));
            if (l && r) return true;
            from = i + 1;
        }
    }

    private static boolean isNameChar(char c) {
        return c == '_' || Character.isLetterOrDigit(c);
    }

    // ---------------- кодек тела ----------------

    private static String clean(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(Math.min(s.length(), MAX_TEXT));
        for (int i = 0; i < s.length() && b.length() < MAX_TEXT; i++) {
            char c = s.charAt(i);
            if (c < 32 || c == '\u00A7' || c == 127) continue;
            b.append(c);
        }
        return b.toString().trim();
    }

    /** Косметика из сети: только печатные ASCII-символы и ограниченная длина (разбирается и ограничивается ещё раз при показе). */
    private static String cleanCosmetics(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(Math.min(s.length(), MAX_COSMETICS));
        for (int i = 0; i < s.length() && b.length() < MAX_COSMETICS; i++) {
            char c = s.charAt(i);
            if (c < 32 || c > 126) continue;
            b.append(c);
        }
        return b.toString();
    }

    /** Id титула из сети: только существующий в моде титул, иначе "". */
    private static String cleanTag(String s) {
        if (s == null || s.length() > 24) return "";
        return com.kitkatvisuals.fun.Titles.byId(s) == null ? "" : s;
    }

    /** Титул игрока (свой или игрока с клиентом) справа от ника, либо null. Показ отключается настройкой ClientLink. */
    public static Text titleOf(UUID id) {
        ClientLinkModule m = module();
        if (id == null || m == null || !m.showTitles()) return null;
        MinecraftClient mc = MinecraftClient.getInstance();
        com.kitkatvisuals.fun.Titles.Def d;
        if (mc.player != null && id.equals(mc.player.getUuid())) {
            d = com.kitkatvisuals.fun.Titles.current();
        } else {
            Peer p = peer(id);
            d = p == null ? null : com.kitkatvisuals.fun.Titles.byId(p.tag());
        }
        return d == null ? null : d.copy();
    }

    /** Ник и титул справа от него (если титула нет, возвращает исходный текст). */
    public static Text withTitle(Text original, UUID id) {
        Text t = titleOf(id);
        return t == null ? original : Text.empty().append(original).append(Text.literal(" ")).append(t);
    }

    /** Строка косметики игрока с клиентом ("" если нет или игрок неизвестен). */
    public static String cosmeticsOf(UUID id) {
        Peer p = peer(id);
        return p == null ? "" : p.cosmetics();
    }

    /** Есть ли сейчас хотя бы у одного игрока косметика (чтобы не гонять отрисовку впустую). */
    public static boolean anyCosmetics() {
        long now = System.currentTimeMillis();
        for (Peer p : PEERS.values()) if (!p.cosmetics().isEmpty() && now - p.seen() < TTL_MS) return true;
        return false;
    }

    private static String myCosmetics() {
        String cos = "";
        try {
            var cm = ModuleManager.cosmetics;
            cos = cm == null ? "" : cm.shareString();
        } catch (Throwable ignored) {
            // косметика не критична
        }
        try {
            var bm = ModuleManager.breasts;
            String b = bm == null ? "" : bm.shareItem();
            // наша запись идёт первой: реле оставляет не больше 16 предметов, и она не должна выпасть
            if (!b.isEmpty()) cos = cos.isEmpty() ? b : b + ";" + cos;
        } catch (Throwable ignored) {
            // грудь не критична
        }
        return cos;
    }

    static byte[] encode(int state, String title, String artist) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(96);
        DataOutputStream out = new DataOutputStream(bos);
        out.writeByte(1);
        out.writeByte(state);
        out.writeUTF(clean(title));
        out.writeUTF(clean(artist));
        return bos.toByteArray();
    }

    private static void accept(UUID id, byte[] body) {
        ClientLinkModule m = module();
        if (m == null || body == null || body.length > 600) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || id.equals(mc.player.getUuid())) return;
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(body))) {
            if (in.readUnsignedByte() != 1) return;
            int state = in.readUnsignedByte();
            String title = clean(in.readUTF());
            String artist = clean(in.readUTF());
            store(id, "", state, title, artist, null, null); // канал косметику и титул не несёт: оставляем то, что пришло по HTTP
        } catch (IOException ignored) {
            // битый пакет: игнорируем
        }
    }

    /** Общая точка записи (канал и HTTP): проверяет, что игрок есть в списке сервера. */
    private static void store(UUID id, String claimedName, int state, String title, String artist, String cosmetics, String tag) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayNetworkHandler h = mc.getNetworkHandler();
        if (h == null) return;
        PlayerListEntry e = h.getPlayerListEntry(id);
        // Игрок реально на сервере, если он есть в списке игроков ИЛИ как сущность в вашем мире. Второе нужно серверам со
        // скрытым/подменённым TAB (анархии): без него косметика таких игроков отбрасывалась.
        net.minecraft.entity.player.PlayerEntity inWorld = mc.world == null ? null : mc.world.getPlayerByUuid(id);
        if (e == null && inWorld == null) {
            dbgNotHere++;
            return;
        }
        String name = e != null ? e.getProfile().getName() : inWorld.getName().getString();
        if (inWorld == null && !claimedName.isEmpty() && !claimedName.equalsIgnoreCase(name)) {
            dbgNameMismatch++;
            return;
        }
        if (state < 0 || state > 2) state = 0;
        String cos = cosmetics;
        if (cos == null) {
            Peer old = PEERS.get(id);
            cos = old == null ? "" : old.cosmetics();
        }
        String tg = tag;
        if (tg == null) {
            Peer old = PEERS.get(id);
            tg = old == null ? "" : old.tag();
        }
        PEERS.put(id, new Peer(id, name, state, title, artist, cos, tg, System.currentTimeMillis()));
        dbgAccepted++;
    }

    // ---------------- отправка (из тика модуля, раз в секунду) ----------------

    public static void tick(MinecraftClient mc, ClientLinkModule m) {
        if (mc.player == null || mc.getNetworkHandler() == null) return;
        long now = System.currentTimeMillis();
        PEERS.values().removeIf(p -> now - p.seen() > TTL_MS * 2);

        int state = STATE_NONE;
        String title = "";
        String artist = "";
        if (m.sharingMusic()) {
            Track t = MusicPlayer.current();
            MusicPlayer.State st = MusicPlayer.state();
            if (t != null && (st == MusicPlayer.State.PLAYING || st == MusicPlayer.State.PAUSED)) {
                state = st == MusicPlayer.State.PLAYING ? STATE_PLAYING : STATE_PAUSED;
                title = t.title();
                artist = t.artist();
            }
        }
        curState = state;
        curTitle = title;
        curArtist = artist;
        String cosmetics = myCosmetics();
        String tag = com.kitkatvisuals.fun.Titles.equippedId();
        String key = state + "|" + title + "|" + artist + "|" + cosmetics + "|" + tag;
        boolean changed = !key.equals(lastSentKey);

        // /hello: при входе, раз в 30-45 с и при смене трека (не чаще раза в 5 с). Только если вы не отключили «Share».
        boolean dueHello = m.sharing() && (!helloSent || now >= nextHelloAt
                || (changed && now - lastHelloAt >= CHANGE_THROTTLE_MS));
        // Список игроков с клиентом нужен и тем, кто о себе не сообщает.
        boolean duePoll = now >= nextPollAt;
        if (!dueHello && !duePoll) return;

        boolean helloDone = false;
        boolean pollDone = false;
        if (dueHello && m.useChannel() && ClientPlayNetworking.canSend(LinkPayloads.Up.ID)) {
            try {
                ClientPlayNetworking.send(new LinkPayloads.Up(encode(state, title, artist)));
                helloDone = true;
            } catch (Throwable t) {
                KitKatVisualsClient.LOGGER.debug("ClientLink: не отправлено ({})", t.toString());
            }
        }
        if (m.useHttp() && !m.relayUrl().isEmpty() && !serverId(mc).isEmpty()) {
            // Запрос уходит, только если предыдущий уже завершился; иначе повторим через секунду.
            if (httpSync(mc, m, state, title, artist, cosmetics, tag, dueHello, true)) {
                helloDone |= dueHello;
                pollDone = true;
            }
        }
        if (helloDone) {
            helloSent = true;
            lastSentKey = key;
            lastHelloAt = now;
            nextHelloAt = now + jitter(HELLO_MIN_MS, HELLO_MAX_MS);
        }
        if (pollDone) {
            // Первый опрос после входа повторяем через 5 с: список игроков сервера мог ещё не прийти.
            nextPollAt = now + (firstSyncDone ? jitter(POLL_MIN_MS, POLL_MAX_MS) : 5_000L);
            firstSyncDone = true;
        }
    }

    // ---------------- HTTP-реле ----------------

    /**
     * Единый ключ сервера: адрес из списка серверов в нижнем регистре, без пробелов, без конечной точки
     * (FQDN) и без стандартного порта :25565, чтобы «Play.Site.com», «play.site.com.» и
     * «play.site.com:25565» дали одно и то же значение у всех игроков.
     */
    static String normalizeServer(String address) {
        if (address == null) return "";
        String s = address.toLowerCase(Locale.ROOT).trim();
        while (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        if (s.endsWith(":25565")) s = s.substring(0, s.length() - 6);
        while (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        return s.length() > 100 ? s.substring(0, 100) : s;
    }

    private static String serverId(MinecraftClient mc) {
        ServerInfo si = mc.getCurrentServerEntry();
        return si == null ? "" : Network.key(normalizeServer(si.address));   // один ключ на все адреса сети (mc.holyworld.me = neo.holyworld.ru)
    }

    /** @return true, если запрос принят в работу (false: предыдущий ещё идёт). */
    private static boolean httpSync(MinecraftClient mc, ClientLinkModule m, int state, String title, String artist,
                                    String cosmetics, String tag, boolean hello, boolean peers) {
        if (httpBusy) return false;
        httpBusy = true;
        String url = m.relayUrl();
        String token = m.relayToken();
        String server = serverId(mc);
        UUID me = mc.player.getUuid();
        String name = mc.player.getName().getString();
        ScheduledExecutorService ex = http;
        if (ex == null) {
            ex = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "KitKatLink-Http");
                t.setDaemon(true);
                return t;
            });
            http = ex;
        }
        ex.execute(() -> {
            try {
                JsonObject o = new JsonObject();
                o.addProperty("server", server);
                o.addProperty("uuid", me.toString());
                o.addProperty("name", name);
                o.addProperty("state", state);
                o.addProperty("title", clean(title));
                o.addProperty("artist", clean(artist));
                o.addProperty("cosmetics", cleanCosmetics(cosmetics));
                o.addProperty("tag", cleanTag(tag));
                if (hello) post(url + "/hello", o.toString(), token);
                if (!peers) return;
                String json = get(url + "/peers?server=" + java.net.URLEncoder.encode(server, StandardCharsets.UTF_8), token);
                JsonElement root = JsonParser.parseString(json);
                if (root.isJsonArray()) {
                    JsonArray arr = root.getAsJsonArray();
                    int n = Math.min(arr.size(), 300);
                    dbgFetched = arr.size();
                    dbgAccepted = 0;
                    dbgNotHere = 0;
                    dbgNameMismatch = 0;
                    dbgPollAt = System.currentTimeMillis();
                    dbgError = "";
                    for (int i = 0; i < n; i++) {
                        try {
                            JsonObject p = arr.get(i).getAsJsonObject();
                            UUID id = UUID.fromString(p.get("uuid").getAsString());
                            if (id.equals(me)) continue;
                            String nm = p.has("name") ? p.get("name").getAsString() : "";
                            int st = p.has("state") ? p.get("state").getAsInt() : 0;
                            String tt = clean(p.has("title") ? p.get("title").getAsString() : "");
                            String ar = clean(p.has("artist") ? p.get("artist").getAsString() : "");
                            String cs = cleanCosmetics(p.has("cosmetics") && p.get("cosmetics").isJsonPrimitive()
                                    ? p.get("cosmetics").getAsString() : "");
                            String tg = cleanTag(p.has("tag") && p.get("tag").isJsonPrimitive() ? p.get("tag").getAsString() : "");
                            mc.execute(() -> store(id, nm, st, tt, ar, cs, tg));
                        } catch (RuntimeException badEntry) {
                            // битая запись: пропускаем только её
                        }
                    }
                }
            } catch (Throwable t) {
                KitKatVisualsClient.LOGGER.debug("ClientLink HTTP: {}", t.toString());
                dbgError = t.toString();
                if (t.getMessage() != null && t.getMessage().contains("HTTP 403") && !warnedAuth) {
                    warnedAuth = true;
                    KitKatVisualsClient.LOGGER.warn("ClientLink: реле отклонило токен (403). Проверьте relay_token и KITKAT_TOKEN на реле.");
                    mc.execute(() -> mc.inGameHud.setOverlayMessage(
                            Text.literal("ClientLink: реле отклонило токен (403), проверьте relay_token"), false));
                }
            } finally {
                httpBusy = false;
            }
        });
        return true;
    }

    private static HttpURLConnection open(String url, String method, String token) throws IOException {
        HttpURLConnection c = (HttpURLConnection) URI.create(url).toURL().openConnection();
        c.setConnectTimeout(5000);
        c.setReadTimeout(5000);
        c.setRequestMethod(method);
        c.setRequestProperty("User-Agent", "KitKatVisuals-Link/1.0");
        if (!token.isEmpty()) c.setRequestProperty("X-KitKat-Token", token);
        return c;
    }

    /**
     * Запрос к реле из фонового потока (титулы). adminKey != null добавляет заголовок админа; сервер сам решает, верный ли ключ.
     * @return тело ответа; IOException("HTTP код") при ошибке
     */
    public static String relayRequest(String method, String path, String body, String adminKey) throws IOException {
        ClientLinkModule m = ModuleManager.clientLink;
        String url = m == null ? "" : m.relayUrl();
        if (url.isEmpty()) throw new IOException("no relay");
        HttpURLConnection c = open(url + path, method, m.relayToken());
        if (adminKey != null && !adminKey.isEmpty()) c.setRequestProperty("X-KitKat-Admin", adminKey);
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            try (OutputStream os = c.getOutputStream()) {
                os.write(body.getBytes(StandardCharsets.UTF_8));
            }
        }
        int code = c.getResponseCode();
        if (code >= 400) {
            c.disconnect();
            throw new IOException("HTTP " + code);
        }
        try (java.io.InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > 256 * 1024) throw new IOException("Response too large");
            }
            return out.toString(StandardCharsets.UTF_8);
        } finally {
            c.disconnect();
        }
    }

    /** Доступ из DiaryLog к тому же POST-хелперу, что использует /hello (тот же executor вызывающей стороны). */
    public static void postDiary(String url, String json, String token) throws IOException {
        post(url, json, token);
    }

    private static void post(String url, String json, String token) throws IOException {
        HttpURLConnection c = open(url, "POST", token);
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        byte[] data = json.getBytes(StandardCharsets.UTF_8);
        try (OutputStream os = c.getOutputStream()) {
            os.write(data);
        }
        int code = c.getResponseCode();
        c.disconnect();
        if (code >= 400) throw new IOException("HTTP " + code);
    }

    private static String get(String url, String token) throws IOException {
        HttpURLConnection c = open(url, "GET", token);
        int code = c.getResponseCode();
        if (code >= 400) {
            c.disconnect();
            throw new IOException("HTTP " + code);
        }
        try (java.io.InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > 256 * 1024) throw new IOException("Response too large");
            }
            return out.toString(StandardCharsets.UTF_8);
        } finally {
            c.disconnect();
        }
    }

    /** Отчёт для /kk debug: почему косметика других игроков может не показываться. */
    public static java.util.List<String> debugReport(MinecraftClient mc) {
        java.util.List<String> out = new java.util.ArrayList<>();
        ClientLinkModule m = module();
        if (m == null) {
            out.add("Модуль ClientLink выключен: включи его в ClickGUI.");
            return out;
        }
        out.add("Транспорт HTTP: " + (m.useHttp() ? "да" : "нет (выбран только канал сервера)")
                + ", реле: " + (m.relayUrl().isEmpty() ? "URL НЕ ЗАДАН" : "задан"));
        out.add("Ключ сервера: " + (serverId(mc).isEmpty() ? "пусто (не мультиплеер из списка серверов)" : serverId(mc))
                + "  (у друга должен быть такой же)");
        var cm = ModuleManager.cosmetics;
        String mine = myCosmetics();
        out.add("Моя косметика: " + (cm == null || !cm.isEnabled() ? "модуль Cosmetics выключен"
                : mine.isEmpty() ? "ничего не надето или «Show my cosmetics» выключено" : "отправляю (" + mine.split(";").length + " шт.)")
                + "; вижу чужую: " + (cm != null && cm.showsOthers() ? "да" : "нет"));
        long ago = dbgPollAt == 0 ? -1 : (System.currentTimeMillis() - dbgPollAt) / 1000;
        out.add("Опрос реле: " + (ago < 0 ? "ещё не было" : ago + " с назад") + ": в списке " + dbgFetched + ", принято " + dbgAccepted
                + ", нет на сервере " + dbgNotHere + ", ник не совпал " + dbgNameMismatch);
        int withCos = 0;
        long now = System.currentTimeMillis();
        for (Peer p : PEERS.values()) if (!p.cosmetics().isEmpty() && now - p.seen() < TTL_MS) withCos++;
        int near = 0;
        if (mc.world != null && mc.player != null) {
            for (net.minecraft.entity.player.PlayerEntity o : mc.world.getPlayers()) {
                if (o != mc.player && !cosmeticsOf(o.getUuid()).isEmpty() && mc.player.squaredDistanceTo(o) <= 64.0 * 64.0) near++;
            }
        }
        out.add("Игроков с косметикой известно: " + withCos + ", из них рядом (до 64 блоков): " + near);
        if (!dbgError.isEmpty()) out.add("Последняя ошибка реле: " + dbgError);
        return out;
    }

    /** Значок + пробел перед текстом. */
    public static Text withBadge(Text original) {
        return Text.empty().append(BADGE).append(Text.literal(" ")).append(original);
    }
}
