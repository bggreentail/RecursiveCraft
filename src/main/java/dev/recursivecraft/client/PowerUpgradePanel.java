package dev.recursivecraft.client;

import appeng.client.gui.me.common.MEStorageScreen;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;

/** Current compact AE sidecar; no item slots are needed for charging toggles. */
public final class PowerUpgradePanel extends TerminalSidecarPanel {
    private CompoundTag state;
    private boolean help;
    private static Screen pendingScreen;
    private net.minecraft.client.gui.components.EditBox speed;
    private static final String[] FLAGS={"inventory","armor","offhand","curios","nearby"};
    private static final String[] LABELS={"物品栏充电","装备充电","副手充电","饰品充电","周围机器供电"};
    private PowerUpgradePanel(MEStorageScreen<?> screen,CompoundTag state){super(screen,"power",266);this.state=state;shell.headerActionsWidth=24;
        speed=ProjectionUi.edit(80,208,50,9,net.minecraft.network.chat.Component.literal("供电速度"));
        ((CompactUpgradeEditBox)speed).setBaselineOffset(1);
        speed.setFilter(s->s.isEmpty()||s.matches("[0-9]{1,7}"));speed.setMaxLength(7);speed.setValue(Integer.toString(state.getInt("speed")));
    }
    static void receive(Screen screen,CompoundTag data){
        if(active instanceof PowerUpgradePanel p&&p.screen==screen){p.state=data;if(!p.speed.isFocused())p.speed.setValue(Integer.toString(data.getInt("speed")));}
        else if(screen==pendingScreen&&screen instanceof MEStorageScreen<?> terminal
                && NetworkLinkerUpgradeClient.acceptFeature(screen,"power")){pendingScreen=null;new PowerUpgradePanel(terminal,data).show();}
    }
    static void requestOpen(Screen screen){pendingScreen=screen;TerminalFeaturesClient.send("power","open","",0);}
    static void cancelPending(){pendingScreen=null;}
    static void tickCurrent(){var mc=net.minecraft.client.Minecraft.getInstance();if(pendingScreen!=null&&pendingScreen!=mc.screen)pendingScreen=null;if(active instanceof PowerUpgradePanel p&&p.screen==mc.screen&&mc.player!=null&&mc.player.tickCount%20==0)TerminalFeaturesClient.send("power","refresh","",0);}
    @Override void draw(GuiGraphics g,int mx,int my,float partial){
        JoinedUpgradeSidecar.helpButton(g,JoinedUpgradeSidecar.helpX(shell.width),JoinedUpgradeSidecar.RETURN_Y,helpHit(mx,my));
        if(help){String[] lines={"自动为携带的设备充电。","可分别开关充电位置。","机器范围：玩家周围 8 格。","限速由所有目标共用。","无上限受能源接口约束。","FE 从联通存电磁盘提取。","AE 与 FE 按配置比例转换。","自动模式优先 FE，不足用 AE。"};for(int i=0;i<lines.length;i++)text(g,lines[i],8,46+i*18);return;}
        int mode=state.getInt("mode");text(g,"取电模式",8,46);
        for(int i=0;i<3;i++){String label=new String[]{"AE","FE","自动"}[i];ProjectionUi.drawButton(g,75+i*31,40,29,18,label,mode==i||hit(mx,my,75+i*31,40,29,18),true);}
        for(int i=0;i<FLAGS.length;i++)besideToggle(g,LABELS[i],62+i*19,state.getBoolean(FLAGS[i]),mx,my);
        besideToggle(g,"自动转换",159,state.getBoolean("convert"),mx,my);
        besideToggle(g,"无上限",181,state.getBoolean("unlimited"),mx,my);
        text(g,"供电速度",8,208);
        if(state.getBoolean("unlimited"))text(g,"无限制",80,208);else {text(g,"FE/t",140,208);speed.render(g,mx,my,partial);}
        if(!state.getBoolean("disk"))text(g,"未联通存电磁盘",8,242);
    }
    @Override void click(double x,double y,int button){if(button!=0)return;
        if(helpHit(x,y)){blur();help=!help;UpgradeClickSound.play();return;}
        if(help)return;
        for(int i=0;i<3;i++)if(hit(x,y,75+i*31,40,29,18)){send("mode",i);return;}
        for(int i=0;i<FLAGS.length;i++)if(toggleHit(x,y,LABELS[i],62+i*19)){blur();send(FLAGS[i],state.getBoolean(FLAGS[i])?0:1);return;}
        if(toggleHit(x,y,"自动转换",159)){blur();send("convert",state.getBoolean("convert")?0:1);return;}
        if(toggleHit(x,y,"无上限",181)){blur();send("unlimited",state.getBoolean("unlimited")?0:1);return;}
        if(!state.getBoolean("unlimited")&&hit(x,y,76,204,58,17)){speed.setFocused(true);speed.mouseClicked(x,y,button);}else blur();
    }
    private boolean helpHit(double x,double y){return hit(x,y,JoinedUpgradeSidecar.helpX(shell.width),JoinedUpgradeSidecar.RETURN_Y,JoinedUpgradeSidecar.RETURN_W,JoinedUpgradeSidecar.RETURN_H);}
    private static boolean toggleHit(double x,double y,String label,int row){return hit(x,y,JoinedUpgradeSidecar.toggleBesideLabelX(label,8),row,34,19);}
    private static void besideToggle(GuiGraphics g,String label,int row,boolean on,int mx,int my){text(g,label,8,row+6);JoinedUpgradeSidecar.toggleRow(g,JoinedUpgradeSidecar.toggleBesideLabelX(label,8),row,on,toggleHit(mx,my,label,row));}
    private void send(String action,int value){UpgradeClickSound.play();TerminalFeaturesClient.send("power",action,"",value);}
    @Override boolean character(char ch,int mods){return speed.isFocused()&&speed.charTyped(ch,mods);}
    @Override boolean key(int key,int scan,int mods){if(!speed.isFocused())return false;if(key==257||key==335){blur();return true;}return speed.keyPressed(key,scan,mods);}
    @Override void blur(){if(speed.isFocused()){speed.setFocused(false);try{send("speed",Integer.parseInt(speed.getValue()));}catch(NumberFormatException ignored){speed.setValue(Integer.toString(state.getInt("speed")));}}}
    @Override void closed(){blur();}
}
