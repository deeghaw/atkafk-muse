package com.automine.AutoMineMod.client;

import com.automine.AutoMineMod.AutoMineMod;
import com.automine.AutoMineMod.brain.BrainState;
import com.automine.AutoMineMod.brain.CombatPriorityPolicy;
import com.automine.AutoMineMod.brain.CreeperPolicy;
import com.automine.AutoMineMod.brain.ExplorePolicy;
import com.automine.AutoMineMod.brain.JunkPolicy;
import com.automine.AutoMineMod.brain.MissionGoal;
import com.automine.AutoMineMod.brain.SurvivalPolicy;
import com.automine.AutoMineMod.navigation.CameraSteering;
import com.automine.AutoMineMod.navigation.StepResult;
import com.automine.AutoMineMod.navigation.Targeting;
import com.automine.AutoMineMod.navigation.TerrainScanner;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.component.DataComponents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.item.Items;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

public class ClientAutoPlayManager {
    private static final double ATTACK_RANGE = 3.2;
    private static final double BOW_MAX_RANGE = CreeperPolicy.SHOOT_MAX_DIST;
    private static final double CREEPER_DANGER_DIST = 5.0;
    private static final double DRAW_ABORT_DIST = 4.5;
    private static final int MIN_CHARGE_TO_RELEASE_EARLY = 14;
    private static final int ATTACK_COOLDOWN = 10;
    private static final int BOW_HOLD_TICKS = 21;
    private static final float AIM_SMOOTHING = 0.34f;
    private static final float HEADING_SMOOTHING = 0.38f;
    private static final float FAST_SMOOTHING = 0.50f;
    private static final float GOAL_TRACK_SMOOTHING = 0.50f;
    private static final float MAX_YAW_SPEED_AIM = 16.0f;
    private static final float MAX_PITCH_SPEED_AIM = 11.0f;
    private static final float MAX_YAW_SPEED_HEADING = 22.0f;
    private static final float MAX_PITCH_SPEED_HEADING = 14.0f;
    private static final float MAX_YAW_SPEED_FAST = 26.0f;
    private static final double SPRINT_DISTANCE_SQR = 7.0 * 7.0;
    private static final double BRAKE_RANGE_SQR = 2.85 * 2.85;
    private static final int BLACKLIST_TICKS = 200;
    private static final int STUCK_EVENTS_BEFORE_BLACKLIST = 2;
    private static final double MIN_CHASE_HORIZONTAL_SQR = 1.2 * 1.2;
    private static final int AVOID_LOCK_TICKS = 20;
    private static final double AVOID_LOCK_MAX_ANGLE_DEG = 50.0;
    private static final int TARGET_STUCK_TICKS = 36;
    private static final double DEFENSE_RADIUS =
            CombatPriorityPolicy.DEFENSE_RADIUS_RECENT_DAMAGE;
    private static final double FOOD_SAFE_RADIUS = 10.0;
    private static final double CREEPER_FLEE_DISTANCE = 8.0;
    private static final double FALL_PREVENTION_DISTANCE = 1.4;
    private static final double POKE_RANGE = 3.0;
    private static final float POKE_CONE_DEG = 65.0f;
    private static final int POKE_AIM_MAX_TICKS = 5;
    private static final int WEAPON_SWAP_GRACE_TICKS = 2;
    private static final int FORCE_ESCAPE_TICKS = 15;
    // Fuga anti-creeper: direção travada por ~1,5s (sem zig-zag).
    private static final int FLEE_LOCK_TICKS = 30;
    private static final double FLEE_LOCK_MAX_ANGLE_DEG = 80.0;
    // Descarte de inúteis: uma pilha a cada 2s, só em segurança.
    // Desligável com -Dautomine.dropJunk=false nos argumentos da JVM.
    private static final boolean DROP_JUNK =
            !"false".equalsIgnoreCase(System.getProperty("automine.dropJunk"));
    private static final int JUNK_DROP_COOLDOWN_TICKS = 40;

    private int cooldown = 0;
    private LivingEntity currentTarget = null;

    private final CameraSteering camera = new CameraSteering();
    private final Map<Integer, Integer> targetBlacklist = new HashMap<>();

    private boolean usingBow = false;
    private int bowTicks = 0;
    private int bowDrawVerify = 0;
    private boolean shootStance = false;
    private CreeperPolicy.Action creeperAction = CreeperPolicy.Action.NONE;
    private boolean urgentEscape = false;
    private int weaponSwapGrace = 0;
    private int forceEscapeTicks = 0;
    private LivingEntity pokeTarget = null;
    private int pokeTicks = 0;
    private float smoothYawGoal;
    private float smoothPitchGoal;
    private boolean smoothGoalsInitialized = false;

    private Vec3 lastSafePos = null;
    private Vec3 lastProgressPos = null;
    private int stuckTicks = 0;
    private int stuckEvents = 0;
    private int recoveryTicks = 0;
    private Vec3 recoveryDir = null;
    private int jumpPulseTicks = 0;
    private Creeper creeperThreat = null;
    // Múltiplos creepers: todos os detectados + alvo travado +
    // ação decidida pela política multi (kiting/reposicionamento).
    private List<Creeper> creeperEntities = List.of();
    private int lockedCreeperId = -1;
    private CreeperPolicy.Action pendingCreeperAction =
            CreeperPolicy.Action.NONE;
    private boolean creeperFleeBlocked = false;
    private Vec3 lockedFleeDir = null;
    private int fleeLockTicksLeft = 0;
    private int fleeLockCreeperId = -1;
    private int clearShotLostTicks = 0;
    private int junkDropCooldown = 0;
    // Prioridade de combate: defesa corpo a corpo interrompe o arco.
    private LivingEntity defenseTarget = null;
    private CombatPriorityPolicy.Decision combatDecision =
            CombatPriorityPolicy.Decision.NONE;
    private float lastHealth = -1.0f;
    private int recentDamageTicks = 0;
    private int huntLosLostTicks = 0;
    private int huntLosTargetId = -1;

    private Vec3 lockedAvoidDir = null;
    private int avoidLockTicksLeft = 0;
    private boolean needJumpAhead = false;
    // Exploração com waypoint distante + memória de células
    // visitadas (ExplorePolicy). Antes era direção aleatória
    // girada sem destino: contra parede/água ele girava no lugar.
    private final ExplorePolicy explorePolicy = new ExplorePolicy();
    private Vec3 exploreAnchorPos = null;
    private int exploreAnchorTick = 0;
    private int lastExploreTick = -100;
    private boolean exploring = false;
    private int targetStuckTicks = 0;
    private double lastTargetDistance = Double.MAX_VALUE;
    private int lastTargetId = -1;
    private boolean eating = false;
    private int previousCombatSlot = -1;
    private boolean controlsActive = false;

    // Cérebro por estados + ponte com o estrategista (versão Muse).
    private final StrategistBridge bridge = new StrategistBridge();
    private BrainState brainState = BrainState.IDLE;
    private SurvivalPolicy.Input lastInput = null;
    private Vec3 basePos = null;
    private LivingEntity nearestThreatEntity = null;
    private boolean retreating = false;
    private int tickCounter = 0;

    public void tick(Minecraft client) {
        currentClient = client;
        LocalPlayer player = client.player;
        if (client.level == null || player == null) return;
        if (!AutoMineMod.autoPlayEnabled) {
            if (controlsActive) {
                releaseAllKeys(client);
                resetNavigationMemory();
                currentTarget = null;
                controlsActive = false;
                brainState = BrainState.IDLE;
                basePos = null;
            }
            return;
        }
        if (!controlsActive) {
            // Base padrão: onde o autoplay foi ligado.
            basePos = player.position();
        }
        controlsActive = true;
        tickCounter++;

        if (!player.isAlive()) {
            releaseAllKeys(client);
            resetNavigationMemory();
            return;
        }

        if (client.gui.screen() != null) {
            releaseAllKeys(client);
            return;
        }

        if (cooldown > 0) cooldown--;
        if (recentDamageTicks > 0) recentDamageTicks--;
        if (lastHealth >= 0 && player.getHealth() < lastHealth - 0.01f) {
            // Tomou dano: amplia o raio de defesa por ~2s.
            recentDamageTicks = 40;
        }
        lastHealth = player.getHealth();
        if (junkDropCooldown > 0) junkDropCooldown--;
        if (weaponSwapGrace > 0) weaponSwapGrace--;
        if (forceEscapeTicks > 0) forceEscapeTicks--;
        if (recoveryTicks > 0) recoveryTicks--;
        else recoveryDir = null;
        updateBlacklist();

        // Detecção anti-creeper: com arco, enxerga até 20 blocos para
        // atirar de longe. (Bug antigo: detectava só até 10 e o tiro
        // só começava aos 9,5 — janela de meio bloco, nunca atirava.)
        boolean bowReadyEarly = hasBowAndArrows(player);
        Creeper previousCreeper = creeperThreat;
        // Todos os creepers detectados, não só o mais próximo:
        // com dois perseguindo, enxergar um por tick alternava o
        // alvo e qualquer um perto ligava fuga perpétua (relato
        // de 2026-12-15). A política multi trava o alvo, faz
        // kiting recuando atirando e reposiciona se estiverem em
        // lados opostos. Só mesmo nível (<=1 bloco) e com linha
        // de visão vira alvo; iminente vale mesmo sem LOS.
        creeperEntities = player.level().getEntitiesOfClass(
                Creeper.class,
                player.getBoundingBox().inflate(
                        CreeperPolicy.DETECT_DIST_WITH_BOW),
                e -> e.isAlive()
                        && player.distanceTo(e)
                                <= CreeperPolicy.DETECT_DIST_WITH_BOW);
        List<CreeperPolicy.Threat> threats = creeperEntities.stream()
                .map(c -> {
                    Vec3 to = c.position().subtract(player.position());
                    double len = Math.hypot(to.x, to.z);
                    return new CreeperPolicy.Threat(c.getId(),
                            player.distanceTo(c),
                            c.getY() - player.getY(),
                            hasClearShot(player, c),
                            isCreeperFusing(c),
                            len > 1.0E-4 ? to.x / len : 1.0,
                            len > 1.0E-4 ? to.z / len : 0.0);
                })
                .toList();
        CreeperPolicy.Result multi = CreeperPolicy.decideMulti(
                threats, lockedCreeperId, bowReadyEarly,
                countArrows(player), player.getHealth(),
                shootStance || usingBow, creeperFleeBlocked);
        pendingCreeperAction = multi.action();
        lockedCreeperId = multi.targetId();
        creeperThreat = creeperEntities.stream()
                .filter(c -> c.getId() == multi.targetId())
                .findFirst().orElse(null);
        if (creeperThreat == null && previousCreeper != null
                && previousCreeper.isAlive()
                && Math.abs(previousCreeper.getY() - player.getY())
                        <= CombatPriorityPolicy.MAX_LEVEL_DIFF
                && clearShotLostTicks
                        < CombatPriorityPolicy.LOS_LOST_GRACE_TICKS) {
            // Perdeu LOS agora há pouco (árvore, cerca): graça de
            // poucos ticks antes de soltar, sem blacklist.
            creeperThreat = previousCreeper;
            lockedCreeperId = previousCreeper.getId();
        }
        double creeperDist = creeperThreat != null ? player.distanceTo(creeperThreat) : Double.MAX_VALUE;
        if (creeperThreat != null
                && !CreeperPolicy.shouldEngage(creeperDist, bowReadyEarly)
                && !isCreeperImminent(player, creeperThreat)) {
            creeperThreat = null;
            creeperDist = Double.MAX_VALUE;
        }
        if (creeperThreat == null) {
            creeperAction = CreeperPolicy.Action.NONE;
            lockedFleeDir = null;
            fleeLockTicksLeft = 0;
            fleeLockCreeperId = -1;
            clearShotLostTicks = 0;
            creeperFleeBlocked = false;
        }
        // urgentEscape é refinado depois da decisão de prioridade:
        // defendendo de outro mob, só explosão iminente interrompe.
        // Fuga urgente só com iminente ou fuga de verdade. Kiting,
        // tiro e reposicionamento NÃO são interrompidos por um
        // segundo creeper perto — era isso que prendia o bot no
        // modo fuga com dois perseguindo.
        urgentEscape = forceEscapeTicks > 0
            || creeperEntities.stream()
                    .anyMatch(c -> isCreeperImminent(player, c))
            || (pendingCreeperAction == CreeperPolicy.Action.FLEE
                    && creeperThreat != null && !creeperFleeBlocked
                    && creeperDist < CREEPER_DANGER_DIST);

        // Cérebro: retrato do jogador -> estado. A missão externa
        // influencia o objetivo, mas não cancela a sobrevivência.
        ThreatScan scan = scanThreats(player);
        nearestThreatEntity = scan.nearest();
        StrategistBridge.Mission mission = bridge.mission();
        SurvivalPolicy.Input inputNoTarget = buildInput(
                player, scan, creeperDist, mission, false);
        double huntRadius = SurvivalPolicy.huntRadius(inputNoTarget);

        // Defesa corpo a corpo: mob não-creeper colado/atacando.
        defenseTarget = findDefenseThreat(player);
        updateHuntLosGrace(player);

        LivingEntity huntCandidate = null;
        if (currentTarget != null && currentTarget != creeperThreat
                && currentTarget != defenseTarget
                && isTargetValid(player, currentTarget)
                && horizontalDist(player, currentTarget) <= huntRadius) {
            huntCandidate = currentTarget;
        } else {
            huntCandidate = findBestTarget(player, huntRadius);
        }

        boolean creeperLos = creeperThreat != null
                && hasClearShot(player, creeperThreat);
        combatDecision = CombatPriorityPolicy.decide(
                new CombatPriorityPolicy.Input(
                        creeperThreat == null ? -1 : creeperDist,
                        creeperThreat == null ? 0
                                : creeperThreat.getY() - player.getY(),
                        creeperLos,
                        creeperThreat != null && isCreeperFusing(creeperThreat),
                        defenseTarget == null ? -1
                                : player.distanceTo(defenseTarget),
                        defenseTarget == null ? 0
                                : defenseTarget.getY() - player.getY(),
                        defenseTarget != null
                                && hasClearShot(player, defenseTarget),
                        recentDamageTicks > 0,
                        huntCandidate == null ? -1
                                : player.distanceTo(huntCandidate),
                        huntCandidate == null ? 0
                                : huntCandidate.getY() - player.getY(),
                        huntCandidate != null
                                && hasClearShot(player, huntCandidate)));
        boolean defending = combatDecision
                == CombatPriorityPolicy.Decision.DEFEND_MELEE
                && defenseTarget != null;
        if (!defending) defenseTarget = null;
        if (defending) {
            // Interrompe o arco na hora: cancela draw e troca pra
            // arma corpo a corpo no combatTick.
            shootStance = false;
            if (usingBow) cancelDraw(client, player);
            urgentEscape = forceEscapeTicks > 0;
        }

        LivingEntity candidate = defending ? defenseTarget
                : creeperThreat != null ? creeperThreat : huntCandidate;

        lastInput = buildInput(player, scan, creeperDist, mission,
                candidate != null && candidate != creeperThreat);
        brainState = SurvivalPolicy.decide(lastInput);
        retreating = brainState == BrainState.ESCAPE && creeperThreat == null;

        if (defending) {
            // Defesa primeiro; o creeper volta a ser alvo quando o
            // mob colado morrer ou sair do raio.
            currentTarget = defenseTarget;
        } else if (creeperThreat != null) {
            // Creeper manda no alvo em qualquer estado do cérebro:
            // ESCAPE/RECOVER/EAT não podem bloquear o tiro de arco.
            currentTarget = creeperThreat;
        } else {
            switch (brainState) {
                case HUNT, COMBAT, ESCAPE -> currentTarget = candidate;
                default -> currentTarget =
                        candidate != null
                                && player.distanceToSqr(candidate)
                                        <= ATTACK_RANGE * ATTACK_RANGE
                                ? candidate : null;
            }
        }
        resetTargetProgressIfNeeded();
        updateLastSafePos(player);

        boolean bowReady = hasBowAndArrows(player);
        if (usingBow && !bowReady) cancelDraw(client, player);
        boolean clearShot = creeperLos;
        if (creeperThreat != null && !clearShot) {
            clearShotLostTicks++;
        } else {
            clearShotLostTicks = 0;
        }
        if (creeperThreat != null && !clearShot
                && clearShotLostTicks
                        > CombatPriorityPolicy.LOS_LOST_GRACE_TICKS
                && !isCreeperImminent(player, creeperThreat)) {
            // Atrás de parede por mais que a graça: solta o alvo,
            // sem blacklist — se reaparecer, volta a ser alvo.
            creeperThreat = null;
            creeperDist = Double.MAX_VALUE;
            clearShotLostTicks = 0;
            if (currentTarget != null
                    && currentTarget instanceof Creeper) {
                currentTarget = defending ? defenseTarget : null;
            }
        }
        creeperAction = creeperThreat == null || defending
                ? CreeperPolicy.Action.NONE
                : pendingCreeperAction;
        // Postura travada pela política (histerese): não cai durante
        // o cooldown entre flechas nem alterna com a fuga. Recuo
        // bloqueado com linha de tiro vira tiro de emergência.
        // Missão pacífica (parado/voltar) não caça creeper longe:
        // só se defende se ele entrar na faixa. Sem missão ou em
        // caça/exploração, aproxima e atira.
        if (creeperAction == CreeperPolicy.Action.APPROACH
                && mission != null
                && (mission.goal() == MissionGoal.IDLE
                    || mission.goal() == MissionGoal.RETURN_BASE)) {
            creeperAction = CreeperPolicy.Action.NONE;
        }
        shootStance = !defending && !urgentEscape && clearShot
                && (creeperAction == CreeperPolicy.Action.SHOOT
                    || creeperAction == CreeperPolicy.Action.KITE
                    || (creeperAction == CreeperPolicy.Action.BACK_UP
                        && creeperFleeBlocked));

        if (isFallingDangerously(player)) {
            releaseAllKeys(client);
            updateCameraAndApply(player, null);
            return;
        }

        if (player.isInLava()) {
            escapeFluid(client, player);
            return;
        }

        updatePokeTarget(player, defending);

        if (eatIfNeeded(client, player)) {
            releaseMovementKeys(client);
            return;
        }

        boolean swimming = player.isInWater();

        Vec3 desiredDir;
        exploring = false;
        if (defending || creeperThreat != null
                || (swimming && (brainState == BrainState.IDLE
                        || brainState == BrainState.RECOVER
                        || brainState == BrainState.EAT))) {
            desiredDir = computeDesiredDir(player);
        } else {
            desiredDir = switch (brainState) {
                case IDLE, RECOVER, EAT -> null;
                case RETURN_BASE -> directionToBase(player, mission);
                case ESCAPE -> fleeDirection(player);
                case EXPLORE -> {
                    if (hasNearbyThreat(player)) {
                        yield computeDesiredDir(player);
                    }
                    // Sem alvo válido perto: waypoint distante e
                    // anda até lá (inclusive nadando, se cair na
                    // água). Alvo que aparecer interrompe: o
                    // cérebro sai de EXPLORE no tick seguinte.
                    exploring = true;
                    yield explorationDirection(player, mission);
                }
                case HUNT, COMBAT -> computeDesiredDir(player);
            };
        }
        Vec3 moveDir = pickMoveDir(player, desiredDir);
        if (moveDir != null && isNearUnsafeDrop(player, moveDir)) {
            releaseMovementKeys(client);
            moveDir = null;
        }
        applyMovement(client, player, moveDir, swimming);

        if (moveDir != null && !shootStance && pokeTarget == null) {
            trackStuck(player);
        } else if (lastProgressPos != null) {
            lastProgressPos = player.position();
        }
        if (creeperThreat == null && !defending) {
            trackTargetReachability(player, moveDir);
        }

        updateCameraAndApply(player, moveDir);

        boolean mayFight = defending
                || brainState == BrainState.COMBAT
                || brainState == BrainState.HUNT
                || brainState == BrainState.ESCAPE
                || creeperThreat != null;
        if (currentTarget != null && mayFight) {
            combatTick(client, player, currentTarget);
        } else if (usingBow && (creeperThreat == null || defending)) {
            cancelDraw(client, player);
        }

        dropJunkIfSafe(client, player, scan);

        if (tickCounter % 20 == 0) {
            // Telemetria v2.0.6: só leitura do estado interno
            // (creepers detectados/alvo travado, waypoint, células
            // visitadas, travamento) para o painel/caixa-preta
            // diagnosticarem o próximo teste. Nada aqui decide.
            double nearestCreeperDist = creeperEntities.stream()
                    .mapToDouble(player::distanceTo)
                    .min().orElse(-1);
            ExplorePolicy.Waypoint waypoint = explorePolicy.waypoint();
            bridge.publish(new StrategistBridge.Snapshot(
                    player.getX(), player.getY(), player.getZ(),
                    player.getHealth(), player.getMaxHealth(),
                    player.getFoodData().getFoodLevel(),
                    player.getFoodData().getSaturationLevel(),
                    lastInput.arrows(), lastInput.foodItems(),
                    scan.count(),
                    scan.nearest() == null ? -1
                            : player.distanceTo(scan.nearest()),
                    brainState,
                    mission == null ? null : mission.goal(),
                    lastInput.distanceToBase(),
                    creeperEntities.size(), nearestCreeperDist,
                    creeperThreat == null ? -1
                            : player.distanceTo(creeperThreat),
                    creeperThreat == null ? -1 : lockedCreeperId,
                    creeperAction.name(),
                    explorePolicy.distanceToWaypoint(
                            player.getX(), player.getZ()),
                    waypoint == null ? null
                            : waypoint.x() - player.getX(),
                    waypoint == null ? null
                            : waypoint.z() - player.getZ(),
                    explorePolicy.visitedCellCount(),
                    stuckTicks, stuckEvents,
                    exploring
                            ? tickCounter - exploreAnchorTick : -1));
        }
    }

    private record ThreatScan(LivingEntity nearest, int count) {
    }

    private ThreatScan scanThreats(LocalPlayer player) {
        AABB box = player.getBoundingBox().inflate(
                SurvivalPolicy.THREAT_NEAR_DIST);
        LivingEntity nearest = null;
        double nearestDist = Double.MAX_VALUE;
        int count = 0;
        for (LivingEntity e : player.level().getEntitiesOfClass(
                LivingEntity.class, box,
                e -> e != player && e.isAlive() && e instanceof Enemy
                        && !Targeting.isAquatic(e)
                        && Math.abs(e.getY() - player.getY())
                                <= CombatPriorityPolicy.MAX_LEVEL_DIFF
                        && (hasClearShot(player, e)
                                || player.distanceTo(e)
                                        <= CombatPriorityPolicy
                                                .DEFENSE_NO_LOS_DIST))) {
            count++;
            double d = player.distanceToSqr(e);
            if (d < nearestDist) {
                nearestDist = d;
                nearest = e;
            }
        }
        return new ThreatScan(nearest, count);
    }

    private SurvivalPolicy.Input buildInput(LocalPlayer player,
            ThreatScan scan, double creeperDist,
            StrategistBridge.Mission mission, boolean hasTarget) {
        Vec3 base = baseTarget(mission);
        double distanceToBase = base == null ? -1
                : Math.hypot(player.getX() - base.x, player.getZ() - base.z);
        return new SurvivalPolicy.Input(
                player.getHealth(),
                player.getMaxHealth(),
                player.getFoodData().getFoodLevel(),
                player.getFoodData().getSaturationLevel(),
                countFoodItems(player),
                countArrows(player),
                hasBowInHotbar(player),
                scan.nearest() == null ? -1
                        : player.distanceTo(scan.nearest()),
                scan.count(),
                creeperThreat == null ? -1 : creeperDist,
                hasTarget,
                distanceToBase,
                mission == null ? null : mission.goal());
    }

    /** Base da missão, se houver; senão, onde o autoplay foi ligado. */
    private Vec3 baseTarget(StrategistBridge.Mission mission) {
        if (mission != null && mission.hasBase()) {
            return new Vec3(mission.baseX(), 0, mission.baseZ());
        }
        return basePos;
    }

    private Vec3 directionToBase(LocalPlayer player,
            StrategistBridge.Mission mission) {
        Vec3 base = baseTarget(mission);
        if (base == null) return null;
        Vec3 to = new Vec3(base.x - player.getX(), 0, base.z - player.getZ());
        if (to.horizontalDistanceSqr()
                <= SurvivalPolicy.BASE_ARRIVED_DIST
                        * SurvivalPolicy.BASE_ARRIVED_DIST) {
            return null;
        }
        return to.normalize();
    }

    private Vec3 fleeDirection(LocalPlayer player) {
        if (nearestThreatEntity == null) return directionToBase(player, bridge.mission());
        Vec3 away = player.position().subtract(nearestThreatEntity.position());
        Vec3 flat = new Vec3(away.x, 0, away.z);
        return flat.lengthSqr() > 1.0E-4 ? flat.normalize() : null;
    }

    private static double horizontalDist(LocalPlayer player, LivingEntity e) {
        return Math.hypot(player.getX() - e.getX(), player.getZ() - e.getZ());
    }

    private int countArrows(LocalPlayer player) {
        int total = 0;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.is(Items.ARROW)) total += stack.getCount();
        }
        return total;
    }

    private boolean hasBowInHotbar(LocalPlayer player) {
        for (int slot = 0; slot < Math.min(9, player.getInventory().getContainerSize()); slot++) {
            if (player.getInventory().getItem(slot).getItem() instanceof BowItem) {
                return true;
            }
        }
        return false;
    }

    private int countFoodItems(LocalPlayer player) {
        int total = 0;
        for (int slot = 0; slot < Math.min(9, player.getInventory().getContainerSize()); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (!stack.isEmpty() && stack.get(DataComponents.FOOD) != null) {
                total += stack.getCount();
            }
        }
        return total;
    }

    private Vec3 bodyCenter(LivingEntity e) {
        return new Vec3(e.getX(), e.getY() + e.getBbHeight() * 0.75, e.getZ());
    }

    private boolean isFallingDangerously(LocalPlayer player) {
        return !player.onGround() && player.fallDistance > 3.0f && !player.isInWater() && !player.isInLava();
    }

    private boolean isNearUnsafeDrop(LocalPlayer player, Vec3 desiredDir) {
        if (!player.onGround()) return false;
        Vec3 direction = desiredDir == null
                ? new Vec3(player.getDeltaMovement().x, 0, player.getDeltaMovement().z)
                : new Vec3(desiredDir.x, 0, desiredDir.z);
        if (direction.lengthSqr() < 0.0025) return false;
        direction = direction.normalize();
        Vec3 probe = player.position().add(direction.scale(FALL_PREVENTION_DISTANCE));
        return !TerrainScanner.evaluateStep(player.level(), player.position(), direction).walkable();
    }

    private void updateBlacklist() {
        Iterator<Map.Entry<Integer, Integer>> it = targetBlacklist.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, Integer> entry = it.next();
            int remaining = entry.getValue() - 1;
            if (remaining <= 0) it.remove();
            else entry.setValue(remaining);
        }
    }

    private void blacklistCurrentTarget() {
        if (currentTarget == null) return;
        targetBlacklist.put(currentTarget.getId(), BLACKLIST_TICKS);
        currentTarget = null;
    }

    private void updateLastSafePos(LocalPlayer player) {
        BlockPos feet = player.blockPosition();
        if (player.onGround()
                && !player.isInWater()
                && !player.isInLava()
                && TerrainScanner.dropDepth(player.level(), feet) == 0
                && TerrainScanner.isSafeStand(player.level(), feet)) {
            lastSafePos = player.position();
        }
    }

    private Vec3 computeDesiredDir(LocalPlayer player) {
        if (player.isInWater() || player.isInLava()) {
            Vec3 escape = TerrainScanner.findEscapeDirection(player.level(), player.position());
            if (escape != null) return escape;
            if (lastSafePos != null) {
                Vec3 to = lastSafePos.subtract(player.position());
                if (to.horizontalDistanceSqr() > 0.01) return new Vec3(to.x, 0, to.z).normalize();
            }
            return null;
        }

        if (recoveryDir != null && recoveryTicks > 0) return recoveryDir;

        if (combatDecision
                == CombatPriorityPolicy.Decision.DEFEND_MELEE
                && currentTarget != null) {
            // Defesa: vai até o mob colado e bate; o creeper espera.
            Vec3 to = currentTarget.position().subtract(player.position());
            if (to.horizontalDistanceSqr()
                    <= ATTACK_RANGE * ATTACK_RANGE * 0.6) {
                return null;
            }
            return new Vec3(to.x, 0, to.z).normalize();
        }

        if (creeperThreat != null) {
            // Caça ativa com arco: aproxima até a faixa de tiro
            // (10–14), para e atira; perto demais, recuo curto só
            // até voltar à faixa. Fuga longa só sem arco/flechas
            // ou com vida baixa. Direções travadas: sem zig-zag.
            if (creeperAction == CreeperPolicy.Action.SHOOT
                    || creeperAction == CreeperPolicy.Action.NONE) {
                return null;
            }
            if (creeperAction == CreeperPolicy.Action.APPROACH) {
                Vec3 to = creeperThreat.position().subtract(player.position());
                if (to.horizontalDistanceSqr() <= 1.0E-4) return null;
                return new Vec3(to.x, 0, to.z).normalize();
            }
            // KITE/BACK_UP/FLEE/REPOSITION: direção travada
            // calculada sobre TODOS os creepers, não só o alvo.
            return lockedFleeDirection(player);
        }

        if (currentTarget == null) return null;

        Vec3 toTarget = currentTarget.position().subtract(player.position());
        double horizontalSqr = toTarget.x * toTarget.x + toTarget.z * toTarget.z;

        boolean targetBelow = currentTarget.getY() < player.getY() - 1.5;
        if (targetBelow && horizontalSqr < MIN_CHASE_HORIZONTAL_SQR) {
            return null;
        }

        if (horizontalSqr <= ATTACK_RANGE * ATTACK_RANGE * 0.6) return null;

        return new Vec3(toTarget.x, 0, toTarget.z).normalize();
    }

    private void updatePokeTarget(LocalPlayer player, boolean defending) {
        if (pokeTarget != null && (!pokeTarget.isAlive()
                || player.distanceToSqr(pokeTarget) > (ATTACK_RANGE + 0.4) * (ATTACK_RANGE + 0.4))) {
            pokeTarget = null;
            pokeTicks = 0;
        }
        boolean canPoke = !defending && creeperThreat != null && !shootStance && !usingBow
                && !hasBowAndArrows(player)
                && player.distanceTo(creeperThreat) <= POKE_RANGE
                && !urgentEscape && cooldown <= 0;
        if (!canPoke) {
            pokeTarget = null;
            pokeTicks = 0;
            return;
        }
        pokeTarget = creeperThreat;
        ItemStack hand = player.getMainHandItem();
        if (hand.getItem() instanceof BowItem || hand.get(DataComponents.WEAPON) == null) {
            if (selectWeaponItem(player)) weaponSwapGrace = WEAPON_SWAP_GRACE_TICKS;
            return;
        }
        if (weaponSwapGrace > 0) return;
        pokeTicks++;
    }

    private boolean eatIfNeeded(Minecraft client, LocalPlayer player) {
        if (eating) {
            if ((shootStance || usingBow || urgentEscape
                    || combatDecision
                            == CombatPriorityPolicy.Decision.DEFEND_MELEE)
                    && player.isUsingItem()) {
                player.releaseUsingItem();
                client.options.keyUse.setDown(false);
                eating = false;
                if (previousCombatSlot >= 0) {
                    player.getInventory().setSelectedSlot(previousCombatSlot);
                    previousCombatSlot = -1;
                    weaponSwapGrace = WEAPON_SWAP_GRACE_TICKS;
                }
                return false;
            }
            if (player.isUsingItem()) {
                client.options.keyUse.setDown(true);
                return true;
            }
            eating = false;
            client.options.keyUse.setDown(false);
            if (previousCombatSlot >= 0) {
                player.getInventory().setSelectedSlot(previousCombatSlot);
                previousCombatSlot = -1;
                weaponSwapGrace = WEAPON_SWAP_GRACE_TICKS;
            }
            return false;
        }
        boolean wantsEat = brainState == BrainState.EAT
                || brainState == BrainState.RECOVER
                || (lastInput != null && SurvivalPolicy.shouldEat(lastInput));
        if (!wantsEat
            || shootStance || usingBow || urgentEscape
            || combatDecision
                    == CombatPriorityPolicy.Decision.DEFEND_MELEE
            || creeperAction == CreeperPolicy.Action.APPROACH
            || creeperAction == CreeperPolicy.Action.BACK_UP
            || (creeperThreat != null
                && player.distanceTo(creeperThreat) < CREEPER_FLEE_DISTANCE)) return false;
        int slot = bestFoodSlot(player);
        if (slot < 0 || !player.canEat(false)) return false;
        previousCombatSlot = player.getInventory().getSelectedSlot();
        player.getInventory().setSelectedSlot(slot);
        client.options.keyUse.setDown(true);
        if (client.gameMode != null) {
            client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
        } else {
            player.startUsingItem(InteractionHand.MAIN_HAND);
        }
        if (player.isUsingItem()) {
            eating = true;
            weaponSwapGrace = WEAPON_SWAP_GRACE_TICKS;
            return true;
        }
        player.getInventory().setSelectedSlot(previousCombatSlot);
        previousCombatSlot = -1;
        return false;
    }

    /** Melhor comida da hotbar por nutrição/saturação (política pura). */
    private int bestFoodSlot(LocalPlayer player) {
        boolean emergency = lastInput != null
                && SurvivalPolicy.isEmergency(lastInput);
        int best = -1;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (int slot = 0; slot < Math.min(9, player.getInventory().getContainerSize()); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.isEmpty()) continue;
            var food = stack.get(DataComponents.FOOD);
            if (food == null) continue;
            double score = SurvivalPolicy.foodScore(
                    food.nutrition(), food.saturation(),
                    isHarmfulFood(stack), isSpecialFood(stack), emergency);
            if (score > bestScore) {
                bestScore = score;
                best = slot;
            }
        }
        return best;
    }

    private boolean isHarmfulFood(ItemStack stack) {
        return stack.is(Items.ROTTEN_FLESH)
                || stack.is(Items.SPIDER_EYE)
                || stack.is(Items.PUFFERFISH)
                || stack.is(Items.POISONOUS_POTATO)
                || stack.is(Items.CHICKEN);
    }

    private boolean isSpecialFood(ItemStack stack) {
        return stack.is(Items.GOLDEN_APPLE)
                || stack.is(Items.ENCHANTED_GOLDEN_APPLE)
                || stack.is(Items.CHORUS_FRUIT)
                || stack.is(Items.GOLDEN_CARROT);
    }

    private boolean hasNearbyThreat(LocalPlayer player) {
        AABB box = player.getBoundingBox().inflate(FOOD_SAFE_RADIUS);
        return !player.level().getEntitiesOfClass(LivingEntity.class, box,
                e -> e != player && e.isAlive() && e instanceof Enemy
                        && Math.abs(e.getY() - player.getY())
                                <= CombatPriorityPolicy.MAX_LEVEL_DIFF
                        && (hasClearShot(player, e)
                                || player.distanceTo(e)
                                        <= CombatPriorityPolicy
                                                .DEFENSE_NO_LOS_DIST))
                .isEmpty();
    }

    /**
     * Direção para o waypoint de exploração atual, escolhendo um
     * novo ao chegar, expirar ou travar sem progresso. O waypoint
     * fica a 40–80 blocos, em célula pouco visitada e dentro da
     * coleira da base — nada de girar no mesmo lugar.
     */
    private Vec3 explorationDirection(LocalPlayer player,
                                      StrategistBridge.Mission mission) {
        explorePolicy.tick(player.getX(), player.getZ());
        // Travamento: andando há ~4s sem sair do lugar (parede,
        // água, desnível) força waypoint novo em outra direção.
        boolean stuck = false;
        ExplorePolicy.Dir avoidDir = null;
        if (tickCounter - lastExploreTick > 20
                || exploreAnchorPos == null) {
            exploreAnchorPos = player.position();
            exploreAnchorTick = tickCounter;
        } else if (player.position().distanceTo(exploreAnchorPos)
                >= ExplorePolicy.STUCK_MIN_PROGRESS) {
            exploreAnchorPos = player.position();
            exploreAnchorTick = tickCounter;
        } else if (tickCounter - exploreAnchorTick
                >= ExplorePolicy.STUCK_WINDOW_TICKS) {
            stuck = true;
            avoidDir = explorePolicy.directionToWaypoint(
                    player.getX(), player.getZ());
            exploreAnchorPos = player.position();
            exploreAnchorTick = tickCounter;
        }
        lastExploreTick = tickCounter;

        if (explorePolicy.needsNewWaypoint(
                player.getX(), player.getZ(), stuck)) {
            Vec3 base = baseTarget(mission);
            for (int attempt = 0; attempt < 8; attempt++) {
                ExplorePolicy.Waypoint wp = explorePolicy.chooseWaypoint(
                        player.getX(), player.getZ(),
                        base == null ? 0 : base.x,
                        base == null ? 0 : base.z,
                        base != null, avoidDir);
                // Waypoint em cima de lava/fogo não serve: marca a
                // célula como visitada e tenta outro rumo.
                BlockPos wpPos = new BlockPos(
                        (int) Math.floor(wp.x()),
                        (int) Math.floor(player.getY()),
                        (int) Math.floor(wp.z()));
                if (!TerrainScanner.isLavaAt(player.level(), wpPos)
                        && !TerrainScanner.isDamageBlock(
                                player.level().getBlockState(wpPos))) {
                    break;
                }
                for (int i = 0; i < 5; i++) {
                    explorePolicy.markVisited(wp.x(), wp.z());
                }
            }
            exploreAnchorPos = player.position();
            exploreAnchorTick = tickCounter;
        }
        ExplorePolicy.Dir dir = explorePolicy.directionToWaypoint(
                player.getX(), player.getZ());
        return dir == null ? null : new Vec3(dir.dx(), 0, dir.dz());
    }

    private Vec3 pickMoveDir(LocalPlayer player, Vec3 desiredDir) {
        if (avoidLockTicksLeft > 0) avoidLockTicksLeft--;
        needJumpAhead = false;
        if (desiredDir == null) {
            lockedAvoidDir = null;
            return null;
        }

        if (player.isInWater()) {
            // Nadando: evaluateStep marca água como bloqueada e o
            // desvio devolvia null — ele ficava boiando/girando.
            // Segue reto para a margem/waypoint; o pulo segurado
            // em applyMovement mantém ele na superfície.
            lockedAvoidDir = null;
            return desiredDir;
        }

        boolean defending = combatDecision
                == CombatPriorityPolicy.Decision.DEFEND_MELEE;
        boolean descending = (creeperThreat == null || defending)
                && currentTarget != null
                && currentTarget.getY() < player.getY() - 1.5;
        int maxDrop = descending
            ? TerrainScanner.MAX_CONTROLLED_DESCENT : TerrainScanner.MAX_SAFE_DROP;
        double margin = TerrainScanner.HAZARD_MARGIN;

        if (!defending && creeperThreat != null
                && creeperAction != CreeperPolicy.Action.APPROACH) {
            // desiredDir já é a fuga/recuo travado; não recalcular
            // lado a cada tick (era a fonte do zig-zag). Na
            // aproximação, cai no desvio de terreno com trava abaixo.
            StepResult step = TerrainScanner.evaluateStep(
                    player.level(), player.position(), desiredDir,
                    TerrainScanner.MAX_CONTROLLED_DESCENT);
            needJumpAhead = step.needJump();
            lockedAvoidDir = null;
            return desiredDir;
        }

        StepResult straight = TerrainScanner.evaluateStep(player.level(), player.position(), desiredDir, maxDrop);
        boolean straightDirty = straight.walkable()
                && TerrainScanner.hasHazardAhead(player.level(), player.position(), desiredDir, margin);
        if (straight.walkable() && !straightDirty) {
            lockedAvoidDir = null;
            needJumpAhead = straight.needJump();
            return desiredDir;
        }

        if (straight.needJump()) {
            needJumpAhead = true;
            return desiredDir;
        }

        if (lockedAvoidDir != null && avoidLockTicksLeft > 0) {
            double angleDeg = Math.toDegrees(Math.acos(Mth.clamp(
                    lockedAvoidDir.dot(desiredDir), -1.0, 1.0)));
            StepResult lockedStep = TerrainScanner.evaluateStep(
                    player.level(), player.position(), lockedAvoidDir, maxDrop);
            if (lockedStep.walkable() && angleDeg <= AVOID_LOCK_MAX_ANGLE_DEG
                    && !TerrainScanner.hasHazardAhead(
                            player.level(), player.position(), lockedAvoidDir, margin)) {
                avoidLockTicksLeft = AVOID_LOCK_TICKS;
                needJumpAhead = lockedStep.needJump();
                return lockedAvoidDir;
            }
        }

        Vec3 avoided = TerrainScanner.chooseAvoidDirection(
                player.level(), player.position(), desiredDir, 0.0, maxDrop, margin);
        if (avoided == null && straightDirty) {
            lockedAvoidDir = null;
            needJumpAhead = straight.needJump();
            return desiredDir;
        }
        if (avoided != null) {
            lockedAvoidDir = avoided;
            avoidLockTicksLeft = AVOID_LOCK_TICKS;
            StepResult step = TerrainScanner.evaluateStep(
                    player.level(), player.position(), avoided, maxDrop);
            needJumpAhead = step.needJump();
        } else {
            lockedAvoidDir = null;
        }
        return avoided;
    }

    private float headingYawOf(Vec3 dir) {
        return (float) Math.toDegrees(Math.atan2(dir.z, dir.x)) - 90.0f;
    }

    private float pitchTo(LocalPlayer player, Vec3 point) {
        Vec3 aim = point.subtract(player.getEyePosition());
        return (float) -Math.toDegrees(Math.atan2(aim.y, Math.sqrt(aim.x * aim.x + aim.z * aim.z)));
    }

    private Vec3 bowAimPoint(LocalPlayer player, Creeper creeper) {
        Vec3 center = bodyCenter(creeper);
        Vec3 vel = creeper.getDeltaMovement();
        double dist = player.getEyePosition().distanceTo(center);
        int flightTicks = (int) Math.max(1.0, dist / 3.0);
        Vec3 lead = new Vec3(vel.x * flightTicks, 0, vel.z * flightTicks);
        if (lead.lengthSqr() > 2.5 * 2.5) lead = lead.normalize().scale(2.5);
        double drop = Math.min(dist * dist * 0.003, 1.6);
        return center.add(lead).add(0.0, drop, 0.0);
    }

    private void applyMovement(Minecraft client, LocalPlayer player, Vec3 moveDir, boolean swimming) {
        boolean fwd = false, back = false, sprint = false, jump = false;
        boolean defending = combatDecision
                == CombatPriorityPolicy.Decision.DEFEND_MELEE;
        if (creeperThreat != null && !defending) {
            boolean kiting = creeperAction == CreeperPolicy.Action.KITE
                    || creeperAction == CreeperPolicy.Action.BACK_UP;
            if (kiting && !usingBow && moveDir != null) {
                // Entre tiros: sprint na direção travada para
                // reabrir a faixa; puxando o arco, recua de costas.
                fwd = true;
                sprint = player.onGround() && !swimming && !needJumpAhead;
            } else if (shootStance && !usingBow) {
                fwd = false;
                back = false;
            } else if (usingBow && !urgentEscape) {
                back = moveDir != null;
            } else {
                fwd = moveDir != null;
                // Aproximando: sprint só de longe, para não passar
                // da faixa de tiro; recuo/fuga sempre sprint.
                boolean approachSprint = creeperAction
                        != CreeperPolicy.Action.APPROACH
                        || player.distanceTo(creeperThreat)
                                > CreeperPolicy.SHOOT_BAND_MAX + 2.0;
                sprint = fwd && approachSprint && player.onGround()
                        && !swimming && !needJumpAhead;
            }
        } else if (moveDir != null) {
            boolean nearTarget = currentTarget != null
                    && player.distanceToSqr(currentTarget) <= BRAKE_RANGE_SQR;
            fwd = !nearTarget;
            boolean farAway = currentTarget != null
                    && (player.distanceToSqr(currentTarget) >= SPRINT_DISTANCE_SQR
                        || (defending && !nearTarget));
            sprint = (farAway || retreating || exploring)
                    && player.onGround()
                    && !swimming && !needJumpAhead;
        }

        if (jumpPulseTicks > 0) {
            jumpPulseTicks--;
            jump = true;
        } else if (needJumpAhead && player.onGround() && (fwd || back)) {
            jumpPulseTicks = 5;
            jump = true;
        }

        client.options.keyUp.setDown(fwd);
        client.options.keyDown.setDown(back);
        client.options.keyLeft.setDown(false);
        client.options.keyRight.setDown(false);
        client.options.keySprint.setDown(sprint);
        client.options.keyJump.setDown(jump || swimming);
    }

    private void trackStuck(LocalPlayer player) {
        if (lastProgressPos == null) {
            lastProgressPos = player.position();
            stuckTicks = 0;
            return;
        }
        double dx = player.getX() - lastProgressPos.x;
        double dy = player.getY() - lastProgressPos.y;
        double dz = player.getZ() - lastProgressPos.z;
        double movedSq = dx * dx + dy * dy + dz * dz;
        if (movedSq < 9.0E-4) {
            stuckTicks++;
        } else {
            lastProgressPos = player.position();
            if (movedSq > 0.04) stuckTicks = 0;
        }
        if (stuckTicks >= 14) {
            stuckEvents++;
            jumpPulseTicks = Math.max(jumpPulseTicks, 6);
            lockedAvoidDir = null;
            avoidLockTicksLeft = 0;
            Vec3 recoveryHeading = new Vec3(player.getDeltaMovement().x, 0, player.getDeltaMovement().z);
            if (recoveryHeading.lengthSqr() < 1.0E-4) {
                double yaw = Math.toRadians(player.getYRot());
                recoveryHeading = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
            }
            recoveryDir = TerrainScanner.chooseAvoidDirection(
                    player.level(), player.position(), recoveryHeading,
                    90.0, TerrainScanner.MAX_CONTROLLED_DESCENT, TerrainScanner.HAZARD_MARGIN);
            if (recoveryDir == null) {
                recoveryDir = TerrainScanner.rotateY(new Vec3(1, 0, 0), player.getYRot() + 90.0).normalize();
            }
            recoveryTicks = 40;
            stuckTicks = 0;
            lastProgressPos = null;
            if (stuckEvents >= STUCK_EVENTS_BEFORE_BLACKLIST
                    && creeperThreat == null
                    && combatDecision
                            != CombatPriorityPolicy.Decision.DEFEND_MELEE) {
                blacklistCurrentTarget();
                resetNavigationMemory();
            }
        }
    }

    private void updateCameraAndApply(LocalPlayer player, Vec3 moveDir) {
        Float rawYaw = null;
        Float rawPitch = null;
        float responsiveness = HEADING_SMOOTHING;
        float maxYaw = MAX_YAW_SPEED_HEADING;
        float maxPitch = MAX_PITCH_SPEED_HEADING;

        if (pokeTarget != null) {
            rawYaw = headingYawOf(pokeTarget.position().subtract(player.position()));
            rawPitch = pitchTo(player, bodyCenter(pokeTarget));
            responsiveness = FAST_SMOOTHING;
            maxYaw = MAX_YAW_SPEED_FAST;
        } else if (combatDecision
                == CombatPriorityPolicy.Decision.DEFEND_MELEE
                && currentTarget != null) {
            Vec3 toT = currentTarget.position().subtract(player.position());
            if (toT.horizontalDistanceSqr() > 1.0E-4) {
                rawYaw = headingYawOf(new Vec3(toT.x, 0, toT.z));
            }
            rawPitch = pitchTo(player, bodyCenter(currentTarget));
            responsiveness = FAST_SMOOTHING;
            maxYaw = MAX_YAW_SPEED_FAST;
        } else if (creeperThreat != null) {
            boolean kiting = creeperAction == CreeperPolicy.Action.KITE
                    || creeperAction == CreeperPolicy.Action.BACK_UP;
            boolean faceAway = !usingBow
                    && creeperAction != CreeperPolicy.Action.NONE
                    && (!shootStance || kiting);
            Vec3 to;
            if (faceAway) {
                to = moveDir != null
                        ? new Vec3(moveDir.x, 0, moveDir.z)
                        : player.position().subtract(creeperThreat.position());
            } else {
                to = creeperThreat.position().subtract(player.position());
            }
            rawYaw = headingYawOf(new Vec3(to.x, 0, to.z));
            if (!faceAway) {
                boolean aiming = shootStance || usingBow;
                Vec3 aim = aiming ? bowAimPoint(player, creeperThreat) : bodyCenter(creeperThreat);
                rawPitch = pitchTo(player, aim);
                responsiveness = AIM_SMOOTHING;
                if (aiming) {
                    maxYaw = MAX_YAW_SPEED_AIM;
                    maxPitch = MAX_PITCH_SPEED_AIM;
                }
            }
        } else if (moveDir != null) {
            rawYaw = headingYawOf(moveDir);
            rawPitch = 0.0f;
        } else if (currentTarget != null) {
            Vec3 toT = currentTarget.position().subtract(player.position());
            if (toT.horizontalDistanceSqr() > 1.0E-4) {
                rawYaw = headingYawOf(new Vec3(toT.x, 0, toT.z));
            }
            rawPitch = pitchTo(player, bodyCenter(currentTarget));
            responsiveness = AIM_SMOOTHING;
            maxYaw = MAX_YAW_SPEED_AIM;
            maxPitch = MAX_PITCH_SPEED_AIM;
        }

        if (rawYaw == null) rawYaw = camera.getYaw();
        if (rawPitch == null) rawPitch = 0.0f;

        if (!smoothGoalsInitialized) {
            smoothYawGoal = rawYaw;
            smoothPitchGoal = rawPitch;
            smoothGoalsInitialized = true;
        } else {
            smoothYawGoal = Mth.wrapDegrees(
                    smoothYawGoal + Mth.degreesDifference(smoothYawGoal, rawYaw) * GOAL_TRACK_SMOOTHING);
            smoothPitchGoal = Mth.clamp(
                    smoothPitchGoal + (rawPitch - smoothPitchGoal) * GOAL_TRACK_SMOOTHING,
                    -89.9f, 89.9f);
        }

        camera.steer(smoothYawGoal, smoothPitchGoal, responsiveness, maxYaw, maxPitch);
        player.setYRot(camera.getYaw());
        player.setXRot(camera.getPitch());
    }

    private boolean hasClearShot(LocalPlayer player, LivingEntity target) {
        Vec3 from = player.getEyePosition();
        Vec3 to = bodyCenter(target);
        BlockHitResult hit = player.level().clip(
                new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.MISS;
    }

    private void combatTick(Minecraft client, LocalPlayer player, LivingEntity target) {
        double distSqr = player.distanceToSqr(target);

        if (target instanceof Creeper creeper && creeper == creeperThreat) {
            if (pokeTarget != null) {
                strikePokeTarget(client, player);
                return;
            }
            creeperCombat(client, player, creeper, Math.sqrt(distSqr));
            return;
        }

        if (usingBow) cancelDraw(client, player);
        ItemStack handStack = player.getMainHandItem();
        boolean holdingBow = handStack.getItem() instanceof BowItem;
        boolean hasMeleeWeapon = !holdingBow && handStack.get(DataComponents.WEAPON) != null;
        if (!hasMeleeWeapon) {
            if (weaponSwapGrace > 0) return;
            if (selectWeaponItem(player)) weaponSwapGrace = WEAPON_SWAP_GRACE_TICKS;
            return;
        }
        if (weaponSwapGrace > 0) return;
        if (distSqr <= ATTACK_RANGE * ATTACK_RANGE && cooldown <= 0) {
            if (client.gameMode != null) {
                client.gameMode.attack(player, target);
            }
            player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, true);
            cooldown = ATTACK_COOLDOWN;
        }
    }

    private void strikePokeTarget(Minecraft client, LocalPlayer player) {
        double distSqr = player.distanceToSqr(pokeTarget);
        if (distSqr > (ATTACK_RANGE + 0.2) * (ATTACK_RANGE + 0.2)) {
            pokeTarget = null;
            pokeTicks = 0;
            return;
        }
        Vec3 to = pokeTarget.position().subtract(player.position());
        float targetYaw = headingYawOf(new Vec3(to.x, 0, to.z));
        float angle = Math.abs(Mth.degreesDifference(camera.getYaw(), targetYaw));
        if (angle <= POKE_CONE_DEG || pokeTicks >= POKE_AIM_MAX_TICKS) {
            if (client.gameMode != null) {
                client.gameMode.attack(player, pokeTarget);
            }
            player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, true);
            cooldown = ATTACK_COOLDOWN;
            forceEscapeTicks = FORCE_ESCAPE_TICKS;
            pokeTarget = null;
            pokeTicks = 0;
        }
    }

    private void creeperCombat(Minecraft client, LocalPlayer player, Creeper creeper, double dist) {
        if (weaponSwapGrace > 0) return;

        if ((shootStance || usingBow) && hasBowAndArrows(player)) {
            ItemStack hand = player.getMainHandItem();
            if (!(hand.getItem() instanceof BowItem)) {
                if (selectHotbarItem(player, BowItem.class)) {
                    weaponSwapGrace = WEAPON_SWAP_GRACE_TICKS;
                }
                return;
            }
            if (!player.isUsingItem()) {
                if (client.gameMode != null) {
                    client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
                } else {
                    player.startUsingItem(InteractionHand.MAIN_HAND);
                }
                if (!usingBow) {
                    usingBow = true;
                    bowTicks = 0;
                    bowDrawVerify = 0;
                } else if (++bowDrawVerify > 6 && !player.isUsingItem()) {
                    // Draw não pegou de jeito nenhum: reseta limpo em
                    // vez de ficar preso tentando para sempre.
                    usingBow = false;
                    bowTicks = 0;
                    bowDrawVerify = 0;
                    weaponSwapGrace = WEAPON_SWAP_GRACE_TICKS;
                    client.options.keyUse.setDown(false);
                    return;
                }
                client.options.keyUse.setDown(true);
            } else {
                bowDrawVerify = 0;
                bowTicks++;
                if (dist < DRAW_ABORT_DIST) {
                    if (bowTicks >= MIN_CHARGE_TO_RELEASE_EARLY) {
                        fireBow(client, player);
                        cooldown = ATTACK_COOLDOWN;
                    } else {
                        cancelDraw(client, player);
                    }
                    return;
                }
                client.options.keyUse.setDown(true);
                if (bowTicks >= BOW_HOLD_TICKS) {
                    fireBow(client, player);
                    cooldown = ATTACK_COOLDOWN;
                }
            }
            return;
        }

        if (!hasBowAndArrows(player) && cooldown <= 0 && dist <= POKE_RANGE) {
            ItemStack hand = player.getMainHandItem();
            if (hand.getItem() instanceof BowItem || hand.get(DataComponents.WEAPON) == null) {
                if (selectWeaponItem(player)) weaponSwapGrace = WEAPON_SWAP_GRACE_TICKS;
                return;
            }
            if (client.gameMode != null) {
                client.gameMode.attack(player, creeper);
            }
            player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, true);
            cooldown = ATTACK_COOLDOWN;
            forceEscapeTicks = FORCE_ESCAPE_TICKS;
        }
    }

    private void fireBow(Minecraft client, LocalPlayer player) {
        if (client.gameMode != null) client.gameMode.releaseUsingItem(player);
        else player.releaseUsingItem();
        client.options.keyUse.setDown(false);
        usingBow = false;
        bowTicks = 0;
        bowDrawVerify = 0;
    }

    private boolean hasBowAndArrows(LocalPlayer player) {
        boolean hasBow = false;
        boolean hasArrows = false;
        for (int slot = 0; slot < Math.min(9, player.getInventory().getContainerSize()); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.getItem() instanceof BowItem) hasBow = true;
        }
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            if (player.getInventory().getItem(slot).is(Items.ARROW)) {
                hasArrows = true;
                break;
            }
        }
        return hasBow && hasArrows;
    }

    private boolean selectHotbarItem(LocalPlayer player, Class<?> itemClass) {
        int selectedSlot = player.getInventory().getSelectedSlot();
        ItemStack selected = player.getInventory().getItem(selectedSlot);
        if (itemClass.isInstance(selected.getItem())) return true;
        for (int slot = 0; slot < Math.min(9, player.getInventory().getContainerSize()); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (itemClass.isInstance(stack.getItem())) {
                player.getInventory().setSelectedSlot(slot);
                return true;
            }
        }
        return false;
    }

    private boolean selectWeaponItem(LocalPlayer player) {
        int selectedSlot = player.getInventory().getSelectedSlot();
        ItemStack selected = player.getInventory().getItem(selectedSlot);
        if (!(selected.getItem() instanceof BowItem)
                && selected.get(DataComponents.WEAPON) != null) return true;
        for (int slot = 0; slot < Math.min(9, player.getInventory().getContainerSize()); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (!(stack.getItem() instanceof BowItem) && stack.get(DataComponents.WEAPON) != null) {
                player.getInventory().setSelectedSlot(slot);
                return true;
            }
        }
        return false;
    }

    /**
     * Direção de fuga travada: escolhida uma vez e mantida por
     * {@link #FLEE_LOCK_TICKS} ticks, até bloquear ou o creeper mudar
     * de lado. Sem isso, o scanner alternava o desvio a cada tick e
     * o personagem fugia em zig-zag.
     */
    private Vec3 lockedFleeDirection(LocalPlayer player) {
        // Direção desejada sobre TODOS os creepers: soma ponderada
        // dos vetores "para longe" (o mais perto pesa mais). No
        // reposicionamento, perpendicular ao mais próximo, para o
        // lado que afasta dos demais — alinha os dois do mesmo lado.
        Vec3 awaySum = Vec3.ZERO;
        Creeper nearest = null;
        double nearestDist = Double.MAX_VALUE;
        for (Creeper c : creeperEntities) {
            if (!isCreeperEligible(player, c)) continue;
            Vec3 away = player.position().subtract(c.position());
            Vec3 flat = new Vec3(away.x, 0, away.z);
            if (flat.lengthSqr() <= 1.0E-4) continue;
            double dist = player.distanceTo(c);
            awaySum = awaySum.add(
                    flat.normalize().scale(1.0 / Math.max(dist, 2.0)));
            if (dist < nearestDist) {
                nearestDist = dist;
                nearest = c;
            }
        }
        Vec3 flatAway;
        if (creeperAction == CreeperPolicy.Action.REPOSITION
                && nearest != null) {
            Vec3 to = nearest.position().subtract(player.position());
            Vec3 dir = new Vec3(to.x, 0, to.z).normalize();
            Vec3 perp = new Vec3(-dir.z, 0, dir.x);
            if (perp.dot(awaySum) < 0) perp = perp.scale(-1.0);
            flatAway = perp;
        } else {
            flatAway = awaySum.lengthSqr() > 1.0E-4
                    ? awaySum.normalize() : new Vec3(1, 0, 0);
        }

        if (lockedFleeDir != null
                && fleeLockCreeperId == creeperThreat.getId()
                && fleeLockTicksLeft > 0) {
            double angleDeg = Math.toDegrees(Math.acos(Mth.clamp(
                    lockedFleeDir.dot(flatAway), -1.0, 1.0)));
            StepResult step = TerrainScanner.evaluateStep(
                    player.level(), player.position(), lockedFleeDir,
                    TerrainScanner.MAX_CONTROLLED_DESCENT);
            if (step.walkable() && angleDeg <= FLEE_LOCK_MAX_ANGLE_DEG) {
                fleeLockTicksLeft--;
                creeperFleeBlocked = false;
                return lockedFleeDir;
            }
        }

        Vec3 flee = TerrainScanner.chooseAvoidDirection(
                player.level(), player.position(), flatAway, 0.0,
                TerrainScanner.MAX_CONTROLLED_DESCENT,
                TerrainScanner.HAZARD_MARGIN);
        creeperFleeBlocked = flee == null;
        if (flee == null) {
            // Sem rota boa: pelo menos corre em linha reta para longe.
            flee = flatAway;
        }
        lockedFleeDir = flee;
        fleeLockTicksLeft = FLEE_LOCK_TICKS;
        fleeLockCreeperId = creeperThreat.getId();
        return flee;
    }

    /**
     * Descarta inúteis (carne podre, teia/linha, olhos de aranha,
     * ossos) uma pilha por vez, só sem ameaça por perto, sem comer e
     * sem arco puxado. Desligável com -Dautomine.dropJunk=false.
     */
    private void dropJunkIfSafe(Minecraft client, LocalPlayer player,
                                ThreatScan scan) {
        if (!DROP_JUNK || junkDropCooldown > 0 || creeperThreat != null
                || scan.count() > 0 || eating || usingBow || shootStance
                || client.gameMode == null
                || client.gui.screen() != null) {
            return;
        }
        boolean emergency = lastInput != null
                && SurvivalPolicy.isEmergency(lastInput)
                && lastInput.foodItems() <= 1;
        int size = Math.min(36, player.getInventory().getContainerSize());
        for (int slot = 0; slot < size; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.isEmpty()) continue;
            String path = BuiltInRegistries.ITEM
                    .getKey(stack.getItem()).getPath();
            if (!JunkPolicy.isJunk(path)) continue;
            // Em emergência, carne podre/olho ainda é comida de último
            // recurso: não jogar fora a única comida.
            if (emergency && (path.equals("rotten_flesh")
                    || path.equals("spider_eye"))) {
                continue;
            }
            // Slot do menu do inventário: hotbar 36–44, principal 9–35.
            int menuSlot = slot < 9 ? 36 + slot : slot;
            client.gameMode.handleContainerInput(
                    player.inventoryMenu.containerId, menuSlot, 1,
                    ContainerInput.THROW, player);
            junkDropCooldown = JUNK_DROP_COOLDOWN_TICKS;
            return;
        }
    }

    /**
     * Mob não-creeper que interrompe o arco: dentro do raio de
     * defesa (5, ou 6 com dano recente), no mesmo nível e visível
     * — ou colado dentro do alcance de ataque, mesmo sem LOS
     * perfeita, porque ele já está batendo.
     */
    private LivingEntity findDefenseThreat(LocalPlayer player) {
        AABB box = player.getBoundingBox().inflate(DEFENSE_RADIUS);
        LivingEntity nearest = null;
        double nearestDistance = Double.MAX_VALUE;
        for (LivingEntity entity : player.level().getEntitiesOfClass(LivingEntity.class, box,
                e -> e != player && e.isAlive() && e instanceof Enemy
                        && !Targeting.isCreeper(e)
                        && !Targeting.isAquatic(e))) {
            double dist = player.distanceTo(entity);
            if (!CombatPriorityPolicy.isDefenseThreat(dist,
                    entity.getY() - player.getY(),
                    hasClearShot(player, entity),
                    recentDamageTicks > 0)) {
                continue;
            }
            double distance = player.distanceToSqr(entity);
            if (distance < nearestDistance) {
                nearestDistance = distance;
                nearest = entity;
            }
        }
        return nearest;
    }

    private boolean isCreeperFusing(Creeper creeper) {
        return creeper.isIgnited() || creeper.getSwellDir() > 0;
    }

    private boolean isCreeperImminent(LocalPlayer player, Creeper creeper) {
        return CombatPriorityPolicy.isCreeperImminent(
                player.distanceTo(creeper), isCreeperFusing(creeper));
    }

    /** Creeper alvo: mesmo nível e visível (ou perigo iminente). */
    private boolean isCreeperEligible(LocalPlayer player, Creeper creeper) {
        // Perigo iminente vale mesmo fora de nível/sem LOS: fugir
        // primeiro, discutir geometria depois.
        if (isCreeperImminent(player, creeper)) return true;
        if (Math.abs(creeper.getY() - player.getY())
                > CombatPriorityPolicy.MAX_LEVEL_DIFF) {
            return false;
        }
        return hasClearShot(player, creeper);
    }

    /** Graça de LOS do alvo de caça: poucos ticks e solta. */
    private void updateHuntLosGrace(LocalPlayer player) {
        if (currentTarget == null || currentTarget instanceof Creeper
                || !currentTarget.isAlive()) {
            huntLosLostTicks = 0;
            huntLosTargetId = -1;
            return;
        }
        if (currentTarget.getId() != huntLosTargetId) {
            huntLosTargetId = currentTarget.getId();
            huntLosLostTicks = 0;
        }
        if (hasClearShot(player, currentTarget)) {
            huntLosLostTicks = 0;
        } else {
            huntLosLostTicks++;
        }
    }

    private void cancelDraw(Minecraft client, LocalPlayer player) {
        client.options.keyUse.setDown(false);
        usingBow = false;
        bowTicks = 0;
        bowDrawVerify = 0;
        if (player.isUsingItem()) {
            player.stopUsingItem();
            int selectedSlot = player.getInventory().getSelectedSlot();
            if (!selectWeaponItem(player)) {
                int size = Math.min(9, player.getInventory().getContainerSize());
                if (size > 1) {
                    player.getInventory().setSelectedSlot((selectedSlot + 1) % size);
                }
            }
            weaponSwapGrace = WEAPON_SWAP_GRACE_TICKS;
        }
    }

    private boolean isTargetValid(LocalPlayer player, LivingEntity target) {
        if (!target.isAlive()
                || player.level().getEntity(target.getId()) == null
                || !Targeting.withinTargetRange(player, target)) {
            return false;
        }
        // Manutenção: mesmo nível já vem do withinTargetRange
        // (vertical de 1 bloco). Sem LOS, só a graça de poucos
        // ticks; depois solta sem blacklist.
        return hasClearShot(player, target)
                || huntLosLostTicks
                        <= CombatPriorityPolicy.LOS_LOST_GRACE_TICKS;
    }

    private void resetTargetProgressIfNeeded() {
        int targetId = currentTarget == null ? -1 : currentTarget.getId();
        if (targetId != lastTargetId) {
            lastTargetId = targetId;
            targetStuckTicks = 0;
            lastTargetDistance = Double.MAX_VALUE;
        }
    }

    private void trackTargetReachability(LocalPlayer player, Vec3 moveDir) {
        if (currentTarget == null) return;
        boolean clearShot = hasClearShot(player, currentTarget);
        if (!clearShot) {
            targetStuckTicks++;
        } else {
            double distance = player.distanceToSqr(currentTarget);
            if (distance <= ATTACK_RANGE * ATTACK_RANGE || distance < lastTargetDistance - 0.04) {
                targetStuckTicks = 0;
            } else if (moveDir == null || !TerrainScanner.hasVisibleRoute(
                    player.level(), player.position(), currentTarget.position())) {
                targetStuckTicks++;
            }
            lastTargetDistance = distance;
        }
        if (targetStuckTicks >= TARGET_STUCK_TICKS) {
            blacklistCurrentTarget();
            resetNavigationMemory();
            resetTargetProgressIfNeeded();
        }
    }

    private LivingEntity findBestTarget(LocalPlayer player, double maxRadius) {
        AABB box = Targeting.targetSearchBox(player);

        // Creeper é tratado à parte (arco/fuga); aqui só caça comum,
        // no mesmo nível (caixa vertical de 1 bloco) e com linha de
        // visão — atrás de parede não entra nem como candidato.
        List<LivingEntity> list = player.level().getEntitiesOfClass(LivingEntity.class, box,
            e -> e != player && e.isAlive() && e instanceof Enemy && !Targeting.isAquatic(e)
                && !Targeting.isCreeper(e)
                && !targetBlacklist.containsKey(e.getId()));

        LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;
        for (LivingEntity e : list) {
            if (targetBlacklist.containsKey(e.getId())) continue;
            if (horizontalDist(player, e) > maxRadius) continue;
            if (!hasClearShot(player, e)) continue;
            double d = player.distanceToSqr(e);
            double score = d;
            if (score < bestScore) {
                bestScore = score;
                best = e;
            }
        }
        return best;
    }

    private void escapeFluid(Minecraft client, LocalPlayer player) {
        client.options.keyJump.setDown(true);
        client.options.keySprint.setDown(false);
        Vec3 escape = TerrainScanner.findEscapeDirection(player.level(), player.position());
        Vec3 dir = null;
        if (escape != null) {
            dir = escape;
        } else if (lastSafePos != null) {
            Vec3 to = lastSafePos.subtract(player.position());
            if (to.horizontalDistanceSqr() > 0.01) dir = new Vec3(to.x, 0, to.z).normalize();
        }
        if (dir != null) {
            client.options.keyUp.setDown(true);
            camera.steer(headingYawOf(dir), camera.getPitch(),
                    HEADING_SMOOTHING, MAX_YAW_SPEED_HEADING, MAX_PITCH_SPEED_HEADING);
            player.setYRot(camera.getYaw());
        } else {
            client.options.keyUp.setDown(false);
        }
        smoothGoalsInitialized = false;
    }

    private void releaseAllKeys(Minecraft client) {
        releaseMovementKeys(client);
        if (client.player != null && client.player.isUsingItem()) {
            client.player.releaseUsingItem();
        }
        client.options.keyUse.setDown(false);
    }

    private void releaseMovementKeys(Minecraft client) {
        client.options.keyUp.setDown(false);
        client.options.keyDown.setDown(false);
        client.options.keyLeft.setDown(false);
        client.options.keyRight.setDown(false);
        client.options.keySprint.setDown(false);
        client.options.keyJump.setDown(false);
    }

    private void resetNavigationMemory() {
        lastSafePos = null;
        lastProgressPos = null;
        stuckTicks = 0;
        stuckEvents = 0;
        jumpPulseTicks = 0;
        usingBow = false;
        bowTicks = 0;
        bowDrawVerify = 0;
        shootStance = false;
        creeperAction = CreeperPolicy.Action.NONE;
        urgentEscape = false;
        weaponSwapGrace = 0;
        forceEscapeTicks = 0;
        recoveryTicks = 0;
        recoveryDir = null;
        pokeTarget = null;
        pokeTicks = 0;
        smoothGoalsInitialized = false;
        creeperThreat = null;
        creeperEntities = List.of();
        lockedCreeperId = -1;
        pendingCreeperAction = CreeperPolicy.Action.NONE;
        defenseTarget = null;
        combatDecision = CombatPriorityPolicy.Decision.NONE;
        recentDamageTicks = 0;
        huntLosLostTicks = 0;
        huntLosTargetId = -1;
        lockedFleeDir = null;
        fleeLockTicksLeft = 0;
        fleeLockCreeperId = -1;
        clearShotLostTicks = 0;
        lockedAvoidDir = null;
        avoidLockTicksLeft = 0;
        // Waypoint esquecido ao resetar; a memória de células
        // visitadas fica na sessão para não reexplorar o mesmo.
        explorePolicy.clearWaypoint();
        exploreAnchorPos = null;
        exploring = false;
        eating = false;
        previousCombatSlot = -1;
        camera.invalidate();
    }

    public void reset() {
        if (currentClient != null && currentClient.player != null) {
            LocalPlayer player = currentClient.player;
            if (player.isUsingItem()) player.releaseUsingItem();
            if (previousCombatSlot >= 0) {
                player.getInventory().setSelectedSlot(previousCombatSlot);
            }
        }
        currentTarget = null;
        controlsActive = false;
        brainState = BrainState.IDLE;
        basePos = null;
        cooldown = 0;
        targetBlacklist.clear();
        resetNavigationMemory();
        if (currentClient != null) {
            releaseAllKeys(currentClient);
        }
    }

    private Minecraft currentClient;
}
