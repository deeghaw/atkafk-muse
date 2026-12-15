package com.automine.AutoMineMod.brain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SurvivalPolicyTest {

    private static SurvivalPolicy.Input.Builder base() {
        return new SurvivalPolicy.Input.Builder();
    }

    @Test
    void creeperColadoEhFugaMesmoComMissaoDeCacar() {
        var in = base().creeperDist(3.0).nearestThreatDist(3.0)
                .mission(MissionGoal.HUNT).hasTarget(true).build();
        assertEquals(BrainState.ESCAPE, SurvivalPolicy.decide(in));
    }

    @Test
    void vidaCriticaComAmeacaPertoEhFuga() {
        var in = base().health(5).nearestThreatDist(10).threatCount(1).build();
        assertEquals(BrainState.ESCAPE, SurvivalPolicy.decide(in));
    }

    @Test
    void machucadoSemAmeacaRecuperaComendo() {
        var in = base().health(8).food(12).foodItems(2).build();
        assertEquals(BrainState.RECOVER, SurvivalPolicy.decide(in));
    }

    @Test
    void machucadoSemComidaVoltaPraBase() {
        var in = base().health(8).food(12).foodItems(0)
                .distanceToBase(40).build();
        assertEquals(BrainState.RETURN_BASE, SurvivalPolicy.decide(in));
    }

    @Test
    void fomeBaixaSemAmeacaEhComer() {
        var in = base().food(10).foodItems(1).build();
        assertEquals(BrainState.EAT, SurvivalPolicy.decide(in));
    }

    @Test
    void ameacaPertoEhCombateMesmoEmMissaoIdle() {
        var in = base().nearestThreatDist(5).threatCount(1)
                .mission(MissionGoal.IDLE).build();
        assertEquals(BrainState.COMBAT, SurvivalPolicy.decide(in));
    }

    @Test
    void missaoIdleSemAmeacaFicaParado() {
        var in = base().mission(MissionGoal.IDLE).hasTarget(true).build();
        assertEquals(BrainState.IDLE, SurvivalPolicy.decide(in));
    }

    @Test
    void missaoVoltarChegandoNaBaseViraIdle() {
        var in = base().mission(MissionGoal.RETURN_BASE)
                .distanceToBase(2).build();
        assertEquals(BrainState.IDLE, SurvivalPolicy.decide(in));
    }

    @Test
    void saudavelComAlvoCaca() {
        var in = base().hasTarget(true).build();
        assertEquals(BrainState.HUNT, SurvivalPolicy.decide(in));
        assertEquals(SurvivalPolicy.HUNT_RADIUS_HEALTHY,
                SurvivalPolicy.huntRadius(in));
    }

    @Test
    void semComidaEFomeBaixaNaoExploraLonge() {
        var in = base().food(9).foodItems(0).distanceToBase(50).build();
        assertEquals(BrainState.RETURN_BASE, SurvivalPolicy.decide(in));
    }

    @Test
    void exploracaoTemColeiraDaBase() {
        var in = base().distanceToBase(200).build();
        assertEquals(BrainState.RETURN_BASE, SurvivalPolicy.decide(in));
    }

    @Test
    void raioDeCacaEncolheComRecursoBaixo() {
        var in = base().health(12).build();
        assertEquals(SurvivalPolicy.HUNT_RADIUS_CAREFUL,
                SurvivalPolicy.huntRadius(in));
        var critico = base().health(9).build();
        assertEquals(SurvivalPolicy.HUNT_RADIUS_DEFENSE_ONLY,
                SurvivalPolicy.huntRadius(critico));
    }

    @Test
    void comidaPodreSoEmEmergencia() {
        double normal = SurvivalPolicy.foodScore(4, 0.8f, true, false, false);
        double emergencia = SurvivalPolicy.foodScore(4, 0.8f, true, false, true);
        double pao = SurvivalPolicy.foodScore(5, 6.0f, false, false, false);
        assertTrue(pao > normal);
        assertTrue(emergencia > normal);
    }

    @Test
    void naoComeDeBarrigaCheia() {
        var in = base().food(20).foodItems(3).build();
        assertFalse(SurvivalPolicy.shouldEat(in));
    }

    @Test
    void parseDeMissaoEhTolerante() {
        assertEquals(MissionGoal.HUNT, MissionGoal.parse(" hunt "));
        assertEquals(null, MissionGoal.parse("dancar"));
        assertEquals(null, MissionGoal.parse(null));
    }
}
