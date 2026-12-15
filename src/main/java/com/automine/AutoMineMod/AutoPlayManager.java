package com.automine.AutoMineMod;

import com.automine.AutoMineMod.navigation.Targeting;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Modo idle do servidor (atrás de {@code -Dautomine.serverIdle=true}).
 *
 * <p>Pedido do Rodrigo em 2026-12-15: <b>sem spawn extra</b> e loot
 * <b>só de comida</b>. Este gerenciador não cria mob nenhum — apenas
 * observa o alvo que o jogador já está enfrentando e, quando ele
 * morre, concede comida (carne cozida, frango cozido, pão ou batata
 * assada). Nada de ferro/ouro/diamante, osso, teia, pólvora ou carne
 * podre como loot extra. Os drops naturais do jogo continuam sendo
 * do jogo; o mod não os suprime.
 */
public class AutoPlayManager {
    private static final Item[] FOOD_LOOT = {
            Items.COOKED_BEEF,
            Items.COOKED_CHICKEN,
            Items.BREAD,
            Items.BAKED_POTATO,
    };

    private final Map<UUID, LivingEntity> currentTargets = new HashMap<>();

    public void tick(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.isAlive() && !player.isSpectator()) {
                processPlayer(player);
            }
        }
    }

    private void processPlayer(ServerPlayer player) {
        UUID pid = player.getUUID();

        LivingEntity currentTarget = currentTargets.get(pid);
        if (currentTarget != null && !currentTarget.isAlive()) {
            grantFoodLoot(player, currentTarget);
            currentTargets.remove(pid);
            currentTarget = null;
        } else if (currentTarget != null && !isTargetValid(player, currentTarget)) {
            currentTargets.remove(pid);
            currentTarget = null;
        }

        if (currentTarget == null) {
            currentTarget = findBestTarget(player);
            if (currentTarget != null) {
                currentTargets.put(pid, currentTarget);
            }
        }
        // Sem spawn extra: se não há monstro, não acontece nada.
    }

    private boolean isTargetValid(ServerPlayer player, LivingEntity target) {
        // Manutenção também exige mesmo nível (caixa vertical de
        // 1 bloco) e linha de visão: atrás de parede, solta.
        return target.isAlive()
                && player.level().getEntity(target.getId()) != null
                && Targeting.withinTargetRange(player, target)
                && player.hasLineOfSight(target);
    }

    private LivingEntity findBestTarget(ServerPlayer player) {
        AABB box = Targeting.targetSearchBox(player);

        List<LivingEntity> list = player.level().getEntitiesOfClass(LivingEntity.class, box,
                e -> e != player && e.isAlive() && e instanceof Enemy && !Targeting.isAquatic(e));

        LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;
        for (LivingEntity e : list) {
            // Sem linha de visão não é alvo (atrás de parede).
            if (!player.hasLineOfSight(e)) continue;
            double d = player.distanceToSqr(e);
            double score = d;
            if (Targeting.isCreeper(e)) score += Targeting.CREEPER_TARGET_PENALTY;
            if (score < bestScore) {
                bestScore = score;
                best = e;
            }
        }
        return best;
    }

    /** Loot extra do mod: somente comida, 1–2 itens. */
    private void grantFoodLoot(ServerPlayer player, LivingEntity target) {
        if (!(target instanceof Enemy)) return;
        Item food = FOOD_LOOT[player.getRandom().nextInt(FOOD_LOOT.length)];
        int count = 1 + (player.getRandom().nextFloat() < 0.3f ? 1 : 0);
        giveLoot(player, new ItemStack(food, count));
    }

    private void giveLoot(ServerPlayer player, ItemStack stack) {
        if (player.getInventory().add(stack)) return;
        ItemEntity item = new ItemEntity(player.level(), player.getX(), player.getY() + 0.5, player.getZ(), stack);
        player.level().addFreshEntity(item);
    }

    public void reset() {
        currentTargets.clear();
    }
}
