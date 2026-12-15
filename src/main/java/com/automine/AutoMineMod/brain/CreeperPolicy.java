package com.automine.AutoMineMod.brain;

import java.util.Comparator;
import java.util.List;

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
    /** Outro creeper só rouba o alvo travado se estiver isto mais perto. */
    public static final double TARGET_SWITCH_MARGIN = 3.0;
    /** Produto escalar abaixo disso = creepers em lados opostos. */
    public static final double OPPOSITE_DOT = -0.5;
    /** Reposiciona lateralmente se o segundo creeper estiver até aqui. */
    public static final double REPOSITION_DIST = 12.0;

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
        /** Recuar atirando (kiting) com 2+ creepers perseguindo. */
        KITE,
        /** Andar de lado para alinhar creepers opostos do mesmo lado. */
        REPOSITION,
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
     * Um creeper visto pelo cliente.
     *
     * @param id     id da entidade (trava de alvo)
     * @param dist   distância até o jogador
     * @param dy     diferença de nível
     * @param los    linha de visão/tiro livre
     * @param fusing inchando ou aceso
     * @param dirX   direção horizontal unitária jogador -> creeper (x)
     * @param dirZ   direção horizontal unitária jogador -> creeper (z)
     */
    public record Threat(int id, double dist, double dy, boolean los,
                         boolean fusing, double dirX, double dirZ) {
    }

    /** Ação + alvo escolhido (id -1 = nenhum). */
    public record Result(Action action, int targetId) {
    }

    /**
     * Decisão com vários creepers (relato de 2026-12-15: "o bot só
     * fica no modo fuga quando tem mais de um creeper perseguindo").
     *
     * <p>Causa antiga: o cliente só enxergava o creeper mais próximo
     * por tick e qualquer um abaixo de 5 blocos ligava fuga urgente,
     * derrubando a postura de tiro; com dois perseguindo, sempre
     * havia um perto o bastante para manter a fuga para sempre, e o
     * alvo alternava entre eles.
     *
     * <p>Agora: alvo travado até morrer/sair de LOS/nível ou outro
     * ficar iminente/claramente mais perto; na faixa atira no alvo;
     * fechando, {@link Action#KITE} — recua em direção travada
     * atirando entre os recuos; creepers em lados opostos,
     * {@link Action#REPOSITION} lateral para alinhar os dois do
     * mesmo lado. Fuga de verdade só com iminente, sem rota de
     * recuo, vida baixa ou sem arco/flechas.
     *
     * @param threats         creepers detectados (qualquer nível/LOS)
     * @param lockedTargetId  alvo travado atual, ou -1
     * @param retreatBlocked  sem rota de recuo (cercado)
     */
    public static Result decideMulti(List<Threat> threats,
                                     int lockedTargetId,
                                     boolean bowReady, int arrows,
                                     float health,
                                     boolean alreadyShooting,
                                     boolean retreatBlocked) {
        if (threats == null || threats.isEmpty()) {
            return new Result(Action.NONE, -1);
        }
        // Iminente manda em tudo, mesmo fora de nível/sem LOS.
        Threat imminent = threats.stream()
                .filter(t -> CombatPriorityPolicy.isCreeperImminent(
                        t.dist(), t.fusing()))
                .min(Comparator.comparingDouble(Threat::dist))
                .orElse(null);
        if (imminent != null) return new Result(Action.FLEE, imminent.id());

        List<Threat> eligible = threats.stream()
                .filter(t -> t.dist() <= DETECT_DIST_WITH_BOW
                        && CombatPriorityPolicy.isEligibleTarget(
                                t.dy(), t.los()))
                .sorted(Comparator.comparingDouble(Threat::dist))
                .toList();
        if (eligible.isEmpty()) return new Result(Action.NONE, -1);

        Threat nearest = eligible.get(0);
        boolean canShoot = bowReady && arrows > 0;
        if (!canShoot) {
            return new Result(nearest.dist() <= POKE_DIST
                    ? Action.POKE : Action.FLEE, nearest.id());
        }
        if (health <= HEALTH_FLEE_BELOW) {
            return new Result(Action.FLEE, nearest.id());
        }
        // Um creeper só: a política clássica já resolve.
        if (eligible.size() == 1) {
            Threat t = eligible.get(0);
            return new Result(decide(t.dist(), bowReady, arrows, health,
                    t.los(), alreadyShooting), t.id());
        }
        // Dois ou mais sem vida para caçar: não faz kiting machucado.
        if (health < HEALTH_HUNT_MIN) {
            return new Result(Action.FLEE, nearest.id());
        }

        // Trava de alvo: mantém o atual salvo se outro estiver
        // claramente mais perto (iminente já foi tratado acima).
        Threat target = eligible.stream()
                .filter(t -> t.id() == lockedTargetId)
                .findFirst()
                .filter(t -> nearest.dist()
                        >= t.dist() - TARGET_SWITCH_MARGIN)
                .orElse(nearest);

        // Lados opostos: recuar de um aproxima do outro. Anda de
        // lado (perpendicular) para alinhar os dois do mesmo lado
        // antes de atirar, em vez de fugir sem rumo.
        Threat second = eligible.stream()
                .filter(t -> t.id() != nearest.id())
                .findFirst().orElse(null);
        if (second != null
                && nearest.dist() < SHOOT_BAND_MIN
                && second.dist() <= REPOSITION_DIST
                && nearest.dirX() * second.dirX()
                        + nearest.dirZ() * second.dirZ() < OPPOSITE_DOT) {
            return new Result(retreatBlocked
                    ? Action.FLEE : Action.REPOSITION, target.id());
        }

        // Fechando demais: recua atirando até voltar à faixa.
        // Sem rota de recuo (cercado), fuga de verdade.
        if (nearest.dist() < SHOOT_EXIT_DIST) {
            return new Result(retreatBlocked
                    ? Action.FLEE : Action.KITE, target.id());
        }
        // Na faixa (com histerese se já atirando): atira no alvo.
        double bandMax = alreadyShooting
                ? SHOOT_KEEP_MAX_DIST : SHOOT_BAND_MAX;
        if (target.dist() <= bandMax) {
            return new Result(Action.SHOOT, target.id());
        }
        // Alvo longe e ninguém colado: aproxima até a faixa.
        return new Result(Action.APPROACH, target.id());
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
