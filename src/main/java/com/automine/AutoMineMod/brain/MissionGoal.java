package com.automine.AutoMineMod.brain;

import java.util.Locale;

/**
 * Objetivo de alto nível que um "estrategista" externo (humano, script ou
 * uma IA como o Muse) pode pedir pela ponte JSON
 * ({@code config/automine-mission.json}).
 *
 * <p>A missão influencia o objetivo, mas nunca passa por cima da
 * sobrevivência: vida baixa com ameaça perto continua sendo fuga,
 * mesmo se a missão for caçar.
 */
public enum MissionGoal {
    HUNT,
    EXPLORE,
    RETURN_BASE,
    IDLE;

    /** Parse tolerante: texto desconhecido/vazio vira {@code null} (sem missão). */
    public static MissionGoal parse(String raw) {
        if (raw == null) return null;
        try {
            return valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
