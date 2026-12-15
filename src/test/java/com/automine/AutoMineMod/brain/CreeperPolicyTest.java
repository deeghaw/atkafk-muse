package com.automine.AutoMineMod.brain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CreeperPolicyTest {

    private static CreeperPolicy.Action decide(double dist, boolean bow,
                                               int arrows, float health,
                                               boolean clear,
                                               boolean shooting) {
        return CreeperPolicy.decide(dist, bow, arrows, health, clear,
                shooting);
    }

    @Test
    void semCreeperNada() {
        assertEquals(CreeperPolicy.Action.NONE,
                decide(-1, true, 16, 20f, true, false));
        assertFalse(CreeperPolicy.shouldEngage(-1, true));
    }

    @Test
    void comArcoDetectaLongeESemArcoIgnoraLonge() {
        assertTrue(CreeperPolicy.shouldEngage(15.0, true));
        assertFalse(CreeperPolicy.shouldEngage(15.0, false));
        assertTrue(CreeperPolicy.shouldEngage(9.0, false));
    }

    @Test
    void atiraNaFaixaComLinhaLivre() {
        assertEquals(CreeperPolicy.Action.SHOOT,
                decide(10.0, true, 16, 20f, true, false));
        assertEquals(CreeperPolicy.Action.SHOOT,
                decide(12.0, true, 16, 20f, true, false));
        assertEquals(CreeperPolicy.Action.SHOOT,
                decide(14.0, true, 16, 20f, true, false));
        // Um pouco abaixo da faixa ainda é seguro: atira, não recua.
        assertEquals(CreeperPolicy.Action.SHOOT,
                decide(8.0, true, 16, 20f, true, false));
    }

    @Test
    void longeComArcoAproximaEmVezDeFugir() {
        // Caso relatado em 2026-12-15: creeper a 15–20 blocos, fora
        // do range de perseguição dele; a safezone antiga mandava
        // fugir e ele nunca entrava no range de atirar.
        assertEquals(CreeperPolicy.Action.APPROACH,
                decide(15.0, true, 16, 20f, true, false));
        assertEquals(CreeperPolicy.Action.APPROACH,
                decide(18.0, true, 16, 20f, true, false));
        assertEquals(CreeperPolicy.Action.APPROACH,
                decide(20.0, true, 16, 20f, true, false));
    }

    @Test
    void semLinhaDeTiroIgnoraAtrasDeParede() {
        // Pedido de 2026-12-15: atrás de parede não é alvo — nem
        // na faixa, nem longe. Não contorna obstáculo atrás dele.
        assertEquals(CreeperPolicy.Action.NONE,
                decide(12.0, true, 16, 20f, false, false));
        assertEquals(CreeperPolicy.Action.NONE,
                decide(20.0, true, 16, 20f, false, false));
    }

    @Test
    void pertoDemaisRecuaCurtoAteAFaixa() {
        assertEquals(CreeperPolicy.Action.BACK_UP,
                decide(6.0, true, 16, 20f, true, false));
        assertEquals(CreeperPolicy.Action.BACK_UP,
                decide(4.0, true, 16, 20f, true, false));
        // Já atirando e ele fechou: recuo curto, não fuga longa.
        assertEquals(CreeperPolicy.Action.BACK_UP,
                decide(6.5, true, 16, 20f, true, true));
    }

    @Test
    void histereseMantemPosturaSemAlternar() {
        // Já atirando: continua abaixo e acima da faixa de entrada,
        // inclusive durante o cooldown entre flechas.
        assertEquals(CreeperPolicy.Action.SHOOT,
                decide(7.5, true, 16, 20f, true, true));
        assertEquals(CreeperPolicy.Action.SHOOT,
                decide(15.0, true, 16, 20f, true, true));
        // Saiu do alcance confortável atirando: caça atrás.
        assertEquals(CreeperPolicy.Action.APPROACH,
                decide(17.0, true, 16, 20f, true, true));
    }

    @Test
    void vidaBaixaNaoCacaEFoge() {
        // Machucado não aproxima de creeper longe...
        assertEquals(CreeperPolicy.Action.FLEE,
                decide(18.0, true, 16, 12f, true, false));
        // ...mas ainda se defende atirando se já estiver na faixa.
        assertEquals(CreeperPolicy.Action.SHOOT,
                decide(12.0, true, 16, 12f, true, false));
        // Vida baixa de verdade: foge em qualquer distância.
        assertEquals(CreeperPolicy.Action.FLEE,
                decide(12.0, true, 16, 8f, true, false));
        assertEquals(CreeperPolicy.Action.FLEE,
                decide(18.0, true, 16, 8f, true, false));
        assertEquals(CreeperPolicy.Action.FLEE,
                decide(6.0, true, 16, 8f, true, true));
    }

    @Test
    void semArcoOuSemFlechasFogeOuCutucaColado() {
        assertEquals(CreeperPolicy.Action.FLEE,
                decide(8.0, false, 0, 20f, true, false));
        assertEquals(CreeperPolicy.Action.FLEE,
                decide(16.0, true, 0, 20f, true, false));
        assertEquals(CreeperPolicy.Action.POKE,
                decide(2.5, false, 0, 20f, true, false));
        assertEquals(CreeperPolicy.Action.POKE,
                decide(2.5, true, 0, 20f, true, false));
    }
}
