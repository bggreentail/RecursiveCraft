package dev.recursivecraft.client;

import dev.recursivecraft.network.CraftlinePayloads.ResourceAmount;
import dev.recursivecraft.runtime.CraftResource;
import dev.recursivecraft.client.integration.jei.JeiBookmarkBridge;
import dev.recursivecraft.client.integration.jei.JeiSearchBookmark;
import net.minecraft.client.gui.components.EditBox;
import mezz.jei.api.constants.VanillaTypes;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.stream.Stream;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.runtime.IJeiRuntime;
import mezz.jei.common.util.ImmutableRect2i;
import mezz.jei.gui.overlay.elements.IElement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ScreenEvent.MouseButtonPressed.Pre;
import net.neoforged.neoforge.client.event.ScreenEvent.Render.Post;
import net.neoforged.neoforge.common.NeoForge;

public final class JeiSelectionOverlay {
   private static JeiSelectionOverlay active;
   private final IJeiRuntime jei;
   private final Map<String, ItemStack> selected = new LinkedHashMap<>();
   private final Set<String> bookmarkSelected = new LinkedHashSet<>();
   private String scopeKey;
   private JeiManualFolders folders;
   private List<String> unitOrder=List.of();
   private final Map<IElement<?>,String> elementUnits=new IdentityHashMap<>();
   private final Map<String,Boolean> stockGroups=new LinkedHashMap<>();
   private SlotItem dragSource;
   private Screen dragScreen;
   private boolean dragging;
   private double dragX,dragY;
   private String menuItem="";
   private String dragUnit;
   private boolean folderDrag;
   private final Map<String,Integer> folderOffsets=new LinkedHashMap<>(),folderSizes=new LinkedHashMap<>();
   private String resizeId;
   private int resizeLeft,resizeTop,resizeColumns,resizeRows;
   private Screen resizeScreen;
   private static Runnable nativeDragReset=()->{};
   public static void nativeDragReset(Runnable reset){nativeDragReset=reset;}
   private boolean marquee;
   private int marqueeButton;
   private JeiSelectionOverlay.SlotItem pressedSlot;
   private int ax;
   private int ay;
   private int bx;
   private int by;
   private int menuX = -1;
   private int menuY = -1;
   enum Menu {
      SELECTION("创建统一合成", "删除框选"),
      SEARCH("收藏搜索条件", "创建统一合成", "新建普通收藏夹"),
      FOLDER("打开搜索", "创建统一合成", "删除收藏夹", "新建普通收藏夹"),
      MANUAL("创建统一合成", "新建普通收藏夹", "删除收藏夹"),
      ITEM("从收藏夹移除", "新建普通收藏夹");
      final List<String> labels;
      Menu(String... labels) { this.labels = List.of(labels); }
      int height() { return 6 + 22 * labels.size(); }
   }
   private Menu menu = Menu.SELECTION;
   private ItemStack menuFolder = ItemStack.EMPTY;
   private String menuQuery = "";
   private int consumedButton = -1;
   private Screen menuScreen;
   private int groupColumns = 1;
   private record CellKey(IElement<?> original,String group,boolean blank,boolean result,int index) { }
   private Map<CellKey,IElement<?>> groupCells = new LinkedHashMap<>();
   private List<IElement<?>> projectedSource,projectedElements;
   public record GroupSlot(ImmutableRect2i area,IElement<?> element,JeiBookmarkGroupElement group) { }

   /** Groups consume real JEI cells, including row padding; native bounds never overlap the GUI. */
   public static List<IElement<?>> nativeBookmarkElements(List<IElement<?>> elements) {
      if (active == null || active.scopeKey == null) return elements;
      if(active.projectedSource!=null&&active.projectedSource.equals(elements))return active.projectedElements;
      Map<IElement<?>,String> keys = new IdentityHashMap<>();
      for (IElement<?> element : elements) element.getTypedIngredient().getItemStack()
         .filter(s -> !s.isEmpty()).ifPresent(s -> keys.put(element, key(s)));
      active.bookmarkSelected.retainAll(new LinkedHashSet<>(keys.values()));
      Map<String,Integer> ranks = new LinkedHashMap<>();
      for (String id : active.selected.keySet())
         if (active.bookmarkSelected.contains(id)) ranks.put(id,ranks.size());
      List<IElement<?>> selected = elements.stream().filter(e->ranks.containsKey(keys.get(e)))
         .sorted(Comparator.comparingInt(e->ranks.get(keys.get(e)))).toList();
      List<IElement<?>> result = new ArrayList<>();
      Map<CellKey,IElement<?>> nextCells = new LinkedHashMap<>();
      var units=new LinkedHashMap<String,List<IElement<?>>>();
      var unitFolders=new LinkedHashMap<String,ItemStack>();
      if(!selected.isEmpty()){units.put("selection",selected);unitFolders.put("selection",ItemStack.EMPTY);}
      active.elementUnits.clear();
      active.stockGroups.clear();
      if(active.folders!=null)for(var folder:active.folders.store.folders()){
         units.put(folder.unit(),active.folders.members(folder,active.jei));unitFolders.put(folder.unit(),active.folders.marker(folder));
      }
      var occurrences=new java.util.HashMap<String,Integer>();
      for(IElement<?> element:elements){
         if(ranks.containsKey(keys.get(element)))continue;
         var stack=element.getTypedIngredient().getItemStack().orElse(ItemStack.EMPTY);
         var query=JeiSearchBookmark.read(stack);
         String identity=stack.isEmpty()?String.valueOf(element.getTypedIngredient().getIngredient()):CraftResource.exactItem(stack).wire();
         String unit="native:"+identity+":"+occurrences.merge(identity,1,Integer::sum);
         active.elementUnits.put(element,unit);
         if(query.isPresent()){
            List<IElement<?>> members=new ArrayList<>();members.add(element);
            members.addAll(JeiBookmarkQueries.results(active.jei,query.get()));
            units.put(unit,members);unitFolders.put(unit,stack);
         }else units.put(unit,List.of(element));
      }
      active.unitOrder=active.folders==null?List.copyOf(units.keySet()):active.folders.store.arrange(units.keySet());
      var packing=new ArrayList<BookmarkFolderPacking.Unit>();
      for(String unit:active.unitOrder){
         int columns=active.groupColumns,rows=0;var members=units.get(unit);
         active.stockGroups.put(unit,unitFolders.containsKey(unit)&&JeiSearchBookmark.read(unitFolders.get(unit)).map(q->dev.recursivecraft.search.EnhancedSearchIndex.usesStock(q.text())).orElse(false));
         if(unit.startsWith("folder:")&&active.folders!=null){
            var folder=active.folders.store.get(unit.substring(7));columns=folder.columns();rows=folder.rows();
            if(folder.id().equals(active.resizeId)){columns=active.resizeColumns;rows=active.resizeRows;}
            active.folderSizes.put(folder.id(),Math.max(0,members.size()-1));
            if(rows>0){
               int capacity=BookmarkFolderPacking.capacity(columns,rows,active.groupColumns);
               int offset=Math.clamp(active.folderOffsets.getOrDefault(folder.id(),0),0,Math.max(0,members.size()-1-capacity));active.folderOffsets.put(folder.id(),offset);
               var visible=new ArrayList<IElement<?>>();if(!members.isEmpty())visible.add(members.getFirst());
               visible.addAll(members.subList(Math.min(members.size(),1+offset),Math.min(members.size(),1+offset+capacity)));members=visible;units.put(unit,members);
            }
         }
         packing.add(new BookmarkFolderPacking.Unit(unit,members.size(),columns,rows,unitFolders.containsKey(unit)));
      }
      var packed=BookmarkFolderPacking.pack(packing,active.groupColumns);
      IElement<?> filler=units.values().stream().filter(list->!list.isEmpty()).findFirst().map(List::getFirst).orElse(null);
      for(int position=0;position<packed.size();position++){
         var cell=packed.get(position);
         if(cell==null){if(filler!=null)result.add(active.groupCell(nextCells,filler,"",ItemStack.EMPTY,true,false,-position-1));continue;}
         var members=units.get(cell.unit());var marker=unitFolders.get(cell.unit());
         if(marker==null){
            var original=members.get(cell.member());
            var wrapped=active.groupCell(nextCells,original,"",ItemStack.EMPTY,false,false,position);
            active.elementUnits.put(wrapped,cell.unit());result.add(wrapped);continue;
         }
         boolean blank=cell.member()<0;var original=members.get(blank?0:cell.member());
         result.add(active.groupCell(nextCells,original,cell.unit(),marker,blank,!marker.isEmpty()&&cell.member()>0,position));
      }
      active.groupCells=nextCells;
      active.projectedSource=List.copyOf(elements);active.projectedElements=List.copyOf(result);
      return active.projectedElements;
   }

   private void appendGroup(List<IElement<?>> output,Map<CellKey,IElement<?>> next,List<IElement<?>> members,String id,ItemStack folder,boolean query){
      if(members.isEmpty())return;
      while(output.size()%Math.max(1,groupColumns)!=0)output.add(groupCell(next,members.getFirst(),"",folder,true,false,-output.size()-1));
      for(int i=0;i<members.size();i++)output.add(groupCell(next,members.get(i),id,folder,false,query&&i>0,i));
      int padding=Math.floorMod(-members.size(),Math.max(1,groupColumns));
      String paddingGroup=members.size()<groupColumns?"":id;
      for(int i=0;i<padding;i++)output.add(groupCell(next,members.getFirst(),paddingGroup,folder,true,false,members.size()+i));
   }

   private IElement<?> groupCell(Map<CellKey,IElement<?>> next,IElement<?> original,String id,ItemStack folder,boolean blank,boolean result,int index){
      CellKey key=new CellKey(original,id,blank,result,index);
      var cell=groupCells.get(key);
      if(cell==null)cell=JeiBookmarkGroupElement.wrap(original,id,folder,blank,result,stockGroups.getOrDefault(id,false));
      next.put(key,cell);return cell;
   }

   public static void nativeBoundsUpdated(){
      if(active==null)return;
      try{
         Object contents=JeiBookmarkQueries.field(active.jei.getBookmarkOverlay(),"contents");
         Object grid=JeiBookmarkQueries.field(contents,"ingredientGrid");
         int columns=((ImmutableRect2i)call(grid,"getArea")).width()/JeiBookmarkSelectionLayout.PITCH;
         if(columns>0&&columns!=active.groupColumns){active.groupColumns=columns;active.bookmarksChanged();}
      }catch(ReflectiveOperationException ignored) { }
   }

   public static boolean nativeSplitDrawing(){
      if(active==null)return false;
      try{return JeiBookmarkQueries.field(active.jei.getBookmarkOverlay(),"contents").getClass().getName().contains(".ingredients.");}
      catch(ReflectiveOperationException ignored){return false;}
   }

   public static boolean skipNativeGroupRendering(Object slot){
      try{return JeiBookmarkGroupElement.of((IElement<?>)call(slot,"getElement"))!=null;}
      catch(ReflectiveOperationException ignored){return false;}
   }

   public static List<GroupSlot> nativeGroupSlots(){
      if(active==null||!active.bookmarkDisplayed())return List.of();
      try{
         Object contents=JeiBookmarkQueries.field(active.jei.getBookmarkOverlay(),"contents");
         List<GroupSlot> result=new ArrayList<>();
         try(Stream<?> slots=(Stream<?>)call(contents,"getSlots")){
            for(Object slot:slots.toList()){
               IElement<?> element=(IElement<?>)call(slot,"getElement");var group=JeiBookmarkGroupElement.of(element);
               if(group!=null)result.add(new GroupSlot((ImmutableRect2i)call(slot,"getArea"),element,group));
            }
         }
         return result;
      }catch(ReflectiveOperationException ignored){return List.of();}
   }

   public static boolean nativeGroupBlank(double x,double y){
      var bounds=nativeGridArea();if(bounds==null||!bounds.contains(x,y))return false;
      return nativeGroupSlots().stream().anyMatch(s->s.group().blank&&s.area().contains(x,y));
   }

   private static ImmutableRect2i nativeGridArea(){
      if(active==null)return null;
      try{return (ImmutableRect2i)call(JeiBookmarkQueries.field(JeiBookmarkQueries.field(active.jei.getBookmarkOverlay(),"contents"),"ingredientGrid"),"getArea");}
      catch(ReflectiveOperationException ignored){return null;}
   }

   public static void drawNativeGroups(GuiGraphics graphics,int x,int y){
      var slots=nativeGroupSlots();
      var viewport=nativeGridArea();if(slots.isEmpty()||viewport==null)return;
      graphics.enableScissor(viewport.x(),viewport.y(),viewport.x()+viewport.width(),viewport.y()+viewport.height());
      try{
      var cells=slots.stream().filter(s->!s.group().group.isEmpty()).map(s->new JeiBookmarkGroupLayout.Cell(s.group().group,
         new JeiBookmarkSelectionLayout.Area(s.area().x(),s.area().y(),s.area().width(),s.area().height()))).toList();
      String hovered=slots.stream().filter(s->s.area().contains(x,y)&&!s.group().group.isEmpty()).map(s->s.group().group).findFirst().orElse("");
      for(var frame:JeiBookmarkGroupLayout.frames(cells)){
         JeiBookmarkSelectionDrawing.background(graphics,frame.area(),frame.group().equals(hovered));
      }
      for(var slot:slots){
         if(slot.group().blank||!slot.element().isVisible())continue;
         var a=slot.area();if(a.contains(x,y))graphics.fill(a.x()+1,a.y()+1,a.x()+a.width()-1,a.y()+a.height()-1,0x40FFFFFF);
         var typed=slot.element().getTypedIngredient();
         JeiBookmarkBridge.render(graphics,typed.getIngredient(),a.x()+1,a.y()+1);
         long count=typed.getItemStack().filter(stack->!folderMarker(stack)).map(SearchInventory::amount).orElse(-1L);
         boolean inventoryCount=count>0;
         var overlay=slot.element().createRenderOverlay();
         if(overlay!=null&&!inventoryCount)overlay.draw(graphics,a.x()+1,a.y()+1);
         else typed.getItemStack().ifPresent(stack->{if(inventoryCount)graphics.renderItemDecorations(Minecraft.getInstance().font,stack,a.x()+1,a.y()+1,"");else graphics.renderItemDecorations(Minecraft.getInstance().font,stack,a.x()+1,a.y()+1);});

         if(inventoryCount){
            String label=SearchInventory.label(count);var font=Minecraft.getInstance().font;
            graphics.pose().pushPose();float scale=Math.min(1f,17f/Math.max(1,font.width(label)));
            graphics.pose().translate(a.x()+17,a.y()+17,240);graphics.pose().scale(scale,scale,1);
            graphics.drawString(font,label,-font.width(label),-8,0xFFFFFF,true);graphics.pose().popPose();
         }

      }
      if(!hovered.isEmpty()){
         var handle=active.resizeHandle(slots,hovered);
         if(handle!=null)JeiBookmarkSelectionDrawing.resizeGrip(graphics,handle);
      }
      }finally{graphics.disableScissor();}
   }

   private void bookmarksChanged() {
      projectedSource=null;projectedElements=null;
      try {
         Field dirty = this.jei.getBookmarkOverlay().getClass().getDeclaredField("screenPropertiesDirty");
         dirty.setAccessible(true); dirty.setBoolean(this.jei.getBookmarkOverlay(), true);
      } catch (ReflectiveOperationException ignored) { }
   }
   public static void queryResultsChanged(){if(active!=null)active.bookmarksChanged();}
   public static boolean hasFolders(){return active!=null&&active.scopeKey!=null&&active.folders!=null&&!active.folders.store.folders().isEmpty();}
   static String stockLabel(long amount){if(amount<1000)return Long.toString(amount);String[] suffix={"","k","M","G","T","P","E"};double value=amount;int i=0;while(value>=1000&&i<suffix.length-1){value/=1000;i++;}return String.format(java.util.Locale.ROOT,"%.1f%s",value,suffix[i]);}

   private EditBox searchField() {
      try {
         Field field = this.jei.getIngredientListOverlay().getClass().getDeclaredField("searchField");
         field.setAccessible(true); return (EditBox)field.get(this.jei.getIngredientListOverlay());
      } catch (ReflectiveOperationException | ClassCastException ignored) { return null; }
   }

   private boolean bookmarkGridContains(double x, double y) {
      if (!bookmarkDisplayed()) return false;
      try {
         Field field = this.jei.getBookmarkOverlay().getClass().getDeclaredField("contents");
         field.setAccessible(true);
         return ((ImmutableRect2i)call(field.get(this.jei.getBookmarkOverlay()), "getSlotBackgroundArea")).contains(x, y);
      } catch (ReflectiveOperationException ignored) { return false; }
   }

   private void openMenu(Menu type, double x, double y, Screen screen) {
      this.menu = type;
      this.menuScreen = screen;
      var area = menuArea(type, (int)x, (int)y, screen.width, screen.height);
      this.menuX = area.x(); this.menuY = area.y();
   }

   private JeiSearchBookmark.Search currentSearch() {
      Map<String,String> bindings = Map.of();
      if (dev.recursivecraft.search.EnhancedSearchIndex.enhanced(menuQuery)) {
         this.jei.getIngredientFilter().getFilteredIngredients(VanillaTypes.ITEM_STACK);
         var session = EnhancedJeiSearch.SESSION;
         session.observe(menuQuery, menuQuery.length()); session.finish(); bindings = session.bookmarkBindings();
      }
      return new JeiSearchBookmark.Search(menuQuery, bindings);
   }

   private boolean saveSearch() {
      var query = currentSearch();
      if(query.text().isBlank()||folders==null)return false;
      try{folders.store.create("搜索 · "+query.text(),query.text(),query.bindings());folders.changed();showBookmarks();return true;}
      catch(java.io.IOException error){folderFailure(error);return false;}
   }

   private void showBookmarks(){
      try {Object toggle=JeiBookmarkQueries.field(jei.getBookmarkOverlay(),"toggleState");toggle.getClass().getMethod("setBookmarkEnabled",boolean.class).invoke(toggle,true);}
      catch(ReflectiveOperationException ignored) { }
      bookmarksChanged();
   }
   private void createFolder(){
      if(folders==null)return;
      try{folders.store.create("收藏夹 "+(folders.store.folders().size()+1),"",Map.of());folders.changed();showBookmarks();}
      catch(java.io.IOException error){folderFailure(error);}
   }
   private void migrateSearchFolders(){
      if(folders==null)return;
      try{
         Object list=JeiBookmarkQueries.field(jei.getBookmarkOverlay(),"bookmarkList");
         var nativeBookmarks=new ArrayList<>((List<?>)JeiBookmarkQueries.field(list,"bookmarksList"));
         for(Object bookmark:nativeBookmarks){
            var element=(IElement<?>)call(bookmark,"getElement");var stack=element.getTypedIngredient().getItemStack().orElse(ItemStack.EMPTY);
            var search=JeiSearchBookmark.read(stack);if(search.isEmpty()||!JeiManualFolders.id(stack).isEmpty())continue;
            var q=search.get();
            if(folders.store.folders().stream().noneMatch(f->f.query().equals(q.text())&&f.bindings().equals(q.bindings())))
               folders.store.create("搜索 · "+q.text(),q.text(),q.bindings());
            JeiBookmarkBridge.removeBookmark(stack);
         }
      }catch(ReflectiveOperationException|java.io.IOException error){folderFailure(error);}
   }
   private void folderFailure(Exception error){
      org.slf4j.LoggerFactory.getLogger("RecursiveCraftFavorites").warn("Cannot save favorites",error);
      OperationFeedback.show(net.minecraft.network.chat.Component.literal("收藏夹保存失败："+error.getMessage()),true);
   }
   private void deleteFolder(){
      String id=JeiManualFolders.id(menuFolder);
      if(id.isEmpty()){JeiBookmarkBridge.removeBookmark(menuFolder);return;}
      try{folders.store.delete(id);folders.changed();}catch(java.io.IOException error){folderFailure(error);}
   }
   private Menu folderMenu(ItemStack marker){return JeiSearchBookmark.read(marker).isPresent()?Menu.FOLDER:Menu.MANUAL;}
   private static boolean folderMarker(ItemStack stack){return !JeiManualFolders.id(stack).isEmpty()||JeiSearchBookmark.read(stack).isPresent();}
   private JeiBookmarkSelectionLayout.Area resizeHandle(List<GroupSlot> slots,String group){
      if(!group.startsWith("folder:"))return null;
      return slots.stream().filter(s->s.group().group.equals(group)).max(Comparator.comparingInt((GroupSlot s)->s.area().y()).thenComparingInt(s->s.area().x()))
         .map(s->new JeiBookmarkSelectionLayout.Area(s.area().x(),s.area().y(),s.area().width(),s.area().height())).orElse(null);
   }
   private void cancelDrag(){dragSource=null;dragScreen=null;dragging=false;dragUnit=null;folderDrag=false;}
   private String unitAt(double x,double y){
      try{
         Object contents=JeiBookmarkQueries.field(jei.getBookmarkOverlay(),"contents");
         try(Stream<?> slots=(Stream<?>)call(contents,"getSlots")){
            for(Object slot:slots.toList())if(!Boolean.TRUE.equals(call(slot,"isBlocked"))&&((ImmutableRect2i)call(slot,"getArea")).contains(x,y)){
               var e=(IElement<?>)call(slot,"getElement");var group=JeiBookmarkGroupElement.of(e);
               return group==null?elementUnits.get(e):group.group.isEmpty()?elementUnits.get(e):group.group;
            }
         }
      }catch(ReflectiveOperationException ignored) { }
      return null;
   }
   private ItemStack folderAt(double x,double y){
      return nativeGroupSlots().stream().filter(s->s.area().contains(x,y)&&!s.group().folder.isEmpty()).map(s->s.group().folder).findFirst().orElse(ItemStack.EMPTY);
   }
   private boolean moveOutOfFolder(SlotItem source,double x,double y){
      if(folders==null||source.folder().isEmpty()||!bookmarkGridContains(x,y)||!folderAt(x,y).isEmpty())return false;
      boolean target=false;
      try{
         Object contents=JeiBookmarkQueries.field(jei.getBookmarkOverlay(),"contents");
         try(Stream<?> slots=(Stream<?>)call(contents,"getSlots")){
            for(Object slot:slots.toList())if(!Boolean.TRUE.equals(call(slot,"isBlocked"))&&((ImmutableRect2i)call(slot,"getArea")).contains(x,y)){target=true;break;}
         }
      }catch(ReflectiveOperationException ignored){return false;}
      if(!target)return false;
      String id=JeiManualFolders.id(source.folder()),wire=CraftResource.exactItem(source.item()).wire();
      var owner=folders.store.get(id);
      try{
         // Query-generated members record an exclusion so they cannot immediately reappear.
         boolean moved=owner!=null
             ?folders.store.moveToNative(id,wire,()->JeiBookmarkBridge.ensureBookmark(source.item()))
             :JeiBookmarkBridge.ensureBookmark(source.item());
         if(!moved)OperationFeedback.show(net.minecraft.network.chat.Component.literal("未能加入 JEI 收藏，原收藏已保留"),true);
         folders.changed();bookmarksChanged();
      }catch(java.io.IOException error){folderFailure(error);}
      return true;
   }
   /** Reuse JEI targets when the favorites overlay has claimed the native drag. */
   private boolean dropGhost(Screen screen,ItemStack stack,double x,double y){
      if(stack.isEmpty()||folderMarker(stack))return false;
      var typed=JeiBookmarkBridge.typed(stack.copyWithCount(1));
      return typed.isPresent()&&dropGhost(screen,typed.get(),x,y);
   }
   private <I> boolean dropGhost(Screen screen,ITypedIngredient<I> ingredient,double x,double y){
      for(var handler:jei.getScreenHelper().getGhostIngredientHandlers(screen)){
         for(var target:handler.getTargetsTyped(screen,ingredient,false)){
            if(target.getArea().contains((int)x,(int)y)){
               target.accept(ingredient.getIngredient());
               handler.onComplete();
               return true;
            }
         }
      }
      return false;
   }
   private boolean dropItem(ItemStack stack,double x,double y){
      if(folders==null||stack.isEmpty()||folderMarker(stack)||!bookmarkGridContains(x,y))return false;
      var target=folderAt(x,y);String id=JeiManualFolders.id(target);
      try{
         if(id.isEmpty()&&!target.isEmpty()){
            var search=JeiSearchBookmark.read(target).orElse(null);
            if(search!=null){var added=folders.store.create("搜索 · "+search.text(),search.text(),search.bindings());id=added.id();JeiBookmarkBridge.removeBookmark(target);}
         }
         if(id.isEmpty()){
            var existing=folders.store.folders().stream().filter(f->f.query().isEmpty()).findFirst().orElse(null);
            if(existing==null)existing=folders.store.create("默认收藏夹","",Map.of());id=existing.id();
         }
         folders.store.add(id,CraftResource.exactItem(stack).wire());folders.changed();bookmarksChanged();return true;
      }catch(java.io.IOException error){folderFailure(error);return true;}
   }
   private void planFolder(){
      var folder=folders==null?null:folders.store.get(JeiManualFolders.id(menuFolder));
      if(folder==null){if(JeiManualFolders.id(menuFolder).isEmpty())JeiSearchBookmark.read(menuFolder).ifPresent(this::planQuery);return;}
      try{var goals=craftTargets(folders.members(folder,jei).stream().skip(1).map(e->e.getTypedIngredient().getItemStack().orElse(ItemStack.EMPTY)).toList());
         if(!goals.isEmpty())RecursiveCraftClient.planJeiSelection(goals);
      }catch(IllegalArgumentException error){OperationFeedback.show(net.minecraft.network.chat.Component.literal(error.getMessage()),true);}
   }

   private void openSearch(ItemStack folder) {
      JeiSearchBookmark.read(folder).ifPresent(search -> {
         this.jei.getIngredientFilter().setFilterText(search.text());
         if (dev.recursivecraft.search.EnhancedSearchIndex.enhanced(search.text())) {
            this.jei.getIngredientFilter().getFilteredIngredients(VanillaTypes.ITEM_STACK);
            EnhancedJeiSearch.SESSION.restoreBookmark(search.text(), search.bindings());
         }
      });
   }

   private JeiSelectionOverlay(IJeiRuntime jei) {
      this.jei = jei;
   }

   public static void install(IJeiRuntime runtime) {
      uninstall();
      active = new JeiSelectionOverlay(runtime);
      JeiBookmarkQueries.invalidate();
      NeoForge.EVENT_BUS.register(active);
   }

   public static void uninstall() {
      if (active != null) {
         active.bookmarksChanged();
         NeoForge.EVENT_BUS.unregister(active);
      }

      active = null;
      JeiBookmarkQueries.invalidate();
   }

   private static String key(ItemStack stack) {
      return CraftResource.item(stack).wire();
   }

   private void add(JeiSelectionOverlay.SlotItem slot) {
      ItemStack stack = slot.item();
      if (folderMarker(stack)) return;
      if (this.selected.size() < 128) {
         this.selected.putIfAbsent(key(stack), stack.copy());
      }

      if (this.selected.containsKey(key(stack)) && (slot.bookmark()
          || slot.ingredientList() && JeiBookmarkBridge.ensureBookmark(stack))) {
         this.bookmarkSelected.add(key(stack));
      }
   }

   private void remove(JeiSelectionOverlay.SlotItem slot) {
      this.selected.remove(key(slot.item()));
      this.bookmarkSelected.remove(key(slot.item()));
   }

   private void scope() {
      Minecraft mc = Minecraft.getInstance();
      if (mc.level == null) {
         this.scopeKey = null;
         this.folders=null;cancelDrag();resizeId=null;folderOffsets.clear();folderSizes.clear();
         this.selected.clear();
         this.bookmarkSelected.clear();
         this.menuX = this.menuY = -1;
         this.marquee = false;
         this.consumedButton = -1;
      } else {
         String world = mc.getSingleplayerServer() != null
            ? mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().toString()
            : (mc.getCurrentServer() != null ? mc.getCurrentServer().ip : "local:" + mc.level.dimension().location());
         if (!world.equals(this.scopeKey)) {
            this.scopeKey = world;
            cancelDrag();resizeId=null;folderOffsets.clear();folderSizes.clear();this.folders=null;
            try{
               String digest=java.util.UUID.nameUUIDFromBytes(world.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
               this.folders=new JeiManualFolders(new BookmarkFolderStore(mc.gameDirectory.toPath().resolve("recursivecraft/favorites").resolve(digest+".json")));
               migrateSearchFolders();
            }catch(java.io.IOException error){folderFailure(error);}
            this.selected.clear();
            this.bookmarkSelected.clear();
            this.groupCells.clear();
            JeiBookmarkQueries.invalidate();
            this.menuX = this.menuY = -1;
            this.marquee = false;
            this.consumedButton = -1;
            this.bookmarksChanged();
            if(hasFolders())showBookmarks();
         }
      }
   }

   private List<JeiSelectionOverlay.SlotItem> visible() {
      List<JeiSelectionOverlay.SlotItem> result = new ArrayList<>();
      if (this.jei.getIngredientListOverlay().isListDisplayed()) {
         this.visibleFrom(this.jei.getIngredientListOverlay(), result, false, true);
      }

      Object bookmarks = this.jei.getBookmarkOverlay();
      if (this.bookmarkDisplayed()) {
         this.visibleFrom(bookmarks, result, true, false);
      }

      Object history = this.historyOverlay();
      if (history != null && this.displayed(history)) {
         this.visibleFrom(history, result, false, false);
      }

      return result;
   }

   private void visibleFrom(Object overlay, List<JeiSelectionOverlay.SlotItem> result, boolean bookmark, boolean ingredientList) {
      try {
         Field contentsField = overlay.getClass().getDeclaredField("contents");
         contentsField.setAccessible(true);
         Object contents = contentsField.get(overlay);
         Method slotsMethod = contents.getClass().getMethod("getSlots");
         slotsMethod.setAccessible(true);

         try (Stream<?> slots = (Stream<?>)slotsMethod.invoke(contents)) {
            for (Object slot : slots.toList()) {
               if (!Boolean.TRUE.equals(call(slot, "isBlocked"))) {
                  Optional<?> element = (Optional<?>)call(slot, "getOptionalElement");
                  if (!element.isEmpty()) {
                     var group=JeiBookmarkGroupElement.of((IElement<?>)element.get());
                     if(group!=null&&group.blank)continue;
                     ITypedIngredient<?> typed = (ITypedIngredient<?>)call(element.get(), "getTypedIngredient");
                     ItemStack stack = typed.getItemStack().orElse(ItemStack.EMPTY);
                     if (!stack.isEmpty()) {
                        Object area = call(slot, "getRenderArea");
                        result.add(
                           new JeiSelectionOverlay.SlotItem(
                              (Integer)call(area, "getX"),
                              (Integer)call(area, "getY"),
                              (Integer)call(area, "getWidth"),
                              (Integer)call(area, "getHeight"),
                              stack.copy(),
                              bookmark && (group==null||!group.result),
                              ingredientList || group!=null&&group.result,
                              group==null?ItemStack.EMPTY:group.folder,
                              group!=null
                           )
                        );
                     }
                  }
               }
            }
         }
      } catch (RuntimeException | ReflectiveOperationException var16) {
      }
   }

   private static Object call(Object owner, String name) throws ReflectiveOperationException {
      Method method = owner.getClass().getMethod(name);
      method.setAccessible(true);
      return method.invoke(owner);
   }

   private boolean bookmarkDisplayed() {
      return this.displayed(this.jei.getBookmarkOverlay());
   }

   private Object historyOverlay() {
      try {
         Object bookmarks = this.jei.getBookmarkOverlay();
         Field field = bookmarks.getClass().getDeclaredField("lookupHistoryOverlay");
         field.setAccessible(true);
         return field.get(bookmarks);
      } catch (ReflectiveOperationException var3) {
         return null;
      }
   }

   private boolean displayed(Object overlay) {
      if (overlay == null) {
         return false;
      } else {
         try {
            return Boolean.TRUE.equals(call(overlay, "isListDisplayed"));
         } catch (ReflectiveOperationException var3) {
            return false;
         }
      }
   }

   private boolean listsDisplayed() {
      return this.jei.getIngredientListOverlay().isListDisplayed() || this.bookmarkDisplayed() || this.displayed(this.historyOverlay());
   }

   private JeiSelectionOverlay.SlotItem at(double x, double y, List<JeiSelectionOverlay.SlotItem> slots) {
      return slots.stream().filter(slot -> slot.contains(x, y)).findFirst().orElse(null);
   }

   private boolean menuButton(double x, double y, int row) {
      return this.menuX >= 0 && row < menu.labels.size() && menuRow(menuX, menuY, row).contains(x, y);
   }

   static JeiBookmarkSelectionLayout.Area menuArea(Menu menu, int x, int y, int width, int height) {
      return new JeiBookmarkSelectionLayout.Area(Math.max(2, Math.min(x, width - 162)),
         Math.max(2, Math.min(y, height - menu.height() - 2)), 160, menu.height());
   }

   static JeiBookmarkSelectionLayout.Area menuRow(int x, int y, int row) {
      return new JeiBookmarkSelectionLayout.Area(x + 3, y + 3 + row * 22, 154, 20);
   }

   static void drawMenu(GuiGraphics g, Menu menu, int x, int y, double mouseX, double mouseY) {
      AeUi.panel(g, x, y, 160, menu.height());
      for (int row = 0; row < menu.labels.size(); row++) {
         var a = menuRow(x, y, row); boolean hover = a.contains(mouseX, mouseY);
         AeUi.button(g, a.x(), a.y(), a.width(), a.height(), hover);
         g.drawString(Minecraft.getInstance().font, menu.labels.get(row), a.x() + 9, a.y() + 6,
            AeUi.buttonText(hover, true), true);
      }
   }

   @SubscribeEvent(
      priority = EventPriority.HIGHEST
   )
   public void press(Pre event) {
      this.scope();
      if (menuScreen != event.getScreen()) this.menuX = this.menuY = -1;
      if (this.scopeKey == null || !this.listsDisplayed()) return;
      double mx = event.getMouseX(), my = event.getMouseY();
      if (this.menuX >= 0) {
         if (event.getButton() == 0 && this.menuButton(mx, my, 0)) {
            UpgradeClickSound.play();
            if (menu == Menu.SEARCH) {
               boolean saved = saveSearch();
               OperationFeedback.show(net.minecraft.network.chat.Component.literal(saved ? "已收藏搜索条件" : "未能保存搜索条件"), !saved);
            } else if (menu == Menu.FOLDER) openSearch(menuFolder);
            else if(menu==Menu.MANUAL)planFolder();
            else if(menu==Menu.ITEM){try{folders.store.removeItem(JeiManualFolders.id(menuFolder),menuItem);
               var removed=CraftResource.parse(menuItem);if(removed!=null){String removedKey=key(removed.itemStack(Minecraft.getInstance().level.registryAccess()));selected.remove(removedKey);bookmarkSelected.remove(removedKey);}
               folders.changed();bookmarksChanged();}catch(java.io.IOException error){folderFailure(error);}}
            else this.planSelection();
         } else if (event.getButton() == 0 && this.menuButton(mx, my, 1)) {
            UpgradeClickSound.play();
            if (menu == Menu.SEARCH) planQuery(currentSearch());
            else if (menu == Menu.FOLDER) planFolder();
            else if(menu==Menu.MANUAL||menu==Menu.ITEM)createFolder();
            else { this.selected.clear(); this.bookmarkSelected.clear(); }
         } else if (event.getButton() == 0 && this.menuButton(mx, my, 2)) {
            UpgradeClickSound.play();if(menu==Menu.SEARCH)createFolder();else if(menu==Menu.FOLDER||menu==Menu.MANUAL)deleteFolder();
         } else if(event.getButton()==0&&menu==Menu.FOLDER&&this.menuButton(mx,my,3)){
            UpgradeClickSound.play();createFolder();
         }
         this.menuX = this.menuY = -1; this.bookmarksChanged();
         this.consumedButton = event.getButton(); event.setCanceled(true); return;
      }
      EditBox search = this.searchField();
      if(event.getButton()==0&&!Screen.hasAltDown()&&folders!=null){
         var slots=nativeGroupSlots();String unit=unitAt(mx,my);var handle=unit==null?null:resizeHandle(slots,unit);
         if(handle!=null&&mx>=handle.right()-6&&my>=handle.bottom()-6&&handle.contains(mx,my)){
            resizeId=unit.substring(7);resizeScreen=event.getScreen();
            resizeLeft=slots.stream().filter(s->s.group().group.equals(unit)).mapToInt(s->s.area().x()).min().orElse(handle.x());
            resizeTop=slots.stream().filter(s->s.group().group.equals(unit)).mapToInt(s->s.area().y()).min().orElse(handle.y());
            resizeColumns=Math.max(1,(handle.right()-resizeLeft)/18);resizeRows=Math.max(1,(handle.bottom()-resizeTop)/18);
            cancelDrag();nativeDragReset.run();event.setCanceled(true);return;
         }
      }
      if (event.getButton() == 1 && this.jei.getIngredientListOverlay().isListDisplayed()
          && search != null && search.isMouseOver(mx, my)) {
         this.menuQuery = search.getValue(); openMenu(Menu.SEARCH, mx, my, event.getScreen());
         this.consumedButton = event.getButton(); event.setCanceled(true); return;
      }
      var blank=nativeGroupBlank(mx,my)?nativeGroupSlots().stream().filter(s->s.group().blank&&s.area().contains(mx,my)).findFirst().orElse(null):null;
      if(blank!=null){
         if(event.getButton()==1&&!blank.group().group.isEmpty()){
            if(!blank.group().folder.isEmpty()){menuFolder=blank.group().folder;openMenu(folderMenu(menuFolder),mx,my,event.getScreen());}
            else openMenu(Menu.SELECTION,mx,my,event.getScreen());
         }
         consumedButton=event.getButton();event.setCanceled(true);return;
      }
      var slot = this.at(mx, my, this.visible());
      if (!Screen.hasAltDown() && slot != null && slot.bookmark() && folderMarker(slot.item())) {
         if (event.getButton() == 0) {dragSource=slot;dragScreen=event.getScreen();dragX=mx;dragY=my;dragUnit=unitAt(mx,my);folderDrag=true;dragging=false;}
         else if (event.getButton() == 1) { menuFolder = slot.item().copy(); openMenu(folderMenu(menuFolder), mx, my, event.getScreen()); }
         else return;
         if(event.getButton()!=0)this.consumedButton = event.getButton(); event.setCanceled(true); return;
      }
      if(!Screen.hasAltDown()&&!Screen.hasShiftDown()&&!Screen.hasControlDown()&&slot!=null&&event.getButton()==0){
         // Let JEI simulate the press; a stationary release remains a native click.
         dragSource=slot;dragScreen=event.getScreen();dragX=mx;dragY=my;folderDrag=false;dragging=false;
      }
      if(!Screen.hasAltDown()&&event.getButton()==1&&slot!=null&&!slot.folder().isEmpty()&&folders!=null){
         var owner=folders.store.get(JeiManualFolders.id(slot.folder()));String wire=CraftResource.exactItem(slot.item()).wire();
         if(owner!=null&&owner.items().contains(wire)){menuFolder=slot.folder();menuItem=wire;openMenu(Menu.ITEM,mx,my,event.getScreen());consumedButton=1;event.setCanceled(true);return;}
      }
      if(event.getButton()==1&&slot==null&&bookmarkGridContains(mx,my)&&selected.isEmpty()){
         menuQuery="";openMenu(Menu.SEARCH,mx,my,event.getScreen());consumedButton=1;event.setCanceled(true);return;
      }
      if (Screen.hasAltDown() && (event.getButton() == 0 || event.getButton() == 1)) {
         this.marquee = true; this.marqueeButton = event.getButton(); this.pressedSlot = slot;
         this.ax = this.bx = (int)mx; this.ay = this.by = (int)my; event.setCanceled(true);
      } else if (event.getButton() == 1 && (!this.selected.isEmpty() && slot == null && bookmarkGridContains(mx, my)
          || slot != null && this.selected.containsKey(key(slot.item())))) {
         openMenu(Menu.SELECTION, mx, my, event.getScreen());
         this.consumedButton = event.getButton(); event.setCanceled(true);
      }
   }

   @SubscribeEvent(
      priority = EventPriority.HIGHEST
   )
   public void drag(net.neoforged.neoforge.client.event.ScreenEvent.MouseDragged.Pre event) {
      if(resizeId!=null&&resizeScreen==event.getScreen()&&event.getMouseButton()==0){
         int columns=Math.clamp((int)Math.round((event.getMouseX()-resizeLeft)/18),1,Math.max(1,groupColumns));
         int rows=Math.clamp((int)Math.round((event.getMouseY()-resizeTop)/18),1,64);if(columns*rows<2)rows=2;
         if(columns!=resizeColumns||rows!=resizeRows){resizeColumns=columns;resizeRows=rows;bookmarksChanged();}
         event.setCanceled(true);return;
      }
      if(dragSource!=null&&dragScreen==event.getScreen()&&event.getMouseButton()==0){
         if(!dragging&&Math.hypot(event.getMouseX()-dragX,event.getMouseY()-dragY)>4
             &&(folderDrag||bookmarkGridContains(event.getMouseX(),event.getMouseY()))){dragging=true;nativeDragReset.run();}
         if(dragging){event.setCanceled(true);return;}
      }
      if (this.marquee) {
         this.bx = (int)event.getMouseX();
         this.by = (int)event.getMouseY();
         event.setCanceled(true);
      }
   }

   @SubscribeEvent(priority=EventPriority.HIGHEST)
   public void scroll(net.neoforged.neoforge.client.event.ScreenEvent.MouseScrolled.Pre event){
      if(folders==null||resizeId!=null||dragging)return;
      var marker=folderAt(event.getMouseX(),event.getMouseY());String id=JeiManualFolders.id(marker);var folder=folders.store.get(id);
      if(folder==null||folder.rows()==0)return;
      int columns=Math.clamp(folder.columns(),1,Math.max(1,groupColumns));int capacity=BookmarkFolderPacking.capacity(columns,folder.rows(),groupColumns);
      int size=folderSizes.getOrDefault(id,0);if(size<=capacity)return;
      int current=folderOffsets.getOrDefault(id,0),delta=event.getScrollDeltaY()>0?-columns:columns;
      folderOffsets.put(id,Math.clamp(current+delta,0,Math.max(0,size-capacity)));bookmarksChanged();event.setCanceled(true);
   }

   @SubscribeEvent(
      priority = EventPriority.HIGHEST
   )
   public void release(net.neoforged.neoforge.client.event.ScreenEvent.MouseButtonReleased.Pre event) {
      if(resizeId!=null&&event.getButton()==0){
         if(resizeScreen==event.getScreen()&&folders!=null)try{folders.store.resize(resizeId,resizeColumns,resizeRows);}catch(java.io.IOException error){folderFailure(error);}
         resizeId=null;resizeScreen=null;bookmarksChanged();event.setCanceled(true);return;
      }
      if(dragSource!=null&&event.getButton()==0){
         if(dragScreen==event.getScreen()){
            if(dragging){
               if(folderDrag&&dragUnit!=null&&folders!=null&&bookmarkGridContains(event.getMouseX(),event.getMouseY())){
                  try{folders.store.moveBefore(dragUnit,unitAt(event.getMouseX(),event.getMouseY()),unitOrder);bookmarksChanged();}catch(java.io.IOException error){folderFailure(error);}
               }else if(!folderDrag&&!dropGhost(event.getScreen(),dragSource.item(),event.getMouseX(),event.getMouseY())
                   &&!moveOutOfFolder(dragSource,event.getMouseX(),event.getMouseY()))dropItem(dragSource.item(),event.getMouseX(),event.getMouseY());
               event.setCanceled(true);
            }else if(folderDrag){if(dragSource.contains(event.getMouseX(),event.getMouseY()))openSearch(dragSource.item());event.setCanceled(true);}
         }
         cancelDrag();
         if(event.isCanceled())return;
      }
      var player=Minecraft.getInstance().player;
      if(event.getButton()==0&&player!=null&&!player.containerMenu.getCarried().isEmpty()
         &&dropItem(player.containerMenu.getCarried(),event.getMouseX(),event.getMouseY())){event.setCanceled(true);return;}
      if (this.marquee && event.getButton() == this.marqueeButton) {
         this.bx = (int)event.getMouseX();
         this.by = (int)event.getMouseY();
         int x1 = Math.min(this.ax, this.bx);
         int y1 = Math.min(this.ay, this.by);
         int x2 = Math.max(this.ax, this.bx) + 1;
         int y2 = Math.max(this.ay, this.by) + 1;
         if (x2 - x1 > 3 || y2 - y1 > 3) {
            List<SlotItem> snapshot = new ArrayList<>(this.visible());
            for (JeiSelectionOverlay.SlotItem slot : snapshot) {
               if (slot.overlaps(x1, y1, x2, y2)) {
                  if (this.marqueeButton == 0) {
                     this.add(slot);
                  } else {
                     this.remove(slot);
                  }
               }
            }

         } else if (this.pressedSlot != null) {
            if (this.marqueeButton == 0) {
               this.add(this.pressedSlot);
            } else {
               this.remove(this.pressedSlot);
            }
         }

         this.marquee = false;
         this.pressedSlot = null;
         this.bookmarksChanged();
         event.setCanceled(true);
      } else if (event.getButton() == consumedButton) {
         consumedButton = -1; event.setCanceled(true);
      }
   }

   private void planSelection() {
      if (!this.selected.isEmpty()) {
         RecursiveCraftClient.planJeiSelection(this.selected.values().stream()
                 .map(stack -> new ResourceAmount(key(stack), (long)Math.max(1, stack.getCount()))).toList());
      }
   }

   /** Resolves the entire live query, independent of the visible page and temporary selection. */
   List<ResourceAmount> queryTargets(JeiSearchBookmark.Search query) {
      return craftTargets(JeiBookmarkQueries.results(this.jei, query).stream()
         .map(element -> element.getTypedIngredient().getItemStack().orElse(ItemStack.EMPTY)).toList());
   }

   static List<ResourceAmount> craftTargets(List<ItemStack> matches) {
      Map<String, ResourceAmount> goals = new LinkedHashMap<>();
      for (var stack : matches) {
         if (stack.isEmpty() || folderMarker(stack)) continue;
         String resource = key(stack);
         goals.putIfAbsent(resource, new ResourceAmount(resource, Math.max(1, stack.getCount())));
         if (goals.size() > 128) throw new IllegalArgumentException("匹配物品超过 128 种，请收窄搜索条件后创建统一合成");
      }
      return List.copyOf(goals.values());
   }

   private void planQuery(JeiSearchBookmark.Search query) {
      try {
         var targets = queryTargets(query);
         if (targets.isEmpty()) OperationFeedback.show(net.minecraft.network.chat.Component.literal("搜索条件没有匹配的物品"), true);
         else RecursiveCraftClient.planJeiSelection(targets);
      } catch (IllegalArgumentException error) {
         OperationFeedback.show(net.minecraft.network.chat.Component.literal(error.getMessage()), true);
      }
   }

   /** Only persistent folder entries belong here; ordinary JEI bookmarks keep their native toggle. */
   public static boolean removeHoveredBookmark(double x, double y, boolean simulate) {
      if(active==null||active.folders==null||!active.bookmarkDisplayed())return false;
      var slot=active.at(x,y,active.visible());
      if(slot==null)return false;
      boolean header=folderMarker(slot.item());
      String id=JeiManualFolders.id(header?slot.item():slot.folder());
      var owner=active.folders.store.get(id);
      if(owner==null)return false;
      String wire=header?"":CraftResource.exactItem(slot.item()).wire();
      if(!header&&owner.query().isEmpty()&&!owner.items().contains(wire))return false;
      if(!simulate)try {
         if(header)active.folders.store.delete(id);
         else active.folders.store.removeItem(id,wire);
         if(!header) {active.selected.remove(key(slot.item()));active.bookmarkSelected.remove(key(slot.item()));}
         active.folders.changed();active.bookmarksChanged();
      }catch(java.io.IOException error){active.folderFailure(error);}
      // A failed write is consumed as well: never fall through and add a native duplicate.
      return true;
   }

   @SubscribeEvent(priority = EventPriority.HIGHEST)
   public void key(net.neoforged.neoforge.client.event.ScreenEvent.KeyPressed.Pre event) {
      if(resizeId!=null&&event.getKeyCode()==org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE){resizeId=null;resizeScreen=null;bookmarksChanged();consumedButton=0;event.setCanceled(true);return;}
      if(dragSource!=null&&event.getKeyCode()==org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE){cancelDrag();consumedButton=0;event.setCanceled(true);return;}
      if (menuScreen == event.getScreen() && menuX >= 0 && event.getKeyCode() == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
         menuX = menuY = -1; event.setCanceled(true);
      }
   }

   @SubscribeEvent(
      priority = EventPriority.LOWEST
   )
   public void render(Post event) {
      this.scope();
      if(dragScreen!=null&&dragScreen!=event.getScreen())cancelDrag();
      if(resizeScreen!=null&&resizeScreen!=event.getScreen()){resizeId=null;resizeScreen=null;bookmarksChanged();}
      JeiBookmarkQueries.refreshGeneration();
      if (menuScreen != event.getScreen()) this.menuX = this.menuY = -1;
      if (this.scopeKey != null && this.listsDisplayed()) {
         GuiGraphics g = event.getGuiGraphics();
         g.flush();
         List<JeiSelectionOverlay.SlotItem> visibleSlots = this.visible();

         if (!this.selected.isEmpty()) {
            for (JeiSelectionOverlay.SlotItem slot : visibleSlots) {
               if (!slot.grouped() && this.selected.containsKey(key(slot.item()))) {
                  g.renderOutline(slot.x(), slot.y(), slot.width(), slot.height(), -15801);
               }
            }
         }

         if (this.marquee) {
            int x1 = Math.min(this.ax, this.bx);
            int y1 = Math.min(this.ay, this.by);
            int x2 = Math.max(this.ax, this.bx);
            int y2 = Math.max(this.ay, this.by);
            int color = this.marqueeButton == 0 ? -8400897 : -34452;
            g.fill(x1, y1, x2, y2, this.marqueeButton == 0 ? 1149227007 : 1157593452);
            g.renderOutline(x1, y1, Math.max(1, x2 - x1), Math.max(1, y2 - y1), color);
         }

         if (this.menuX >= 0) {
            g.flush();
            g.pose().pushPose();
            g.pose().translate(0.0F, 0.0F, 1000.0F);
            drawMenu(g, menu, menuX, menuY, event.getMouseX(), event.getMouseY());
            g.pose().popPose();
            g.flush();
         }
         if(dragging&&dragSource!=null){
            g.pose().pushPose();g.pose().translate(0,0,1000);
            g.renderItem(dragSource.item(),event.getMouseX()-8,event.getMouseY()-8);
            var target=at(event.getMouseX(),event.getMouseY(),visibleSlots);
            if(target!=null&&bookmarkGridContains(event.getMouseX(),event.getMouseY())){
               if(folderDrag)g.fill(target.x()-1,target.y()-1,target.x()+1,target.y()+17,0xFF55D6BE);
               else g.renderOutline(target.x()-1,target.y()-1,18,18,0xFF55D6BE);
            }
            g.pose().popPose();
         }
      }
   }

   private static record SlotItem(int x, int y, int width, int height, ItemStack item, boolean bookmark, boolean ingredientList,ItemStack folder,boolean grouped) {
      private SlotItem(int x,int y,int width,int height,ItemStack item,boolean bookmark,boolean ingredientList){
         this(x,y,width,height,item,bookmark,ingredientList,ItemStack.EMPTY,false);
      }
      boolean contains(double mx, double my) {
         return mx >= (double)this.x && mx < (double)(this.x + this.width) && my >= (double)this.y && my < (double)(this.y + this.height);
      }

      boolean overlaps(int x1, int y1, int x2, int y2) {
         return this.x < x2 && this.x + this.width > x1 && this.y < y2 && this.y + this.height > y1;
      }
   }
}
