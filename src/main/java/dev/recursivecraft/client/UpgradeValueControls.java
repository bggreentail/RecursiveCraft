package dev.recursivecraft.client;

import dev.recursivecraft.network.NetworkLinkerUpgradePayloads;
import dev.recursivecraft.runtime.ExperienceMath;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** Local-coordinate controls; values commit on Enter/blur or slider release. */
final class UpgradeValueControls {
    /** 「拖动条 + 可手改数值」组合控件的轨道像素高度。 */
    private static final int TRACK_HEIGHT = 5;
    /** 拖动条把手的尺寸；宽度固定，高度略大于轨道，便于抓取。 */
    private static final int HANDLE_WIDTH = AeUi.SLIDER_KNOB_WIDTH;
    /** 经验页拖动条的量程上限：常用区间 0~100，更高的值直接改右侧数字。 */
    private static final int EXPERIENCE_DRAG_MAX = 100;
    final String page;
    private final List<NumberField> numbers = new ArrayList<>();
    private final List<Range> ranges = new ArrayList<>();
    private final List<SliderNumber> sliders = new ArrayList<>();
    private Range dragging;
    private SliderNumber sliding;
    UpgradeValueControls(String page, NetworkLinkerUpgradePayloads.State state) {
        this.page = page;
        switch (page) {
            case "experience" -> sliderNumber("xp", 20, 80, 120, 148, 48,
                    state.xpLevel(), 0, EXPERIENCE_DRAG_MAX, ExperienceMath.MAX_LEVEL);
            // 磁铁页的半径 / 间隔已并入 NativeSmeltingTerminalPanel.drawMagnet 自己的两栏

            case "magnet" -> { }
            case "lighting" -> {
                range("light_radius", "范围", 20, 118, 182, state.lightRadius(), 1, 8);
                range("light_threshold", "亮度阈值", 20, 144, 182, state.lightThreshold(), 0, 7);
                number("light_interval", 136, 174, 66, state.lightInterval(), 5, 200);
            }
            default -> {}
        }
    }
    private void number(String action, int x, int y, int width, int value, int min, int max) {
        var box = new EditBox(Minecraft.getInstance().font, x+4, y+5, width-8, 9, Component.literal(action));
        box.setBordered(false);
        box.setTextColor(AeUpgradeStyle.TEXT);
        box.setMaxLength(5);
        box.setFilter(text -> text.matches("[0-9]*"));
        box.setValue(Integer.toString(value));
        numbers.add(new NumberField(action, box, x, y, width, min, max));
    }
    private void range(String action, String label, int x, int y, int width, int value, int min, int max) {
        var box = new EditBox(Minecraft.getInstance().font, x + width - 40, y + 8, 34, 9,
                Component.literal(action));
        box.setBordered(false);
        box.setMaxLength(5);
        box.setFilter(text -> text.matches("[0-9]*"));
        box.setValue(Integer.toString(value));
        ranges.add(new Range(action, label, x, y, width, value, min, max, box));
    }
    /**
     * 跳过条 + 右侧可手改数值。
     *
     * <p>{@code max} 是**拖动条**量程的上限（经验页固定 0~100），{@code cap} 是**手动输入**的上限
     * （经验页为 {@link ExperienceMath#MAX_LEVEL}，即「数值无上限」的实际天花板）。两者分开是为了
     * 让拖动条始终覆盖常用区间、手感稳定，而高数值靠输入达成；数值超过拖动条量程时把手停在最右端。
     */
    private void sliderNumber(String action, int x, int y, int trackWidth, int boxX, int boxWidth,
                              int value, int min, int max, int cap) {
        var box = new EditBox(Minecraft.getInstance().font, boxX+4, y+5, boxWidth-8, 9, Component.literal(action));
        box.setBordered(false);
        box.setTextColor(AeUpgradeStyle.TEXT);
        box.setMaxLength(String.valueOf(cap).length());
        box.setFilter(text -> text.matches("[0-9]*"));
        box.setValue(Integer.toString(value));
        sliders.add(new SliderNumber(action, box, x, y, trackWidth, boxX, boxWidth, value, min, max, cap));
    }
    void render(GuiGraphics g, int mx, int my) {
        for (var number : numbers) {
            var box=number.box;
            AeUpgradeStyle.inset(g,number.x,number.y,number.width,18,box.isFocused());
            box.render(g,mx,my,0);
        }
        for (var range : ranges) {
            int trackWidth = range.width - 50;
            int handle = AeScaleSlider.thumb(range.x,trackWidth,(range.value-range.min)/(double)(range.max-range.min));
            AeUpgradeStyle.inset(g,range.x,range.y+12,trackWidth,5,false);
            g.fill(range.x+1,range.y+13,handle+HANDLE_WIDTH/2,range.y+16,AeUpgradeStyle.ACCENT);
            boolean hovered=mx>=range.x && mx<range.x+trackWidth && my>=range.y && my<range.y+20;
            AeUi.sliderKnob(g,handle,AeScaleSlider.knobY(range.y+12,5),hovered || dragging==range,true);
            g.drawString(Minecraft.getInstance().font,range.label,range.x,range.y,AeUpgradeStyle.TEXT,false);
            AeUpgradeStyle.inset(g,range.x+range.width-46,range.y+3,44,18,range.box.isFocused());
            range.box.render(g,mx,my,0);
        }
        for (var slider : sliders) {
            var box=slider.box;
            int handle = slider.thumb();
            AeUpgradeStyle.inset(g,slider.x,slider.y+6,slider.trackWidth,TRACK_HEIGHT,false);
            g.fill(slider.x+1,slider.y+7,handle+HANDLE_WIDTH/2,slider.y+7+TRACK_HEIGHT-2,AeUpgradeStyle.ACCENT);
            AeUi.sliderKnob(g,handle,AeScaleSlider.knobY(slider.y+6,TRACK_HEIGHT),
                    sliding==slider || trackHovered(slider,mx,my),true);
            AeUpgradeStyle.inset(g,slider.boxX,slider.y,slider.boxWidth,18,box.isFocused());
            box.render(g,mx,my,0);
        }
    }
    private static boolean trackHovered(SliderNumber slider, int mx, int my) {
        return mx>=slider.x && mx<slider.x+slider.trackWidth && my>=slider.y+3 && my<slider.y+16;
    }
    boolean click(double x, double y) {
        boolean hit = false;
        for (var number : numbers) {
            boolean inside = x>=number.x && x<number.x+number.width && y>=number.y && y<number.y+18;
            if (number.box.isFocused() && !inside) commit(number);
            number.box.setFocused(inside);
            if (inside) { number.box.mouseClicked(Math.max(number.box.getX(),Math.min(x,number.box.getX()+number.box.getWidth()-1)), number.box.getY()+4, 0); hit = true; }
        }
        for (var slider : sliders) {
            boolean inside = x>=slider.boxX && x<slider.boxX+slider.boxWidth && y>=slider.y && y<slider.y+18;
            if (slider.box.isFocused() && !inside) commit(slider);
            slider.box.setFocused(inside);
            if (inside) {
                slider.box.mouseClicked(Math.max(slider.box.getX(),Math.min(x,slider.box.getX()+slider.box.getWidth()-1)),
                        slider.box.getY()+4, 0);
                return true;
            }
            if (trackHovered(slider, (int)x, (int)y)) { sliding = slider; drag(x); return true; }
        }
        for (var range : ranges) {
            boolean inBox=x>=range.x+range.width-46 && x<range.x+range.width-2
                    && y>=range.y+3 && y<range.y+21;
            if(range.box.isFocused()&&!inBox)commit(range);
            range.box.setFocused(inBox);
            if(inBox){range.box.mouseClicked(x,y,0);return true;}
            if(x>=range.x && x<range.x+range.width-50 && y>=range.y+9 && y<range.y+20){
                dragging=range;drag(x);return true;
            }
        }
        return hit;
    }
    boolean drag(double x) {
        if (sliding != null) {
            sliding.value = Math.max(sliding.min, Math.min(sliding.max, sliding.min
                    + (int)Math.round(AeScaleSlider.ratio(x,sliding.x,sliding.trackWidth)*(sliding.max-sliding.min))));
            sliding.box.setValue(Integer.toString(sliding.value));
            return true;
        }
        if (dragging == null) return false;
        dragging.value = Math.max(dragging.min, Math.min(dragging.max, dragging.min
                +(int)Math.round(AeScaleSlider.ratio(x,dragging.x,dragging.width-50)*(dragging.max-dragging.min))));
        dragging.box.setValue(Integer.toString(dragging.value));
        return true;
    }
    void release() {
        if (sliding != null) { send(sliding.action, sliding.value); sliding = null; }
        if (dragging != null) { send(dragging.action, dragging.value); dragging = null; }
    }
    /** 用服务端回传的状态刷新未被编辑的控件，保证夹取后的真实值可见。 */
    void sync(NetworkLinkerUpgradePayloads.State state) {
        if (state == null) return;
        for (var slider : sliders) {
            if (sliding == slider || slider.box.isFocused()) continue;
            int value = "xp".equals(slider.action) ? state.xpLevel() : slider.value;
            if (value == slider.value) continue;
            slider.value = value;
            slider.box.setValue(Integer.toString(value));
        }
        for (var range : ranges) {
            if (dragging == range || range.box.isFocused()) continue;
            Integer latest = switch (range.action) {
                case "magnet_radius" -> state.magnetRadius();
                case "light_radius" -> state.lightRadius();
                case "light_threshold" -> state.lightThreshold();
                default -> null;
            };
            if (latest != null) {range.value = latest;range.box.setValue(Integer.toString(latest));}
        }
    }
    boolean key(int key, int scan, int modifiers) {
        for (var number : numbers) if (number.box.isFocused()) {
            if (key == 257 || key == 335 || key == 256) { commit(number); number.box.setFocused(false); }
            else number.box.keyPressed(key, scan, modifiers);
            return true;
        }
        for (var slider : sliders) if (slider.box.isFocused()) {
            if (key == 257 || key == 335 || key == 256) { commit(slider); slider.box.setFocused(false); }
            else slider.box.keyPressed(key, scan, modifiers);
            return true;
        }
        for (var range : ranges) if (range.box.isFocused()) {
            if(key==257||key==335||key==256)commit(range);
            else range.box.keyPressed(key,scan,modifiers);
            return true;
        }
        return false;
    }
    boolean character(char character, int modifiers) {
        for (var number : numbers) if (number.box.isFocused()) {
            number.box.charTyped(character, modifiers); return true;
        }
        for (var slider : sliders) if (slider.box.isFocused()) {
            slider.box.charTyped(character, modifiers); return true;
        }
        for (var range : ranges) if (range.box.isFocused()) {
            range.box.charTyped(character, modifiers); return true;
        }
        return false;
    }
    void blur() {
        for (var number : numbers) if (number.box.isFocused()) { commit(number); number.box.setFocused(false); }
        for (var slider : sliders) if (slider.box.isFocused()) { commit(slider); slider.box.setFocused(false); }
        for (var range : ranges) if (range.box.isFocused()) commit(range);
    }
    private void commit(NumberField number) {
        int value;
        try { value = Integer.parseInt(number.box.getValue()); } catch (NumberFormatException ex) { value = number.min; }
        value = Math.max(number.min, Math.min(number.max, value));
        number.box.setValue(Integer.toString(value)); send(number.action, value);
    }
    private void commit(SliderNumber slider) {
        int value;
        try { value = Integer.parseInt(slider.box.getValue()); } catch (NumberFormatException ex) { value = slider.min; }
        value = Math.max(slider.min, Math.min(slider.cap, value));
        slider.value = value;
        slider.box.setValue(Integer.toString(value)); send(slider.action, value);
    }
    private void commit(Range range) {
        int value=range.value;
        try { value=Integer.parseInt(range.box.getValue()); } catch(NumberFormatException ignored) { }
        range.value=Math.clamp(value,range.min,range.max);
        range.box.setValue(Integer.toString(range.value));
        range.box.setFocused(false);
        send(range.action,range.value);
    }
    private void send(String action, int value) {
        PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.Configure(page, action, "", value));
    }
    private record NumberField(String action, EditBox box, int x, int y, int width, int min, int max) {}
    private static final class Range {
        final String action, label;
        final int x,y,width,min,max;
        final EditBox box;
        int value;
        Range(String action,String label,int x,int y,int width,int value,int min,int max,EditBox box) {
            this.action=action;this.label=label;this.x=x;this.y=y;this.width=width;this.value=value;this.min=min;this.max=max;this.box=box;
        }
    }
    private static final class SliderNumber {
        final String action;
        final EditBox box;
        final int x,y,trackWidth,boxX,boxWidth,min,max,cap;
        int value;
        SliderNumber(String action, EditBox box, int x, int y, int trackWidth, int boxX, int boxWidth,
                     int value, int min, int max, int cap) {
            this.action=action;this.box=box;this.x=x;this.y=y;this.trackWidth=trackWidth;
            this.boxX=boxX;this.boxWidth=boxWidth;this.value=value;this.min=min;this.max=max;this.cap=cap;
        }
        /** 把手位置；数值高于拖动条量程时停在最右端。 */
        int thumb() {
            int shown = Math.max(min, Math.min(max, value));
            return AeScaleSlider.thumb(x,trackWidth,(shown-min)/(double)(max-min));
        }
    }
}
