package com.kitkatvisuals.action;

import com.kitkatvisuals.KitKatVisualsClient;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Element;
import net.minecraft.client.gui.screen.ConfirmScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.GameMenuScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import net.minecraft.text.TextContent;
import net.minecraft.text.TranslatableTextContent;
import net.minecraft.util.Formatting;

/** Выполняет быстрые действия. Всё происходит в главном клиентском потоке. */
public final class ActionRunner {
    /** Ключи перевода кнопки выхода в ванильном меню паузы (мир / сервер). */
    private static final String KEY_RETURN_TO_MENU = "menu.returnToMenu";
    private static final String KEY_DISCONNECT = "menu.disconnect";
    /** Страховка: если отключение почему-то не завершилось, флаг сбрасывается через это время. */
    private static final long DISCONNECT_TIMEOUT_MS = 10_000L;

    private static boolean disconnecting;
    private static long disconnectStartedAt;

    private ActionRunner() {}

    public static void run(MinecraftClient mc, QuickAction a) {
        if (mc == null || a == null) return;
        if (!mc.isOnThread()) { // всё выполняется в основном потоке
            mc.execute(() -> run(mc, a));
            return;
        }
        try {
            switch (a.type) {
                case COMMAND -> runCommand(mc, a);
                case DISCONNECT -> runDisconnect(mc, a);
            }
        } catch (Throwable t) {
            KitKatVisualsClient.LOGGER.error("Быстрое действие \"{}\" завершилось ошибкой", a.displayName(), t);
        }
    }

    /** Каждый тик: сбрасывает флаг отключения, когда мир закрылся (или по таймауту). */
    public static void tick(MinecraftClient mc) {
        if (!disconnecting) return;
        if (mc.world == null || System.currentTimeMillis() - disconnectStartedAt > DISCONNECT_TIMEOUT_MS) disconnecting = false;
    }

    // ---------------- команда ----------------

    private static void runCommand(MinecraftClient mc, QuickAction a) {
        if (mc.player == null || mc.player.networkHandler == null) return;
        String cmd = a.command == null ? "" : a.command.strip();
        if (cmd.startsWith("/")) cmd = cmd.substring(1); // слэш необязателен; "//x" остаётся командой "/x"
        if (cmd.isEmpty()) return;
        // Отправляется как команда, а не как сообщение в чат.
        mc.player.networkHandler.sendChatCommand(cmd);
    }

    // ---------------- лив ----------------

    private static void runDisconnect(MinecraftClient mc, QuickAction a) {
        if (mc.world == null || mc.player == null) return; // не в мире: отключаться не от чего
        if (disconnecting) return;                          // повторное нажатие во время отключения
        if (!a.confirm) {
            disconnectNow(mc);
            return;
        }
        Screen prev = mc.currentScreen;
        mc.setScreen(new ConfirmScreen(ok -> {
            mc.setScreen(prev);
            if (ok) disconnectNow(mc);
        }, Text.literal("Выйти с сервера?"), Text.literal(a.displayName())));
    }

    /**
     * Лив повторяет ванильную кнопку «Отключиться» / «Сохранить и выйти в главное меню» из меню паузы:
     * создаём GameMenuScreen и нажимаем его кнопку выхода. Сохранение мира, закрытие соединения и возврат на нужный
     * экран (список серверов / главное меню) делает сам ванильный обработчик кнопки.
     */
    private static void disconnectNow(MinecraftClient mc) {
        if (disconnecting || mc.world == null) return;
        disconnecting = true;
        disconnectStartedAt = System.currentTimeMillis();
        boolean pressed = false;
        try {
            pressed = pressPauseMenuDisconnect(mc);
        } catch (Throwable t) {
            KitKatVisualsClient.LOGGER.error("Лив: ошибка при нажатии кнопки выхода из меню паузы", t);
        }
        if (!pressed) {
            disconnecting = false;
            KitKatVisualsClient.LOGGER.warn("Лив: в меню паузы не найдена кнопка выхода (ключи {} / {}), проверьте версию игры",
                    KEY_RETURN_TO_MENU, KEY_DISCONNECT);
            if (mc.inGameHud != null) {
                mc.inGameHud.getChatHud().addMessage(Text.literal("Лив не выполнен: не найдена кнопка выхода в меню паузы.").formatted(Formatting.RED));
            }
        }
    }

    private static boolean pressPauseMenuDisconnect(MinecraftClient mc) {
        GameMenuScreen menu = new GameMenuScreen(true);
        menu.init(mc, mc.getWindow().getScaledWidth(), mc.getWindow().getScaledHeight());
        for (Element e : menu.children()) {
            if (e instanceof ButtonWidget b && isDisconnectLabel(b.getMessage())) {
                b.onPress();
                return true;
            }
        }
        return false;
    }

    private static boolean isDisconnectLabel(Text t) {
        TextContent c = t.getContent();
        if (c instanceof TranslatableTextContent tr) {
            String k = tr.getKey();
            return KEY_RETURN_TO_MENU.equals(k) || KEY_DISCONNECT.equals(k);
        }
        return false;
    }
}
