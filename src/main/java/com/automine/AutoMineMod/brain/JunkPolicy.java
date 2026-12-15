package com.automine.AutoMineMod.brain;

import java.util.Set;

/**
 * Itens que o bot descarta do inventário (pedido do Rodrigo em
 * 2026-12-15: carne podre, teia, olhos de aranha e ossos são
 * "meio inúteis" para ele e só ocupam espaço).
 *
 * <p>Decisão pura por caminho do item no registro
 * (ex.: {@code rotten_flesh}), testável sem o jogo.
 *
 * <p>Notas de escopo:
 * <ul>
 *   <li>"Teia" inclui {@code string} (linha) e {@code cobweb}.</li>
 *   <li>Olhos incluem o fermentado.</li>
 *   <li>{@code bone_meal} (farinha de osso) NÃO é descartada: serve
 *       para farm/plantação. Só o osso cru sai.</li>
 * </ul>
 */
public final class JunkPolicy {

    private static final Set<String> JUNK_PATHS = Set.of(
            "rotten_flesh",
            "string",
            "cobweb",
            "spider_eye",
            "fermented_spider_eye",
            "bone");

    private JunkPolicy() {
    }

    /** @param itemPath caminho do item, ex.: {@code rotten_flesh} */
    public static boolean isJunk(String itemPath) {
        return itemPath != null && JUNK_PATHS.contains(itemPath);
    }
}
