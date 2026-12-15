package com.automine.AutoMineMod.client;

import com.automine.AutoMineMod.AutoMineMod;
import com.automine.AutoMineMod.brain.BrainState;
import com.automine.AutoMineMod.brain.MissionGoal;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ponte com um "estrategista" externo (humano, script ou IA).
 *
 * <p>A cada ~20 ticks o cliente publica um retrato do estado em
 * {@code config/automine-state.json} e relê a missão opcional de
 * {@code config/automine-mission.json}:
 *
 * <pre>{@code
 * { "goal": "HUNT" }
 * { "goal": "RETURN_BASE", "baseX": 120.5, "baseZ": -340.0 }
 * { "goal": "EXPLORE" }
 * { "goal": "IDLE" }
 * }</pre>
 *
 * <p>Sem arquivo de missão (ou com JSON inválido), o mod roda no
 * automático. A escrita/leitura roda numa thread própria para não
 * travar o tick do jogo; o parsing é simples e tolerante a erro,
 * sem dependência nova.
 */
public final class StrategistBridge {

    public record Mission(MissionGoal goal, Double baseX, Double baseZ) {
        public boolean hasBase() {
            return baseX != null && baseZ != null;
        }
    }

    /**
     * Retrato publicado. Os campos de telemetria (v2.0.6) são só
     * leitura do estado interno, para diagnosticar relatos de teste
     * ("fica em modo fuga com 2 creepers", "gira no mesmo local")
     * sem adivinhar pelo código: quantos creepers foram detectados,
     * a distância do mais perto e do alvo travado, a ação
     * anti-creeper vigente, o waypoint de exploração ativo
     * (distância e dx/dz; null/-1 sem waypoint), o tamanho da
     * memória de células visitadas e os contadores de travamento.
     * Painel antigo ignora os campos novos.
     */
    public record Snapshot(
            double x, double y, double z,
            float health, float maxHealth,
            int food, float saturation,
            int arrows, int foodItems,
            int threatCount, double nearestThreatDist,
            BrainState state, MissionGoal mission,
            double distanceToBase,
            int creeperCount, double nearestCreeperDist,
            double lockedTargetDist, int lockedTargetId,
            String creeperAction,
            double exploreWaypointDist,
            Double exploreWaypointDx, Double exploreWaypointDz,
            int visitedCells,
            int stuckTicks, int stuckEvents,
            int exploreNoProgressTicks) {
    }

    private static final Pattern GOAL_PATTERN =
            Pattern.compile("\"goal\"\\s*:\\s*\"([A-Za-z_]+)\"");
    private static final Pattern BASE_X_PATTERN =
            Pattern.compile("\"baseX\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)");
    private static final Pattern BASE_Z_PATTERN =
            Pattern.compile("\"baseZ\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)");

    private final Path stateFile;
    private final Path missionFile;
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "automine-strategist-bridge");
        t.setDaemon(true);
        return t;
    });

    private volatile Mission mission = null;
    private volatile long missionFileStamp = Long.MIN_VALUE;

    public StrategistBridge() {
        Path config = FabricLoader.getInstance().getConfigDir();
        this.stateFile = config.resolve("automine-state.json");
        this.missionFile = config.resolve("automine-mission.json");
    }

    public Mission mission() {
        return mission;
    }

    /** Publica o estado e relê a missão, fora da thread do jogo. */
    public void publish(Snapshot snapshot) {
        String json = toJson(snapshot);
        io.execute(() -> {
            try {
                Files.createDirectories(stateFile.getParent());
                Files.writeString(stateFile, json, StandardCharsets.UTF_8);
            } catch (IOException e) {
                AutoMineMod.LOGGER.debug("Falha ao escrever estado: {}", e.getMessage());
            }
            reloadMissionIfChanged();
        });
    }

    private void reloadMissionIfChanged() {
        try {
            if (!Files.exists(missionFile)) {
                mission = null;
                missionFileStamp = Long.MIN_VALUE;
                return;
            }
            long stamp = Files.getLastModifiedTime(missionFile).toMillis()
                    ^ Files.size(missionFile);
            if (stamp == missionFileStamp) return;
            missionFileStamp = stamp;
            String text = Files.readString(missionFile, StandardCharsets.UTF_8);
            mission = parseMission(text);
            AutoMineMod.LOGGER.info("Missão do estrategista: {}",
                    mission == null ? "(nenhuma)" : mission.goal());
        } catch (IOException e) {
            AutoMineMod.LOGGER.debug("Falha ao ler missão: {}", e.getMessage());
            mission = null;
        }
    }

    static Mission parseMission(String text) {
        if (text == null) return null;
        Matcher goalMatcher = GOAL_PATTERN.matcher(text);
        if (!goalMatcher.find()) return null;
        MissionGoal goal = MissionGoal.parse(goalMatcher.group(1));
        if (goal == null) return null;
        return new Mission(goal,
                parseDouble(BASE_X_PATTERN, text),
                parseDouble(BASE_Z_PATTERN, text));
    }

    private static Double parseDouble(Pattern pattern, String text) {
        Matcher m = pattern.matcher(text);
        if (!m.find()) return null;
        try {
            return Double.parseDouble(m.group(1));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String toJson(Snapshot s) {
        return "{\n"
                + "  \"x\": " + round(s.x()) + ",\n"
                + "  \"y\": " + round(s.y()) + ",\n"
                + "  \"z\": " + round(s.z()) + ",\n"
                + "  \"health\": " + round(s.health()) + ",\n"
                + "  \"maxHealth\": " + round(s.maxHealth()) + ",\n"
                + "  \"food\": " + s.food() + ",\n"
                + "  \"saturation\": " + round(s.saturation()) + ",\n"
                + "  \"arrows\": " + s.arrows() + ",\n"
                + "  \"foodItems\": " + s.foodItems() + ",\n"
                + "  \"threatCount\": " + s.threatCount() + ",\n"
                + "  \"nearestThreatDist\": " + round(s.nearestThreatDist()) + ",\n"
                + "  \"state\": \"" + s.state().name() + "\",\n"
                + "  \"mission\": " + (s.mission() == null
                        ? "null" : "\"" + s.mission().name() + "\"") + ",\n"
                + "  \"distanceToBase\": " + round(s.distanceToBase()) + ",\n"
                + "  \"creeperCount\": " + s.creeperCount() + ",\n"
                + "  \"nearestCreeperDist\": "
                + round(s.nearestCreeperDist()) + ",\n"
                + "  \"lockedTargetDist\": "
                + round(s.lockedTargetDist()) + ",\n"
                + "  \"lockedTargetId\": " + s.lockedTargetId() + ",\n"
                + "  \"creeperAction\": \"" + s.creeperAction() + "\",\n"
                + "  \"exploreWaypointDist\": "
                + round(s.exploreWaypointDist()) + ",\n"
                + "  \"exploreWaypointDx\": "
                + roundNullable(s.exploreWaypointDx()) + ",\n"
                + "  \"exploreWaypointDz\": "
                + roundNullable(s.exploreWaypointDz()) + ",\n"
                + "  \"visitedCells\": " + s.visitedCells() + ",\n"
                + "  \"stuckTicks\": " + s.stuckTicks() + ",\n"
                + "  \"stuckEvents\": " + s.stuckEvents() + ",\n"
                + "  \"exploreNoProgressTicks\": "
                + s.exploreNoProgressTicks() + "\n"
                + "}\n";
    }

    private static String round(double v) {
        if (v < 0 && v == -1.0) return "-1";
        return String.valueOf(Math.round(v * 10.0) / 10.0);
    }

    private static String roundNullable(Double v) {
        return v == null ? "null" : round(v);
    }
}
