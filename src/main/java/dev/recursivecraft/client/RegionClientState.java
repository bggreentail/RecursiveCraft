package dev.recursivecraft.client;

import dev.recursivecraft.network.RegionPayloads;
import dev.recursivecraft.runtime.RegionService;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 选区系统的**客户端状态**：服务端下发的选区缓存 + 本地框选预览 + 瞄准 + 底部提示文案。
 *
 * <p>分工：这里只存「画什么」用的东西；落盘、复核、删除全在 {@link RegionService}（服务端）。
 */
public final class RegionClientState {
    /** V1 的临时触发键：木棍。 */
    static final net.minecraft.world.item.Item TRIGGER = Items.STICK;
    /** 瞄准射线长度（格）：够长方便对远处的大选区，再远就只能走过去。 */
    private static final double AIM_RANGE = 32.0;
    private static final long RESULT_MS = 2_500L;
    private static final long RESULT_FAILED_MS = 4_000L;

    private static List<RegionService.Region> regions = List.of();
    private static RegionService.RegionType type = RegionService.RegionType.MINING;
    private static BlockPos pendingA;
    private static BlockPos pendingB;
    private static int aimIndex = -1;
    /** 准星命中的磁铁禁区（下标进 {@link #magnetZones}）；没命中为 -1。 */
    private static int magnetAimIndex = -1;
    private static String resultText;
    private static boolean resultFailed;
    private static long resultExpires;
    /**
     * 磁铁禁区（网络链接器升级里的「消磁区域」）镜像。
     *
     * <p>它和上面的选区不是同一份数据：那份设置跟着玩家手里的升级物品走，由
     * {@code NetworkLinkerUpgradeData#demagRegions} 持有，服务端单独下发
     * （{@code RegionPayloads.MagnetState}）。颜色用 {@code RegionType.MAGNET}（粉红）。
     */
    /**
     * 一条磁铁禁区镜像：区域本体 + 它在服务端 {@code demagRegions()} 列表里的**源下标**。
     *
     * <p>为什么要带源下标：镜像只含「本维度 + 启用中」的条目（服务端下发时过滤过），
     * 序号和那份设置里的原始下标对不上 —— 删除必须按源下标走，否则删错人。
     */
    public record Zone(RegionService.Region region, int source, String name, boolean enabled) {
        /** 名字可能为空（老数据 / 没命名过）。 */
        boolean named() {
            return name != null && !name.isBlank();
        }
    }

    private static List<Zone> magnetZones = List.of();
    /**
     * 加速选区（时间瓶升级里的「加速选区」）镜像。
     *
     * <p>与 {@link #magnetZones} 完全同构：同一份 {@link Zone}、同一套渲染 / 瞄准 / 删除链路，
     * 只是数据源换成升级 NBT 的 {@code accel_regions}、颜色换成 {@code RegionType.ACCELERATION}（浅绿）。
     */
    private static List<Zone> accelZones = List.of();
    private static List<Zone> miningZones = List.of();
    private static int miningAimIndex=-1;
    private static boolean miningSelecting;
    /** 准星命中的加速选区（下标进 {@link #accelZones}）；没命中为 -1。 */
    private static int accelAimIndex = -1;
    /**
     * 框选预览用的颜色。
     *
     * <p>木棍那套跟着 {@link #type()} 走；磁铁禁区那条链路（终端「消磁区域管理」里点
     * 「进入世界框选」）会临时切成 {@code MAGNET}（粉红），退出选区模式时还原。
     */
    private static RegionService.RegionType preview = RegionService.RegionType.MINING;

    private RegionClientState() {
    }

    /* ===================== 服务端下发 ===================== */

    static void receive(RegionPayloads.State state) {
        String dimension = currentDimension();
        List<RegionService.Region> list = new java.util.ArrayList<>(state.regions().size());
        for (RegionPayloads.Entry entry : state.regions()) {
            // 只留当前维度的：跨维度的选区不画，也不参与瞄准。
            if (dimension != null && !dimension.equals(entry.dimension())) continue;
            list.add(RegionService.fromEntry(entry));
        }
        regions = List.copyOf(list);
        aimIndex = -1;
        // 全量到了 = 刚才那次「确定」服务端收下了 → 这才响"建成"那一记（发出时不响）
        settleCreate(true);
    }

    private static boolean awaitingCreate;

    /** 客户端发出「确定选区」：压住成功音，等回包。 */
    static void markAwaitingCreate() {
        awaitingCreate = true;
    }

    private static void settleCreate(boolean created) {
        if (!awaitingCreate) return;
        awaitingCreate = false;
        if (created) RegionSounds.confirm();
        else RegionSounds.refuse();
    }

    static void feedback(String text, boolean failed) {
        resultText = text;
        resultFailed = failed;
        resultExpires = System.currentTimeMillis() + (failed ? RESULT_FAILED_MS : RESULT_MS);
        if (failed) settleCreate(false);
    }

    /** 服务端下发磁铁禁区时刷新镜像（只留当前维度的）。 */
    public static void receiveMagnet(RegionPayloads.MagnetState state) {
        String dimension = currentDimension();
        List<Zone> list = new java.util.ArrayList<>(state.regions().size());
        for (RegionPayloads.Entry entry : state.regions()) {
            if (dimension != null && !dimension.equals(entry.dimension())) continue;
            list.add(new Zone(RegionService.fromEntry(entry), entry.source(), entry.name(), entry.enabled()));
        }
        magnetZones = List.copyOf(list);
        magnetAimIndex = -1;
    }

    /** 磁铁禁区镜像（世界渲染与瞄准共用这一份）。 */
    public static List<Zone> magnetZones() {
        return magnetZones;
    }

    /** 服务端下发加速选区时刷新镜像（只留当前维度的）。 */
    public static void receiveAccel(RegionPayloads.AccelState state) {
        String dimension = currentDimension();
        List<Zone> list = new java.util.ArrayList<>(state.regions().size());
        for (RegionPayloads.Entry entry : state.regions()) {
            if (dimension != null && !dimension.equals(entry.dimension())) continue;
            list.add(new Zone(RegionService.fromEntry(entry), entry.source(), entry.name(), entry.enabled()));
        }
        accelZones = List.copyOf(list);
        accelAimIndex = -1;
    }

    public static void receiveMining(RegionPayloads.MiningState state) {
        String dimension = currentDimension();
        List<Zone> list = new java.util.ArrayList<>(state.regions().size());
        for (RegionPayloads.Entry entry : state.regions()) {
            if (dimension != null && !dimension.equals(entry.dimension())) continue;
            list.add(new Zone(RegionService.fromEntry(entry), entry.source(), entry.name(), entry.enabled()));
        }
        miningZones = List.copyOf(list);
        miningAimIndex = -1;
    }

    /** 加速选区镜像（世界渲染与瞄准共用这一份）。 */
    public static List<Zone> accelZones() {
        return accelZones;
    }

    public static List<Zone> miningZones() {
        return miningZones;
    }

    /** 准星命中的加速选区；没命中返回 {@code null}。 */
    public static Zone accelAimed() {
        return accelAimIndex >= 0 && accelAimIndex < accelZones.size()
                ? accelZones.get(accelAimIndex) : null;
    }

    public static Zone miningAimed() {
        return miningAimIndex >= 0 && miningAimIndex < miningZones.size()
                ? miningZones.get(miningAimIndex) : null;
    }

    /** 加速选区的瞄准下标（世界渲染要靠它做"对准变白"）。 */
    public static int accelAimIndex() {
        return accelAimIndex;
    }

    public static int miningAimIndex() {
        return miningAimIndex;
    }

    static void clear() {
        regions = List.of();
        magnetZones = List.of();
        accelZones = List.of();
        miningZones = List.of();
        pendingA = null;
        pendingB = null;
        aimIndex = -1;
        magnetAimIndex = -1;
        accelAimIndex = -1;
        miningAimIndex = -1;
        demagnetSelecting = false;
        accelSelecting = false;
        miningSelecting = false;
        managingFeature = "";
        regionFeature = "demagnet";
        resultText = null;
        awaitingCreate = false;
    }

    private static String currentDimension() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level == null ? null : mc.level.dimension().location().toString();
    }

    /* ===================== 本地框选 ===================== */

    public static List<RegionService.Region> regions() {
        return regions;
    }

    static RegionService.RegionType type() {
        return type;
    }

    /** 框选预览的颜色（木棍流程 = 当前类型；磁铁禁区流程 = 粉红）。 */
    static RegionService.RegionType previewType() {
        if (isMiningSelecting()) return RegionService.RegionType.MINING_UPGRADE;
        if (isAccelSelecting()) return RegionService.RegionType.ACCELERATION;
        return isDemagnetSelecting() ? RegionService.RegionType.MAGNET : type;
    }

    /** 由 {@code TerminalFeaturesClient} 设置的「正在框磁铁禁区」标记。 */
    private static boolean demagnetSelecting;

    static boolean isDemagnetSelecting() {
        return demagnetSelecting;
    }

    public static void setDemagnetSelecting(boolean value) {
        demagnetSelecting = value;
    }

    /** 由 {@code TerminalFeaturesClient} 设置的「正在框加速选区」标记。 */
    private static boolean accelSelecting;

    static boolean isAccelSelecting() {
        return accelSelecting;
    }

    static boolean isMiningSelecting() {
        return miningSelecting;
    }

    public static void setAccelSelecting(boolean value) {
        accelSelecting = value;
    }

    public static void setMiningSelecting(boolean value) {
        miningSelecting = value;
    }

    /**
     * 当前在操作的那份「终端选区列表」的 feature 名（{@code demagnet} / {@code accel_region}）。
     *
     * <p>世界框选、Delete 二次确认、重命名都要按它发包 —— 两份列表的服务端动作虽然同名
     * （begin/create/point/toggle/rename/remove），但落在<b>不同的 NBT 列表</b>上，
     * 发错 feature 就是改错那一份。默认值是磁铁禁区（历史行为）。
     */
    private static String regionFeature = "demagnet";

    public static String regionFeature() {
        return regionFeature;
    }

    /**
     * 「显示所有选区」（{@code /recursivecraft showregions}）—— 打开后三份列表（玩家级 /
     * 磁铁禁区 / 加速选区）**不挑模式**一律画出。
     *
     * <p>规范 03 §2.C-17：可见性 = 可瞄准性，绑同一个开关。所以这里不只是渲染，
     * 瞄准也跟着放开（能看见就能删 —— 删除照样有二次确认，且只在这条指令开着时才有机会按到）。
     */
    private static boolean showAll;

    public static boolean showAll() {
        return showAll;
    }

    public static void setShowAll(boolean value) {
        showAll = value;
    }

    /**
     * 「世界管理」模式：从**管理列表**里点进去的那种 —— 只显示该类别、可以瞄准（中键设置 / Delete 删），
     * 但**不做框选**（那是「创建选区」那条路的事）。
     *
     * <p>为什么要有它：列表页能改开关 / 改名 / 删除，但看不到这些框在世界的哪里；
     * 而选区模式又带着「框选」那套手势。世界管理正好是中间那一档：只看、只改，不画新框。
     *
     * <p>取值 {@code "demagnet"} / {@code "accel_region"} / 空串（没在管理）。
     */
    private static String managingFeature = "";

    public static String managingFeature() {
        return managingFeature;
    }

    public static boolean isManaging(String feature) {
        return feature != null && feature.equals(managingFeature);
    }

    public static void setManaging(String feature) {
        managingFeature = feature == null ? "" : feature;
    }

    public static void setRegionFeature(String feature) {
        if (feature != null && !feature.isBlank()) regionFeature = feature;
    }

    /** 这份 feature 是不是终端选区列表那条链路（磁铁禁区 / 加速选区共用）。 */
    public static boolean isRegionFeature(String feature) {
        return "demagnet".equals(feature) || "accel_region".equals(feature) || "mining_region".equals(feature);
    }

    static void cycleType() {
        type = type.next();
        feedback(net.minecraft.network.chat.Component.translatable(
                "message.recursivecraft.region_type", type.label()).getString(), false);
    }

    static BlockPos pendingA() {
        return pendingA;
    }

    static BlockPos pendingB() {
        return pendingB;
    }

    /** 左键点方块：第一下记第一个角，第二下记第二个角，第三下重新开始框。 */
    public static void clickCorner(BlockPos pos) {
        if (pendingA == null) setCornerA(pos);
        else if (pendingB == null) setCornerB(pos);
        else setCornerA(pos);
    }

    /**
     * 记**第一角**（左键点方块）。
     *
     * <p>两角是**两个独立槽位**，谁先选都行：右键点方块记第二角，左右顺序可以调换，
     * 最后按两角的 min/max 归一化成矩形。
     */
    public static void setCornerA(BlockPos pos) {
        if (pos == null) return;
        pendingA = pos.immutable();
        aimIndex = -1;
        RegionSounds.corner();
    }

    /** 记**第二角**（右键点方块）。 */
    public static void setCornerB(BlockPos pos) {
        if (pos == null) return;
        pendingB = pos.immutable();
        aimIndex = -1;
        RegionSounds.corner();
    }

    public static void clearPending() {
        pendingA = null;
        pendingB = null;
    }

    public static boolean hasPending() {
        return pendingA != null && pendingB != null;
    }

    /** 框选预览的另一头：没点第二下时跟光标走（和投影工具同一套手感）。 */
    /** 准星下的方块（没有就返回 {@code null}）。 */
    public static BlockPos cursorBlock() {
        return ProjectionTargeting.selectionCursor(Minecraft.getInstance());
    }

    public static boolean previewActive() {
        if (!isDemagnetSelecting() && !isAccelSelecting() && !isMiningSelecting() && !holdingTrigger()) return false;
        return pendingA != null || pendingB != null;
    }

    /**
     * 预览用的两个角：已定的用已定的，**没定的跟着准星走**（和投影工具同一套手感）。
     *
     * <p>两个角都没定时不画；指向空气时使用射线终点，未定角持续跟随，且不写入已定角。
     */
    public static BlockPos[] previewCorners() {
        Minecraft mc=Minecraft.getInstance();
        if(mc.player==null || mc.level==null)return null;
        BlockPos live=cursorBlock();
        return SelectionPreview.corners(pendingA,pendingB,live);
    }

    /* ===================== 瞄准 ===================== */

    public static int aimIndex() {
        return aimIndex;
    }

    /** 准星命中的磁铁禁区（要删就删它）；没命中返回 {@code null}。 */
    public static Zone magnetAimed() {
        return magnetAimIndex >= 0 && magnetAimIndex < magnetZones.size()
                ? magnetZones.get(magnetAimIndex) : null;
    }

    /** 磁铁禁区的瞄准下标（世界渲染要靠它做"对准变白"）。 */
    public static int magnetAimIndex() {
        return magnetAimIndex;
    }

    /**
     * 每帧算一次：准星射线（被方块挡住就截断）与各选区求交，取最近的一个。
     *
     * <p>两份列表（本模组选区 / 磁铁禁区）各求一次最近，**最后只留更近的那一个**：
     * 准星一次只瞄一个东西，删除也好提示也好都不能含糊。
     *
     * <p>现在是**三份**（本模组选区 / 磁铁禁区 / 加速选区），规则不变：各求各的最近，
     * 最后只留全局最近的那一条。
     *
     * <p>磁铁禁区**只在消磁选区模式里参与瞄准**：它日常在世界上是不可见的
     * （见 {@code RegionRenderer}），能瞄到却看不到就等于让玩家盲删。
     */
    public static void updateAim() {
        // 瞄准变化要响一声「选中了」：先记下上一次，算完再比（只在「没瞄到 → 瞄到」或换了一条时响）
        int beforeAim = aimIndex, beforeMagnet = magnetAimIndex, beforeAccel = accelAimIndex, beforeMining = miningAimIndex;
        aimIndex = -1;
        magnetAimIndex = -1;
        accelAimIndex = -1;
        miningAimIndex = -1;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        // 可见性 = 可瞄准性（规范 03 §2.C-17）：模式内可见，或 /recursivecraft showregions 开着时一律可见
        boolean magnetVisible = magnetVisible();
        boolean accelVisible = accelVisible();
        if (regions.isEmpty() && (!magnetVisible || magnetZones.isEmpty())
                && (!accelVisible || accelZones.isEmpty()) && (!miningVisible() || miningZones.isEmpty())) return;
        Vec3 eye = mc.player.getEyePosition(1.0F);
        double reach = AIM_RANGE;
        HitResult hit = mc.player.pick(AIM_RANGE, 0.0F, false);
        if (hit.getType() != HitResult.Type.MISS) {
            reach = Math.min(reach, hit.getLocation().distanceTo(eye));
        }
        Vec3 end = eye.add(mc.player.getLookAngle().scale(reach));
        // 玩家级选区：进了终端选区模式就不参与瞄准（**可见性 = 可瞄准性**，规范 03 §2.C-17：
        // 模式里看不见的，就不该能删）。`/recursivecraft showregions` 打开时照旧全都在。
        double best = Double.MAX_VALUE;
        boolean terminalMode = isDemagnetSelecting() || isAccelSelecting() || isMiningSelecting();
        if (!terminalMode || showAll) {
            for (int index = 0; index < regions.size(); index++) {
                double distance = hitDistance(regions.get(index).box(), eye, end, mc.player.position());
                if (distance < 0) continue;
                if (distance < best) {
                    best = distance;
                    aimIndex = index;
                }
            }
        }
        double bestMagnet = Double.MAX_VALUE;
        if (magnetVisible) {
            for (int index = 0; index < magnetZones.size(); index++) {
                double distance = hitDistance(magnetZones.get(index).region().box(), eye, end, mc.player.position());
                if (distance < 0) continue;
                if (distance < bestMagnet) {
                    bestMagnet = distance;
                    magnetAimIndex = index;
                }
            }
        }
        double bestAccel = Double.MAX_VALUE;
        if (accelVisible) {
            for (int index = 0; index < accelZones.size(); index++) {
                double distance = hitDistance(accelZones.get(index).region().box(), eye, end, mc.player.position());
                if (distance < 0) continue;
                if (distance < bestAccel) {
                    bestAccel = distance;
                    accelAimIndex = index;
                }
            }
        }
        double bestMining = Double.MAX_VALUE;
        if (miningVisible()) {
            for (int index = 0; index < miningZones.size(); index++) {
                double distance = hitDistance(miningZones.get(index).region().box(), eye, end, mc.player.position());
                if (distance < 0) continue;
                if (distance < bestMining) {
                    bestMining = distance;
                    miningAimIndex = index;
                }
            }
        }
        // 命中多份时只留**全局最近**的那一条（射线不可能同时"最先"打到两个盒子）
        double nearest=Math.min(Math.min(best,bestMagnet),Math.min(bestAccel,bestMining));
        if(best!=nearest)aimIndex=-1;
        if(bestMagnet!=nearest||aimIndex>=0)magnetAimIndex=-1;
        if(bestAccel!=nearest||aimIndex>=0||magnetAimIndex>=0)accelAimIndex=-1;
        if(bestMining!=nearest||aimIndex>=0||magnetAimIndex>=0||accelAimIndex>=0)miningAimIndex=-1;
        if ((beforeAim!=aimIndex||beforeMagnet!=magnetAimIndex||beforeAccel!=accelAimIndex||beforeMining!=miningAimIndex)
                &&(aimIndex>=0||magnetAimIndex>=0||accelAimIndex>=0||miningAimIndex>=0)) {
            RegionSounds.pick();
        }
    }

    /** 射线与盒子求交的最近距离；打不到返回 {@code -1}。 */
    private static double hitDistance(AABB box, Vec3 eye, Vec3 end, Vec3 feet) {
        // Inside a large region, the exit face may be beyond reach or behind a block.
        if (box.contains(eye) || box.contains(feet)) return 0;
        Optional<Vec3> clip = box.inflate(0.02).clip(eye, end);
        return clip.isEmpty() ? -1 : clip.get().distanceToSqr(eye);
    }

    public static RegionService.Region aimed() {
        return aimIndex >= 0 && aimIndex < regions.size() ? regions.get(aimIndex) : null;
    }

    /* ===================== Shift + 滚轮 改形状 ===================== */

    /** 磁铁禁区这一份现在可不可见（可见 = 可瞄准 = 可改，规范 03 §2-17）。 */
    static boolean magnetVisible() {
        return isDemagnetSelecting() || showAll || isManaging("demagnet");
    }

    /** 加速选区这一份现在可不可见（同上）。 */
    static boolean accelVisible() {
        return isAccelSelecting() || showAll || isManaging("accel_region");
    }

    static boolean miningVisible() {
        return isMiningSelecting() || showAll || isManaging("mining_region");
    }

    /**
     * 玩家级选区（木棍那三类）现在可不可见 —— 与 {@code RegionRenderer} 同一条判据：
     * 进终端选区模式时只画那一类，{@code showregions} 打开时一律画。
     */
    static boolean plainVisible() {
        return showAll || (!isDemagnetSelecting() && !isAccelSelecting() && !isMiningSelecting());
    }

    /**
     * 一次「改形状」的目标：哪一份（{@code feature} 空串 = 玩家级）、源下标、以及那条选区。
     */
    public record ResizeTarget(String feature, int source, RegionService.Region region) {
    }

    public static ResizeTarget resizeTarget() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return null;
        Vec3 feet = mc.player.position();
        if (plainVisible() && aimIndex >= 0 && aimIndex < regions.size()
                && regions.get(aimIndex).box().contains(feet)) {
            return new ResizeTarget("", aimIndex, regions.get(aimIndex));
        }
        if (magnetVisible() && magnetAimIndex >= 0 && magnetAimIndex < magnetZones.size()
                && magnetZones.get(magnetAimIndex).region().box().contains(feet)) {
            Zone zone = magnetZones.get(magnetAimIndex);
            return new ResizeTarget("demagnet", zone.source(), zone.region());
        }
        if (accelVisible() && accelAimIndex >= 0 && accelAimIndex < accelZones.size()
                && accelZones.get(accelAimIndex).region().box().contains(feet)) {
            Zone zone = accelZones.get(accelAimIndex);
            return new ResizeTarget("accel_region", zone.source(), zone.region());
        }
        if (miningVisible() && miningAimIndex >= 0 && miningAimIndex < miningZones.size()
                && miningZones.get(miningAimIndex).region().box().contains(feet)) {
            Zone zone = miningZones.get(miningAimIndex);
            return new ResizeTarget("mining_region", zone.source(), zone.region());
        }
        ResizeTarget best = null;
        int bestBlocks = Integer.MAX_VALUE;
        if (plainVisible()) {
            for (int index = 0; index < regions.size(); index++) {
                RegionService.Region region = regions.get(index);
                if (!region.box().contains(feet) || region.blocks() >= bestBlocks) continue;
                best = new ResizeTarget("", index, region);
                bestBlocks = region.blocks();
            }
        }
        if (magnetVisible()) {
            for (Zone zone : magnetZones) {
                if (!zone.region().box().contains(feet) || zone.region().blocks() >= bestBlocks) continue;
                best = new ResizeTarget("demagnet", zone.source(), zone.region());
                bestBlocks = zone.region().blocks();
            }
        }
        if (accelVisible()) {
            for (Zone zone : accelZones) {
                if (!zone.region().box().contains(feet) || zone.region().blocks() >= bestBlocks) continue;
                best = new ResizeTarget("accel_region", zone.source(), zone.region());
                bestBlocks = zone.region().blocks();
            }
        }
        if (miningVisible()) {
            for (Zone zone : miningZones) {
                if (!zone.region().box().contains(feet) || zone.region().blocks() >= bestBlocks) continue;
                best = new ResizeTarget("mining_region", zone.source(), zone.region());
                bestBlocks = zone.region().blocks();
            }
        }
        return best;
    }

    static boolean insideAnyRegion() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return false;
        Vec3 feet = mc.player.position();
        if (pendingBoxContains(feet)) return true;
        if (plainVisible()) {
            for (RegionService.Region region : regions) {
                if (region.box().contains(feet)) return true;
            }
        }
        if (magnetVisible()) {
            for (Zone zone : magnetZones) {
                if (zone.region().box().contains(feet)) return true;
            }
        }
        if (accelVisible()) {
            for (Zone zone : accelZones) {
                if (zone.region().box().contains(feet)) return true;
            }
        }
        if (miningVisible()) {
            for (Zone zone : miningZones) {
                if (zone.region().box().contains(feet)) return true;
            }
        }
        return false;
    }

    /**
     * **创建中**（正在框、两角都已定但还没确定）的那个框，玩家在不在里面。
     */
    static boolean pendingBoxContains(Vec3 feet) {
        return pendingA != null && pendingB != null
                && RegionService.box(pendingA, pendingB).contains(feet);
    }

    /**
     * Shift + 滚轮 改**创建中**那个框：就地挪它的一个角，预览立刻跟手（确定时才发给服务端，
     * 上限照样在服务端复核）。两个角没定全、这一步不合法都返回 {@code false}。
     */
    static boolean resizePending(net.minecraft.core.Direction face, int delta) {
        if (pendingA == null || pendingB == null) return false;
        BlockPos[] next = RegionService.resized(pendingA, pendingB, face, delta, isMiningSelecting()?Integer.MAX_VALUE:RegionService.MAX_EDGE);
        if (next == null) return false;
        pendingA = next[0];
        pendingB = next[1];
        return true;
    }

    /**
     * 「面向哪个面」= 视线主轴的六选一（含上下）。
     *
     * <p>站在选区里朝东看 → 涨 / 缩的就是 +X 那一面；抬头看天花板 → 动的是顶面。
     */
    static net.minecraft.core.Direction facedFace(net.minecraft.world.entity.player.Player player) {
        Vec3 look = player.getViewVector(1.0F);
        double ax = Math.abs(look.x), ay = Math.abs(look.y), az = Math.abs(look.z);
        if (ax >= ay && ax >= az) {
            return look.x >= 0 ? net.minecraft.core.Direction.EAST : net.minecraft.core.Direction.WEST;
        }
        if (ay >= az) {
            return look.y >= 0 ? net.minecraft.core.Direction.UP : net.minecraft.core.Direction.DOWN;
        }
        return look.z >= 0 ? net.minecraft.core.Direction.SOUTH : net.minecraft.core.Direction.NORTH;
    }

    /* ===================== 底部提示 ===================== */

    /**
     * 底部提示条要画的两行 + 色块颜色；不显示时返回 {@code null}。
     *
     * <p>public 是给烟测夹具用的（夹具在 {@code dev.recursivecraft.dev} 包里，跨包断言要能读）。
     */
    public record Hint(String title, String body, int accent) { }

    /**
     * 当前该显示的提示。优先级：**刚发生的结果 &gt; 磁铁禁区框选中 &gt; 对准的选区 &gt; 手持木棍的选区模式**。
     *
     * <p>★ 结果必须排在**最前**：键位提示（磁铁选区 / 手持木棍）是常驻的，「已选第一角」这类
     * 即时反馈一旦被它压住就永远看不见（原来排最后，等于只在空手时才会显示）。
     *
     * <p>色块用那个选区的类型色（和立方体同色，不看字也知道操作的是哪个）；
     * 结果播报用绿/红（与顶部那套操作提示同一份配色）。
     */
    public static Hint hint() {
        long now = System.currentTimeMillis();
        if (resultText != null && now >= resultExpires) resultText = null;
        if (resultText != null) {
            return new Hint(tr(resultFailed ? "hint.failed" : "hint.done"), resultText,
                    resultFailed ? 0xFFD84F58 : 0xFF35B875);
        }

        // 「对准：磁铁禁区·名字」），正文顺手把「能删」说出来；没压到就报键位。
        if (isDemagnetSelecting()) {
            Zone aimedZone = magnetAimed();
            if (aimedZone != null) {
                return new Hint(aimedZone.named()
                                ? tr("hint.magnet_aim_named", aimedZone.name())
                                : tr("hint.magnet_aim"),
                        tr("hint.magnet_aim_delete"),
                        RegionService.RegionType.MAGNET.color());
            }
            return new Hint(tr("hint.magnet_mode"),
                    tr(hasPending() ? "hint.magnet_pending" : "hint.magnet_selecting"),
                    RegionService.RegionType.MAGNET.color());
        }
        // 加速选区框选中：与磁铁禁区同一套提示，只把名字与色块换成浅绿那一档
        if (isAccelSelecting()) {
            Zone aimedZone = accelAimed();
            if (aimedZone != null) {
                return new Hint(aimedZone.named()
                                ? tr("hint.accel_aim_named", aimedZone.name())
                                : tr("hint.accel_aim"),
                        tr("hint.accel_aim_delete"),
                        RegionService.RegionType.ACCELERATION.color());
            }
            return new Hint(tr("hint.accel_mode"),
                    tr(hasPending() ? "hint.accel_pending" : "hint.accel_selecting"),
                    RegionService.RegionType.ACCELERATION.color());
        }
        Zone accelZone = accelAimed();
        if (accelZone != null) {
            return new Hint(accelZone.named() ? tr("hint.accel_aim_named", accelZone.name())
                            : tr("hint.accel_aim"),
                    tr("hint.accel_aim_body"),
                    RegionService.RegionType.ACCELERATION.color());
        }
        if(isMiningSelecting()||isManaging("mining_region")||miningAimed()!=null){var z=miningAimed();return new Hint(z==null?"挖掘选区":z.name(),isMiningSelecting()?"左键角一 · 右键角二 · 回车确认 · 中键设置 · ESC 退出":"中键设置 · Delete 删除 · Ctrl+空格 开关",RegionService.RegionType.MINING_UPGRADE.color());}
        // 世界管理（从列表点进来）：没有框选手势，只报「能干什么」
        if (!managingFeature.isEmpty()) {
            boolean accel = isManaging("accel_region");
            return new Hint(tr(accel ? "hint.accel_manage_mode" : "hint.magnet_manage_mode"),
                    tr("hint.manage_body"),
                    accel ? RegionService.RegionType.ACCELERATION.color()
                            : RegionService.RegionType.MAGNET.color());
        }
        Zone zone = magnetAimed();
        if (zone != null) {
            // 对准哪个禁区要说清楚：带上它的名字（没命名过的老数据退化成不带名字那版）
            return new Hint(zone.named() ? tr("hint.magnet_aim_named", zone.name())
                            : tr("hint.magnet_aim"),
                    tr("hint.magnet_aim_body"),
                    RegionService.RegionType.MAGNET.color());
        }
        RegionService.Region aimed = aimed();
        if (aimed != null) {
            return new Hint(tr("hint.aim", aimed.type().label()),
                    tr("hint.aim_body"), aimed.type().color());
        }
        if (holdingTrigger()) {
            return new Hint(tr("hint.mode", type.label()),
                    tr(hasPending() ? "hint.pending" : "hint.selecting"), type.color());
        }
        return null;
    }

    private static String tr(String key, Object... args) {
        return net.minecraft.network.chat.Component.translatable(
                "gui.recursivecraft.region." + key, args).getString();
    }

    static boolean holdingTrigger() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return false;
        return isTrigger(mc.player.getMainHandItem()) || isTrigger(mc.player.getOffhandItem());
    }

    static boolean isTrigger(ItemStack stack) {
        return !stack.isEmpty() && stack.is(TRIGGER);
    }
}
