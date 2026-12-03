package com.example.exchangebot;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.AnvilScreen;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.util.InputUtil;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.RenameItemC2SPacket;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.Random;

/**
 * Цикл: /exchange -> соняшник (ПКМ) -> ковадло: ввести курс + підтвердити
 *       -> ендер-скриня в меню біржі -> знову /exchange.
 * Старт/стоп: клавіша END (працює і коли відкрите меню).
 */
public class ExchangeBot implements ClientModInitializer {

    // ===== НАЛАШТУВАННЯ =====
    private static final String COMMAND = "exchange";          // перевір, як команда пишеться на сервері
    private static final String[] RATES = {"699999"};          // твої числа, йдуть по колу
    private static final int TOGGLE_KEY = GLFW.GLFW_KEY_END;
    private static final int BASE_DELAY = 8;                   // тіки між діями (20 тіків = 1 секунда)
    private static final int JITTER = 5;                       // + випадково 0..JITTER тіків
    private static final int ANVIL_OUTPUT_SLOT = 2;
    // ========================

    private final Random random = new Random();
    private boolean enabled = false;
    private boolean keyWasDown = false;
    private int cooldown = 0;
    private int phase = 0;          // 0 = треба виставити курс, 1 = треба вийти ендер-скринею
    private boolean renamed = false;
    private int rateIndex = 0;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void wait(int extra) {
        cooldown = BASE_DELAY + extra + random.nextInt(JITTER + 1);
    }

    private void tick(MinecraftClient client) {
        if (client.player == null || client.getNetworkHandler() == null) return;

        // перемикач (опитуємо клавішу напряму, щоб працювало з відкритим меню)
        boolean down = InputUtil.isKeyPressed(client.getWindow().getHandle(), TOGGLE_KEY);
        if (down && !keyWasDown) {
            enabled = !enabled;
            phase = 0;
            renamed = false;
            cooldown = 0;
            client.player.sendMessage(Text.literal("ExchangeBot: " + (enabled ? "ON" : "OFF")), true);
        }
        keyWasDown = down;

        if (!enabled) return;
        if (cooldown > 0) { cooldown--; return; }

        Screen screen = client.currentScreen;

        // 1) немає меню -> пишемо команду
        if (screen == null) {
            phase = 0;
            renamed = false;
            client.getNetworkHandler().sendChatCommand(COMMAND);
            wait(10);
            return;
        }

        // 2) меню ковадла: вписуємо курс і тиснемо результат
        if (screen instanceof AnvilScreen anvil) {
            var handler = anvil.getScreenHandler();
            if (!renamed) {
                String rate = RATES[rateIndex % RATES.length];
                client.getNetworkHandler().sendPacket(new RenameItemC2SPacket(rate));
                renamed = true;
                wait(2);
            } else {
                client.interactionManager.clickSlot(
                        handler.syncId, ANVIL_OUTPUT_SLOT, 0, SlotActionType.PICKUP, client.player);
                rateIndex++;
                renamed = false;
                phase = 1;
                wait(4);
            }
            return;
        }
        renamed = false;

        // 3) меню біржі (скриня)
        if (screen instanceof GenericContainerScreen gcs) {
            GenericContainerScreenHandler h = gcs.getScreenHandler();
            int size = h.getRows() * 9;

            if (phase == 0) {
                // соняшник найближчий до центру -> ПКМ
                int best = -1;
                double bestDist = Double.MAX_VALUE;
                double cr = (h.getRows() - 1) / 2.0;
                for (int i = 0; i < size; i++) {
                    if (h.getSlot(i).getStack().isOf(Items.SUNFLOWER)) {
                        double d = Math.pow(i / 9 - cr, 2) + Math.pow(i % 9 - 4, 2);
                        if (d < bestDist) { bestDist = d; best = i; }
                    }
                }
                if (best >= 0) {
                    client.interactionManager.clickSlot(
                            h.syncId, best, 1, SlotActionType.PICKUP, client.player);
                    wait(4);
                }
            } else {
                // ендер-скриня: крайня ліва в нижньому ряду меню
                int start = (h.getRows() - 1) * 9;
                for (int i = start; i < size; i++) {
                    if (h.getSlot(i).getStack().isOf(Items.ENDER_CHEST)) {
                        client.interactionManager.clickSlot(
                                h.syncId, i, 0, SlotActionType.PICKUP, client.player);
                        phase = 0;
                        wait(6);
                        return;
                    }
                }
            }
        }
    }
}
