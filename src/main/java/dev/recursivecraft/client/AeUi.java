package dev.recursivecraft.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.Slot;

/**
 * AE2 原生调色板与绘制原语 —— 本模组所有自绘界面共用这一份。
 *
 * <p>取色与结构都是拿 {@code appliedenergistics2-19.2.17.jar} 逐像素量出来的
 * （调色板、按钮三态剖面、面板收口那三层，见 规范 01 / 02 / 07）。
 * 界面本身全程序绘制、不依赖贴图：面板就是四条纯色线，按钮就是那一竖列色带，
 * 用 {@code fill} 精确画出来反而躲开了 {@code border-image} 在非整数缩放下取整错位的问题。
 *
 * <p>抽出来是因为从第二个自绘界面（设置页）开始，复制一份调色板就会立刻分叉：
 * 「按钮面到底是 #9A9FB4 还是 #9CA0B5」这种问题不该由每个屏幕自己决定。
 */
final class AeUi {
    /** AE2 图标图集：所有图标坐标都相对这张 256×256 的图（真值表见 skill assets/icons.json）。 */
    static final ResourceLocation ICON_SHEET =
            ResourceLocation.fromNamespaceAndPath("ae2", "textures/guis/states.png");

    /** 最深轮廓 / 面板外框。 */
    static final int EDGE = 0xFF413F54;
    /** 面板面色。 */
    static final int PANEL = 0xFFCBCCD4;
    /** 凹槽 / 槽位面色。 */
    static final int SUNK = 0xFFADB0C4;
    /** 按钮面色。 */
    static final int FACE = 0xFF9A9FB4;
    /** 聚焦面 / 文本框正文（AE2 原生 focused face）。 */
    static final int FOCUS = 0xFF4D4D67;
    /** 按钮底部暗台阶。 */
    static final int SHADOW = 0xFF696D88;
    /** 内圈亮线。 */
    static final int HILITE = 0xFFF2F2F2;
    /** 灰带 / 次要线。 */
    static final int DIM = 0xFF878FA5;
    /** AE2 高亮色：按钮悬停面、生长中进度条、开关开态内槽。 */
    static final int ACCENT = 0xFF9CD3FF;
    /** 槽组外框色。 */
    static final int SG_EDGE = 0xFF878FA5;
    /** 卡片面 / 卡片亮线。 */
    static final int CARD = 0xFFD0D2DA;
    static final int CARD_LIGHT = 0xFFF2F3F6;
    /** 卡片边框。 */
    static final int BORDER = 0xFF555B74;
    /** 正文 / 次要文字。 */
    static final int TEXT = 0xFF383A50;
    static final int MUTED = 0xFF6B7085;
    /** 更淡的一档说明文字（卡片右上角那种计数）。 */
    static final int FAINT = 0xFF8A8EA2;
    /** 状态色：在线 / 就绪 与 离线 / 故障。 */
    static final int GREEN = 0xFF35B875;
    static final int RED = 0xFFD84F58;
    /**
     * 按钮文字三态色（取自 {@code AE2Button} 的字节码常量）：
     * 常态 {@code 0xF2F2F2}、悬停 {@code 0x517497}、禁用 {@code 0x413F54}。
     *
     * <p>悬停时面是 {@code #9CD3FF}，白字压上去对比度不够 —— AE2 自己会把字换成深蓝。
     */
    static final int HOVER_TEXT = 0xFF517497;
    static final int DISABLED_TEXT = 0xFF413F54;

    private AeUi() {
    }

    /** Compact raised thumb approved by the lighting slider offline study. */
    static final int SLIDER_KNOB_WIDTH = 12, SLIDER_KNOB_HEIGHT = 11;

    /** Slider hover changes the relief colors without shifting its footprint. */
    static void sliderKnob(GuiGraphics g, int x, int y, boolean hover, boolean active) {
        hover = active && hover;
        int face = !active ? SHADOW : hover ? ACCENT : FACE;
        sliderKnobFace(g, x, y, hover, face);
    }

    /** Same relief with a semantic face color, e.g. a spawner's pending setting. */
    static void sliderKnobFace(GuiGraphics g, int x, int y, boolean hover, int face) {
        try (var layoutScope = MachineLayoutCapture.part(g,"slider","滑条把手",x,y,SLIDER_KNOB_WIDTH,SLIDER_KNOB_HEIGHT)) {
        int light = hover ? 0xFFDAFFFF : SUNK;
        int bottom = hover ? 0xFF708CBA : SHADOW;
        int width = SLIDER_KNOB_WIDTH, height = SLIDER_KNOB_HEIGHT;
        g.fill(x, y, x + width, y + height, EDGE);
        g.fill(x + 1, y + 1, x + width - 1, y + height - 1, face);
        g.fill(x + 1, y + 1, x + width - 1, y + 2, light);
        g.fill(x + 1, y + 2, x + 2, y + height - 3, light);
        g.fill(x + width - 2, y + 2, x + width - 1, y + height - 1, bottom);
        g.fill(x + 1, y + height - 3, x + width - 1, y + height - 1, bottom);
    
        }
    }

    /** 面板：1px 暗框 + 内亮线（四边）+ 底部「亮线 1px + 灰带 2px + 暗框 1px」。 */
    static void panel(GuiGraphics g, int x, int y, int width, int height) {
        try (var layoutScope = MachineLayoutCapture.part(g,"panel","panel",x,y,width,height)) {
        g.fill(x, y, x + width, y + height, PANEL);
        g.fill(x, y, x + width, y + 1, EDGE);
        g.fill(x, y + height - 1, x + width, y + height, EDGE);
        g.fill(x, y, x + 1, y + height, EDGE);
        g.fill(x + width - 1, y, x + width, y + height, EDGE);
        g.fill(x + 1, y + 1, x + width - 1, y + 2, HILITE);
        g.fill(x + 1, y + 1, x + 2, y + height - 1, HILITE);
        g.fill(x + width - 2, y + 1, x + width - 1, y + height - 1, HILITE);
        g.fill(x + 1, y + height - 4, x + width - 1, y + height - 3, HILITE);
        g.fill(x + 1, y + height - 3, x + width - 1, y + height - 1, SG_EDGE);
    
        }
    }

    /** 卡片：1px 边框 + 面色 + 上/左各 1px 亮线。 */
    static void card(GuiGraphics g, int x, int y, int width, int height) {
        try (var layoutScope = MachineLayoutCapture.part(g,"card","card",x,y,width,height)) {
        g.fill(x, y, x + width, y + height, BORDER);
        g.fill(x + 1, y + 1, x + width - 1, y + height - 1, CARD);
        g.fill(x + 1, y + 1, x + width - 1, y + 2, CARD_LIGHT);
        g.fill(x + 1, y + 1, x + 2, y + height - 1, CARD_LIGHT);
    
        }
    }

    /**
     * 面板边缘那根书签（侧栏）。三条规矩：
     *
     * <ol>
     *   <li>朝面板那一侧不留线：先补 2px 面板色盖掉面板边框的<b>两层</b>（外圈暗线 + 内圈亮线），
     *       只盖 1px 会漏出内亮线；这一步必须在描边之前做，否则会抹掉书签自己的顶线</li>
     *   <li>底沿三层倒角「亮线 + 灰带 2 + 暗框」，少一层就是平切收口，像贴上去的纸片</li>
     *   <li>底沿的灰带与暗框要让开面板内亮线那一列 —— 那条竖亮线要一路穿到书签底沿、
     *       和底沿亮线接成 L（skill §12.20）。全盖住的话接缝处会被啃掉一角</li>
     * </ol>
     *
     * @param leftSide true = 书签在面板左侧（探出面板、朝右接缝）
     */
    static void sideTab(GuiGraphics g, int x, int y, int width, int height, boolean leftSide) {
        try (var layoutScope = MachineLayoutCapture.part(g,"sideTab","sideTab",x,y,width,height)) {
        g.fill(x, y, x + width, y + height, PANEL);
        int seamX = leftSide ? x + width - 2 : x;
        g.fill(seamX, y, seamX + 2, y + height, PANEL);
        g.fill(x, y, x + width, y + 1, EDGE);
        g.fill(x + (leftSide ? 1 : 0), y + 1,
                x + width - (leftSide ? 0 : 1), y + 2, HILITE);
        int seamCol = leftSide ? x + width - 1 : x;
        int bandFrom = leftSide ? x : x + 1;
        int bandTo = leftSide ? seamCol : x + width;
        g.fill(x, y + height - 4, x + width, y + height - 3, HILITE);
        g.fill(seamCol, y + height - 3, seamCol + 1, y + height, HILITE);
        g.fill(bandFrom, y + height - 3, bandTo, y + height - 1, SG_EDGE);
        g.fill(bandFrom, y + height - 1, bandTo, y + height, EDGE);
        int outerX = leftSide ? x : x + width - 1;
        int innerX = leftSide ? x + 1 : x + width - 2;
        g.fill(outerX, y, outerX + 1, y + height, EDGE);
        g.fill(innerX, y + 1, innerX + 1, y + height - 4, HILITE);
    
        }
    }

    /** An 18 px pitch cell; the item and its recessed face occupy the middle 16 px. */
    static void slotFrame(GuiGraphics g, int x, int y, int background) {
        try (var layoutScope = MachineLayoutCapture.slotFrame(g,x,y)) {
        // The caller's panel or slot group owns the two-pixel gutter and its outer border.
        slotFace(g, x + 1, y + 1);
    
        }
    }

    /** Draw just the item face when the screen texture already owns the group border. */
    static void slotFace(GuiGraphics g, int x, int y) {
        try (var layoutScope = MachineLayoutCapture.part(g,"slot-frame","槽面",x,y,18,18)) {
        g.fill(x, y, x + 16, y + 16, FACE);
        slotRelief(g, x, y);
    
        }
    }

    /** Recessed lip: dark top/left under the panel, bright lower/right reflected edge. */
    static void slotRelief(GuiGraphics g, int x, int y) {
        try (var layoutScope = MachineLayoutCapture.part(g,"slot-frame","槽面",x,y,18,18)) {
        g.fill(x, y, x + 16, y + 1, SHADOW);
        g.fill(x, y + 1, x + 1, y + 16, SHADOW);
        g.fill(x + 1, y + 1, x + 15, y + 2, DIM);
        g.fill(x + 1, y + 15, x + 16, y + 16, SUNK);
        g.fill(x + 15, y + 1, x + 16, y + 15, SUNK);
    
        }
    }

    /** AE capacity-card mark used by the moss pattern provider's empty upgrade slots. */
    static void emptyUpgradeMark(GuiGraphics g, Slot slot, int left, int top) {
        try (var layoutScope = MachineLayoutCapture.slotFrame(g, left + slot.x - 1, top + slot.y - 1)) {
        if (slot.hasItem()) return;
        int x = left + slot.x;
        int y = top + slot.y;
        g.blit(ICON_SHEET, x, y, 240, 208, 16, 16, 256, 256);
        // The sprite reaches the top edge; keep the recessed slot lip visible.
        slotRelief(g, x, y);
        }
    }

    /**
     * AE2 原生按钮三态（剖面照 {@code button.png} / {@code button_highlighted.png} 逐行抄）：
     *
     * <pre>
     * 常态： 框#413F54×1  亮线#ADB0C4×1  面#9A9FB4×13  亮线×1  暗台阶#696D88×3  框×1
     * 悬停： 空×1（原贴图这一行 alpha=0）  框×1  亮线#DAFFFF×1  面#9CD3FF×13  亮线×1  暗台阶#708CBA×2  框×1
     * </pre>
     *
     * ★ **悬停态第一行是「留白」不是「白线」**：{@code button_highlighted.png} 的 y0 是
     * {@code #FFFFFF alpha=0}（直接从 AE2 jar 里量的）。所以悬停时按钮内容整体下沉 1px、
     * 顶行露出面板底色，暗台阶同时少一格 —— 三层都要跟着变，只把面刷蓝是仿不出来的。
     * 早期版本在这里画了一条不透明白线，看起来就是「白边浮在框外面」，是读贴图时只看 RGB、
     * 没看 alpha 造成的。
     */
    static void button(GuiGraphics g, int x, int y, int width, int height, boolean hover) {
        try (var layoutScope = MachineLayoutCapture.part(g,"button","button",x,y,width,height)) {
        int top = hover ? y + 1 : y;
        int bottom = y + height;
        int stepRows = hover ? 2 : 3;
        int lightRow = bottom - stepRows - 2;
        int stepTop = bottom - stepRows - 1;
        int light = hover ? 0xFFDAFFFF : SUNK;
        // 悬停第一行**什么都不画**（原生贴图那里是透明的），由调用方已经铺好的面板色透出来
        g.fill(x, top, x + width, bottom, EDGE);
        g.fill(x + 1, top + 1, x + width - 1, bottom - 1, light);
        g.fill(x + 2, top + 2, x + width - 2, stepTop, hover ? ACCENT : FACE);
        g.fill(x + 1, lightRow, x + width - 1, lightRow + 1, light);
        g.fill(x + 1, stepTop, x + width - 1, bottom - 1, hover ? 0xFF708CBA : SHADOW);
    
        }
    }

    /** Same AE button profile, with a genuinely inactive third state. */
    static void button(GuiGraphics g, int x, int y, int width, int height,
                       boolean hover, boolean active) {
        try (var layoutScope = MachineLayoutCapture.part(g,"button","button",x,y,width,height)) {
        if (active) {
            button(g, x, y, width, height, hover);
            return;
        }
        int bottom = y + height;
        g.fill(x, y, x + width, bottom, EDGE);
        g.fill(x + 1, y + 1, x + width - 1, bottom - 1, SUNK);
        g.fill(x + 2, y + 2, x + width - 2, bottom - 4, SHADOW);
        g.fill(x + 1, bottom - 4, x + width - 1, bottom - 1, SHADOW);
    
        }
    }

    /** 按钮文字色：禁用 &gt; 悬停 &gt; 常态（顺序同 {@code AE2Button}）。 */
    static int buttonText(boolean hover, boolean active) {
        if (!active) return DISABLED_TEXT;
        return hover ? HOVER_TEXT : HILITE;
    }

    /** 画一枚 AE2 原生图标（16×16），坐标取自 Icon 枚举真值表。 */
    static void icon(GuiGraphics g, int x, int y, int u, int v) {
        try (var layoutScope = MachineLayoutCapture.part(g,"icon","图标",x,y,16,16)) {
        g.blit(ICON_SHEET, x, y, u, v, 16, 16);
    
        }
    }

    static void iconButton(GuiGraphics g, int x, int y, int u, int v, boolean hover) {
        try (var layoutScope = MachineLayoutCapture.part(g,"icon-button","图标按钮",x,y,24,24)) {
        button(g, x, y, 24, 24, hover);
        icon(g, x + 4, y + 2, u, v);
    
        }
    }

    /**
     * 真控件版的图标按钮：尺寸由调用方给（终端那排按钮是 28×20），内部照旧画按钮剖面 +
     * {@link #ICON_SHEET} 图标并居中。★ 一律不要用字符箭头（MC 位图字体里没有「↩」「▶」这些字形）。
     */
    static final class IconButton extends net.minecraft.client.gui.components.Button {
        private final int u, v;

        IconButton(int x, int y, int width, int height, int u, int v, OnPress onPress) {
            super(x, y, width, height, net.minecraft.network.chat.Component.empty(), onPress,
                    DEFAULT_NARRATION);
            this.u = u;
            this.v = v;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
            boolean hover = active && isHovered();
            button(g, getX(), getY(), width, height, hover);
            icon(g, getX() + (width - 16) / 2, getY() + (height - 16) / 2 - 1, u, v);
        }
    }

    /**
     * 框：1px 暗线 + 面板色底。空态**就只有这一圈**（一颗格子都不画）——
     * 名单标记 / 产出缓存这类「自适应框」共用它（口径同区块采矿机那份过滤卡）。
     */
    static void wellFrame(GuiGraphics g, int x, int y, int width, int height) {
        try (var layoutScope = MachineLayoutCapture.part(g,"wellFrame","wellFrame",x,y,width,height)) {
        g.fill(x, y, x + width, y + height, EDGE);
        g.fill(x + 1, y + 1, x + width - 1, y + height - 1, PANEL);
    
        }
    }

    /** AE text input: light outer rim, recessed inner edge, and focused face. */
    static void textFieldFrame(GuiGraphics g, int x, int y, int width, int height, boolean focused) {
        try (var layoutScope = MachineLayoutCapture.part(g,"textFieldFrame","textFieldFrame",x,y,width,height)) {
        g.fill(x, y, x + width, y + height, HILITE);
        g.fill(x + 1, y + 1, x + width - 1, y + height - 1, SHADOW);
        g.fill(x + 2, y + 2, x + width - 2, y + height - 2, focused ? FOCUS : FACE);
    
        }
    }

    /**
     * 框内右侧那条 <b>2px</b> 滚动条（不占格子）。
     *
     * <p>只有总行数超过可见行数才画；滚轮按**整行**翻，所以这里收的是「行」而不是像素。
     * 轨道 {@link #FACE}、把手 {@link #SHADOW}，把手高 {@code max(8, 轨道×可见/总)}。
     */
    static void wellScrollbar(GuiGraphics g, int x, int y, int width, int height,
                              int rows, int scrollRow, int totalRows) {
        try (var layoutScope = MachineLayoutCapture.part(g,"wellScrollbar","wellScrollbar",x,y,width,height)) {
        if (totalRows <= rows) return;
        int trackX = x + width - 3;
        int trackHeight = height - 2;
        int thumbHeight = Math.max(8, trackHeight * rows / totalRows);
        int maxScroll = Math.max(1, totalRows - rows);
        int thumbY = y + 1 + (trackHeight - thumbHeight) * scrollRow / maxScroll;
        g.fill(trackX, y + 1, trackX + 2, y + height - 1, FACE);
        g.fill(trackX, thumbY, trackX + 2, thumbY + thumbHeight, SHADOW);
    
        }
    }

    static void toggle(GuiGraphics g, int x, int y, boolean on, boolean hover) {
        try (var layoutScope = MachineLayoutCapture.part(g,"toggle","开关",x,y,23,12)) {
        g.fill(x, y + 1, x + 22, y + 11, EDGE);
        g.fill(x + 1, y + 2, x + 21, y + 10, on ? ACCENT : 0xFF777D98);
        if (on) g.fill(x + 4, y + 4, x + 5, y + 8, HILITE);
        button(g, toggleKnobX(x, 11, on, hover, 1f), y, 12, 12, false);
    
        }
    }

    /** Track stays fixed; only the knob moves towards the center on hover. */
    static int toggleKnobX(int x, int travel, boolean on, boolean hover, float scale) {
        int nudge = hover ? Math.min(travel / 2, Math.max(1, Math.round(2f * scale))) : 0;
        return x + (on ? travel - nudge : nudge);
    }

    /**
     * AE 风格提示条：面板 + 左侧状态色块（7×7 外框、5×5 色面）。
     *
     * <p>本模组原来那套提示是「深色面板 {@code #F018202C} + 左侧 3px 色条 + 亮色标题」。
     * 那是另一套视觉语言：AE2 的面板是**浅色面**（{@code #CBCCD4}）+ 暗框，
     * 状态色只在**小色块**上出现。
     *
     * <p>★ 浅面上**不能再把标题涂成状态色**：橙 {@code #F2B23A} 压在 {@code #CBCCD4} 上
     * 对比度只有 ~1.3（亮度的相对差），粉红/青也一样糊。所以文字统一走
     * {@link #TEXT} / {@link #MUTED}，**颜色只交给色块**表达。
     *
     * <p>布局（与调用方约定）：标题画在 {@code (x+16, y+6)}、正文画在 {@code (x+16, y+19)}，
     * 面板高 {@code 34}；正文最多一行 8px。色块 {@code (x+5, y+6)-(x+12, y+13)} 与标题行齐平。
     */
    static void hintPanel(GuiGraphics g, int x, int y, int width, int height, int accent) {
        try (var layoutScope = MachineLayoutCapture.part(g,"hintPanel","hintPanel",x,y,width,height)) {
        panel(g, x, y, width, height);
        g.fill(x + 5, y + 6, x + 12, y + 13, EDGE);
        g.fill(x + 6, y + 7, x + 11, y + 12, accent);
    
        }
    }
}
