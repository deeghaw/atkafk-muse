package com.automine.AutoMineMod.brain;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * Exploração com destino e memória (pura, sem Minecraft, testável).
 *
 * <p>Correção de 2026-12-15: antes a exploração era só uma direção
 * aleatória girada a cada 8s — ou a cada tick, se o passo estivesse
 * bloqueado — sem destino nem memória. Contra parede, água ou
 * desnível, o rumo recalculava sem parar e a câmera perseguia o
 * giro: o personagem ficava girando no mesmo lugar, e mesmo andando
 * ele andava em círculo revisitando o mesmo terreno.
 *
 * <p>Agora: escolhe um <b>waypoint distante</b> (40–80 blocos) e
 * anda até lá. Uma grade de células de 16x16 blocos registra onde
 * já passou na sessão; candidatos em células pouco visitadas (e com
 * caminho pouco visitado) ganham prioridade. Waypoints respeitam a
 * coleira da base; longe da base, o rumo volta para dentro. Chegou,
 * travou ou expirou o tempo: waypoint novo, evitando a direção que
 * acabou de falhar.
 */
public final class ExplorePolicy {

    public static final double CELL_SIZE = 16.0;
    public static final double WAYPOINT_MIN_DIST = 40.0;
    public static final double WAYPOINT_MAX_DIST = 80.0;
    public static final double LEASH_DIST = SurvivalPolicy.EXPLORE_LEASH_DIST;
    /** Margem para o waypoint não nascer colado no limite da coleira. */
    public static final double LEASH_MARGIN = 8.0;
    public static final double ARRIVE_DIST = 6.0;
    /** ~60s para percorrer até 80 blocos em terreno ruim. */
    public static final int WAYPOINT_TIMEOUT_TICKS = 20 * 60;
    /** Sem progresso por ~4s andando = travado, troca de rumo. */
    public static final int STUCK_WINDOW_TICKS = 80;
    public static final double STUCK_MIN_PROGRESS = 3.0;

    private static final double[] CANDIDATE_DISTS = {40.0, 56.0, 72.0};
    private static final int CANDIDATE_DIRECTIONS = 24;

    public record Waypoint(double x, double z) {
    }

    public record Dir(double dx, double dz) {
    }

    private final Map<Long, Integer> visitedCells = new HashMap<>();
    private final Random random;
    private Waypoint waypoint = null;
    private int ticksLeft = 0;

    public ExplorePolicy() {
        this(new Random());
    }

    public ExplorePolicy(Random random) {
        this.random = random;
    }

    private static long cellKey(double x, double z) {
        long cx = (long) Math.floor(x / CELL_SIZE);
        long cz = (long) Math.floor(z / CELL_SIZE);
        return (cx << 32) ^ (cz & 0xffffffffL);
    }

    /** Registra a célula atual como visitada (chamar ao andar). */
    public void markVisited(double x, double z) {
        visitedCells.merge(cellKey(x, z), 1, Integer::sum);
    }

    public int visitsAt(double x, double z) {
        return visitedCells.getOrDefault(cellKey(x, z), 0);
    }

    /** Quantas células distintas já foram visitadas (telemetria). */
    public int visitedCellCount() {
        return visitedCells.size();
    }

    public Waypoint waypoint() {
        return waypoint;
    }

    public boolean hasWaypoint() {
        return waypoint != null;
    }

    /** Distância horizontal até o waypoint atual, ou -1 se nenhum. */
    public double distanceToWaypoint(double x, double z) {
        if (waypoint == null) return -1;
        return Math.hypot(waypoint.x() - x, waypoint.z() - z);
    }

    /**
     * Precisa de waypoint novo? Sem waypoint, chegou, expirou o
     * tempo ou o cliente detectou travamento sem progresso.
     */
    public boolean needsNewWaypoint(double x, double z, boolean stuck) {
        if (waypoint == null || stuck || ticksLeft <= 0) return true;
        return distanceToWaypoint(x, z) <= ARRIVE_DIST;
    }

    /** Avança um tick: gasta o prazo e registra a célula atual. */
    public void tick(double x, double z) {
        if (ticksLeft > 0) ticksLeft--;
        markVisited(x, z);
    }

    /** Esquece o waypoint atual (ex.: ao desligar o autoplay). */
    public void clearWaypoint() {
        waypoint = null;
        ticksLeft = 0;
    }

    /** Direção normalizada do jogador para o waypoint, ou null. */
    public Dir directionToWaypoint(double x, double z) {
        if (waypoint == null) return null;
        double dx = waypoint.x() - x;
        double dz = waypoint.z() - z;
        double len = Math.hypot(dx, dz);
        if (len < 1.0E-4) return null;
        return new Dir(dx / len, dz / len);
    }

    /**
     * Escolhe um waypoint distante em célula pouco visitada, dentro
     * da coleira da base. {@code avoidDir} (pode ser null) é a
     * direção que acabou de travar: candidatos apontando para lá
     * perdem prioridade. Longe da base, candidatos para fora da
     * coleira são descartados e os de volta para dentro ganham bônus.
     */
    public Waypoint chooseWaypoint(double px, double pz,
                                   double baseX, double baseZ,
                                   boolean hasBase,
                                   Dir avoidDir) {
        double distToBase = hasBase
                ? Math.hypot(px - baseX, pz - baseZ) : 0.0;
        // Já fora da coleira: waypoint é voltar em direção à base.
        if (hasBase && distToBase > LEASH_DIST) {
            double dx = baseX - px;
            double dz = baseZ - pz;
            double len = Math.hypot(dx, dz);
            double step = Math.min(WAYPOINT_MAX_DIST,
                    distToBase - LEASH_DIST / 2.0);
            waypoint = new Waypoint(px + dx / len * step,
                    pz + dz / len * step);
            ticksLeft = WAYPOINT_TIMEOUT_TICKS;
            return waypoint;
        }

        Waypoint best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        double startAngle = random.nextDouble() * Math.PI * 2.0;
        for (int i = 0; i < CANDIDATE_DIRECTIONS; i++) {
            double angle = startAngle
                    + i * (Math.PI * 2.0 / CANDIDATE_DIRECTIONS);
            double dx = Math.cos(angle);
            double dz = Math.sin(angle);
            for (double dist : CANDIDATE_DISTS) {
                double wx = px + dx * dist;
                double wz = pz + dz * dist;
                if (hasBase && Math.hypot(wx - baseX, wz - baseZ)
                        > LEASH_DIST - LEASH_MARGIN) {
                    continue;
                }
                double score = -visitsAt(wx, wz) * 10.0;
                // Caminho pouco visitado também conta: amostrar as
                // células entre o jogador e o waypoint.
                for (double t = 0.25; t < 1.0; t += 0.25) {
                    score -= visitsAt(px + dx * dist * t,
                            pz + dz * dist * t) * 2.0;
                }
                // Perto da borda da coleira, voltar para dentro vale
                // mais que insistir para fora.
                if (hasBase && distToBase > LEASH_DIST * 0.6) {
                    double inward = -(dx * (px - baseX)
                            + dz * (pz - baseZ)) / distToBase;
                    score += inward * 15.0;
                }
                if (avoidDir != null) {
                    double dot = dx * avoidDir.dx() + dz * avoidDir.dz();
                    if (dot > 0.7) score -= 40.0;
                }
                // Distância maior explora mais; jitter quebra empates
                // sem transformar a escolha em giro aleatório.
                score += dist * 0.05 + random.nextDouble() * 3.0;
                if (score > bestScore) {
                    bestScore = score;
                    best = new Waypoint(wx, wz);
                }
            }
        }
        if (best == null) {
            // Coleira apertada demais para qualquer candidato:
            // waypoint curto em direção à base (ou à frente).
            if (hasBase && distToBase > 1.0) {
                double dx = (baseX - px) / distToBase;
                double dz = (baseZ - pz) / distToBase;
                best = new Waypoint(px + dx * WAYPOINT_MIN_DIST,
                        pz + dz * WAYPOINT_MIN_DIST);
            } else {
                best = new Waypoint(px + WAYPOINT_MIN_DIST, pz);
            }
        }
        waypoint = best;
        ticksLeft = WAYPOINT_TIMEOUT_TICKS;
        return waypoint;
    }
}
