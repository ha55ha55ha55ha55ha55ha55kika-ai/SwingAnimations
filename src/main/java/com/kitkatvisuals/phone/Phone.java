package com.kitkatvisuals.phone;

import com.kitkatvisuals.gui.PhoneScreen;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

/** Телефон: открывается командой /phone или клавишей (по умолчанию не назначена). */
public final class Phone {
    private static KeyBinding openKey;

    private Phone() {}

    public static void init() {
        openKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.kitkatvisuals.phone_open", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, "category.kitkatvisuals"));
        ClientTickEvents.END_CLIENT_TICK.register(c -> {
            boolean open = false;
            while (openKey.wasPressed()) open = true;
            if (open && c.currentScreen == null && c.player != null) c.setScreen(new PhoneScreen());
        });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) ->
                dispatcher.register(ClientCommandManager.literal("pictures").executes(ctx -> {
                    var client = ctx.getSource().getClient();
                    client.send(() -> client.setScreen(new com.kitkatvisuals.gui.PictureScreen()));
                    return 1;
                })));
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) ->
                dispatcher.register(ClientCommandManager.literal("phone").executes(ctx -> {
                    var client = ctx.getSource().getClient();
                    client.send(() -> client.setScreen(new PhoneScreen()));   // после закрытия чата
                    return 1;
                })));
    }
}
