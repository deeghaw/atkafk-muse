package com.automine.AutoMineMod.brain;

/**
 * Política de sobrevivência pura (sem nenhuma dependência do Minecraft),
 * para poder ser testada fora do jogo.
 *
 * <p>Recebe um retrato simples do jogador e devolve o {@link BrainState}.
 * Prioridades, da mais urgente para a menos:
 * fuga &gt; recuperação &gt; comer &gt; defesa &gt; missão &gt; caça/exploração.
 * A missão externa manda no objetivo, mas não cancela a sobrevivência.
 */
public final class SurvivalPolicy {

    // Limiares de vida (corações x2: 20 = vida cheia).
    public static final float HEALTH_CRITICAL = 6.0f;
    public static final float HEALTH_LOW = 10.0f;
    public static final float HEALTH_HUNT_MIN = 14.0f;

    // Limiares de fome (20 = cheio).
    public static final int FOOD_CRITICAL = 6;
    public static final int FOOD_LOW = 10;
    public static final int FOOD_EAT_AT = 14;
    public static final int FOOD_HUNT_MIN = 12;

    // Distâncias em blocos.
    public static final double CREEPER_PANIC_DIST = 5.0;
    public static final double THREAT_CLOSE_DIST = 8.0;
    public static final double THREAT_NEAR_DIST = 16.0;
    public static final double BASE_ARRIVED_DIST = 3.0;
    public static final double EXPLORE_LEASH_DIST = 96.0;

    // Raios de caça conforme recursos.
    public static final double HUNT_RADIUS_HEALTHY = 48.0;
    public static final double HUNT_RADIUS_CAREFUL = 20.0;
    public static final double HUNT_RADIUS_DEFENSE_ONLY = 8.0;

    private SurvivalPolicy() {
    }

    /**
     * Retrato do jogador para a decisão.
     *
     * @param health          vida atual (0–20)
     * @param maxHealth       vida máxima
     * @param food            nível de fome (0–20)
     * @param saturation      saturação atual
     * @param foodItems       itens de comida na hotbar
     * @param arrows          flechas no inventário
     * @param hasBow          tem arco na hotbar
     * @param nearestThreatDist distância da ameaça mais próxima, ou -1 se nenhuma
     * @param threatCount     ameaças num raio de ~16 blocos
     * @param creeperDist     distância do creeper mais próximo, ou -1 se nenhum
     * @param hasTarget       existe alvo de caça válido no raio permitido
     * @param distanceToBase  distância horizontal até a base, ou -1 se sem base
     * @param mission         objetivo externo, ou {@code null} para automático
     */
    public record Input(
            float health,
            float maxHealth,
            int food,
            float saturation,
            int foodItems,
            int arrows,
            boolean hasBow,
            double nearestThreatDist,
            int threatCount,
            double creeperDist,
            boolean hasTarget,
            double distanceToBase,
            MissionGoal mission) {

        /** Builder com padrões de jogador saudável, útil em testes. */
        public static final class Builder {
            private float health = 20.0f;
            private float maxHealth = 20.0f;
            private int food = 20;
            private float saturation = 5.0f;
            private int foodItems = 2;
            private int arrows = 16;
            private boolean hasBow = true;
            private double nearestThreatDist = -1;
            private int threatCount = 0;
            private double creeperDist = -1;
            private boolean hasTarget = false;
            private double distanceToBase = 10.0;
            private MissionGoal mission = null;

            public Builder health(float v) { health = v; return this; }
            public Builder maxHealth(float v) { maxHealth = v; return this; }
            public Builder food(int v) { food = v; return this; }
            public Builder saturation(float v) { saturation = v; return this; }
            public Builder foodItems(int v) { foodItems = v; return this; }
            public Builder arrows(int v) { arrows = v; return this; }
            public Builder hasBow(boolean v) { hasBow = v; return this; }
            public Builder nearestThreatDist(double v) { nearestThreatDist = v; return this; }
            public Builder threatCount(int v) { threatCount = v; return this; }
            public Builder creeperDist(double v) { creeperDist = v; return this; }
            public Builder hasTarget(boolean v) { hasTarget = v; return this; }
            public Builder distanceToBase(double v) { distanceToBase = v; return this; }
            public Builder mission(MissionGoal v) { mission = v; return this; }

            public Input build() {
                return new Input(health, maxHealth, food, saturation,
                        foodItems, arrows, hasBow, nearestThreatDist,
                        threatCount, creeperDist, hasTarget,
                        distanceToBase, mission);
            }
        }
    }

    public static BrainState decide(Input in) {
        boolean threatClose = in.nearestThreatDist() >= 0
                && in.nearestThreatDist() <= THREAT_CLOSE_DIST;
        boolean threatNear = in.nearestThreatDist() >= 0
                && in.nearestThreatDist() <= THREAT_NEAR_DIST;
        boolean creeperPanic = in.creeperDist() >= 0
                && in.creeperDist() <= CREEPER_PANIC_DIST;

        // 1) Fuga: creeper colado, ou vida crítica com ameaça por perto,
        //    ou vida baixa cercado. Reflexo local cuida da direção.
        if (creeperPanic) return BrainState.ESCAPE;
        if (in.health() <= HEALTH_CRITICAL && threatNear) return BrainState.ESCAPE;
        if (in.health() <= HEALTH_LOW && in.threatCount() >= 3 && threatClose) {
            return BrainState.ESCAPE;
        }

        // 2) Recuperação: machucado e sem ameaça colada. Come e espera;
        //    sem comida, volta para a base em vez de vagar machucado.
        if (in.health() <= HEALTH_LOW && !threatClose) {
            if (in.foodItems() > 0 && in.food() < 20) return BrainState.RECOVER;
            if (in.distanceToBase() > BASE_ARRIVED_DIST) return BrainState.RETURN_BASE;
            return BrainState.RECOVER;
        }

        // 3) Comer: fome pedindo e nada colado para interromper.
        if (shouldEat(in) && !threatClose && !creeperPanic) return BrainState.EAT;

        // 4) Defesa: ameaça perto luta-se mesmo em missão pacífica,
        //    exceto se a missão for voltar e der para simplesmente ir embora
        //    com vida cheia.
        if (threatClose) {
            if (in.mission() == MissionGoal.RETURN_BASE
                    && in.health() > HEALTH_LOW
                    && in.nearestThreatDist() > THREAT_CLOSE_DIST / 2) {
                return BrainState.RETURN_BASE;
            }
            return BrainState.COMBAT;
        }

        // 5) Recursos críticos sem ameaça: não explorar/caçar longe.
        boolean starving = in.food() <= FOOD_CRITICAL && in.foodItems() == 0;
        boolean hungryNoFood = in.food() <= FOOD_LOW && in.foodItems() == 0;
        if ((starving || hungryNoFood)
                && in.distanceToBase() > BASE_ARRIVED_DIST) {
            return BrainState.RETURN_BASE;
        }

        // 6) Missão externa.
        if (in.mission() != null) {
            switch (in.mission()) {
                case IDLE:
                    return BrainState.IDLE;
                case RETURN_BASE:
                    return in.distanceToBase() >= 0
                            && in.distanceToBase() <= BASE_ARRIVED_DIST
                            ? BrainState.IDLE
                            : BrainState.RETURN_BASE;
                case HUNT:
                    if (canHunt(in)) {
                        return in.hasTarget() ? BrainState.HUNT : BrainState.EXPLORE;
                    }
                    return in.foodItems() > 0 ? BrainState.RECOVER
                            : BrainState.RETURN_BASE;
                case EXPLORE:
                    return exploreOrReturn(in);
                default:
                    break;
            }
        }

        // 7) Automático: caça se der, senão explora com coleira.
        if (in.hasTarget() && canHunt(in)) return BrainState.HUNT;
        return exploreOrReturn(in);
    }

    private static BrainState exploreOrReturn(Input in) {
        if (in.distanceToBase() > EXPLORE_LEASH_DIST) {
            return BrainState.RETURN_BASE;
        }
        // Longe da base, sem comida e com fome baixando: volta antes
        // de virar emergência.
        if (in.foodItems() == 0 && in.food() <= FOOD_EAT_AT
                && in.distanceToBase() > 32.0) {
            return BrainState.RETURN_BASE;
        }
        return BrainState.EXPLORE;
    }

    /** Pode caçar ativamente (não só se defender) com esses recursos? */
    public static boolean canHunt(Input in) {
        return in.health() >= HEALTH_HUNT_MIN
                && in.food() >= FOOD_HUNT_MIN
                && !(in.foodItems() == 0 && in.food() <= FOOD_EAT_AT);
    }

    /** Raio máximo para procurar alvo de caça com esses recursos. */
    public static double huntRadius(Input in) {
        if (in.health() <= HEALTH_LOW || in.food() <= FOOD_LOW) {
            return HUNT_RADIUS_DEFENSE_ONLY;
        }
        if (!canHunt(in)) return HUNT_RADIUS_CAREFUL;
        return HUNT_RADIUS_HEALTHY;
    }

    /**
     * Vale a pena comer agora? Considera vida (comer para regenerar),
     * fome e saturação zerada, não só um limiar fixo de fome.
     */
    public static boolean shouldEat(Input in) {
        if (in.foodItems() <= 0 || in.food() >= 20) return false;
        if (in.food() <= FOOD_EAT_AT) return true;
        boolean hurt = in.health() < in.maxHealth() - 1.0f;
        if (hurt && in.food() <= 17) return true;
        return in.saturation() <= 0.0f && in.food() <= 16;
    }

    /**
     * Nota de uma comida da hotbar: nutrição + saturação, penalizando
     * comida podre/especial. Em emergência a penalidade some, porque
     * comer carne podre é melhor que morrer de fome.
     *
     * @param nutrition  pontos de fome que o item restaura
     * @param saturation saturação que o item restaura
     * @param harmful    comida que pode fazer mal (podre, olho de aranha...)
     * @param special    comida rara/especial (maçã dourada, fruta do coro...)
     * @param emergency  vida ou fome críticas
     */
    public static double foodScore(int nutrition, float saturation,
                                   boolean harmful, boolean special,
                                   boolean emergency) {
        double score = nutrition + saturation * 1.5;
        if (harmful && !emergency) score -= 100.0;
        if (special && !emergency) score -= 50.0;
        return score;
    }

    public static boolean isEmergency(Input in) {
        return in.health() <= HEALTH_CRITICAL || in.food() <= FOOD_CRITICAL;
    }
}
