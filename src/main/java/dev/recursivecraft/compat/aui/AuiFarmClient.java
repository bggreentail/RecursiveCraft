package dev.recursivecraft.compat.aui;

import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.screen.ApricityContainerScreen;
import dev.recursivecraft.content.AutoFarmBlockEntity;
import dev.recursivecraft.network.AutoFarmUiPayloads;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 自动种植站 AUI 页面的客户端数据桥。
 *
 * <p><b>方向只有一个：</b>Java 写 DOM，页面 JS 只做本地交互（页签/筛选/选中）。AUI 的
 * Rhino 脚本无法被 Java 直接调用，所以双向都靠 DOM 属性当契约——下行是各元素的
 * textContent / class / data-* 属性，上行只有 {@code #root[data-act]}（运行、重置意图）
 * 与 {@code #root[data-sel]}（当前选中的床号）。
 *
 * <p><b>为什么要轮询 Probe：</b>见 {@link AutoFarmUiPayloads} 的类注释。这里每
 * {@value AutoFarmUiPayloads#PROBE_INTERVAL_TICKS} 刻发一帧请求，服务端回
 * {@link AutoFarmUiPayloads.Readout}，收到后立刻重绘 DOM。页面一关就不再有 Probe，
 * 链路自然静默，不需要维护任何订阅关系。
 *
 * <p><b>重绘代价控制：</b>读数每 4 刻来一次，如果每次都把所有 textContent 写一遍，一秒
 * 会触发两百多次 AUI 的布局失效。所以这里给每个 id 记「上次写入值」，值没变就不碰 DOM。
 * 页面被 AUI 热重载重建时 Document 会换对象，那时清空全部缓存强制重画一次。
 *
 * <p>本类引用 {@code com.sighs.apricityui.*}，只允许经 {@link #install()} 在确认装载
 * AUI 之后加载。
 */
public final class AuiFarmClient {
    /** 页面指纹：只有我们的页面有 #beds（容器 Screen 拿不到模板路径）。 */
    private static final String PAGE_FINGERPRINT = "beds";
    private static final String ROOT = "root";
    /** 缓存清单在页面上最多列几条。 */
    private static final int CACHE_LISTED = 6;

    private static final String[] STATUS_TITLE = {
            "未绑定网络", "待机", "运行中", "没有可用种子", "种子不受支持",
            "缺少植株基底", "网络未连接", "存储写入失败", "水槽已空", "能量不足"
    };
    private static final String[] STATUS_DETAIL = {
            "先用网络绑定器把机器接进 ME 网络",
            "已就绪，按「运行」开始结算批次",
            "本轮正在推进，到周期后统一收获",
            "把可种植的种子或树苗放进种源槽",
            "换一种受支持的种子（见床位体检）",
            "三格植株基底槽里放入所需基底",
            "锚点不在同一网络，或区块未加载",
            "网络存储写满或离线，产物留在机内缓存",
            "补水：接管道灌水，或让 AE 网络供水",
            "补电：FE 缓存见底时会自动切 AE"
    };
    /** 与 FarmStatus 序号一一对应的灯色。 */
    private static final String[] STATUS_LAMP = {
            "", "ok", "run", "warn", "warn", "warn", "bad", "bad", "warn", "warn"
    };
    /** 与 EnergySource 序号一一对应。 */
    private static final String[] ENERGY_SOURCE = {"—", "FE", "AE", "FE + AE"};

    /** Link 包告诉我们的机器坐标；页面不在就清空。 */
    private static BlockPos active;
    private static Document lastDocument;
    private static int[] data;
    private static String seedName = "";
    private static String substrateName = "";
    private static String conditionText = "";
    private static String substrateId = "";
    private static List<String> cache = List.of();
    private static List<String> bedIcons = List.of();
    private static long anchor = AutoFarmUiPayloads.Readout.NO_ANCHOR;
    private static String anchorDimension = "";
    private static int tick;
    private static boolean dirty;
    private static int litFE = -1, litAE = -1, litWA = -1, litCache = -1;

    private static final Map<String, String> LAST_TEXT = new HashMap<>();
    private static final Map<String, String> LAST_CLASS = new HashMap<>();
    private static final Map<String, String> LAST_ATTR = new HashMap<>();
    private static final Map<String, String> LAST_STYLE = new HashMap<>();

    private AuiFarmClient() { }

    /** 由客户端初始化在确认装载 AUI 之后调用。 */
    public static void install() {
        AutoFarmUiPayloads.Link.CLIENT_HANDLER = AuiFarmClient::receiveLink;
        AutoFarmUiPayloads.Readout.CLIENT_HANDLER = AuiFarmClient::receiveReadout;
        NeoForge.EVENT_BUS.addListener(AuiFarmClient::onClientTick);
    }

    private static void receiveLink(AutoFarmUiPayloads.Link payload) {
        Minecraft.getInstance().execute(() -> {
            active = BlockPos.of(payload.position());
            data = null;
            dirty = true;
        });
    }

    private static void receiveReadout(AutoFarmUiPayloads.Readout payload) {
        Minecraft.getInstance().execute(() -> {
            if (active == null || active.asLong() != payload.position()) return;
            data = payload.data();
            seedName = payload.seedName();
            substrateName = payload.substrateName();
            substrateId = payload.substrateId();
            conditionText = payload.conditionText();
            anchor = payload.anchor();
            anchorDimension = payload.anchorDimension();
            // rich 帧才带缓存清单与床卡图标。空列表表示「这次没带」，沿用上一次的副本；
            // 缓存确实为空时靠 data[9]（组数）区分，免得残留上一次的名字。
            if (!payload.bedIcons().isEmpty()) bedIcons = payload.bedIcons();
            if (!payload.cache().isEmpty()) cache = payload.cache();
            else if (data[9] == 0) cache = List.of();
            dirty = true;
        });
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        Document document = linkedFarmDocument(minecraft);
        if (document == null) {
            // 页面不在（还没开 / 已关闭 / 换成了别的 AUI 页面）：停流并清干净。
            active = null;
            data = null;
            cache = List.of();
            bedIcons = List.of();
            substrateId = "";
            tick = 0;
            dropCaches();
            return;
        }
        if (document != lastDocument) {
            // AUI 热重载会重建整个 DOM，旧的元素引用与「上次写入值」全部作废。
            lastDocument = document;
            dropCaches();
            dirty = true;
        }
        if (active == null) return;

        tick++;
        if (tick % AutoFarmUiPayloads.PROBE_INTERVAL_TICKS == 0) {
            boolean rich = tick % AutoFarmUiPayloads.RICH_INTERVAL_TICKS == 0;
            PacketDistributor.sendToServer(new AutoFarmUiPayloads.Probe(
                    active.asLong(), readInt(document, ROOT, "data-sel", -1), rich));
        }
        flushAction(document);
        if (dirty && data != null) {
            paint(minecraft, document, data);
            dirty = false;
        }
    }

    /** 当前打开的容器页面是不是自动种植站页面。 */
    private static Document linkedFarmDocument(Minecraft minecraft) {
        if (!(minecraft.screen instanceof ApricityContainerScreen screen)) return null;
        Document document = screen.getLinkedDocument();
        return document == null || document.getElementById(PAGE_FINGERPRINT) == null
                ? null : document;
    }

    private static void dropCaches() {
        LAST_TEXT.clear();
        LAST_CLASS.clear();
        LAST_ATTR.clear();
        LAST_STYLE.clear();
        litFE = -1;
        litAE = -1;
        litWA = -1;
        litCache = -1;
    }

    // ------------------------------------------------------------------
    // 上行：页面 → 服务端
    // ------------------------------------------------------------------

    private static void flushAction(Document document) {
        Element root = document.getElementById(ROOT);
        if (root == null) return;
        String action = root.getAttribute("data-act");
        if (action == null || action.isEmpty()) return;
        root.setAttribute("data-act", "");
        LAST_ATTR.remove(ROOT + ".data-act");
        int code = switch (action) {
            case "run" -> AutoFarmUiPayloads.ACTION_TOGGLE_RUNNING;
            case "reset" -> AutoFarmUiPayloads.ACTION_RESET_PROGRESS;
            case "retention" -> AutoFarmUiPayloads.ACTION_OPEN_RETENTION;
            case "export" -> AutoFarmUiPayloads.ACTION_TOGGLE_EXPORT;
            case "inventory" -> AutoFarmUiPayloads.ACTION_OPEN_INVENTORY;
            default -> -1;
        };
        if (code < 0) return;
        PacketDistributor.sendToServer(new AutoFarmUiPayloads.Action(active.asLong(), code));
    }

    // ------------------------------------------------------------------
    // 下行：一帧读数 → DOM
    // ------------------------------------------------------------------

    private static void paint(Minecraft minecraft, Document document, int[] d) {
        int flags = d[0];
        boolean running = (flags & 1) != 0;
        boolean bound = (flags & 2) != 0;
        boolean online = bound && (flags & 4) != 0;
        boolean exporting = (flags & 8) != 0;
        text(document, "btnExport", exporting ? "自动回传：开" : "自动回传：关");
        int status = Mth.clamp(d[1], 0, STATUS_TITLE.length - 1);
        int supported = d[15];
        int unsupported = d[16];
        int blocked = d[17];
        int issueCount = blocked + unsupported;
        int outputStacks = d[9];
        int emptyBeds = 0;
        int growingBeds = 0;

        // 标题栏 / 页签条
        String lamp = STATUS_LAMP[status];
        setClass(document, "tbDot", online ? "dot ok" : bound ? "dot warn" : "dot");
        setClass(document, "tabDot", lamp.isEmpty() ? "dot" : "dot " + lamp);
        text(document, "tbNet", bound ? "AE2 网络 · 已绑定" : "AE2 网络 · 未绑定");
        text(document, "tbSub", online ? "ME 网络在线" : bound ? "ME 网络离线" : "等待网络绑定");
        text(document, "tabStatus", STATUS_TITLE[status]);

        // 16 张床位卡
        for (int slot = 0; slot < AutoFarmBlockEntity.SEED_SLOTS; slot++) {
            int code = d[AutoFarmBlockEntity.UI_BED_CODE_OFFSET + slot];
            int milli = d[AutoFarmBlockEntity.UI_BED_PROGRESS_OFFSET + slot];
            if (code == AutoFarmBlockEntity.BED_EMPTY) emptyBeds++;
            if (code == AutoFarmBlockEntity.BED_GROWING
                    || code == AutoFarmBlockEntity.BED_MATURE) growingBeds++;
            paintBed(document, slot, code, milli);
        }
        // 全部 16 = 生长中(supported) + 待处理(unsupported/blocked) + 已停用(空床)
        text(document, "tabN0", Integer.toString(supported));
        text(document, "tabN1", Integer.toString(outputStacks));
        text(document, "fAllN", Integer.toString(AutoFarmBlockEntity.SEED_SLOTS));
        text(document, "fGrowN", Integer.toString(growingBeds));
        text(document, "fIssueN", Integer.toString(issueCount));
        text(document, "fDeadN", Integer.toString(emptyBeds));

        // 床位体检
        paintDetail(document, d);

        // 右轨 · 硬件接口
        setClass(document, "condHint", blocked > 0 ? "hint warn h-sub" : "hint ok h-sub");
        text(document, "condHint", blocked > 0
                ? "有 " + blocked + " 张床缺基底 · 三槽任一匹配即产出"
                : "基底有效 · 三槽任一匹配即产出");
        text(document, "upgHint", "速度 ×" + d[11] + " · 增收 ×" + d[12] + " · 节能 ×" + d[13]);

        // 右轨 · 能源与资源
        int energy = d[2];
        int energyCap = Math.max(1, d[3]);
        int water = d[4];
        int waterCap = Math.max(1, d[5]);
        int feUsed = d[19];
        int aeUsed = d[20];
        gauge(document, "gaugeFE", 0, energy / (double) energyCap);
        gauge(document, "gaugeAE", 1, feUsed + aeUsed <= 0 ? 0.0
                : aeUsed / (double) (feUsed + aeUsed));
        gauge(document, "gaugeWA", 2, water / (double) waterCap);
        text(document, "valFE", compact(energy));
        text(document, "valAE", aeUsed + feUsed <= 0
                ? "—" : Math.round(aeUsed * 100.0 / (aeUsed + feUsed)) + "%");
        text(document, "valWA", compact(water));

        // 底栏
        setClass(document, "bLamp", lamp.isEmpty() ? "lamp" : "lamp " + lamp);
        text(document, "bTitle", STATUS_TITLE[status]);
        text(document, "bSub", STATUS_DETAIL[status]);
        text(document, "r1", Integer.toString(supported));
        text(document, "r2", (d[7] / 10) + "%");
        text(document, "r3", (d[8] / 20) + "s");
        text(document, "r4", Integer.toString(issueCount));
        text(document, "r5", Integer.toString(d[6]));
        setClass(document, "swRun", running ? "sw on" : "sw");

        // 页 1 · 产出回传
        text(document, "t1", Integer.toString(outputStacks));
        text(document, "t2", compact(d[10]));
        text(document, "t3", Integer.toString(d[6]));
        text(document, "cacheCap", "已占 " + outputStacks + " / 2048 组 · 只读");
        paintCache(document, outputStacks, cache);
        text(document, "flowTxt", flushStacks(d) + " 组/刻");
        text(document, "flowSpeed", "速度卡 ×" + d[11]);
        style(document, "flowBar", "width",
                Math.round(Mth.clamp(flushStacks(d) / 256.0, 0.0, 1.0) * 100) + "%");

        // 页 2 · 网络与供能
        text(document, "nStatus", STATUS_TITLE[status]);
        text(document, "nAnchor", anchorText(minecraft));
        text(document, "nRunning", running ? "运行中" : "已停止");
        text(document, "e1", ENERGY_SOURCE[Mth.clamp(d[18], 0, ENERGY_SOURCE.length - 1)]);
        text(document, "e1s", d[18] == 1 ? "FE 缓存见底时自动切 AE" : "上一批结算的供电来源");
        text(document, "e2", compact(aeUsed));
        text(document, "e3", compact(feUsed));
        text(document, "e4", compact(d[14]));
        text(document, "e4s", "节能卡 ×" + d[13] + (d[13] == 0 ? " · 未减免" : ""));
    }

    private static void paintBed(Document document, int slot, int code, int milli) {
        String icon = slot < bedIcons.size() ? bedIcons.get(slot) : "";
        String state = bedStateToken(code);
        attr(document, "bed" + slot, "data-state", state);
        attr(document, "bed" + slot, "data-mature",
                code == AutoFarmBlockEntity.BED_MATURE ? "1" : "0");

        // 图标槽只认物品表达式，名字由客户端查语言文件——服务端不必发两遍。
        text(document, "bedIcon" + slot, icon);
        text(document, "bedName" + slot, icon.isEmpty() ? "空床" : hoverName(icon));
        text(document, "bedPct" + slot, switch (code) {
            case AutoFarmBlockEntity.BED_GROWING, AutoFarmBlockEntity.BED_MATURE ->
                    (milli / 10) + "%";
            case AutoFarmBlockEntity.BED_NO_SUBSTRATE -> "缺基底";
            case AutoFarmBlockEntity.BED_SUBSTRATE_MISMATCH -> "基底不符";
            case AutoFarmBlockEntity.BED_UNSUPPORTED -> "不支持";
            default -> "空床";
        });
        style(document, "bedBar" + slot, "width",
                (code == AutoFarmBlockEntity.BED_MATURE ? 100 : milli / 10) + "%");
    }

    /** 床码 → 页面状态字母：g 生长 / m 缺基底 / b 基底不符 / u 不支持 / e 空床。 */
    private static String bedStateToken(int code) {
        return switch (code) {
            case AutoFarmBlockEntity.BED_GROWING, AutoFarmBlockEntity.BED_MATURE -> "g";
            case AutoFarmBlockEntity.BED_NO_SUBSTRATE -> "m";
            case AutoFarmBlockEntity.BED_SUBSTRATE_MISMATCH -> "b";
            case AutoFarmBlockEntity.BED_UNSUPPORTED -> "u";
            default -> "e";
        };
    }

    private static void paintDetail(Document document, int[] d) {
        int slot = d[AutoFarmBlockEntity.UI_SELECTED_INDEX];
        if (slot < 0) return;
        int code = d[AutoFarmBlockEntity.UI_BED_CODE_OFFSET + slot];
        int milli = d[AutoFarmBlockEntity.UI_BED_PROGRESS_OFFSET + slot];

        String seed = slot < bedIcons.size() ? bedIcons.get(slot) : "";
        text(document, "pickSeed", seed);
        setClass(document, "pickSeedBox", seed.isEmpty() ? "pickslot void" : "pickslot");
        text(document, "pickSub", substrateId);
        setClass(document, "pickSubBox", substrateId.isEmpty() ? "pickslot void" : "pickslot");

        text(document, "dName", seedName.isEmpty()
                ? "第 " + (slot + 1) + " 张床 · 空" : seedName);
        // 有匹配基底时说「在吃什么」，没有时说「需要什么」，都说不出才回到通用提示。
        text(document, "dReason", !substrateName.isEmpty()
                ? "当前基底：" + substrateName
                : conditionText.isEmpty() ? "放上可种植的种子或树苗即可开始培养" : conditionText);
        String chipClass;
        String chipText;
        switch (code) {
            case AutoFarmBlockEntity.BED_GROWING -> { chipClass = "chip g"; chipText = "生长中"; }
            case AutoFarmBlockEntity.BED_MATURE -> { chipClass = "chip g"; chipText = "可收获"; }
            case AutoFarmBlockEntity.BED_NO_SUBSTRATE -> { chipClass = "chip m"; chipText = "缺基底"; }
            case AutoFarmBlockEntity.BED_SUBSTRATE_MISMATCH -> { chipClass = "chip b"; chipText = "基底不符"; }
            case AutoFarmBlockEntity.BED_UNSUPPORTED -> { chipClass = "chip u"; chipText = "不支持"; }
            default -> { chipClass = "chip e"; chipText = "空床"; }
        }
        setClass(document, "dChip", chipClass);
        text(document, "dChip", chipText);
        boolean growing = code == AutoFarmBlockEntity.BED_GROWING
                || code == AutoFarmBlockEntity.BED_MATURE;
        text(document, "dPct", growing ? (milli / 10) + "%" : "—");
        text(document, "dStage", growing
                ? "约 " + Math.max(0, (int) Math.ceil(d[8] * (1_000 - milli) / 20_000.0)) + " 秒后结算"
                : "未在生长");
    }

    private static void paintCache(Document document, int filled, List<String> entries) {
        int lit = Math.min(filled, AutoFarmUiPayloads.CACHE_CELLS);
        if (lit != litCache) {
            for (int index = 0; index < AutoFarmUiPayloads.CACHE_CELLS; index++) {
                attr(document, "cache" + index, "data-fill", index < lit ? "1" : "0");
            }
            litCache = lit;
        }
        // 一组 = 一格，按原序铺；写进 <item> 的标识符会被 AUI 每刻重解析成图标。
        // 全靠 text() 的「值没变就不碰 DOM」兜底，所以整片刷一遍也不产生额外重排。
        int shown = Math.min(entries.size(), AutoFarmUiPayloads.CACHE_CELLS);
        for (int index = 0; index < AutoFarmUiPayloads.CACHE_CELLS; index++) {
            if (index >= shown) {
                text(document, "cacheIcon" + index, "");
                text(document, "cacheCnt" + index, "");
                continue;
            }
            String raw = entries.get(index);
            text(document, "cacheIcon" + index, entryId(raw));
            text(document, "cacheCnt" + index, entryCount(raw));
        }
        if (entries.isEmpty()) {
            text(document, "cacheList", "缓存为空 · 产物直送 AE 网络");
            return;
        }
        StringBuilder line = new StringBuilder();
        int listed = Math.min(entries.size(), CACHE_LISTED);
        for (int index = 0; index < listed; index++) {
            if (index > 0) line.append(" · ");
            line.append(entryLabel(entries.get(index)));
        }
        if (entries.size() > listed) line.append(" · 等 ").append(entries.size()).append(" 组");
        text(document, "cacheList", line.toString());
    }

    /** {@code ns:item=count} → 物品标识符。 */
    private static String entryId(String raw) {
        int split = raw.lastIndexOf('=');
        return split < 0 ? raw : raw.substring(0, split);
    }

    /** {@code ns:item=count} → 数量文本。缓存里每组都是一摞（≤64），所以直接照抄即可。 */
    private static String entryCount(String raw) {
        int split = raw.lastIndexOf('=');
        if (split < 0) return "";
        try {
            return Integer.toString(Integer.parseInt(raw.substring(split + 1).trim()));
        } catch (NumberFormatException error) {
            return "";
        }
    }

    /** {@code ns:item=count} → 「物品名 ×N」。 */
    private static String entryLabel(String raw) {
        String count = entryCount(raw);
        return hoverName(entryId(raw)) + (count.isEmpty() ? "" : " ×" + count);
    }

    /** 物品标识符 → 本地化名字；查不到就把标识符原样还回去，至少不是空白。 */
    private static String hoverName(String itemId) {
        ResourceLocation id = ResourceLocation.tryParse(itemId);
        if (id == null) return itemId;
        Item item = BuiltInRegistries.ITEM.get(id);
        return new ItemStack(item).getHoverName().getString();
    }

    private static String anchorText(Minecraft minecraft) {
        if (anchor == AutoFarmUiPayloads.Readout.NO_ANCHOR) return "未绑定";
        BlockPos pos = BlockPos.of(anchor);
        String dimension = minecraft.level != null
                && minecraft.level.dimension().location().toString().equals(anchorDimension)
                ? "" : " · 异维度";
        return pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + dimension;
    }

    private static int flushStacks(int[] d) {
        return 16 * (1 << Math.min(20, d[11]));
    }

    private static String compact(int value) {
        if (value >= 1_000_000) return String.format(Locale.ROOT, "%.1fM", value / 1_000_000.0);
        if (value >= 10_000) return String.format(Locale.ROOT, "%.1fk", value / 1_000.0);
        return Integer.toString(value);
    }

    /**
     * 竖向分段量槽：只改段的 class，不动结构。段序是文档序（自下而上，
     * CSS {@code column-reverse} 只影响绘制），所以下标 0 就是最底格，顶格加 {@code cap} 高光。
     */
    private static void gauge(Document document, String id, int which, double value) {
        Element gauge = document.getElementById(id);
        if (gauge == null) return;
        List<Element> segments = gauge.getElementsByClassName("seg");
        if (segments.isEmpty()) return;
        int lit = (int) Math.round(Mth.clamp(value, 0.0, 1.0) * segments.size());
        int last = switch (which) {
            case 0 -> litFE;
            case 1 -> litAE;
            default -> litWA;
        };
        if (lit == last) return;
        for (int index = 0; index < segments.size(); index++) {
            boolean on = index < lit;
            segments.get(index).setClassName(
                    on && index == lit - 1 ? "seg cap" : on ? "seg on" : "seg");
        }
        switch (which) {
            case 0 -> litFE = lit;
            case 1 -> litAE = lit;
            default -> litWA = lit;
        }
    }

    // ------------------------------------------------------------------
    // DOM 小工具：值没变就不碰 DOM
    // ------------------------------------------------------------------

    private static void text(Document document, String id, String value) {
        if (value.equals(LAST_TEXT.get(id))) return;
        Element element = document.getElementById(id);
        if (element == null) return;
        LAST_TEXT.put(id, value);
        element.setTextContent(value);
    }

    private static void setClass(Document document, String id, String value) {
        if (value.equals(LAST_CLASS.get(id))) return;
        Element element = document.getElementById(id);
        if (element == null) return;
        LAST_CLASS.put(id, value);
        element.setClassName(value);
    }

    private static void attr(Document document, String id, String name, String value) {
        String key = id + "." + name;
        if (value.equals(LAST_ATTR.get(key))) return;
        Element element = document.getElementById(id);
        if (element == null) return;
        LAST_ATTR.put(key, value);
        element.setAttribute(name, value);
    }

    private static void style(Document document, String id, String property, String value) {
        String key = id + "." + property;
        if (value.equals(LAST_STYLE.get(key))) return;
        Element element = document.getElementById(id);
        if (element == null) return;
        LAST_STYLE.put(key, value);
        element.setInlineStyleProperty(property, value);
    }

    private static int readInt(Document document, String id, String name, int fallback) {
        Element element = document.getElementById(id);
        if (element == null) return fallback;
        String raw = element.getAttribute(name);
        if (raw == null || raw.isEmpty()) return fallback;
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException error) {
            return fallback;
        }
    }
}
