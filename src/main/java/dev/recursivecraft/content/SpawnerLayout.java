package dev.recursivecraft.content;

/** One page; only the entity library scrolls. Native slots share these coordinates. */
public record SpawnerLayout(int panelWidth,int height,int libraryRows,boolean factoryShown,boolean draftShown,int previewItems) {
    public static final int MAIN_X=28,SLOT_PITCH=18;
    public SpawnerLayout(int w,int h,int rows){this(w,h,rows,false,false,6);}
    public SpawnerLayout(int w,int h,int rows,boolean factory){this(w,h,rows,factory,false,6);}
    public record Rect(int x,int y,int width,int height){public boolean contains(double x,double y){return x>=this.x&&x<this.x+width&&y>=this.y&&y<this.y+height;}}
    public static SpawnerLayout fit(int w,int h,boolean factory) {
        // Reserve both rails and a full draft before switching out of compact mode.
        boolean expanded = w >= 544 && h >= 312;
        int panel = expanded ? Math.min(560, w - 64) : Math.clamp(w - 8, 312, 479);
        return new SpawnerLayout(panel & ~1, Math.clamp(h - 12, 242, 430), 4, factory).withDraft(false,6);
    }
    public boolean inlineRails(){return panelWidth<480;}
    public int mainX(){return inlineRails()?0:28;}
    public int width(){return panelWidth+(inlineRails()?0:56);}
    public int mainHeight(){return height-102;}
    public Rect panel(){return new Rect(mainX(),0,panelWidth,height);}
    public Rect leftPanel(){return new Rect(mainX(),0,inlineRails()?188:(panelWidth-6)*2/5,mainHeight());}
    public Rect rightPanel(){var l=leftPanel();return new Rect(l.x+l.width+6,0,panelWidth-l.width-6,rightHeight(draftShown));}
    public int rightHeight(boolean dirty){return Math.max(mainHeight(),minimumRightHeight(dirty));}
    private int minimumRightHeight(boolean dirty){int outputEnd=30+8*rowHeight()+2+14+outputRows()*18+2;return outputEnd+(dirty?2+materialHeight()+4+18+6:8);}
    public Rect backpack(){return new Rect((width()-180)/2,mainHeight()+6,180,96);}
    public Rect search(){var l=leftPanel();return inlineRails()?new Rect(l.x+30,4,l.width-128,17):new Rect(l.x+8,34,l.width-16,17);}
    public Rect leftBody(){var l=leftPanel();int top=inlineRails()?30:58;int bottom=mainHeight()-(inlineRails()?30:58)-(factoryShown?52:0)-2;return new Rect(l.x+8,top,l.width-16,Math.max(0,bottom-top));}
    public Rect body(){var p=rightPanel();return new Rect(p.x+8,30,p.width-16,p.height-38);}
    public Rect rightBody(boolean dirty){var b=body();return new Rect(b.x,b.y,b.width,rightHeight(dirty)-38-(dirty?20:0));}
    public Rect cardRail(){var l=leftPanel();return inlineRails()?new Rect(l.x+l.width-94,0,94,30):new Rect(mainX()+panelWidth-2,0,23,102);}
    public Rect card(int i){var l=leftPanel();return inlineRails()?new Rect(l.x+l.width-90+i*18,8,16,16):new Rect(mainX()+panelWidth-1,6+i*18,16,16);}
    public Rect help(){return new Rect(3,4,24,24);}
    public Rect player(int i){var p=backpack();return new Rect(p.x+10+i%9*18,p.y+(i<27?20+i/9*18:76),16,16);}
    public int eggColumns(){return Math.max(1,Math.min(8,(leftBody().width-6)/18));}
    public int eggsTop(){return leftBody().y;}
    public Rect egg(int i){var b=leftBody();return new Rect(b.x+i%eggColumns()*18,b.y+i/eggColumns()*18,16,16);}
    public Rect factory(int eggs){var l=leftPanel();return new Rect(l.x+8,mainHeight()-(inlineRails()?30:58)-52,l.width-16,50);}
    public Rect legacyRecovery(){var b=backpack();return new Rect(b.x+b.width-52,b.y+2,44,16);}
    public Rect factoryEgg(int eggs){var b=factory(eggs);return new Rect(b.x,b.y+2,16,16);}
    public Rect factoryOutput(int eggs,int i){var b=factory(eggs);return new Rect(b.x+i*18,b.y+26,16,16);}
    public Rect factoryStore(int eggs){var b=factory(eggs);return new Rect(b.x+80,b.y+25,44,18);}
    public int refillX(int eggs){return factory(eggs).x+100;}
    public int factoryToggleX(int eggs,boolean refill){return factory(eggs).x+(refill?100:34);}
    public int factoryToggleY(int eggs,boolean refill){return factory(eggs).y+5;}
    public double factoryKnobOffsetX(int eggs){return 0;}
    public double factoryKnobOffsetY(int eggs,boolean refill){return 0;}
    public Rect factoryToggleHit(int eggs,boolean refill,int labelWidth){return new Rect(factoryToggleX(eggs,refill)+labelWidth+7,factoryToggleY(eggs,refill)-3,25,16);}
    public double attributeLabelShiftX(int row){return 0;}
    public double attributeLabelShiftY(int row){return 0;}
    public Rect energy(int i){var l=leftPanel();return inlineRails()?new Rect(l.x+22+i*(l.width/2),mainHeight()-12,l.width/2-74,6):new Rect(l.x+28,mainHeight()-30+i*14,l.width-80,8);}
    public Rect cycleStatus(){var l=leftPanel();return new Rect(l.x+8,mainHeight()-(inlineRails()?30:54),l.width-16,10);}
    public Rect cycleProgress(){var l=leftPanel();return new Rect(l.x+8,mainHeight()-(inlineRails()?18:42),l.width-16,inlineRails()?4:5);}
    public int switchWidth(){return body().width<140?43:67;}
    public int columnGap(){return body().width<140?4:12;}
    public int numericWidth(){return body().width-6-switchWidth()-columnGap();}
    public boolean numericSliders(){return numericWidth()>=128;}
    public boolean compactAttributes(){return !numericSliders();}
    public boolean stackedValue(){return false;}
    public int rowHeight(){return inlineRails()?16:17;}
    private int rowOffset(int index){
        int extra=Math.max(0,mainHeight()-minimumRightHeight(draftShown));
        return index*rowHeight()+index*extra/8;
    }
    public Rect attributeRow(int row){
        var b=body();
        int y=b.y+rowOffset(row%8);
        return row>=8?new Rect(b.x,y,switchWidth(),rowHeight()):new Rect(b.x+switchWidth()+columnGap(),y,numericWidth(),rowHeight());
    }
    public int attributeLabelOffset(int row){return 4;}
    public Rect attributeToggle(int row){var r=attributeRow(row);return new Rect(r.x+r.width-23,r.y+1,23,12);}
    public Rect attributeToggleHit(int row){var r=attributeToggle(row);return new Rect(r.x-1,r.y-1,25,16);}
    public Rect slider(int row){var r=attributeRow(row);return numericSliders()?new Rect(r.x+58,r.y,r.width-106,16):new Rect(r.x,r.y,0,0);}
    public Rect value(int row){var r=attributeRow(row);int w=Math.min(40,Math.max(26,r.width/3));return new Rect(r.x+r.width-w,r.y,w,rowHeight());}
    public int attributeContentHeight(){return rowOffset(8);}
    public int outputTop(){return body().y+attributeContentHeight()+2;}
    public Rect outputHeader(){var b=body();return new Rect(b.x,outputTop(),b.width-4,14);}
    public Rect outputToggle(){var b=body();return new Rect(b.x+b.width-29,outputTop(),23,12);}
    public Rect outputToggleHit(){var t=outputToggle();return new Rect(t.x-1,t.y,25,14);}
    public int outputColumns(){return Math.max(1,(panelWidth-leftPanel().width-6-16-38)/18);}
    public int outputRows(){return inlineRails()?1:2;}
    public int outputPageSize(){return outputColumns()*outputRows();}
    public Rect outputWell(){var b=body();return new Rect(b.x,outputTop()+14,outputColumns()*18+2,outputRows()*18+2);}
    public Rect outputPrevious(){var w=outputWell();return new Rect(w.x+w.width+3,w.y+w.height-18,16,18);}
    public Rect outputNext(){var p=outputPrevious();return new Rect(p.x+18,p.y,16,18);}
    public Rect outputCell(int i){var w=outputWell();return new Rect(w.x+2+i%outputColumns()*18,w.y+2+i/outputColumns()*18,16,16);}
    public int materialTop(int group){var w=outputWell();return w.y+w.height+2;}
    public int materialGroupWidth(){return (panelWidth-leftPanel().width-6-16-4)/3;}
    public int materialColumns(){return Math.max(1,(materialGroupWidth()-(inlineRails()?12:0))/18);}
    public int materialVisibleSlots(){return Math.min(6,materialColumns()*(inlineRails()?1:2));}
    public int materialHeight(){return inlineRails()?18:12+((Math.min(6,previewItems)+materialColumns()-1)/materialColumns())*18+2;}
    public Rect materialGroup(int group){return new Rect(body().x+group*materialGroupWidth(),materialTop(group),materialGroupWidth(),materialHeight());}
    public Rect material(int i){var g=materialGroup(i/6);int cell=i%6;return new Rect(g.x+(inlineRails()?12:0)+cell%materialColumns()*18,g.y+(inlineRails()?0:12)+cell/materialColumns()*18,16,16);}
    public Rect footer(){var b=body();return new Rect(b.x,rightHeight(true)-24,b.width,18);}
    public int confirmWidth(){return inlineRails()?28:44;}
    public Rect missingCraft(){var f=footer();int start=inlineRails()?64:100;return new Rect(f.x+start,f.y,Math.min(96,f.width-start-4),18);}
    public int rightContentHeight(boolean dirty){return attributeContentHeight()+2+14+outputRows()*18+2+(dirty?2+materialHeight():0);}
    public int leftContentHeight(int eggs,boolean factory){return entityRows()*22;}
    public SpawnerLayout withEntityRows(int rows){return new SpawnerLayout(panelWidth,height,Math.max(1,rows),factoryShown,draftShown,previewItems);}
    public SpawnerLayout withFactory(boolean shown){return new SpawnerLayout(panelWidth,height,libraryRows,shown,draftShown,previewItems);}
    public SpawnerLayout withDraft(boolean shown,int items){
        int count=Math.clamp(items,0,6);
        var measured=new SpawnerLayout(panelWidth,height,libraryRows,factoryShown,shown,count);
        // Both upper columns must end above the centered inventory, even with the full draft.
        int required=measured.rightHeight(shown)+102;
        return height>=required ? measured : new SpawnerLayout(panelWidth,required,libraryRows,factoryShown,shown,count);
    }
    public int entityRows(){return libraryRows;}
    public Rect entities(){var b=leftBody();return new Rect(b.x,b.y,b.width-6,entityRows()*22);}
    public Rect leftScroll(){var b=leftBody();return new Rect(b.x+b.width-4,b.y,4,b.height);}
    public Rect attributeScroll(boolean dirty){var b=rightBody(dirty);return new Rect(b.x+b.width-4,b.y,0,b.height);}
    public static Rect shift(Rect r,int dy){return new Rect(r.x,r.y+dy,r.width,r.height);}
    public static boolean contains(Rect outer,Rect r){return r.x>=outer.x&&r.y>=outer.y&&r.x+r.width<=outer.x+outer.width&&r.y+r.height<=outer.y+outer.height;}
}
