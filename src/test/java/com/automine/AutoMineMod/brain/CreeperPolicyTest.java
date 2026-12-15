package com.automine.AutoMineMod.brain;

import java.util.List;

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

    // --- Múltiplos creepers (relato de 2026-12-15: fuga perpétua) ---

    private static CreeperPolicy.Threat threat(int id, double dist,
                                               double dirX, double dirZ) {
        return new CreeperPolicy.Threat(id, dist, 0, true, false,
                dirX, dirZ);
    }

    private static CreeperPolicy.Result multi(
            List<CreeperPolicy.Threat> threats, int locked,
            boolean bow, int arrows, float health,
            boolean shooting, boolean blocked) {
        return CreeperPolicy.decideMulti(threats, locked, bow, arrows,
                health, shooting, blocked);
    }

    @Test
    void doisCreepersNaFaixaAtiraNoMaisProximoNaoFoge() {
        var r = multi(List.of(threat(1, 11, 1, 0), threat(2, 13, 0, 1)),
                -1, true, 16, 20f, false, false);
        assertEquals(CreeperPolicy.Action.SHOOT, r.action());
        assertEquals(1, r.targetId());
    }

    @Test
    void doisCreepersFechandoRecuaAtirandoNaoFugaPerpetua() {
        // Os dois perseguindo e fechando: kiting, não FLEE.
        var r = multi(List.of(threat(1, 6, 1, 0), threat(2, 8, 0.7, 0.7)),
                -1, true, 16, 20f, true, false);
        assertEquals(CreeperPolicy.Action.KITE, r.action());
        assertEquals(1, r.targetId());
        // Voltou pra faixa recuando: atira de novo.
        var r2 = multi(List.of(threat(1, 10, 1, 0), threat(2, 12, 0.7, 0.7)),
                1, true, 16, 20f, true, false);
        assertEquals(CreeperPolicy.Action.SHOOT, r2.action());
    }

    @Test
    void umIminenteEntreDoisFoge() {
        var r = multi(List.of(threat(1, 11, 1, 0),
                        new CreeperPolicy.Threat(2, 3.0, 0, true, false, 0, 1)),
                1, true, 16, 20f, true, false);
        assertEquals(CreeperPolicy.Action.FLEE, r.action());
        assertEquals(2, r.targetId());
        // Inchando mesmo longe também é fuga.
        var r2 = multi(List.of(threat(1, 11, 1, 0),
                        new CreeperPolicy.Threat(2, 9, 0, true, true, 0, 1)),
                1, true, 16, 20f, true, false);
        assertEquals(CreeperPolicy.Action.FLEE, r2.action());
    }

    @Test
    void semFlechasComDoisFoge() {
        var r = multi(List.of(threat(1, 11, 1, 0), threat(2, 13, 0, 1)),
                -1, true, 0, 20f, false, false);
        assertEquals(CreeperPolicy.Action.FLEE, r.action());
    }

    @Test
    void alvoTravadoNaoAlternaEntreOsDois() {
        // Alvo travado a 12, outro a 10,5: diferença pequena, mantém.
        var r = multi(List.of(threat(1, 12, 1, 0), threat(2, 10.5, 0, 1)),
                1, true, 16, 20f, true, false);
        assertEquals(1, r.targetId());
        // Outro claramente mais perto (mais de 3 blocos): troca.
        var r2 = multi(List.of(threat(1, 13, 1, 0), threat(2, 9, 0, 1)),
                1, true, 16, 20f, true, false);
        assertEquals(2, r2.targetId());
        // Alvo travado morreu/saiu: pega o mais próximo.
        var r3 = multi(List.of(threat(2, 10.5, 0, 1), threat(3, 12, 1, 0)),
                1, true, 16, 20f, true, false);
        assertEquals(2, r3.targetId());
    }

    @Test
    void creepersOpostosReposicionaLateral() {
        var r = multi(List.of(threat(1, 8, 1, 0), threat(2, 9, -1, 0)),
                -1, true, 16, 20f, false, false);
        assertEquals(CreeperPolicy.Action.REPOSITION, r.action());
        // Cercado, sem rota: fuga de verdade.
        var r2 = multi(List.of(threat(1, 6, 1, 0), threat(2, 8, 0.7, 0.7)),
                -1, true, 16, 20f, true, true);
        assertEquals(CreeperPolicy.Action.FLEE, r2.action());
    }

    @Test
    void multiRespeitaNivelEParede() {
        // Um atrás de parede e outro fora de nível: nenhum é alvo.
        var r = multi(List.of(
                        new CreeperPolicy.Threat(1, 8, 0, false, false, 1, 0),
                        new CreeperPolicy.Threat(2, 9, 2, true, false, 0, 1)),
                -1, true, 16, 20f, false, false);
        assertEquals(CreeperPolicy.Action.NONE, r.action());
        // Vida baixa com dois: foge, não faz kiting.
        var r2 = multi(List.of(threat(1, 11, 1, 0), threat(2, 13, 0, 1)),
                -1, true, 16, 12f, false, false);
        assertEquals(CreeperPolicy.Action.FLEE, r2.action());
    }
}
