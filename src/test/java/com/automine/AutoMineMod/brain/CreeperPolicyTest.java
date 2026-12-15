package com.automine.AutoMineMod.brain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CreeperPolicyTest {

    @Test
    void semCreeperNada() {
        assertEquals(CreeperPolicy.Action.NONE,
                CreeperPolicy.decide(-1, true, true, false));
        assertFalse(CreeperPolicy.shouldEngage(-1, true));
    }

    @Test
    void comArcoDetectaLongeESemArcoIgnoraLonge() {
        assertTrue(CreeperPolicy.shouldEngage(15.0, true));
        assertFalse(CreeperPolicy.shouldEngage(15.0, false));
        assertTrue(CreeperPolicy.shouldEngage(9.0, false));
    }

    @Test
    void atiraEmDistanciaSeguraComLinhaLivre() {
        // Regressão do bug: antes só atirava entre 9,5 e 10 blocos.
        assertEquals(CreeperPolicy.Action.SHOOT,
                CreeperPolicy.decide(8.0, true, true, false));
        assertEquals(CreeperPolicy.Action.SHOOT,
                CreeperPolicy.decide(12.0, true, true, false));
        assertEquals(CreeperPolicy.Action.SHOOT,
                CreeperPolicy.decide(18.0, true, true, false));
    }

    @Test
    void fogeQuandoPertoDemaisOuSemLinhaDeTiro() {
        assertEquals(CreeperPolicy.Action.FLEE,
                CreeperPolicy.decide(5.0, true, true, false));
        assertEquals(CreeperPolicy.Action.FLEE,
                CreeperPolicy.decide(12.0, true, false, false));
        assertEquals(CreeperPolicy.Action.FLEE,
                CreeperPolicy.decide(19.5, true, true, false));
    }

    @Test
    void histereseMantemPosturaAteFecharDemais() {
        // Já atirando: continua abaixo da distância de entrada,
        // inclusive durante o cooldown entre flechas.
        assertEquals(CreeperPolicy.Action.SHOOT,
                CreeperPolicy.decide(6.5, true, true, true));
        assertEquals(CreeperPolicy.Action.FLEE,
                CreeperPolicy.decide(5.5, true, true, true));
    }

    @Test
    void semArcoFogeOuCutucaColado() {
        assertEquals(CreeperPolicy.Action.FLEE,
                CreeperPolicy.decide(8.0, false, true, false));
        assertEquals(CreeperPolicy.Action.POKE,
                CreeperPolicy.decide(2.5, false, true, false));
    }
}
