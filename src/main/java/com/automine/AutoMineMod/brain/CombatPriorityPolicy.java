package com.automine.AutoMineMod.brain;

/**
 * Prioridade de combate (decisão pura, sem Minecraft).
 *
 * <p>Relato de Rodrigo em 2026-12-15: o bot ficava tão focado nos
 * creepers que deixava outros monstros atacarem enquanto atirava de
 * arco. E ele pediu para ignorar alvos com mais de um bloco de
 * diferença de nível ou atrás de paredes.
 *
 * <p>Ordem de prioridade:
 * <ol>
 *   <li>Creeper em perigo iminente de explosão (muito perto ou já
 *       inchando/aceso): {@link Decision#FLEE_CREEPER} manda em
 *       tudo, mesmo com outro mob colado.</li>
 *   <li>Monstro não-creeper dentro do raio de defesa (ou um pouco
 *       além, se o jogador acabou de tomar dano):
 *       {@link Decision#DEFEND_MELEE} interrompe o arco.</li>
 *   <li>Creeper elegível (mesmo nível, com linha de visão):
 *       {@link Decision#SHOOT_CREEPER} — a {@link CreeperPolicy}
 *       detalha aproximar/atirar/recuar.</li>
 *   <li>Alvo de caça elegível: {@link Decision#HUNT}.</li>
 * </ol>
 *
 * <p>Elegível = diferença de nível de no máximo
 * {@link #MAX_LEVEL_DIFF} bloco e linha de visão clara. A única
 * exceção de parede é a defesa corpo a corpo: mob colado
 * (dentro do alcance de ataque) que está batendo continua sendo
 * defendido mesmo sem LOS perfeita — ele já alcançou o jogador,
 * então ignorá-lo só rende dano de graça. Fora do alcance de
 * ataque, sem LOS é ignorado como qualquer outro alvo.
 */
public final class CombatPriorityPolicy {

    /** Raio em que um mob não-creeper interrompe o arco. */
    public static final double DEFENSE_RADIUS = 5.0;
    /** Com dano recente, a defesa enxerga um pouco mais longe. */
    public static final double DEFENSE_RADIUS_RECENT_DAMAGE = 6.0;
    /** Colado assim, defende mesmo sem LOS perfeita. */
    public static final double DEFENSE_NO_LOS_DIST = 3.6;
    /** Creeper abaixo disso é perigo iminente de explosão. */
    public static final double CREEPER_IMMINENT_DIST = 3.5;
    /** Diferença de nível máxima para um alvo valer a pena. */
    public static final double MAX_LEVEL_DIFF = 1.0;
    /** Ticks de graça antes de soltar alvo que perdeu LOS. */
    public static final int LOS_LOST_GRACE_TICKS = 10;

    public enum Decision {
        /** Cancelar o arco e defender corpo a corpo. */
        DEFEND_MELEE,
        /** Creeper manda: aproximar/atirar/recuar (CreeperPolicy). */
        SHOOT_CREEPER,
        /** Explosão iminente: fugir antes de qualquer defesa. */
        FLEE_CREEPER,
        /** Caçar o alvo comum elegível. */
        HUNT,
        /** Nada elegível para combater. */
        NONE
    }

    /**
     * Retrato de combate de um tick. Distância -1 = ausente.
     *
     * @param creeperDist      distância do creeper mais próximo
     * @param creeperDy        diferença de nível do creeper
     * @param creeperLos       linha de visão/tiro livre até ele
     * @param creeperFusing    creeper inchando ou aceso
     * @param meleeDist        distância do mob não-creeper mais perto
     * @param meleeDy          diferença de nível desse mob
     * @param meleeLos         linha de visão livre até ele
     * @param recentDamage     jogador tomou dano há poucos ticks
     * @param huntDist         distância do alvo de caça candidato
     * @param huntDy           diferença de nível do alvo de caça
     * @param huntLos          linha de visão livre até ele
     */
    public record Input(double creeperDist, double creeperDy,
                        boolean creeperLos, boolean creeperFusing,
                        double meleeDist, double meleeDy,
                        boolean meleeLos, boolean recentDamage,
                        double huntDist, double huntDy,
                        boolean huntLos) {
    }

    private CombatPriorityPolicy() {
    }

    /** Alvo vale perseguir/atirar: mesmo nível e visível. */
    public static boolean isEligibleTarget(double dy, boolean los) {
        return Math.abs(dy) <= MAX_LEVEL_DIFF && los;
    }

    /** Explosão prestes a acontecer: fuga passa na frente de tudo. */
    public static boolean isCreeperImminent(double dist, boolean fusing) {
        return dist >= 0 && (fusing || dist < CREEPER_IMMINENT_DIST);
    }

    /**
     * Mob não-creeper perto o bastante para interromper o arco.
     * Exige mesmo nível; sem LOS só conta se já estiver colado
     * dentro do alcance de ataque.
     */
    public static boolean isDefenseThreat(double dist, double dy,
                                          boolean los,
                                          boolean recentDamage) {
        if (dist < 0 || Math.abs(dy) > MAX_LEVEL_DIFF) return false;
        double radius = recentDamage
                ? DEFENSE_RADIUS_RECENT_DAMAGE : DEFENSE_RADIUS;
        if (dist > radius) return false;
        return los || dist <= DEFENSE_NO_LOS_DIST;
    }

    public static Decision decide(Input in) {
        if (isCreeperImminent(in.creeperDist(), in.creeperFusing())) {
            return Decision.FLEE_CREEPER;
        }
        if (isDefenseThreat(in.meleeDist(), in.meleeDy(), in.meleeLos(),
                in.recentDamage())) {
            return Decision.DEFEND_MELEE;
        }
        if (in.creeperDist() >= 0
                && isEligibleTarget(in.creeperDy(), in.creeperLos())) {
            return Decision.SHOOT_CREEPER;
        }
        if (in.huntDist() >= 0
                && isEligibleTarget(in.huntDy(), in.huntLos())) {
            return Decision.HUNT;
        }
        return Decision.NONE;
    }
}
