package com.automine.AutoMineMod.brain;

/**
 * Decisão pura anti-creeper (sem dependência do Minecraft).
 *
 * <p>Corrige o bug relatado em 2026-12-15 ("foge em zig-zag e não
 * atira"): antes o creeper só era detectado até 10 blocos, mas o tiro
 * só podia começar a partir de 9,5 — uma janela de meio bloco que
 * praticamente nunca abria. Agora a detecção com arco vai até
 * {@link #DETECT_DIST_WITH_BOW}, o tiro começa em distância segura
 * ({@link #SHOOT_ENTER_DIST}) e a postura de tiro tem histerese: só
 * abandona quando o creeper fecha para menos de
 * {@link #SHOOT_EXIT_DIST}, sem alternar fugir/atirar a cada tick
 * (nem durante o cooldown entre flechas).
 */
public final class CreeperPolicy {

    /** Até onde procurar creeper quando há arco + flechas. */
    public static final double DETECT_DIST_WITH_BOW = 20.0;
    /** Sem arco, creeper longe é ignorado (não interrompe a caça). */
    public static final double DETECT_DIST_NO_BOW = 10.0;
    /** Distância mínima para COMEÇAR a atirar (bem fora da explosão). */
    public static final double SHOOT_ENTER_DIST = 7.5;
    /** Abaixo disso, abandona a postura e foge (histerese). */
    public static final double SHOOT_EXIT_DIST = 6.0;
    /** Alcance máximo útil do arco. */
    public static final double SHOOT_MAX_DIST = 18.0;
    /** Distância de cutucada corpo a corpo sem arco. */
    public static final double POKE_DIST = 3.0;

    public enum Action {
        /** Parar, mirar e atirar (ou continuar o draw). */
        SHOOT,
        /** Fugir em direção travada, sem zig-zag. */
        FLEE,
        /** Sem arco e colado: bater uma vez e escapar. */
        POKE,
        /** Sem creeper relevante. */
        NONE
    }

    private CreeperPolicy() {
    }

    /** Vale a pena reagir a um creeper nessa distância? */
    public static boolean shouldEngage(double dist, boolean bowReady) {
        if (dist < 0) return false;
        return dist <= (bowReady ? DETECT_DIST_WITH_BOW
                : DETECT_DIST_NO_BOW);
    }

    /**
     * @param dist            distância do creeper, ou -1 se nenhum
     * @param bowReady        arco na hotbar + flechas no inventário
     * @param clearShot       linha de tiro livre até o creeper
     * @param alreadyShooting já em postura de tiro ou com arco puxado
     *                        (histerese + atravessa o cooldown)
     */
    public static Action decide(double dist, boolean bowReady,
                                boolean clearShot,
                                boolean alreadyShooting) {
        if (dist < 0) return Action.NONE;
        if (bowReady) {
            if (alreadyShooting) {
                // Mantém a postura até o creeper fechar demais ou
                // sair do alcance; cooldown entre flechas não cancela.
                return dist >= SHOOT_EXIT_DIST
                        && dist <= SHOOT_MAX_DIST + 2.0
                        ? Action.SHOOT : Action.FLEE;
            }
            return clearShot
                    && dist >= SHOOT_ENTER_DIST
                    && dist <= SHOOT_MAX_DIST
                    ? Action.SHOOT : Action.FLEE;
        }
        return dist <= POKE_DIST ? Action.POKE : Action.FLEE;
    }
}
