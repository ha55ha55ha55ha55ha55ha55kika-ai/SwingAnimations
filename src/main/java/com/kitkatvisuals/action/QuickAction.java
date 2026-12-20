package com.kitkatvisuals.action;

import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Быстрое действие: команда или лив с сервера. Привязывается к клавише и/или рисуется кнопкой в инвентаре. */
public final class QuickAction {
    public enum Type {
        COMMAND("command"),
        DISCONNECT("disconnect");

        public final String id;

        Type(String id) {
            this.id = id;
        }

        /** null: неизвестный тип (такое действие из конфига пропускается). */
        public static Type parse(String s) {
            if (s == null) return null;
            String v = s.trim().toLowerCase(Locale.ROOT);
            for (Type t : values()) if (t.id.equals(v)) return t;
            return null;
        }
    }

    public static final int MAX_NAME = 24;
    public static final int MAX_COMMAND = 256;

    public String id = "";
    public String name = "";
    public Type type = Type.COMMAND;
    /** Для COMMAND: команда (ведущий слэш необязателен). Для DISCONNECT не используется. */
    public String command = "";
    /** Код клавиши GLFW; -1: не назначена. */
    public int key = -1;
    /** Только для DISCONNECT: спрашивать подтверждение. По умолчанию выключено. */
    public boolean confirm;
    /** Рисовать кнопку в инвентаре. */
    public boolean inventory = true;
    /** RGB без альфы. */
    public int color = defaultColor(Type.COMMAND);
    /** id предмета для иконки ("minecraft:barrier"); пусто или неизвестный: иконка по умолчанию для типа. */
    public String icon = "";

    /** Состояние клавиши на прошлом тике (для срабатывания по нажатию, а не по удержанию). */
    transient boolean keyDown;

    public static int defaultColor(Type t) {
        return t == Type.DISCONNECT ? 0xC83232 : 0x2F6BD0;
    }

    public static String defaultIcon(Type t) {
        return t == Type.DISCONNECT ? "minecraft:barrier" : "minecraft:command_block";
    }

    public static QuickAction create(Type t) {
        QuickAction a = new QuickAction();
        a.id = java.util.UUID.randomUUID().toString().substring(0, 8);
        a.type = t;
        a.color = defaultColor(t);
        a.icon = defaultIcon(t);
        return a;
    }

    public QuickAction copy() {
        QuickAction c = new QuickAction();
        c.id = id;
        c.name = name;
        c.type = type;
        c.command = command;
        c.key = key;
        c.confirm = confirm;
        c.inventory = inventory;
        c.color = color;
        c.icon = icon;
        return c;
    }

    public String displayName() {
        if (name != null && !name.isBlank()) return name;
        return type == Type.DISCONNECT ? "Лив" : "Команда";
    }

    // ---------------- иконка ----------------

    private static final Map<String, ItemStack> ICONS = new HashMap<>();

    public ItemStack iconStack() {
        String want = icon == null || icon.isBlank() ? defaultIcon(type) : icon.trim();
        ItemStack cached = ICONS.get(want);
        if (cached != null) return cached;
        ItemStack s = resolve(want);
        if (s.isEmpty()) s = resolve(defaultIcon(type));
        ICONS.put(want, s);
        return s;
    }

    private static ItemStack resolve(String id) {
        try {
            Identifier ident = Identifier.tryParse(id);
            if (ident == null) return ItemStack.EMPTY;
            var item = Registries.ITEM.get(ident);
            if (item == null || item == Items.AIR) return ItemStack.EMPTY;
            return new ItemStack(item);
        } catch (Throwable t) {
            return ItemStack.EMPTY;
        }
    }
}
