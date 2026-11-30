package com.kitkatvisuals.fun;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kitkatvisuals.KitKatVisualsClient;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.MutableText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

/**
 * Кейс с титулами (вкладка Fun, только на серверах с «holyworld» в адресе). Открытие платное: мод пишет
 * {@link #PAY_COMMAND} и ждёт ответ сервера; если денег не хватило, кейс не открывается. Выпавшие титулы хранятся
 * в config/kitkatvisuals/titles.json, надетый титул уходит через ClientLink и виден только игрокам с этим модом
 * справа от ника (над головой и в TAB). Сам титул задан строкой вида &#RRGGBB (цвет следующих символов), &l (жирный).
 */
public final class Titles {
    /** Кому и сколько платим за открытие (без слэша). */
    public static final String PAY_TARGET = "de_Luffy";
    public static final String PAY_AMOUNT = "500k";
    public static final String PAY_COMMAND = "pay " + PAY_TARGET + " " + PAY_AMOUNT;
    /** Кейс доступен, только если в адресе сервера есть это слово. */
    private static final String SERVER_WORD = "holyworld";

    // ---- как распознаём ответ сервера на /pay (в нижнем регистре, подстрока). Если у сервера другие тексты, правятся здесь ----
    private static final String[] FAIL_WORDS = {
            "недостаточно", "не достаточно", "не хватает", "нехватает", "нет столько", "нет такой суммы",
            "not enough", "insufficient", "don't have enough"
    };
    private static final String[] OK_WORDS = {
            "перевели", "перевёл", "перевел", "отправили", "отправлено", "передали", "переведено", "успешно",
            "you paid", "you sent", "sent", "paid"
    };
    private static final int PAY_TIMEOUT_TICKS = 80; // нет ответа 4 секунды: ошибки сервер пишет сразу, тишина = перевод прошёл

    public record Def(String id, String raw, int weight, Text text, String plain) {
        /** Копия текста для вставки в другой текст. */
        public Text copy() { return text.copy(); }
    }

    /** Веса шансов (сумма 100). Чем меньше число, тем реже титул. */
    public static final List<Def> ALL = List.of(
            def("nishiy", "&#F4BB54Н&#CBA054и&#A28653щ&#786B53и&#4F5052й", 34),
            def("sosatel", "&#54DAF4С&#54C8EBо&#54B7E2с&#54A5D9а&#5493D1т&#5481C8е&#5470BFл&#545EB6ь", 24),
            def("nubyara", "&#E80014Н&#BF384Eу&#957187б&#6CA9C1я&#5DCC88р&#4EEE4Eа", 18),
            def("zagryzli", "&#C30919з&#C3223Dа&#C23B60г&#C25384р&#C16CA7ы&#AA4B76з&#922A46л&#7B0915и", 14),
            def("ezz", "&#00FF15E&#04FF00z&#00FF91z", 7),
            def("femboy", "&#E43A96&lФ&#E969AE&lе&#ED97C6&lм&#F2C6DE&lб&#E7CAE7&lо&#DBCDF0&lй", 3)
    );

    private static final Random RNG = new Random();
    private static final Gson GSON = new Gson();

    // ---- коллекция игрока ----
    /** Выбито из кейса. */
    private static final Set<String> won = new LinkedHashSet<>();
    /** Выдано админом (приходит с реле, там же и снимается). */
    private static final Set<String> granted = new LinkedHashSet<>();
    private static String equipped = "";
    public static int opened;

    // ---- состояние кейса ----
    public enum Phase { IDLE, PAYING, SPINNING }

    public static final int TILE = 70;
    public static final int PITCH = 74;
    public static final int LEN = 60;
    private static final int LAND = 48;
    private static final long SPIN_MS = 4800L;

    public static volatile Phase phase = Phase.IDLE;
    public static Text status;
    public static int statusColor = 0xFFBEC3CD;
    public static Def[] strip = randomStrip();

    private static float pos = PITCH * 3.5f;
    private static float startPos, endPos;
    private static long spinStart;
    private static Def result;
    private static int lastTile = Integer.MIN_VALUE;
    private static int payTicks;
    private static volatile int payAnswer; // 0 нет, 1 перевод прошёл, -1 денег не хватило

    private Titles() {}

    private static Def def(String id, String raw, int weight) {
        return new Def(id, raw, weight, parse(raw), plainOf(raw));
    }

    public static void init() {
        load();
        ClientTickEvents.END_CLIENT_TICK.register(Titles::tick);
        try {
            ClientReceiveMessageEvents.GAME.register((message, overlay) -> onMessage(message));
        } catch (Throwable t) {
            KitKatVisualsClient.LOGGER.warn("Titles: не удалось подписаться на сообщения сервера ({})", t.toString());
        }
    }

    // ---------------- доступ ----------------

    public static Def byId(String id) {
        if (id == null || id.isEmpty()) return null;
        for (Def d : ALL) if (d.id().equals(id)) return d;
        return null;
    }

    public static boolean owns(String id) { return won.contains(id) || granted.contains(id); }

    public static int ownedCount() {
        int n = 0;
        for (Def d : ALL) if (owns(d.id())) n++;
        return n;
    }

    /** Обновляет список выданных админом титулов (с реле). Если надетый больше не принадлежит игроку, он снимается. */
    public static void setGranted(java.util.Collection<String> ids) {
        Set<String> n = new LinkedHashSet<>();
        for (String id : ids) if (byId(id) != null) n.add(id);
        if (n.equals(granted)) return;
        granted.clear();
        granted.addAll(n);
        if (!equipped.isEmpty() && !owns(equipped)) equipped = "";
        save();
    }

    /** Надетый титул, если он есть и выбит; иначе null. */
    public static Def current() {
        Def d = byId(equipped);
        return d != null && owns(d.id()) ? d : null;
    }

    /** Id надетого титула для отправки через ClientLink ("" если ничего не надето). */
    public static String equippedId() {
        Def d = current();
        return d == null ? "" : d.id();
    }

    /** Надеть титул (или снять, если он уже надет). Невыбитый надеть нельзя. */
    public static void toggleEquip(String id) {
        if (!owns(id)) return;
        equipped = equipped.equals(id) ? "" : id;
        save();
    }

    public static int totalWeight() {
        int s = 0;
        for (Def d : ALL) s += d.weight();
        return s;
    }

    /** Кейс есть только на серверах с «holyworld» в адресе. */
    public static boolean available() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null) return false;
        ServerInfo si = mc.getCurrentServerEntry();
        return si != null && si.address != null && si.address.toLowerCase(Locale.ROOT).contains(SERVER_WORD);
    }

    // ---------------- открытие кейса ----------------

    private static Def roll() {
        int r = RNG.nextInt(totalWeight());
        for (Def d : ALL) {
            r -= d.weight();
            if (r < 0) return d;
        }
        return ALL.get(0);
    }

    private static Def[] randomStrip() {
        Def[] a = new Def[LEN];
        for (int i = 0; i < LEN; i++) a[i] = ALL.get(RNG.nextInt(ALL.size()));
        return a;
    }

    /** Текущее положение указателя вдоль ленты, px. */
    public static float pointer() {
        if (phase != Phase.SPINNING) return pos;
        float t = Math.min(1f, (System.currentTimeMillis() - spinStart) / (float) SPIN_MS);
        float inv = 1f - t;
        float ease = 1f - inv * inv * inv * inv;
        return startPos + (endPos - startPos) * ease;
    }

    /** Нажата кнопка «Открыть»: платим и ждём ответ сервера. */
    public static void open() {
        if (phase != Phase.IDLE) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!available() || mc.player == null || mc.player.networkHandler == null || mc.world == null) {
            say(tr("case.no_server", "The case works only on HolyWorld."), 0xFFFF6B6B);
            return;
        }
        payAnswer = 0;
        payTicks = 0;
        phase = Phase.PAYING;
        say(tr("case.paying", "Paying %s to %s...", PAY_AMOUNT, PAY_TARGET), 0xFF8BB9FF);
        mc.player.networkHandler.sendChatCommand(PAY_COMMAND);
    }

    private static void onMessage(Text message) {
        if (phase != Phase.PAYING || message == null) return;
        String s = message.getString().toLowerCase(Locale.ROOT);
        for (String w : FAIL_WORDS) {
            if (s.contains(w)) {
                payAnswer = -1;
                return;
            }
        }
        boolean mine = s.contains(PAY_TARGET.toLowerCase(Locale.ROOT)) || s.contains("500");
        if (!mine) return;
        for (String w : OK_WORDS) {
            if (s.contains(w)) {
                payAnswer = 1;
                return;
            }
        }
    }

    private static void startSpin(MinecraftClient mc) {
        result = roll();
        Def[] n = randomStrip();
        int c = (int) Math.floor(pos / PITCH);
        for (int d = -3; d <= 3; d++) {
            int src = c + d;
            if (src >= 0 && src < LEN) n[3 + d] = strip[src];
        }
        n[LAND] = result;
        strip = n;
        startPos = 3 * PITCH + (pos - c * PITCH);
        endPos = LAND * PITCH + PITCH / 2f + (RNG.nextFloat() - 0.5f) * TILE * 0.6f;
        spinStart = System.currentTimeMillis();
        lastTile = (int) Math.floor(startPos / PITCH);
        phase = Phase.SPINNING;
        // титул записываем сразу: деньги уже ушли, закрытие игры посреди прокрутки его не отнимет
        boolean dup = owns(result.id());
        won.add(result.id());
        opened++;
        if (!dup && equipped.isEmpty()) equipped = result.id();
        save();
        say(tr("case.opening", "Opening..."), 0xFF8BB9FF);
    }

    // ---------------- тик ----------------

    private static void tick(MinecraftClient mc) {
        try {
            if (phase == Phase.PAYING) {
                payTicks++;
                if (payAnswer < 0) {
                    phase = Phase.IDLE;
                    say(tr("case.no_money", "Not enough money (%s needed). The case stays closed.", PAY_AMOUNT), 0xFFFF6B6B);
                } else if (payAnswer > 0 || payTicks >= PAY_TIMEOUT_TICKS) {
                    startSpin(mc);
                }
            }
            if (phase == Phase.SPINNING) {
                int tile = (int) Math.floor(pointer() / PITCH);
                if (tile != lastTile) {
                    lastTile = tile;
                    if (mc.player != null) {
                        mc.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.UI_BUTTON_CLICK, 0.9f + RNG.nextFloat() * 0.3f));
                    }
                }
                if (System.currentTimeMillis() - spinStart >= SPIN_MS) finish(mc);
            }
        } catch (Throwable t) {
            KitKatVisualsClient.LOGGER.warn("Titles: ошибка тика: {}", t.toString());
            phase = Phase.IDLE;
        }
    }

    private static void finish(MinecraftClient mc) {
        phase = Phase.IDLE;
        pos = endPos;
        if (result == null) return;
        say(tr("case.won", "You got the title: %s", result.copy()), 0xFF6BE08B);
        if (mc.player != null) {
            mc.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.ENTITY_PLAYER_LEVELUP, 1.0f));
        }
    }

    private static Text tr(String key, String fallback, Object... args) {
        return Text.translatableWithFallback("kitkatvisuals.fun." + key, fallback, args);
    }

    private static void say(Text msg, int color) {
        status = msg;
        statusColor = color;
    }

    // ---------------- разбор &#RRGGBB ----------------

    /** &#RRGGBB задаёт цвет следующих символов, &l включает жирный, &r сбрасывает. Остальные коды «&x» пропускаются. */
    static Text parse(String raw) {
        MutableText out = Text.empty();
        int color = 0xFFFFFF;
        boolean bold = false;
        int n = raw.length();
        for (int i = 0; i < n; i++) {
            char c = raw.charAt(i);
            if (c == '&' && i + 1 < n) {
                char k = raw.charAt(i + 1);
                if (k == '#' && isHex(raw, i + 2, 6)) {
                    color = Integer.parseInt(raw.substring(i + 2, i + 8), 16);
                    i += 7;
                    continue;
                }
                if (k == 'l' || k == 'L') { bold = true; i++; continue; }
                if (k == 'r' || k == 'R') { bold = false; color = 0xFFFFFF; i++; continue; }
                if (Character.digit(k, 16) >= 0 || k == 'k' || k == 'm' || k == 'n' || k == 'o') { i++; continue; }
            }
            out.append(Text.literal(String.valueOf(c)).setStyle(Style.EMPTY.withColor(color).withBold(bold)));
        }
        return out;
    }

    private static String plainOf(String raw) {
        return parse(raw).getString();
    }

    private static boolean isHex(String s, int from, int len) {
        if (from + len > s.length()) return false;
        for (int i = from; i < from + len; i++) if (Character.digit(s.charAt(i), 16) < 0) return false;
        return true;
    }

    // ---------------- хранение ----------------

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("kitkatvisuals").resolve("titles.json");
    }

    private static void load() {
        try {
            Path p = file();
            if (!Files.exists(p)) return;
            JsonObject o = JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonObject();
            won.clear();
            granted.clear();
            if (o.has("owned") && o.get("owned").isJsonArray()) {
                for (JsonElement e : o.getAsJsonArray("owned")) {
                    String id = e.getAsString();
                    if (byId(id) != null) won.add(id);
                }
            }
            if (o.has("granted") && o.get("granted").isJsonArray()) {
                for (JsonElement e : o.getAsJsonArray("granted")) {
                    String id = e.getAsString();
                    if (byId(id) != null) granted.add(id);
                }
            }
            equipped = o.has("equipped") ? o.get("equipped").getAsString() : "";
            opened = o.has("opened") ? Math.max(0, o.get("opened").getAsInt()) : 0;
            if (byId(equipped) == null || !owns(equipped)) equipped = "";
        } catch (Throwable t) {
            KitKatVisualsClient.LOGGER.warn("Titles: не удалось прочитать titles.json ({})", t.toString());
        }
    }

    private static void save() {
        try {
            Path p = file();
            Files.createDirectories(p.getParent());
            JsonObject o = new JsonObject();
            JsonArray arr = new JsonArray();
            for (String id : new ArrayList<>(won)) arr.add(id);
            o.add("owned", arr);
            JsonArray gr = new JsonArray();
            for (String id : new ArrayList<>(granted)) gr.add(id);
            o.add("granted", gr);
            o.addProperty("equipped", equipped);
            o.addProperty("opened", opened);
            Files.writeString(p, GSON.toJson(o), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            KitKatVisualsClient.LOGGER.warn("Titles: не удалось сохранить titles.json ({})", t.toString());
        }
    }
}
