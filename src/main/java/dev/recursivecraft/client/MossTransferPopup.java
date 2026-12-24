package dev.recursivecraft.client;
import dev.recursivecraft.content.*;
import dev.recursivecraft.content.MossTransferSettings.Order;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
/** Modal controls keep the real menu open; every input is captured until returning. */
final class MossTransferPopup {
 static final int RATE_WIDTH=278,RATE_HEIGHT=132,ROW_Y=34,ROW_GAP=32,SLIDER_X=48,SLIDER_WIDTH=126,FIELD_X=188,FIELD_WIDTH=72;
 private final MossIOBusMenu menu;private final Runnable close;
 private final boolean rate,books;private final List<Button> buttons=new ArrayList<>();private final EditBox[] fields=new EditBox[2];
 private final int[] pending={-1,-1};private int drag=-1,x,y,w,h;
 MossTransferPopup(MossIOBusMenu menu,Runnable close,boolean rate,boolean books,int width,int height){this.menu=menu;this.close=close;this.rate=rate;this.books=books;layout(width,height);}
 boolean rate(){return rate;}
 void layout(int width,int height){
  boolean[] focused={fields[0]!=null&&fields[0].isFocused(),fields[1]!=null&&fields[1].isFocused()};
  String[] drafts={fields[0]==null?null:fields[0].getValue(),fields[1]==null?null:fields[1].getValue()};buttons.clear();
  var orders=Arrays.stream(Order.values()).filter(o->!books||o.forBooks()).toList();w=rate?RATE_WIDTH:174;h=rate?RATE_HEIGHT:48+orders.size()*22;x=(width-w)/2;y=(height-h)/2;
  if(rate){for(int i=0;i<2;i++){var box=ProjectionUi.edit(x+FIELD_X,y+ROW_Y+i*ROW_GAP+4,FIELD_WIDTH,9,Component.literal(i==0?"输入速率":"输出速率"));box.setMaxLength(10);box.setFilter(text->text.matches("[0-9]*"));box.setValue(drafts[i]==null?Integer.toString(shown(i)):drafts[i]);box.setFocused(focused[i]);fields[i]=box;}
   buttons.add(ProjectionUi.create(x+12,y+100,100,18,Component.literal("恢复 AE 默认"),b->{blur();menu.action("rate_reset",true,"");close.run();}));
   buttons.add(ProjectionUi.create(x+w-82,y+100,70,18,Component.literal("返回"),b->finish()));
  }else{int i=0;for(var order:orders){buttons.add(ProjectionUi.create(x+12,y+28+i++*22,w-24,18,Component.literal(order.label),b->{menu.action(books?"book_order":"container_order",false,order.name());close.run();}));}buttons.add(ProjectionUi.create(x+w-62,y+h-20,50,16,Component.literal("返回"),b->close.run()));}
 }
 private int actual(int row){return row==0?menu.inputRate:menu.outputRate;}
 private int shown(int row){return pending[row]>=0?pending[row]:actual(row);}
 void tick(){if(!rate)return;for(int i=0;i<2;i++){if(menu.customRate&&pending[i]==actual(i))pending[i]=-1;if(!fields[i].isFocused()&&drag!=i)fields[i].setValue(Integer.toString(shown(i)));}}
 private void submit(int row,int value,boolean force){if(!menu.rateUnlocked)return;if(force||value!=shown(row)||!menu.customRate&&pending[row]<0){pending[row]=value;menu.action("rate",row==0,Integer.toString(value));}}
 private void commit(int row){var text=fields[row].getValue();if(!text.isEmpty()){int value=MossTransferSettings.parse(text);submit(row,value,false);fields[row].setValue(Integer.toString(value));}else fields[row].setValue(Integer.toString(shown(row)));}
 private void blur(){if(!rate)return;for(int i=0;i<2;i++){if(fields[i].isFocused())commit(i);fields[i].setFocused(false);}}
 void finish(){blur();close.run();}
 void render(GuiGraphics g,int mx,int my,float partial){
  g.fill(0,0,2*x+w+1,2*y+h+1,0xA0000000);drawFrame(g,x,y,w,h,rate,books);
  if(rate)for(int i=0;i<2;i++){drawSlider(g,x+SLIDER_X,y+ROW_Y+i*ROW_GAP,SLIDER_WIDTH,shown(i),drag==i||inside(mx,my,x+SLIDER_X,y+ROW_Y+i*ROW_GAP,SLIDER_WIDTH,18));fields[i].render(g,mx,my,partial);}
  for(var button:buttons)button.render(g,mx,my,partial);
  if(rate&&mx>=x+12&&mx<x+174&&my>=y+ROW_Y&&my<y+ROW_Y+ROW_GAP+18)g.renderTooltip(Minecraft.getInstance().font,List.of(Component.literal("0～21 亿物品/秒；0 暂停该方向"),Component.literal("流体沿用 AE 每操作资源量；共用所有容器的额度"),Component.literal("按 20 游戏刻计一秒；滑条对数调节，右框精确输入")),Optional.empty(),mx,my);
  if(!menu.actionError.isBlank())g.renderTooltip(Minecraft.getInstance().font,Component.literal(menu.actionError),mx,my);
 }
 static void drawFrame(GuiGraphics g,int x,int y,int w,int h,boolean rate,boolean books){AeUi.panel(g,x,y,w,h);var font=Minecraft.getInstance().font;g.drawString(font,rate?"输入输出速率（个/秒）":books?"书签输出顺序":"容器输入输出顺序",x+12,y+12,AeUi.TEXT,false);if(rate)for(int i=0;i<2;i++)g.drawString(font,i==0?"输入":"输出",x+12,y+ROW_Y+i*ROW_GAP+5,AeUi.TEXT,false);}
 static void drawSlider(GuiGraphics g,int x,int y,int width,int value,boolean hover){int thumb=AeScaleSlider.thumb(x,width,MossTransferSettings.toSlider(value));g.fill(x,y+6,x+width,y+11,AeUi.SHADOW);g.fill(x+1,y+7,x+width-1,y+10,AeUi.SUNK);g.fill(x+1,y+7,thumb+AeUi.SLIDER_KNOB_WIDTH/2,y+10,AeUi.ACCENT);AeUi.sliderKnob(g,thumb,AeScaleSlider.knobY(y+6,5),hover,true);}
 private static boolean inside(double mx,double my,int x,int y,int w,int h){return mx>=x&&mx<x+w&&my>=y&&my<y+h;}
 boolean click(double mx,double my,int button){
  if(rate){int selected=-1;for(int i=0;i<2;i++)if(inside(mx,my,fields[i].getX()-4,fields[i].getY()-4,FIELD_WIDTH+8,17))selected=i;
   for(int i=0;i<2;i++){if(fields[i].isFocused()&&i!=selected)commit(i);fields[i].setFocused(i==selected);}if(selected>=0){fields[selected].mouseClicked(Math.max(fields[selected].getX(),Math.min(mx,fields[selected].getX()+FIELD_WIDTH-1)),fields[selected].getY()+4,button);return true;}
   if(button==0)for(int i=0;i<2;i++)if(inside(mx,my,x+SLIDER_X,y+ROW_Y+i*ROW_GAP,SLIDER_WIDTH,18)){drag=i;drag(mx);return true;}
  }
  for(var control:buttons)if(control.mouseClicked(mx,my,button))return true;return true;
 }
 boolean drag(double mx){if(drag>=0){int value=MossTransferSettings.fromSlider(AeScaleSlider.ratio(mx,x+SLIDER_X,SLIDER_WIDTH));if(value!=shown(drag))UpgradeClickSound.play();submit(drag,value,false);fields[drag].setValue(Integer.toString(value));}return true;}
 boolean release(double mx){if(drag>=0){drag(mx);submit(drag,shown(drag),true);drag=-1;}return true;}
 boolean key(int key,int scan,int mods){if(key==GLFW.GLFW_KEY_ESCAPE){finish();return true;}if(rate){if(key==GLFW.GLFW_KEY_ENTER||key==GLFW.GLFW_KEY_KP_ENTER){blur();return true;}for(var field:fields)if(field.isFocused()){field.keyPressed(key,scan,mods);return true;}}return true;}
 boolean character(char character,int mods){if(rate)for(var field:fields)if(field.isFocused())field.charTyped(character,mods);return true;}
}
