package com.kitkatvisuals.phone;

import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Ссылка на комнату звонка. Из сообщений друзей принимается только ссылка точно такого вида. */
public final class CallLink {
    private static final String BASE = "https://meet.jit.si/KitKat-";
    private static final Pattern LINK = Pattern.compile(Pattern.quote(BASE) + "[0-9a-f]{16}(?![0-9A-Za-z_\\-./?#])");

    private CallLink() {}

    public static String create(Random random) {
        return BASE + String.format("%016x", random.nextLong());
    }

    /** Ссылка звонка из текста сообщения или null. */
    public static String find(String text) {
        if (text == null) return null;
        Matcher m = LINK.matcher(text);
        return m.find() ? m.group() : null;
    }
}
