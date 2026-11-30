package com.kitkatvisuals.link;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kitkatvisuals.KitKatVisualsClient;
import com.kitkatvisuals.fun.Titles;
import com.kitkatvisuals.module.ClientLinkModule;
import com.kitkatvisuals.module.ModuleManager;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Титулы через реле: (1) забирает титулы, выданные именно этому игроку (по нику и UUID), (2) админ-доступ.
 * Админом становится не тот, у кого «правильный ник», а тот, кто знает секретный ключ реле (/kk admin ключ):
 * реле само проверяет его в каждом запросе, в моде ключа нет. Без верного ключа реле отвечает 403.
 */
public final class TitleRelay {
    private static final long SYNC_MS = 60_000L;
    private static final long FIRST_SYNC_MS = 5_000L;

    public record Target(String name, UUID id) { }

    private static final Map<String, Set<String>> GRANTS = new ConcurrentHashMap<>(); // ник (нижний регистр) -> id титулов
    private static volatile boolean admin;
    private static volatile boolean busy;
    private static volatile boolean forceNow;
    private static volatile long nextSyncAt;
    /** Последнее сообщение об операции админа (показывается в панели). */
    public static volatile String status = "";
    public static volatile boolean statusOk = true;
    private static volatile ExecutorService pool;

    private TitleRelay() {}

    public static void init() {
        ClientPlayConnectionEvents.JOIN.register((h, s, c) -> nextSyncAt = System.currentTimeMillis() + FIRST_SYNC_MS);
        ClientPlayConnectionEvents.DISCONNECT.register((h, c) -> {
            admin = false;
            GRANTS.clear();
        });
        ClientTickEvents.END_CLIENT_TICK.register(TitleRelay::tick);
    }

    public static boolean isAdmin() { return admin && !key().isEmpty(); }

    private static String key() {
        ClientLinkModule m = ModuleManager.clientLink;
        return m == null ? "" : m.adminKey();
    }

    public static void say(MinecraftClient mc, String msg) {
        FriendLink.say(mc, Text.literal(msg).formatted(Formatting.GRAY));
    }

    /** Сохраняет ключ (пустой удаляет) и сразу проверяет его на реле. */
    public static void setKey(String k) {
        ClientLinkModule m = ModuleManager.clientLink;
        if (m == null) return;
        m.setAdminKey(k);
        try {
            ModuleManager.save();
        } catch (Throwable t) {
            KitKatVisualsClient.LOGGER.warn("TitleRelay: не удалось сохранить ключ ({})", t.toString());
        }
        admin = false;
        GRANTS.clear();
        forceNow = true;
    }

    // ---------------- данные для панели ----------------

    /** Кому можно выдать: вы сами и игроки с модом на этом сервере (их UUID известен, привязка надёжная). */
    public static List<Target> targets() {
        List<Target> out = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player != null) {
            out.add(new Target(mc.player.getName().getString(), mc.player.getUuid()));
            seen.add(mc.player.getUuid());
        }
        List<Target> others = new ArrayList<>();
        for (ClientLink.Peer p : ClientLink.peers()) {
            if (p.name() == null || p.name().isEmpty() || !seen.add(p.id())) continue;
            if (ClientLink.peer(p.id()) == null) continue; // давно не обновлялся
            others.add(new Target(p.name(), p.id()));
        }
        others.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
        out.addAll(others);
        return out;
    }

    public static boolean has(String name, String tag) {
        Set<String> s = GRANTS.get(name.toLowerCase(Locale.ROOT));
        return s != null && s.contains(tag);
    }

    // ---------------- тик ----------------

    private static void tick(MinecraftClient mc) {
        if (mc.player == null || busy) return;
        long now = System.currentTimeMillis();
        if (!forceNow && now < nextSyncAt) return;
        if (nextSyncAt == 0L && !forceNow) {
            nextSyncAt = now + FIRST_SYNC_MS;
            return;
        }
        ClientLinkModule m = ModuleManager.clientLink;
        if (m == null || !m.isEnabled() || m.relayUrl().isEmpty()) return;
        forceNow = false;
        nextSyncAt = now + SYNC_MS;
        busy = true;
        String uid = mc.player.getUuid().toString();
        String name = mc.player.getName().getString();
        String adminKey = m.adminKey();
        run(() -> {
            try {
                syncMine(mc, uid, name);
                if (!adminKey.isEmpty()) syncAdmin(adminKey);
                else admin = false;
            } finally {
                busy = false;
            }
        });
    }

    private static void run(Runnable r) {
        ExecutorService ex = pool;
        if (ex == null) {
            ex = Executors.newSingleThreadExecutor(t -> {
                Thread th = new Thread(t, "KitKatLink-Titles");
                th.setDaemon(true);
                return th;
            });
            pool = ex;
        }
        ex.execute(r);
    }

    private static void syncMine(MinecraftClient mc, String uid, String name) {
        try {
            String json = ClientLink.relayRequest("GET", "/titles/mine?uuid=" + enc(uid) + "&name=" + enc(name), null, null);
            JsonObject o = JsonParser.parseString(json).getAsJsonObject();
            List<String> ids = new ArrayList<>();
            if (o.has("titles") && o.get("titles").isJsonArray()) {
                for (JsonElement e : o.getAsJsonArray("titles")) ids.add(e.getAsString());
            }
            mc.execute(() -> Titles.setGranted(ids));
        } catch (Throwable t) {
            KitKatVisualsClient.LOGGER.debug("TitleRelay: {}", t.toString());
        }
    }

    private static void syncAdmin(String adminKey) {
        try {
            ClientLink.relayRequest("GET", "/admin/check", null, adminKey);
        } catch (Throwable t) {
            if (admin) KitKatVisualsClient.LOGGER.info("TitleRelay: админ-доступ отклонён реле ({})", t.toString());
            admin = false;
            if (String.valueOf(t.getMessage()).contains("403")) setStatus("Реле не приняло админ-ключ.", false);
            return;
        }
        boolean was = admin;
        admin = true;
        try {
            String json = ClientLink.relayRequest("GET", "/admin/list", null, adminKey);
            JsonElement root = JsonParser.parseString(json);
            Map<String, Set<String>> fresh = new ConcurrentHashMap<>();
            if (root.isJsonArray()) {
                for (JsonElement e : root.getAsJsonArray()) {
                    JsonObject o = e.getAsJsonObject();
                    Set<String> s = new HashSet<>();
                    if (o.has("titles") && o.get("titles").isJsonArray()) {
                        for (JsonElement t : o.getAsJsonArray("titles")) s.add(t.getAsString());
                    }
                    fresh.put(o.get("name").getAsString().toLowerCase(Locale.ROOT), s);
                }
            }
            GRANTS.clear();
            GRANTS.putAll(fresh);
            if (!was) setStatus("Админ-доступ включён.", true);
        } catch (Throwable t) {
            KitKatVisualsClient.LOGGER.debug("TitleRelay: список выдач не получен ({})", t.toString());
        }
    }

    // ---------------- выдача / снятие ----------------

    /** Выдать (give) или снять титул у игрока. Всё решает реле: без верного ключа оно вернёт 403. */
    public static void grant(String name, UUID id, String tag, boolean give) {
        String adminKey = key();
        if (adminKey.isEmpty()) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        String self = mc.player == null ? "" : mc.player.getName().getString();
        run(() -> {
            try {
                JsonObject o = new JsonObject();
                o.addProperty("name", name);
                o.addProperty("tag", tag);
                if (id != null) o.addProperty("uuid", id.toString());
                o.addProperty("revoke", !give);
                String resp = ClientLink.relayRequest("POST", "/admin/grant", o.toString(), adminKey);
                JsonObject r = JsonParser.parseString(resp).getAsJsonObject();
                Set<String> s = new HashSet<>();
                if (r.has("titles") && r.get("titles").isJsonArray()) {
                    for (JsonElement t : r.getAsJsonArray("titles")) s.add(t.getAsString());
                }
                GRANTS.put(name.toLowerCase(Locale.ROOT), s);
                setStatus((give ? "Выдан: " : "Снят: ") + tag + " → " + name, true);
                if (name.equalsIgnoreCase(self) && mc.player != null) {
                    syncMine(mc, mc.player.getUuid().toString(), self);
                }
            } catch (Throwable t) {
                setStatus("Не вышло (" + t.getMessage() + ").", false);
            }
        });
    }

    private static void setStatus(String s, boolean ok) {
        status = s;
        statusOk = ok;
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
