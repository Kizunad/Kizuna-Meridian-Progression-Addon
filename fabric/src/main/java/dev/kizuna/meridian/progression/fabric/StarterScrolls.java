package dev.kizuna.meridian.progression.fabric;

import dev.kizuna.meridian.origin.fabric.Origins;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/**
 * 出身标配：选定出身就给内观残卷、聚气残卷各一本，另给一本《炁脉札记》（12-04 用户定并入标配）。给卷本身是数据：不显示的进度
 * {@code meridian_progression:starter_scrolls}，条件是 {@code meridian_origin:chosen}（任意出身，以后新加的也算），
 * 奖励战利品表 {@code meridian_progression:starter_scrolls}；背包满时原版把奖励掉在脚下。进度只完成一次，
 * 重选出身、死亡重生、重新登录都不再给。札记单独一条进度 {@code meridian_progression:starter_notes}、单独一张表，
 * 这样并入以前就选过出身的老存档也能单独补札记，内观和聚气不跟着重发。
 *
 * <p>这里只管老存档补发：进服、出身读到以后，已选出身而这条进度还没完成的，替他完成一次（照发奖励）；
 * 内观和聚气都已经读过的不发，进度也不动。札记同理：已选出身、札记进度没完成、札记没读过的，补一本。出身模组是硬依赖。</p>
 */
final class StarterScrolls {
    static final Identifier ADVANCEMENT = Identifier.fromNamespaceAndPath("meridian_progression", "starter_scrolls");
    static final Identifier NOTES_ADVANCEMENT = Identifier.fromNamespaceAndPath("meridian_progression", "starter_notes");

    private StarterScrolls() {
    }

    static void register() {
        Origins.READY.register((player, origin) -> {
            if (origin.isPresent()) {
                backfill(player);
            }
        });
    }

    /** 已选出身、标配进度没完成、内观和聚气没有都读过：补完成这条进度，奖励照发。札记那条单独看札记读没读过。 */
    static void backfill(ServerPlayer player) {
        // 出身读到身体以后才通知，这时身体进度一定读得到。
        var progress = ProgressionFabric.progress(player);
        award(player, ADVANCEMENT, !(progress.getInnerVisionScrollRead() && progress.getGatheringScrollRead()));
        award(player, NOTES_ADVANCEMENT, !progress.getQiNotesRead());
    }

    private static void award(ServerPlayer player, Identifier id, boolean needed) {
        // 进度没加载、已完成或这几卷都读过，就不动。
        var holder = player.level().getServer().getAdvancements().get(id);
        if (holder == null || !needed) {
            return;
        }
        var advancements = player.getAdvancements();
        var progress = advancements.getOrStartProgress(holder);
        if (progress.isDone()) {
            return;
        }
        for (String criterion : progress.getRemainingCriteria()) {
            advancements.award(holder, criterion);
        }
    }
}
