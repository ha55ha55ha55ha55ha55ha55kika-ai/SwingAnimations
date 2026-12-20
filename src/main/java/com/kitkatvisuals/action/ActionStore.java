package com.kitkatvisuals.action;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kitkatvisuals.KitKatVisualsClient;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Список быстрых действий в config/kitkatvisuals_actions.json.
 * Формат: {"version":1,"actions":[{"id","name","type":"command|disconnect","command","key","confirm","inventory","color","icon"}]}.
 * Неизвестный type, битый элемент или неверное поле не роняют игру: такое действие пропускается с записью в лог,
 * а исходный JSON пропущенного элемента сохраняется в файле при следующей записи (чтобы не терять данные новой версии).
 * Все вызовы только из главного потока клиента.
 */
public final class ActionStore {
    public static final int MAX = 24;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final List<QuickAction> ACTIONS = new ArrayList<>();
    private static final List<JsonElement> SKIPPED = new ArrayList<>();
    private static boolean loaded;

    private ActionStore() {}

    private static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("kitkatvisuals_actions.json");
    }

    /** Живой список (менять только через add/remove/replace и затем save()). */
    public static List<QuickAction> all() {
        if (!loaded) load();
        return ACTIONS;
    }

    public static boolean canAdd() {
        return all().size() < MAX;
    }

    public static void add(QuickAction a) {
        if (canAdd()) ACTIONS.add(a);
    }

    public static void remove(QuickAction a) {
        ACTIONS.remove(a);
    }

    public static void replace(QuickAction old, QuickAction fresh) {
        int i = ACTIONS.indexOf(old);
        if (i >= 0) ACTIONS.set(i, fresh);
        else add(fresh);
    }

    // ---------------- чтение ----------------

    public static void load() {
        loaded = true;
        ACTIONS.clear();
        SKIPPED.clear();
        Path p = path();
        if (!Files.exists(p)) return;
        try (Reader r = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
            JsonElement root = JsonParser.parseReader(r);
            JsonArray arr;
            if (root.isJsonArray()) arr = root.getAsJsonArray();
            else if (root.isJsonObject() && root.getAsJsonObject().get("actions") != null
                    && root.getAsJsonObject().get("actions").isJsonArray()) arr = root.getAsJsonObject().getAsJsonArray("actions");
            else throw new IllegalStateException("нет списка actions");
            Set<String> ids = new HashSet<>();
            for (JsonElement el : arr) {
                if (ACTIONS.size() >= MAX) {
                    KitKatVisualsClient.LOGGER.warn("Быстрые действия: больше {} действий, лишние пропущены", MAX);
                    SKIPPED.add(el);
                    continue;
                }
                QuickAction a = parse(el);
                if (a == null) {
                    SKIPPED.add(el);
                    continue;
                }
                if (a.id.isEmpty() || !ids.add(a.id)) {
                    a.id = QuickAction.create(a.type).id;
                    ids.add(a.id);
                }
                ACTIONS.add(a);
            }
        } catch (Exception e) {
            KitKatVisualsClient.LOGGER.warn("Быстрые действия: файл повреждён ({}), начинаю с пустого списка. Старый файл сохранён как .broken", e.toString());
            ACTIONS.clear();
            SKIPPED.clear();
            try {
                Files.move(p, p.resolveSibling("kitkatvisuals_actions.json.broken"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {
                // не критично
            }
        }
    }

    /** null: элемент пропущен (причина залогирована). */
    private static QuickAction parse(JsonElement el) {
        try {
            if (el == null || !el.isJsonObject()) {
                KitKatVisualsClient.LOGGER.warn("Быстрые действия: элемент не объект, пропущен: {}", el);
                return null;
            }
            JsonObject o = el.getAsJsonObject();
            String typeStr = str(o, "type", null);
            QuickAction.Type type;
            if (typeStr == null) {
                type = QuickAction.Type.COMMAND; // старый конфиг без поля type: это была команда
            } else {
                type = QuickAction.Type.parse(typeStr);
                if (type == null) {
                    KitKatVisualsClient.LOGGER.warn("Быстрые действия: неизвестный type \"{}\", действие \"{}\" пропущено", typeStr, str(o, "name", "?"));
                    return null;
                }
            }
            QuickAction a = new QuickAction();
            a.type = type;
            a.id = str(o, "id", "");
            a.name = clip(str(o, "name", ""), QuickAction.MAX_NAME);
            a.command = clip(str(o, "command", ""), QuickAction.MAX_COMMAND);
            a.key = intVal(o, "key", -1);
            if (a.key < -1) a.key = -1;
            a.confirm = boolVal(o, "confirm", false);
            a.inventory = boolVal(o, "inventory", true);
            a.color = parseColor(o.get("color"), QuickAction.defaultColor(type));
            a.icon = str(o, "icon", "");
            if (type == QuickAction.Type.COMMAND && a.command.isBlank()) {
                KitKatVisualsClient.LOGGER.warn("Быстрые действия: у команды \"{}\" пустая команда, пропущена", a.name);
                return null;
            }
            return a;
        } catch (Exception e) {
            KitKatVisualsClient.LOGGER.warn("Быстрые действия: элемент не разобран ({}), пропущен", e.toString());
            return null;
        }
    }

    private static String str(JsonObject o, String k, String def) {
        JsonElement e = o.get(k);
        if (e == null || e.isJsonNull() || !e.isJsonPrimitive()) return def;
        return e.getAsString();
    }

    private static String clip(String s, int max) {
        if (s == null) return "";
        s = s.replace('\n', ' ').replace('\r', ' ').trim();
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static int intVal(JsonObject o, String k, int def) {
        try {
            JsonElement e = o.get(k);
            if (e == null || !e.isJsonPrimitive()) return def;
            return e.getAsInt();
        } catch (Exception ex) {
            return def;
        }
    }

    private static boolean boolVal(JsonObject o, String k, boolean def) {
        JsonElement e = o.get(k);
        if (e == null || !e.isJsonPrimitive()) return def;
        String s = e.getAsString();
        if ("true".equalsIgnoreCase(s)) return true;
        if ("false".equalsIgnoreCase(s)) return false;
        return def;
    }

    private static int parseColor(JsonElement e, int def) {
        try {
            if (e == null || !e.isJsonPrimitive()) return def;
            String s = e.getAsString().trim();
            if (s.startsWith("#")) s = s.substring(1);
            return (int) (Long.parseLong(s, 16) & 0xFFFFFF);
        } catch (Exception ex) {
            return def;
        }
    }

    // ---------------- запись ----------------

    public static void save() {
        Path p = path();
        Path tmp = p.resolveSibling("kitkatvisuals_actions.json.tmp");
        try {
            JsonObject root = new JsonObject();
            root.addProperty("version", 1);
            JsonArray arr = new JsonArray();
            for (QuickAction a : ACTIONS) {
                JsonObject o = new JsonObject();
                o.addProperty("id", a.id);
                o.addProperty("name", a.name);
                o.addProperty("type", a.type.id);
                if (a.type == QuickAction.Type.COMMAND) o.addProperty("command", a.command);
                o.addProperty("key", a.key);
                if (a.type == QuickAction.Type.DISCONNECT) o.addProperty("confirm", a.confirm);
                o.addProperty("inventory", a.inventory);
                o.addProperty("color", String.format("#%06X", a.color & 0xFFFFFF));
                o.addProperty("icon", a.icon == null ? "" : a.icon);
                arr.add(o);
            }
            for (JsonElement s : SKIPPED) arr.add(s);
            root.add("actions", arr);
            Files.createDirectories(p.getParent());
            Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);
            Files.move(tmp, p, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException e) {
            KitKatVisualsClient.LOGGER.warn("Быстрые действия: не удалось сохранить: {}", e.toString());
        }
    }
}
