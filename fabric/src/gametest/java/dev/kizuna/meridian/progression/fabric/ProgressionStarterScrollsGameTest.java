package dev.kizuna.meridian.progression.fabric;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.kizuna.meridian.origin.fabric.Origins;
import dev.kizuna.meridian.technique.fabric.testing.RecordingConnection;
import dev.kizuna.meridian.technique.fabric.testing.TestPlayers;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;

/**
 * 出身标配：选定出身就给内观残卷、聚气残卷各一本；每个出身都给，重选、重登不重复给，背包满时掉在脚下；
 * 老存档（已选出身、标配进度没完成）进服补一次，内观和聚气都已读过的不补。
 * 测试跑在完整装配里，出身取自数据包里的全部正式出身（剧情的三个），以后新加的也在其中。
 */
public final class ProgressionStarterScrollsGameTest {
    private static final int TIMEOUT = 1200;
    private static final int WAIT_TICKS = 200;
    private static final int RELOG_GAP_TICKS = 3;
    private static final int NAME_ID_LENGTH = 8;
    private static final int MIN_ORIGINS = 3;
    private static final double PICKUP_REACH = 3;
    private static final String SET = "meridian debug origin set ";
    /** 出身模组发过 READY 的玩家：身体和出身都读到了，补发也已经跑过。 */
    private static final Set<UUID> READY = ConcurrentHashMap.newKeySet();

    static {
        Origins.READY.register((player, origin) -> READY.add(player.getUUID()));
    }

    @GameTest(maxTicks = TIMEOUT)
    public void everyOriginGivesBothScrollsOnce(GameTestHelper context) {
        // 每个出身一名新玩家：选定后两卷各一本；同一出身再定一次、退出重进都不多给。
        List<Identifier> origins = new ArrayList<>(Origins.all().keySet());
        context.assertTrue(origins.size() >= MIN_ORIGINS, "数据包里的出身少于三个：" + origins);
        nextOrigin(context, origins, 0);
    }

    private static void nextOrigin(GameTestHelper context, List<Identifier> origins, int index) {
        if (index == origins.size()) {
            context.succeed();
            return;
        }
        Identifier origin = origins.get(index);
        UUID id = UUID.randomUUID();
        login(context, id, first -> {
            choose(context, first, origin);
            expectScrolls(context, first.player, 1, origin + " 选定后");
            context.assertTrue(done(context, first.player), origin + " 选定后标配进度没完成");
            choose(context, first, origin);
            expectScrolls(context, first.player, 1, origin + " 再定一次后");
            first.close();
            context.runAfterDelay(RELOG_GAP_TICKS, () -> login(context, id, second -> {
                expectScrolls(context, second.player, 1, origin + " 重登后");
                second.close();
                nextOrigin(context, origins, index + 1);
            }));
        });
    }

    @GameTest(maxTicks = TIMEOUT)
    public void fullInventoryDropsScrollsAtFeet(GameTestHelper context) {
        // 背包塞满再选出身：两卷照原版进度奖励的规矩掉在脚下。
        login(context, UUID.randomUUID(), fixture -> {
            var inventory = fixture.player.getInventory();
            for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
                inventory.setItem(slot, new ItemStack(Items.STONE, Items.STONE.getDefaultMaxStackSize()));
            }
            choose(context, fixture, Origins.all().keySet().iterator().next());
            expectScrolls(context, fixture.player, 0, "背包满时");
            var dropped = context.getLevel().getEntitiesOfClass(ItemEntity.class,
                    fixture.player.getBoundingBox().inflate(PICKUP_REACH));
            for (Item scroll : List.of(ProgressionItems.INNER_VISION_SCROLL, ProgressionItems.GATHERING_SCROLL)) {
                long count = dropped.stream().filter(item -> item.getItem().is(scroll)).count();
                context.assertTrue(count == 1, "脚下的 " + scroll + " 不是一本：" + count);
            }
            dropped.forEach(ItemEntity::discard);
            inventory.clearContent();
            fixture.close();
            context.succeed();
        });
    }

    @GameTest(maxTicks = TIMEOUT)
    public void oldSaveBackfillsOnceOnJoin(GameTestHelper context) {
        // 老存档：已选出身、标配进度没完成、背包里没有卷；进服补一次，再进服不再补。
        UUID id = UUID.randomUUID();
        oldSave(context, id, false, () -> login(context, id, second -> {
            expectScrolls(context, second.player, 1, "老存档进服后");
            context.assertTrue(done(context, second.player), "老存档补发后标配进度没完成");
            second.close();
            context.runAfterDelay(RELOG_GAP_TICKS, () -> login(context, id, third -> {
                expectScrolls(context, third.player, 1, "补发后再进服");
                third.close();
                context.succeed();
            }));
        }));
    }

    @GameTest(maxTicks = TIMEOUT)
    public void oldSaveWithBothScrollsReadGetsNothing(GameTestHelper context) {
        // 老存档里内观和聚气都已读过：进服不补，进度也不动。
        UUID id = UUID.randomUUID();
        oldSave(context, id, true, () -> login(context, id, second -> {
            expectScrolls(context, second.player, 0, "两卷都读过的老存档进服后");
            context.assertTrue(!done(context, second.player), "两卷都读过却完成了标配进度");
            second.close();
            context.succeed();
        }));
    }

    @GameTest(maxTicks = TIMEOUT)
    public void progressReadOffTheServerThreadFailsLoudly(GameTestHelper context) {
        // 读进度的前提（主线程、宿主已接线、宿主给出进度）不成立是接线错误：明确报错，不当成「这次读不到」。
        var id = UUID.randomUUID();
        login(context, id, fixture -> {
            var offThread = CompletableFuture.supplyAsync(() -> ProgressionFabric.progress(fixture.player));
            try {
                offThread.join();
            } catch (CompletionException expected) {
                context.assertTrue(expected.getCause() instanceof IllegalStateException,
                        "非主线程读进度报错的类型不对：" + expected.getCause());
                fixture.close();
                context.succeed();
                return;
            }
            fixture.close();
            throw context.assertionException(Component.literal("非主线程读进度没有报错，接线错误被吞掉了"));
        });
    }

    /** 造一个老存档：选定出身，再撤掉标配进度、清空背包，按需把全部残卷记成读过，下线。 */
    private static void oldSave(GameTestHelper context, UUID id, boolean bothRead, Runnable next) {
        login(context, id, first -> {
            choose(context, first, Origins.all().keySet().iterator().next());
            var player = first.player;
            var holder = advancement(context);
            for (String criterion : player.getAdvancements().getOrStartProgress(holder).getCompletedCriteria()) {
                player.getAdvancements().revoke(holder, criterion);
            }
            player.getInventory().clearContent();
            context.assertTrue(!done(context, player), "撤不掉标配进度");
            if (bothRead) {
                command(context, "meridian progression unlock " + player.getScoreboardName());
                var read = ProgressionFabric.progress(player);
                context.assertTrue(read.getInnerVisionScrollRead() && read.getGatheringScrollRead(), "解锁没写进身体");
            }
            first.close();
            context.runAfterDelay(RELOG_GAP_TICKS, next);
        });
    }

    private static void login(GameTestHelper context, UUID id, java.util.function.Consumer<TestPlayer> next) {
        // 进服后等出身模组发 READY（身体读到、补发跑过）再往下走。
        READY.remove(id);
        var fixture = new TestPlayer(context, id);
        await(context, WAIT_TICKS, () -> READY.contains(id), "出身一直没有读到", () -> next.accept(fixture));
    }

    private static void choose(GameTestHelper context, TestPlayer fixture, Identifier origin) {
        // 调试指令直接定出身，与界面选定走同一个「定下」入口，照常触发 meridian_origin:chosen。
        command(context, SET + fixture.player.getScoreboardName() + " " + origin);
        context.assertTrue(Origins.chosen(fixture.player).map(chosen -> chosen.id().equals(origin)).orElse(false),
                "没有定下出身 " + origin);
    }

    private static void command(GameTestHelper context, String command) {
        var server = context.getLevel().getServer();
        try {
            int result = server.getCommands().getDispatcher().execute(command, server.createCommandSourceStack());
            context.assertTrue(result > 0, "指令没成：" + command);
        } catch (CommandSyntaxException error) {
            throw context.assertionException(Component.literal("指令出错：" + command + " " + error.getMessage()));
        }
    }

    private static void expectScrolls(GameTestHelper context, ServerPlayer player, int count, String when) {
        var inventory = player.getInventory();
        int vision = inventory.countItem(ProgressionItems.INNER_VISION_SCROLL);
        int gathering = inventory.countItem(ProgressionItems.GATHERING_SCROLL);
        context.assertTrue(vision == count && gathering == count,
                when + "内观残卷 " + vision + " 本、聚气残卷 " + gathering + " 本，应各 " + count + " 本");
    }

    private static AdvancementHolder advancement(GameTestHelper context) {
        AdvancementHolder holder = context.getLevel().getServer().getAdvancements().get(StarterScrolls.ADVANCEMENT);
        if (holder == null) {
            throw new AssertionError("标配进度没有加载：" + StarterScrolls.ADVANCEMENT);
        }
        return holder;
    }

    private static boolean done(GameTestHelper context, ServerPlayer player) {
        return player.getAdvancements().getOrStartProgress(advancement(context)).isDone();
    }

    private static void await(GameTestHelper context, int ticks, BooleanSupplier condition, String failure,
                              Runnable next) {
        // 每 tick 看一次，条件满足就往下走，到期还不满足就失败。
        if (condition.getAsBoolean()) {
            next.run();
        } else if (ticks == 0) {
            throw context.assertionException(Component.literal(failure));
        } else {
            context.runAfterDelay(1, () -> await(context, ticks - 1, condition, failure, next));
        }
    }

    /** 经过真实登录与频道协商的测试玩家（同出身仓的夹具）；同一个 UUID 再建一个就是退出重进。 */
    private static final class TestPlayer implements AutoCloseable {
        final ServerPlayer player;
        final RecordingConnection connection;

        TestPlayer(GameTestHelper context, UUID id) {
            var world = context.getLevel();
            var profile = new GameProfile(id, "starter_" + id.toString().substring(0, NAME_ID_LENGTH));
            player = new ServerPlayer(world.getServer(), world, profile, ClientInformation.createDefault());
            // Human 每 tick 检查必装 UI 接收通道，缺少时会暂停身体；出身候选的通道也声明上。
            connection = new RecordingConnection(List.of(Identifier.parse("meridian:body_view"),
                    Identifier.parse("meridian:gathering_response"), Identifier.parse("meridian:opening_response"),
                    Identifier.parse("meridian_progression:event"), Identifier.parse("kizuna_players_animation:play"),
                    Identifier.parse("kizuna_players_animation:stop"), Identifier.parse("meridian_origin:offer")));
            TestPlayers.logIn(player, connection);
            // 生存模式：创造模式背包满时原版直接吞掉新物品，测不到掉在脚下。
            player.setGameMode(GameType.SURVIVAL);
            player.setNoGravity(true /* noGravity */);
        }

        @Override
        public void close() {
            // 真实断线入口：存档、身体宿主撤销认领、从在线列表移除。
            connection.disconnectFromClient();
        }
    }
}
