package com.automine.AutoMineMod.brain;

/**
 * Decisão pura anti-creeper (sem dependência do Minecraft).
 *
 * <p>Histórico dos bugs relatados por Rodrigo em 2026-12-15:
 * <ol>
 *   <li>"Foge em zig-zag e não atira": detecção até 10 blocos e tiro
 *       só a partir de 9,5 — janela de meio bloco.</li>
 *   <li>"Mantém uma distância grande que nem entra no range de
 *       perseguição deles, daí ele quer atacar lá perto, mas não
 *       entra no range pra atirar pois o range de safezone
 *       ultrapassa": fora da faixa de tiro a única ação era FLEE,
 *       então creeper longe demais nunca era alcançado — nem ele
 *       perseguia, nem o bot atirava.</li>
 * </ol>
 *
 * <p>Agora, com arco + flechas e vida ok, o bot <b>caça</b> o
 * creeper: {@link Action#APPROACH} até entrar na faixa de tiro
 * confortável ({@link #SHOOT_BAND_MIN}–{@link #SHOOT_BAND_MAX}
 * blocos, fora do raio de explosão), {@link Action#SHOOT} parado
 * repetindo até matar, e {@link Action#BACK_UP} curto — só até
 * voltar à faixa — se o creeper fechar demais. A faixa tem
 * histerese para não alternar estados a cada tick: quem já está
 * atirando continua entre {@link #SHOOT_EXIT_DIST} e
 * {@link #SHOOT_KEEP_MAX_DIST}. Sem arco/flechas ou com vida baixa,
 * volta a ser fuga segura ({@link Action#FLEE}).
 */
public final class CreeperPolicy {

    /** Até onde procurar creeper quando há arco + flechas. */
    public static final double DETECT_DIST_WITH_BOW = 20.0;
    /** Sem arco, creeper longe é ignorado (não interrompe a caça). */
    public static final double DETECT_DIST_NO_BOW = 10.0;
    /** Faixa de tiro confortável: perto o bastante pra acertar... */
    public static final double SHOOT_BAND_MIN = 10.0;
    /** ...e longe o bastante pra explosão não ser ameaça. */
    public static final double SHOOT_BAND_MAX = 14.0;
    /** Já atirando, só abandona abaixo disso (histerese inferior). */
    public static final double SHOOT_EXIT_DIST = 7.0;
    /** Já atirando, só volta a aproximar acima disso (histerese superior). */
    public static final double SHOOT_KEEP_MAX_DIST = 15.5;
    /** Alcance máximo útil do arco. */
    public static final double SHOOT_MAX_DIST = 18.0;
    /** Distância de cutucada corpo a corpo sem arco. */
    public static final double POKE_DIST = 3.0;
    /** Vida mínima para caçar creeper ativamente (abaixo: só fuga). */
    public static final float HEALTH_HUNT_MIN = SurvivalPolicy.HEALTH_HUNT_MIN;
    /** Vida abaixo da qual nem defender atirando: foge. */
    public static final float HEALTH_FLEE_BELOW = SurvivalPolicy.HEALTH_LOW;

    // Compatibilidade com os nomes da v2.0.1.
    /** @deprecated use {@link #SHOOT_BAND_MIN} */
    @Deprecated
    public static final double SHOOT_ENTER_DIST = SHOOT_BAND_MIN;

    public enum Action {
        /** Aproximar até entrar na faixa de tiro (caça ativa). */
        APPROACH,
        /** Parar, mirar e atirar (ou continuar o draw). */
        SHOOT,
        /** Recuar curto, só até voltar à faixa de tiro. */
        BACK_UP,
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
     * Decisão completa.
     *
     * @param dist            distância do creeper, ou -1 se nenhum
     * @param bowReady        arco na hotbar + flechas no inventário
     * @param arrows          flechas restantes (0 = sem tiro)
     * @param health          vida atual (0–20)
     * @param clearShot       linha de tiro livre até o creeper
     * @param alreadyShooting já em postura de tiro ou com arco puxado
     *                        (histerese + atravessa o cooldown)
     */
    public static Action decide(double dist, boolean bowReady, int arrows,
                                float health, boolean clearShot,
                                boolean alreadyShooting) {
        if (dist < 0) return Action.NONE;

        boolean canShoot = bowReady && arrows > 0;
        if (!canShoot) {
            return dist <= POKE_DIST ? Action.POKE : Action.FLEE;
        }

        // Vida baixa: não caça nem fica trocando tiro; foge. Colado,
        // a cutucada de emergência continua valendo sem arco puxado.
        if (health <= HEALTH_FLEE_BELOW) {
            return dist <= POKE_DIST && !alreadyShooting
                    ? Action.POKE : Action.FLEE;
        }

        boolean healthy = health >= HEALTH_HUNT_MIN;

        if (alreadyShooting) {
            if (dist < SHOOT_EXIT_DIST) {
                // Fechou demais: recua curto até a faixa, não foge
                // pra longe (era o "safezone ultrapassa" do relato).
                return healthy ? Action.BACK_UP : Action.FLEE;
            }
            if (dist <= SHOOT_KEEP_MAX_DIST) return Action.SHOOT;
            // Creeper se afastou/saiu do alcance confortável: caça
            // atrás dele em vez de desistir ou fugir.
            return healthy ? Action.APPROACH : Action.FLEE;
        }

        if (dist < SHOOT_EXIT_DIST) {
            return healthy ? Action.BACK_UP : Action.FLEE;
        }
        if (!clearShot) {
            // Atrás de parede não é alvo (pedido de 2026-12-15):
            // ignora em vez de contornar o obstáculo atrás dele.
            // A graça de poucos ticks por perda de LOS é do cliente.
            return Action.NONE;
        }
        if (dist <= SHOOT_BAND_MAX) {
            // Na faixa (ou um pouco abaixo dela, ainda seguro) e
            // enxergando: atira.
            return Action.SHOOT;
        }
        // Longe demais pra atirar: o erro antigo era fugir daqui.
        // Com vida ok, aproxima até a faixa; machucado, não caça.
        return healthy ? Action.APPROACH : Action.FLEE;
    }

    /**
     * Assinatura da v2.0.1, mantida para compatibilidade: assume
     * flechas de sobra e vida cheia.
     */
    public static Action decide(double dist, boolean bowReady,
                                boolean clearShot,
                                boolean alreadyShooting) {
        return decide(dist, bowReady, bowReady ? 16 : 0, 20.0f,
                clearShot, alreadyShooting);
    }
}
