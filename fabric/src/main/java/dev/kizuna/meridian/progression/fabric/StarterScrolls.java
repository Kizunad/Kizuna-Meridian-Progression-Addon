package dev.kizuna.meridian.progression.fabric;

import dev.kizuna.meridian.origin.fabric.Origins;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/**
 * 出身标配：选定出身就给内观残卷、聚气残卷各一本。给卷本身是数据：不显示的进度
 * {@code meridian_progression:starter_scrolls}，条件是 {@code meridian_origin:chosen}（任意出身，以后新加的也算），
 * 奖励战利品表 {@code meridian_progression:starter_scrolls}；背包满时原版把奖励掉在脚下。进度只完成一次，
 * 重选出身、死亡重生、重新登录都不再给。
 *
 * <p>这里只管老存档补发：进服、出身读到以后，已选出身而这条进度还没完成的，替他完成一次（照发奖励）；
 * 内观和聚气都已经读过的不发，进度也不动。出身模组是硬依赖。</p>
 */
final class StarterScrolls {
    static final Identifier ADVANCEMENT = Identifier.fromNamespaceAndPath("meridian_progression", "starter_scrolls");

    private StarterScrolls() {
    }

    static void register() {
        Origins.READY.register((player, origin) -> {
            if (origin.isPresent()) {
                backfill(player);
            }
        });
    }

    /** 已选出身、标配进度没完成、内观和聚气没有都读过：补完成这条进度，奖励照发。 */
    static void backfill(ServerPlayer player) {
        var holder = player.level().getServer().getAdvancements().get(ADVANCEMENT);
        if (holder == null) {
            return;
        }
        var advancements = player.getAdvancements();
        var progress = advancements.getOrStartProgress(holder);
        if (progress.isDone()) {
            return;
        }
        var read = ProgressionFabric.progress(player);
        if (read.isEmpty() || read.get().getInnerVisionScrollRead() && read.get().getGatheringScrollRead()) {
            // 读不到身体进度时这次不补，下次进服再看；两卷都读过就不发。
            return;
        }
        for (String criterion : progress.getRemainingCriteria()) {
            advancements.award(holder, criterion);
        }
    }
}
