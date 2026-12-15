package com.automine.AutoMineMod;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import net.minecraft.resources.Identifier;

public class AutoMineMod implements ModInitializer {
    public static final String MOD_ID = "automine";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static final Identifier TARGET_SYNC = Identifier.fromNamespaceAndPath(MOD_ID, "target_sync");

    /**
     * Autoplay do cliente. Nasce DESLIGADO: quem liga é o jogador,
     * com a tecla J. (No original nascia ligado "para testes".)
     */
    public static boolean autoPlayEnabled = false;

    /**
     * Modo idle do servidor: concede loot extra <b>só de comida</b>
     * quando o alvo do jogador morre. <b>Não spawna mob nenhum</b>
     * (pedido do Rodrigo em 2026-12-15). DESLIGADO por padrão: só liga
     * com {@code -Dautomine.serverIdle=true} nos argumentos da JVM.
     * Em servidor com outras pessoas, isso afeta todo mundo — por isso
     * não é o comportamento padrão da versão Muse.
     */
    public static final boolean SERVER_IDLE =
            Boolean.getBoolean("automine.serverIdle");

    public static AutoPlayManager autoPlayManager;

    @Override
    public void onInitialize() {
        LOGGER.info("ATKAFK Muse carregando...");
        if (SERVER_IDLE) {
            autoPlayManager = new AutoPlayManager();
            ServerTickEvents.END_SERVER_TICK.register(this::onServerTick);
            LOGGER.warn("Modo idle do servidor ATIVADO via "
                    + "-Dautomine.serverIdle=true (loot extra só de "
                    + "comida, sem spawn, para todos os jogadores).");
        }
        LOGGER.info("ATKAFK Muse carregado. Autoplay desligado; "
                + "pressione J no jogo para ligar.");
    }

    private void onServerTick(MinecraftServer server) {
        if (autoPlayManager != null) {
            autoPlayManager.tick(server);
        }
    }

    public static void toggleAutoPlay(boolean enabled) {
        autoPlayEnabled = enabled;
        LOGGER.info(enabled ? "AutoPlay ativado!" : "AutoPlay desativado!");
    }
}
