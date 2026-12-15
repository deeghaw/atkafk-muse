package com.automine.AutoMineMod.brain;

import org.junit.jupiter.api.Test;

import static com.automine.AutoMineMod.brain.CombatPriorityPolicy.Decision;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CombatPriorityPolicyTest {

    /** Atalho: creeper, mob corpo a corpo e alvo de caça opcionais. */
    private static Decision decide(double creeperDist, double creeperDy,
                                   boolean creeperLos, boolean fusing,
                                   double meleeDist, double meleeDy,
                                   boolean meleeLos, boolean recentDamage,
                                   double huntDist, double huntDy,
                                   boolean huntLos) {
        return CombatPriorityPolicy.decide(new CombatPriorityPolicy.Input(
                creeperDist, creeperDy, creeperLos, fusing,
                meleeDist, meleeDy, meleeLos, recentDamage,
                huntDist, huntDy, huntLos));
    }

    @Test
    void creeperNaFaixaComZumbiColadoDefendePrimeiro() {
        // Caso relatado: atirando no creeper a 12 blocos enquanto o
        // zumbi bate nele. Defesa interrompe o arco.
        assertEquals(Decision.DEFEND_MELEE,
                decide(12.0, 0, true, false,
                        2.0, 0, true, false,
                        -1, 0, false));
        // Mob no limite do raio de defesa também interrompe.
        assertEquals(Decision.DEFEND_MELEE,
                decide(12.0, 0, true, false,
                        5.0, 0, true, false,
                        -1, 0, false));
        // Dano recente amplia o raio de defesa para 6.
        assertEquals(Decision.DEFEND_MELEE,
                decide(12.0, 0, true, false,
                        5.8, 0, true, true,
                        -1, 0, false));
        // Sem dano recente, mob a 5,8 não interrompe o tiro.
        assertEquals(Decision.SHOOT_CREEPER,
                decide(12.0, 0, true, false,
                        5.8, 0, true, false,
                        -1, 0, false));
    }

    @Test
    void creeperIminenteComZumbiPertoFogeDoCreeper() {
        // Explosão iminente passa na frente da defesa.
        assertEquals(Decision.FLEE_CREEPER,
                decide(3.0, 0, true, false,
                        2.0, 0, true, true,
                        -1, 0, false));
        // Inchando/aceso também é iminente, mesmo um pouco mais longe.
        assertEquals(Decision.FLEE_CREEPER,
                decide(4.5, 0, true, true,
                        2.0, 0, true, false,
                        -1, 0, false));
    }

    @Test
    void alvoComDoisBlocosDeNivelEIignorado() {
        // Creeper 2 blocos acima: ignorado, não atira nem aproxima.
        assertEquals(Decision.NONE,
                decide(12.0, 2.0, true, false,
                        -1, 0, false, false,
                        -1, 0, false));
        // Alvo de caça 2 blocos abaixo: ignorado.
        assertEquals(Decision.NONE,
                decide(-1, 0, false, false,
                        -1, 0, false, false,
                        10.0, -2.0, true));
        // Mob de defesa em outro nível não interrompe o arco.
        assertEquals(Decision.SHOOT_CREEPER,
                decide(12.0, 0, true, false,
                        2.0, 2.0, true, true,
                        -1, 0, false));
        // Exatamente 1 bloco ainda vale.
        assertTrue(CombatPriorityPolicy.isEligibleTarget(1.0, true));
        assertTrue(CombatPriorityPolicy.isEligibleTarget(-1.0, true));
        assertFalse(CombatPriorityPolicy.isEligibleTarget(1.01, true));
    }

    @Test
    void alvoAtrasDeParedeEIignorado() {
        // Creeper na faixa mas atrás de parede: ignorado.
        assertEquals(Decision.NONE,
                decide(12.0, 0, false, false,
                        -1, 0, false, false,
                        -1, 0, false));
        // Alvo de caça sem linha de visão: ignorado.
        assertEquals(Decision.NONE,
                decide(-1, 0, false, false,
                        -1, 0, false, false,
                        10.0, 0, false));
        // Mob a 5 blocos atrás de parede não interrompe o arco...
        assertEquals(Decision.SHOOT_CREEPER,
                decide(12.0, 0, true, false,
                        5.0, 0, false, false,
                        -1, 0, false));
        // ...mas colado e batendo, defende mesmo sem LOS perfeita.
        assertEquals(Decision.DEFEND_MELEE,
                decide(12.0, 0, true, false,
                        2.5, 0, false, true,
                        -1, 0, false));
    }

    @Test
    void creeperNaFaixaSozinhoAtira() {
        assertEquals(Decision.SHOOT_CREEPER,
                decide(12.0, 0, true, false,
                        -1, 0, false, false,
                        -1, 0, false));
        // Mob longe não rouba o foco do creeper.
        assertEquals(Decision.SHOOT_CREEPER,
                decide(12.0, 0, true, false,
                        9.0, 0, true, false,
                        -1, 0, false));
    }

    @Test
    void semCreeperCacaAlvoElegivel() {
        assertEquals(Decision.HUNT,
                decide(-1, 0, false, false,
                        -1, 0, false, false,
                        15.0, 0.5, true));
        assertEquals(Decision.NONE,
                decide(-1, 0, false, false,
                        -1, 0, false, false,
                        -1, 0, false));
    }
}
