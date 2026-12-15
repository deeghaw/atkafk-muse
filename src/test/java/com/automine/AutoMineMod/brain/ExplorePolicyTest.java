package com.automine.AutoMineMod.brain;

import java.util.Random;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExplorePolicyTest {

    private static ExplorePolicy policy(long seed) {
        return new ExplorePolicy(new Random(seed));
    }

    @Test
    void semAlvosWaypointDistanteEDirecaoDeMovimento() {
        ExplorePolicy p = policy(42);
        assertTrue(p.needsNewWaypoint(0, 0, false));
        ExplorePolicy.Waypoint wp =
                p.chooseWaypoint(0, 0, 0, 0, true, null);
        double dist = Math.hypot(wp.x(), wp.z());
        assertTrue(dist >= ExplorePolicy.WAYPOINT_MIN_DIST - 0.01,
                "waypoint perto demais: " + dist);
        assertTrue(dist <= ExplorePolicy.WAYPOINT_MAX_DIST + 0.01,
                "waypoint longe demais: " + dist);
        ExplorePolicy.Dir dir = p.directionToWaypoint(0, 0);
        assertNotNull(dir);
        assertEquals(1.0, Math.hypot(dir.dx(), dir.dz()), 1.0E-6);
        // Longe do waypoint e sem travar: mantém o destino, sem giro.
        assertFalse(p.needsNewWaypoint(0, 0, false));
    }

    @Test
    void celulaVisitadaPerdePrioridade() {
        // Marca pesado todo o anel de candidatos menos um setor:
        // o waypoint tem que sair no setor livre (leste, +x).
        ExplorePolicy p = policy(7);
        for (double angle = 0; angle < Math.PI * 2; angle += 0.05) {
            double dx = Math.cos(angle);
            double dz = Math.sin(angle);
            if (dx > 0.85) continue; // setor livre
            for (double d = 32; d <= 80; d += 8) {
                for (int i = 0; i < 20; i++) {
                    p.markVisited(dx * d, dz * d);
                }
            }
        }
        ExplorePolicy.Waypoint wp =
                p.chooseWaypoint(0, 0, 0, 0, false, null);
        assertTrue(wp.x() > 30,
                "devia explorar o setor não visitado, foi para " + wp);
    }

    @Test
    void waypointRespeitaColeiraDaBase() {
        // Jogador a 80 da base: nenhum waypoint pode passar da
        // coleira de 96 (com margem).
        for (long seed = 0; seed < 20; seed++) {
            ExplorePolicy p = policy(seed);
            ExplorePolicy.Waypoint wp =
                    p.chooseWaypoint(80, 0, 0, 0, true, null);
            double distBase = Math.hypot(wp.x(), wp.z());
            assertTrue(distBase
                            <= ExplorePolicy.LEASH_DIST
                                    - ExplorePolicy.LEASH_MARGIN + 0.01,
                    "waypoint fora da coleira: " + distBase);
        }
    }

    @Test
    void foraDaColeiraWaypointVoltaParaBase() {
        ExplorePolicy p = policy(1);
        ExplorePolicy.Waypoint wp =
                p.chooseWaypoint(150, 0, 0, 0, true, null);
        assertTrue(wp.x() < 150, "devia voltar em direção à base");
        assertTrue(Math.hypot(wp.x(), wp.z())
                < ExplorePolicy.LEASH_DIST);
    }

    @Test
    void stuckTrocaDeRumoEvitandoDirecaoQueTravou() {
        ExplorePolicy p = policy(3);
        ExplorePolicy.Waypoint first =
                p.chooseWaypoint(0, 0, 0, 0, false, null);
        ExplorePolicy.Dir failed = p.directionToWaypoint(0, 0);
        assertNotNull(failed);
        // Travou: precisa de waypoint novo...
        assertTrue(p.needsNewWaypoint(0, 0, true));
        ExplorePolicy.Waypoint second =
                p.chooseWaypoint(0, 0, 0, 0, false, failed);
        ExplorePolicy.Dir dir = p.directionToWaypoint(0, 0);
        assertNotNull(dir);
        double dot = dir.dx() * failed.dx() + dir.dz() * failed.dz();
        assertTrue(dot <= 0.7,
                "novo rumo repetiu a direção travada, dot=" + dot
                        + " first=" + first + " second=" + second);
    }

    @Test
    void chegadaETimeoutPedemWaypointNovo() {
        ExplorePolicy p = policy(9);
        ExplorePolicy.Waypoint wp =
                p.chooseWaypoint(0, 0, 0, 0, false, null);
        // Chegou perto do waypoint.
        assertTrue(p.needsNewWaypoint(wp.x(), wp.z(), false));
        // Timeout: anda em círculo longe do waypoint até expirar.
        ExplorePolicy p2 = policy(9);
        p2.chooseWaypoint(0, 0, 0, 0, false, null);
        for (int i = 0; i < ExplorePolicy.WAYPOINT_TIMEOUT_TICKS; i++) {
            p2.tick(0, 0);
        }
        assertTrue(p2.needsNewWaypoint(0, 0, false));
    }

    @Test
    void memoriaDeCelulasRegistraPassagem() {
        ExplorePolicy p = policy(5);
        assertEquals(0, p.visitsAt(8, 8));
        p.tick(8, 8);
        p.tick(9, 8); // mesma célula 16x16
        assertEquals(2, p.visitsAt(8, 8));
        assertEquals(0, p.visitsAt(100, 100));
    }

    @Test
    void telemetriaContaCelulasDistintasVisitadas() {
        // visitedCells do JSON de estado: células distintas, não
        // passagens — revisitar a mesma célula não infla o número.
        ExplorePolicy p = policy(5);
        assertEquals(0, p.visitedCellCount());
        p.tick(8, 8);
        p.tick(9, 8); // mesma célula
        assertEquals(1, p.visitedCellCount());
        p.tick(100, 100); // célula nova
        p.markVisited(-40, 8); // outra, via marcação direta
        assertEquals(3, p.visitedCellCount());
    }
}
