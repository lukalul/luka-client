package dev.fastpacks.gui;

import dev.fastpacks.FastPacks;
import dev.fastpacks.index.*;
import dev.fastpacks.mixin.ResourcePackEntryInvoker;
import dev.fastpacks.preview.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.*;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.ResourcePackRepository;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

/** Immediate-opening, virtualized resource-pack browser. Disk and ZIP reads stay on PackIndex workers. */
public final class GuiFastResourcePacks extends GuiScreen {
    private final GuiScreen parent;
    private final List<PackRecord> selected = new ArrayList<>();
    private final Map<String,ResourceLocation> icons = new HashMap<>();
    private final Map<String,CompletableFuture<Integer>> folderCounts = new HashMap<>();
    private final LinkedHashMap<String,PreviewEntry> previewCache = new LinkedHashMap<>(16,.75f,true);
    private PackIndex index; private GuiTextField search; private FastPacksLayout layout; private FastPacksConfig config;
    private String folder="", hoveredKey; private long hoverSince; 
    private int availableScroll,selectedScroll,availableChoice=-1,selectedChoice=-1,lastChoice=-999; private long lastClick;
    private volatile boolean applying; private boolean leaving;

    public GuiFastResourcePacks(GuiScreen parent){this.parent=parent;}
    @Override public void initGui(){try{
        Keyboard.enableRepeatEvents(true);buttonList.clear();layout=FastPacksLayout.calculate(width,height);
        if(config==null){config=FastPacksConfig.load(mc.mcDataDir);folder=config.lastFolder==null?"":config.lastFolder;}
        boolean round=Finish.there();FastPacksLayout.Rect f=layout.search;String typed=search==null?"":search.getText();search=new GuiTextField(0,fontRendererObj,round?f.left+7:f.left,round?f.top+(f.height()-8)/2:f.top,round?f.width()-14:f.width(),round?10:f.height());search.setEnableBackgroundDrawing(!round);search.setText(typed);search.setMaxStringLength(80);search.setFocused(true);
        // two text buttons at the bottom; the path row has the back arrow (up one folder) and the extra pack folders icon.
        // Packs are dragged between the lists, within Selected to reorder, and onto a folder to move them. Clicking a part of the folder path goes back up too.
        addButton(9,layout.openFolder,fits("Open pack folder",layout.openFolder)?"Open pack folder":"Open folder");addButton(11,layout.random,"Random pack");if(PACK_MAKER)addButton(12,layout.maker,"Pack Maker");addButton(0,layout.done,"Done");
        buttonList.add(new IconButton(3,layout.back,ICON_BACK));buttonList.add(new IconButton(10,layout.folders,ICON_FOLDERS));
        File root=mc.getResourcePackRepository().getDirResourcepacks();if(index==null){index=new PackIndex(root);index.refresh(false).thenRun(this::restoreSelection);}else index.refresh(false);
    }catch(Throwable t){fail("screen initialization",t);}}
    private boolean fits(String text,FastPacksLayout.Rect r){return fontRendererObj.getStringWidth(text)<=r.width()-6;}
    private void addButton(int id,FastPacksLayout.Rect r,String text){buttonList.add(new Finish.Button(id,r,text,id==0));}
    private String status(){return applying?"Applying...":System.currentTimeMillis()-randomNote<2500?"No packs here to pick from":index.isLoading()?"Reading packs...":dev.fastpacks.LivePacks.line();}
    /** How many packs lie in a folder and the folders inside it, null while they are counted. */
    private Integer packsIn(String path){CompletableFuture<Integer> count=folderCounts.get(path);if(count==null){count=index.submit(()->{int n=0;String prefix=path+"/";for(PackRecord p:index.snapshot())if(p.folderPath.equals(path)||p.folderPath.startsWith(prefix))n++;return n;});folderCounts.put(path,count);}return count.getNow(null);}
    /** The pack's own picture, null while it is read or when there is none. */
    /** One new picture a frame: a large one takes a while. */
    private boolean iconMade;
    private ResourceLocation iconOf(PackRecord p){ResourceLocation loc=icons.get(p.relativePath);BufferedImage image=index.icon(p).getNow(null);if(loc==null&&image!=null&&!iconMade){iconMade=true;loc=mc.getTextureManager().getDynamicTextureLocation("fastpacks/icon/"+Integer.toHexString(p.relativePath.hashCode()),new DynamicTexture(image));icons.put(p.relativePath,loc);if(image.getWidth()>64&&Finish.there())Finish.smooth(mc,loc);}return loc;}
    // ---- icon buttons and row controls, drawn with plain rectangles ----
    /** The Pack Maker is drawn with cbui's menu look: without cbui there is no button. */
    private static final boolean PACK_MAKER=hasMenuLook();
    private static boolean hasMenuLook(){try{Class.forName("dev.cbui.gui.onyx.Onyx",false,GuiFastResourcePacks.class.getClassLoader());return true;}catch(Throwable t){return false;}}
    private static final int ICON_BACK=0,ICON_FOLDERS=1,ACCENT=0xff9655f5,REMOVE_ACCENT=0xffe04848;
    /** Up, down and remove at the right of a Selected row: 18 x 18 plates, 2 apart, 6 from the row's right edge, centred in the row. */
    private static final int CTRL=18,CTRL_GAP=2,CTRL_EDGE=6,CTRL_WIDTH=3*CTRL+2*CTRL_GAP+CTRL_EDGE;
    /** Mouse position of the frame being drawn, for hover states drawn inside the lists. */
    private int hoverX=-1,hoverY=-1;
    /** A plate button with a drawn glyph (back arrow or folder). Clicking and the press sound are GuiButton's own. */
    private final class IconButton extends GuiButton{
        private final int icon;
        IconButton(int id,FastPacksLayout.Rect r,int icon){super(id,r.left,r.top,r.width(),r.height(),"");this.icon=icon;}
        @Override public void drawButton(Minecraft m,int mx,int my){
            if(!this.visible)return;
            // the back arrow does nothing at the top level, so it is greyed out and takes no clicks there
            if(icon==ICON_BACK)this.enabled=!folder.isEmpty();
            int x0=this.xPosition,y0=this.yPosition,x1=x0+this.width,y1=y0+this.height;
            boolean over=this.enabled&&mx>=x0&&my>=y0&&mx<x1&&my<y1;
            int c=drawPlate(x0,y0,x1,y1,over,this.enabled,ACCENT);
            if(icon==ICON_BACK)drawBackArrow(x0+this.width/2,y0+this.height/2,c);else drawFolderGlyph(x0+this.width/2,y0+this.height/2,c);
            GlStateManager.color(1,1,1,1);
        }
    }
    /** Dark plate with a 1 px edge that turns to the accent colour under the mouse; returns the glyph colour. */
    private static int drawPlate(int x0,int y0,int x1,int y1,boolean over,boolean live,int accent){
        if(!Finish.plate(x0,y0,x1,y1,over,accent==ACCENT?0:accent)){drawRect(x0,y0,x1,y1,over?accent:0xff3a3a3a);
        drawRect(x0+1,y0+1,x1-1,y1-1,over?0xff241a36:0xff161616);}
        return !live?0xff555555:over?0xffffffff:0xffd8d8d8;
    }
    /** Left-pointing arrow 9 x 9 around (cx, cy): a 1 px shaft and a head of 2 px wide steps. */
    private static void drawBackArrow(int cx,int cy,int c){
        int tip=cx-4;drawRect(tip,cy,cx+5,cy+1,c);
        for(int k=1;k<=4;k++){drawRect(tip+k,cy-k,tip+k+2,cy-k+1,c);drawRect(tip+k,cy+k,tip+k+2,cy+k+1,c);}
    }
    /** Folder 11 x 8 around (cx, cy): a tab on the left, the body, and a dark line marking the front flap. */
    private static void drawFolderGlyph(int cx,int cy,int c){
        drawRect(cx-5,cy-4,cx-1,cy-2,c);drawRect(cx-5,cy-2,cx+6,cy+4,c);drawRect(cx-5,cy-1,cx+6,cy,0x80000000);
    }
    /** Filled triangle 10 x 5 around (cx, cy), point up or down. */
    private static void drawTriangle(int cx,int cy,boolean up,int c){for(int k=0;k<5;k++){int row=up?cy-2+k:cy+2-k;drawRect(cx-1-k,row,cx+1+k,row+1,c);}}
    /** Cross 9 x 8 around (cx, cy) made of 2 px wide diagonal steps. */
    private static void drawCross(int cx,int cy,int c){for(int k=0;k<8;k++){drawRect(cx-4+k,cy-4+k,cx-2+k,cy-3+k,c);drawRect(cx+3-k,cy-4+k,cx+5-k,cy-3+k,c);}}
    /** Left edge of row control n (0 up, 1 down, 2 remove) for a list whose right edge is right. */
    private static int controlLeft(int right,int n){return right-CTRL_EDGE-(3-n)*CTRL-(2-n)*CTRL_GAP;}
    /** Which row control a click at x hits; the gaps are split between neighbours, and the whole row height counts. */
    private static int controlAt(int x,int right){return x<controlLeft(right,1)-1?0:x<controlLeft(right,2)-1?1:2;}
    private void drawRowControls(int i,int y,int right){
        int top=y+(FastPacksLayout.ROW_HEIGHT-CTRL)/2,count=selected.size();
        boolean rowHover=!dragging&&hoverX>=right-CTRL_WIDTH-1&&hoverX<right&&hoverY>=y&&hoverY<y+FastPacksLayout.ROW_HEIGHT&&hoverY<layout.selectedList.bottom;
        for(int n=0;n<3;n++){
            int l=controlLeft(right,n);boolean live=n==0?i>0:n==1?i<count-1:true;boolean over=live&&rowHover&&controlAt(hoverX,right)==n;
            int c=drawPlate(l,top,l+CTRL,top+CTRL,over,live,n==2?REMOVE_ACCENT:ACCENT);
            if(n==2){if(!over)c=0xffff7777;drawCross(l+CTRL/2,top+CTRL/2,c);}else drawTriangle(l+CTRL/2,top+CTRL/2,n==0,c);
        }
    }
    /** Small label under a hovered icon button, kept on screen. */
    private void drawIconTips(int mx,int my){
        String tip=null;FastPacksLayout.Rect r=null;
        if(layout.back.contains(mx,my)&&!folder.isEmpty()){String up=parentOf(folder);tip="Back to "+(up.isEmpty()?"resourcepacks":LegacyText.clean(nameOf(up)));r=layout.back;}
        else if(layout.folders.contains(mx,my)){tip="Extra pack folders";r=layout.folders;}
        if(tip==null)return;
        int w=fontRendererObj.getStringWidth(tip),x=Math.max(2,Math.min(r.left,width-w-8)),y=r.bottom+3;
        GlStateManager.pushMatrix();GlStateManager.translate(0,0,300);
        if(!Finish.label(x,y,x+w+6,y+12)){drawRect(x,y,x+w+6,y+12,0xff3a3a3a);drawRect(x+1,y+1,x+w+5,y+11,0xf0161616);}drawString(fontRendererObj,tip,x+3,y+2,0xffffff);
        GlStateManager.popMatrix();
    }
    /** luka's Clear glass setting (Video Settings, Quality), shown here too; -1 when luka's settings are not there. */
    private static int clearGlass(){try{return Class.forName("dev.cbui.config.GlobalOptions").getField("clearGlass").getInt(null);}catch(Throwable t){return -1;}}
    private static String clearGlassLabel(){int m=clearGlass();return "Clear glass: "+(m==2?"All":m==1?"Regular":"Off");}
    private static void cycleClearGlass(){try{Class.forName("dev.cbui.config.PerfOptions").getMethod("setClearGlass",int.class).invoke(null,(clearGlass()+1)%3);}catch(Throwable t){FastPacks.reportOnce("clear glass",t);}}
    /**
     * Opens the folder being browsed (the resource pack folder itself at the top level) in the system file manager, the way vanilla's
     * "Open resource pack folder" button does: open on macOS, "cmd /C start" on Windows, else java.awt.Desktop, else LWJGL's Sys.openURL.
     */
    private void openPackFolder(){
        File root=mc.getResourcePackRepository().getDirResourcepacks();File dir=folder.isEmpty()?root:new File(root,folder);if(!dir.isDirectory())dir=root;
        if(!dir.isDirectory())dir.mkdirs();
        String path=dir.getAbsolutePath(),os=System.getProperty("os.name","").toLowerCase(Locale.ROOT);
        try{
            if(os.contains("mac")){Runtime.getRuntime().exec(new String[]{"/usr/bin/open",path});return;}
            if(os.contains("win")){Runtime.getRuntime().exec(String.format("cmd.exe /C start \"Open file\" \"%s\"",path));return;}
        }catch(Throwable t){FastPacks.reportOnce("open pack folder",t);}
        boolean failed=false;
        try{Class<?> desktop=Class.forName("java.awt.Desktop");Object d=desktop.getMethod("getDesktop").invoke(null);desktop.getMethod("browse",java.net.URI.class).invoke(d,dir.toURI());}catch(Throwable t){failed=true;}
        if(failed)try{org.lwjgl.Sys.openURL("file://"+path);}catch(Throwable t){FastPacks.reportOnce("open pack folder",t);}
    }
    private String backgroundLabel(){return "Background: "+(config!=null&&config.transparentBackground?"Clear":"Dirt");}
    private String previewLabel(){return "Previews: "+(config==null||config.previews?"On":"Off");}
    private void updateButton(int id,String text){for(Object o:buttonList){GuiButton b=(GuiButton)o;if(b.id==id){b.displayString=text;return;}}}
    private void restoreSelection(){try{List<String> saved=new ArrayList<>(mc.gameSettings.resourcePacks);Collections.reverse(saved);synchronized(selected){selVersion++;selected.clear();for(String name:saved)for(PackRecord p:index.snapshot())if((p.relativePath.equals(name)||p.name.equals(name))&&!selected.contains(p)){selected.add(p);break;}}}catch(Throwable t){FastPacks.reportOnce("selection restore",t);}}
    // availableRows() is called every frame; rebuilding + sorting it each time is wasted work, so it is cached until an input changes.
    private List<Object> rowsCache; private String rowsFolder, rowsQuery; private List<PackRecord> rowsSnapshot; private List<String> rowsFolders; private int rowsSelVersion; private long rowsBuilt; private volatile int selVersion;
    private List<Object> availableRows(){
        String q=search==null?"":search.getText().trim();long now=System.currentTimeMillis();
        // a non-empty query also matches descriptions, which load asynchronously, so those results are rebuilt twice a second
        if(rowsCache!=null&&rowsSelVersion==selVersion&&folder.equals(rowsFolder)&&q.equals(rowsQuery)&&index.snapshot()==rowsSnapshot&&index.folders()==rowsFolders&&(q.isEmpty()||now-rowsBuilt<500))return rowsCache;
        rowsSelVersion=selVersion;rowsFolder=folder;rowsQuery=q;rowsSnapshot=index.snapshot();rowsFolders=index.folders();rowsBuilt=now;
        return rowsCache=buildAvailableRows();
    }
    private List<Object> buildAvailableRows(){ArrayList<Object> rows=new ArrayList<>();String q=search==null?"":search.getText().trim();if(!q.isEmpty())rows.addAll(index.search(q));else{for(String f:index.folders())if(parentOf(f).equals(folder))rows.add(new FolderRow(f));for(PackRecord p:index.snapshot())if(p.folderPath.equals(folder))rows.add(p);}synchronized(selected){rows.removeAll(selected);}rows.sort((a,b)->{if(a instanceof FolderRow&&!(b instanceof FolderRow))return-1;if(b instanceof FolderRow&&!(a instanceof FolderRow))return 1;return label(a).compareToIgnoreCase(label(b));});return rows;}
    @Override protected void actionPerformed(GuiButton b){try{
        if(b.id==0&&!applying)applyAndClose();else if(b.id==12)mc.displayGuiScreen(new PackMakerScreen(this));else if(b.id==1){folderCounts.clear();index.refresh(true);}else if(b.id==2){leaving=true;mc.displayGuiScreen(parent);}else if(b.id==3&&!folder.isEmpty())setFolder(parentOf(folder));else if(b.id==4)mc.displayGuiScreen(new GuiFolderName(this,index,folder));else if(b.id==5&&availableChoice>=0){List<Object>a=availableRows();if(availableChoice<a.size()&&a.get(availableChoice)instanceof PackRecord)mc.displayGuiScreen(new GuiMovePack(this,index,(PackRecord)a.get(availableChoice)));}else if(b.id==6){config.transparentBackground=!config.transparentBackground;updateButton(6,backgroundLabel());saveConfig();}else if(b.id==7){config.previews=!config.previews;updateButton(7,previewLabel());clearHover();saveConfig();}else if(b.id==8){cycleClearGlass();updateButton(8,clearGlassLabel());}else if(b.id==9)openPackFolder();else if(b.id==10)mc.displayGuiScreen(new GuiPackFolders(this,index));else if(b.id==11)randomPack();
    }catch(Throwable t){fail("button",t);}}
    /** The pack the last "Random pack" press put on top of Selected; the next press swaps it for another. */
    private PackRecord rolled;
    /**
     * "Random pack": one pack, at random, from what the list is showing (the search results, or this folder and the
     * folders inside it), put on top of Selected. Pressing again rerolls; Done applies it as usual.
     */
    private void randomPack(){List<PackRecord> pool=new ArrayList<>();String q=search==null?"":search.getText().trim();
        if(!q.isEmpty()){for(Object o:index.search(q))if(o instanceof PackRecord)pool.add((PackRecord)o);}
        else for(PackRecord p:index.snapshot())if(folder.isEmpty()||p.folderPath.equals(folder)||p.folderPath.startsWith(folder+"/"))pool.add(p);
        synchronized(selected){if(rolled!=null&&(selected.isEmpty()||selected.get(0)!=rolled))rolled=null;
            List<PackRecord> choices=new ArrayList<>();for(PackRecord p:pool)if(p.exists()&&p!=rolled&&!selected.contains(p))choices.add(p);
            if(choices.isEmpty()){if(rolled==null)randomNote=System.currentTimeMillis();return;}
            if(rolled!=null)selected.remove(0);
            rolled=choices.get(new java.util.Random().nextInt(choices.size()));selected.add(0,rolled);selVersion++;selectedChoice=0;selectedScroll=0;}}
    private long randomNote;
    @Override protected void mouseClicked(int x,int y,int button){try{if(layout.search.contains(x,y))search.setFocused(true);else super.mouseClicked(x,y,button);search.mouseClicked(x,y,button);if(button==1){nextPreviewGroup();return;}if(button!=0)return;List<Object> rows=availableRows();
        dragRow=null;dragging=false;barHeld=null;pressX=x;pressY=y;if(pressBar(x,y))return;
        int rowsEnd=rowsRight(layout.availableList,rows.size());
        if(layout.availableList.contains(x,y)){int choice=availableScroll+(y-layout.availableList.top)/FastPacksLayout.ROW_HEIGHT;if(choice<rows.size()){availableChoice=choice;selectedChoice=-1;Object row=rows.get(choice);if(row instanceof PackRecord&&x<rowsEnd-20){dragRow=(PackRecord)row;dragFrom=-1;}if(x>=rowsEnd-20)activateAvailable(row);else doubleActivate(choice,row);}}
        else if(layout.selectedList.contains(x,y)){int choice=selectedScroll+(y-layout.selectedList.top)/FastPacksLayout.ROW_HEIGHT;synchronized(selected){if(choice<selected.size()){selectedChoice=choice;availableChoice=-1;int right=rowsRight(layout.selectedList,selected.size());if(x<right-CTRL_WIDTH-1){dragRow=selected.get(choice);dragFrom=choice;doubleRemove(choice);}else{int n=controlAt(x,right);if(n==0)moveSelected(-1);else if(n==1)moveSelected(1);else removeSelected(choice);}}}}
        else if(layout.breadcrumb.contains(x,y))clickCrumb(x);
    }catch(Throwable t){fail("mouse input",t);}}
    // ---- scroll bars ----
    private static final int BAR=6;
    /** The list whose bar is held, or null, and where on the bar's handle it is held. */
    private FastPacksLayout.Rect barHeld;private int barGrip;
    private int rowsIn(FastPacksLayout.Rect list){if(list==layout.availableList)return availableRows().size();synchronized(selected){return selected.size();}}
    /** How far a list can be scrolled, in rows; 0 when everything fits and there is no bar. */
    private static int scrollRoom(FastPacksLayout.Rect list,int count){return Math.max(0,count-Math.max(1,list.height()/FastPacksLayout.ROW_HEIGHT));}
    /** Where the rows of a list end: at its edge, or left of its bar. */
    private static int rowsRight(FastPacksLayout.Rect list,int count){return scrollRoom(list,count)>0?list.right-BAR-1:list.right;}
    private static int handleHeight(FastPacksLayout.Rect list,int count){return Math.min(list.height(),Math.max(16,(int)((long)list.height()*list.height()/((long)count*FastPacksLayout.ROW_HEIGHT))));}
    private int handleTop(FastPacksLayout.Rect list,int count){int at=list==layout.availableList?availableScroll:selectedScroll;return list.top+(list.height()-handleHeight(list,count))*at/scrollRoom(list,count);}
    private void drawBar(FastPacksLayout.Rect list,int count,int mx,int my){
        if(scrollRoom(list,count)==0)return;
        int l=list.right-BAR,top=handleTop(list,count);boolean live=barHeld==list||barHeld==null&&!dragging&&list.contains(mx,my)&&mx>=l;
        if(Finish.handle(l+1,top+2,list.right-2,top+handleHeight(list,count)-2,live))return;
        drawRect(l,list.top,list.right,list.bottom,0x66000000);drawRect(l+1,top,list.right-1,top+handleHeight(list,count),live?ACCENT:0xff8a8a8a);
    }
    /** Takes hold of a bar; beside its handle the handle jumps to the mouse. */
    private boolean pressBar(int x,int y){
        for(FastPacksLayout.Rect list:new FastPacksLayout.Rect[]{layout.availableList,layout.selectedList}){
            int count=rowsIn(list);if(!list.contains(x,y)||x<rowsRight(list,count))continue;
            if(scrollRoom(list,count)==0)continue;
            int top=handleTop(list,count),h=handleHeight(list,count);barHeld=list;barGrip=y>=top&&y<top+h?y-top:h/2;clearHover();moveBar(y);return true;
        }
        return false;
    }
    private void moveBar(int y){
        int count=rowsIn(barHeld),room=scrollRoom(barHeld,count),way=barHeld.height()-handleHeight(barHeld,count);
        int at=room==0||way<=0?0:Math.max(0,Math.min(room,Math.round((y-barGrip-barHeld.top)*(float)room/way)));
        if(barHeld==layout.availableList)availableScroll=at;else selectedScroll=at;
    }
    // ---- dragging packs (2026-12-04) ----
    private PackRecord dragRow;private int dragFrom=-1,pressX,pressY;private boolean dragging;
    @Override protected void mouseClickMove(int x,int y,int button,long held){try{super.mouseClickMove(x,y,button,held);if(barHeld!=null){moveBar(y);return;}if(button==0&&dragRow!=null&&!dragging&&Math.abs(x-pressX)+Math.abs(y-pressY)>4){dragging=true;clearHover();}}catch(Throwable t){fail("dragging",t);}}
    @Override protected void mouseReleased(int x,int y,int state){try{super.mouseReleased(x,y,state);if(dragging&&dragRow!=null)drop(dragRow,dragFrom,x,y);}catch(Throwable t){fail("dropping",t);}finally{dragging=false;dragRow=null;barHeld=null;}}
    /** Where a pack let go over Selected would go: the row under the mouse, or the end. */
    private int dropSlot(int y){synchronized(selected){int at=selectedScroll+(y-layout.selectedList.top+FastPacksLayout.ROW_HEIGHT/2)/FastPacksLayout.ROW_HEIGHT;return Math.max(0,Math.min(selected.size(),at));}}
    private void drop(PackRecord p,int from,int x,int y){
        if(layout.selectedList.contains(x,y)){int at=dropSlot(y);synchronized(selected){if(from>=0){if(from<selected.size()&&selected.get(from)==p){selected.remove(from);if(at>from)at--;}}else if(selected.contains(p))return;selected.add(Math.min(at,selected.size()),p);selectedChoice=Math.min(at,selected.size()-1);availableChoice=-1;selVersion++;}return;}
        if(layout.availableList.contains(x,y)){
            if(from>=0){removeSelected(from);return;}
            List<Object> rows=availableRows();int i=availableScroll+(y-layout.availableList.top)/FastPacksLayout.ROW_HEIGHT;if(i>=0&&i<rows.size()&&rows.get(i)instanceof FolderRow)moveToFolder(p,((FolderRow)rows.get(i)).path);
        }
    }
    /** Moves a pack file into a folder of the resource pack folder (what the old "Move pack..." dialog did). */
    private void moveToFolder(PackRecord p,String rel){
        if(dev.fastpacks.pack.ExtraPacks.isExtraPath(p.relativePath)||dev.fastpacks.pack.ExtraPacks.isExtraPath(rel))return;
        try{File root=mc.getResourcePackRepository().getDirResourcepacks();File dir=rel.isEmpty()?root:new File(root,rel);File target=new File(dir,p.file.getName());
            if(!dir.isDirectory()||target.exists())return;java.nio.file.Files.move(p.file.toPath(),target.toPath());folderCounts.clear();index.refresh(true);
        }catch(Throwable t){FastPacks.reportOnce("move pack",t);}
    }
    /** The pack under the mouse while dragging, and where it would land in Selected. */
    private void drawDrag(int mx,int my){
        if(layout.selectedList.contains(mx,my)){int at=dropSlot(my);int ly=layout.selectedList.top+(at-selectedScroll)*FastPacksLayout.ROW_HEIGHT;if(ly>=layout.selectedList.top&&ly<=layout.selectedList.bottom)drawRect(layout.selectedList.left+2,ly-1,layout.selectedList.right-2,ly+1,0xff77ccff);}
        String name=LegacyText.cleanName(dragRow.name);int w=Math.min(180,fontRendererObj.getStringWidth(name)+10);
        GlStateManager.pushMatrix();GlStateManager.translate(0,0,300);if(!Finish.label(mx+6,my-6,mx+6+w,my+8))drawRect(mx+6,my-6,mx+6+w,my+8,0xcc223344);drawString(fontRendererObj,fontRendererObj.trimStringToWidth(name,w-8),mx+10,my-3,0xffffff);GlStateManager.popMatrix();
    }
    private void doubleActivate(int choice,Object row){long now=System.currentTimeMillis();if(lastChoice==choice&&now-lastClick<350)activateAvailable(row);lastChoice=choice;lastClick=now;}
    private void doubleRemove(int choice){long now=System.currentTimeMillis();if(lastChoice==~choice&&now-lastClick<350)removeSelected(choice);lastChoice=~choice;lastClick=now;}
    private void activateAvailable(Object row){if(row instanceof FolderRow){setFolder(((FolderRow)row).path);search.setText("");}else synchronized(selected){selected.add((PackRecord)row);selVersion++;}}
    private void setFolder(String f){folder=f;availableScroll=0;availableChoice=-1;config.lastFolder=f;saveConfig();}
    private void removeSelected(int i){synchronized(selected){if(i>=0&&i<selected.size()){selected.remove(i);selVersion++;}selectedChoice=-1;}}
    private void moveSelected(int d){synchronized(selected){int n=selectedChoice+d;if(selectedChoice>=0&&n>=0&&n<selected.size()){Collections.swap(selected,selectedChoice,n);selectedChoice=n;}}}
    @Override protected void keyTyped(char c,int key){try{if(key==Keyboard.KEY_ESCAPE){leaving=true;mc.displayGuiScreen(parent);return;}if(key==Keyboard.KEY_RETURN||key==Keyboard.KEY_NUMPADENTER){if(availableChoice>=0){List<Object>a=availableRows();if(availableChoice<a.size())activateAvailable(a.get(availableChoice));}else if(selectedChoice>=0)removeSelected(selectedChoice);return;}search.textboxKeyTyped(c,key);availableScroll=0;availableChoice=-1;}catch(Throwable t){fail("keyboard input",t);}}
    @Override public void handleMouseInput(){try{super.handleMouseInput();int wheel=Mouse.getEventDWheel();if(wheel!=0){int d=wheel>0?-3:3;int x=Mouse.getEventX()*width/Math.max(1,mc.displayWidth);if(x<width/2)availableScroll=Math.max(0,availableScroll+d);else selectedScroll=Math.max(0,selectedScroll+d);}}catch(Throwable t){fail("mouse wheel",t);}}
    @Override public void drawScreen(int mx,int my,float partial){iconMade=false;try{
        hoverX=mx;hoverY=my;drawFastBackground();drawCenteredString(fontRendererObj,"Resource Packs",width/2,layout.title.top,0xffffff);if(Finish.there())Finish.field(layout.search,search.isFocused());search.drawTextBox();drawBreadcrumb();drawClipped("Available",layout.availableHeading,0xffffff);drawClipped("Selected (top has highest priority)",layout.selectedHeading,0xffffff);
        int panel=0xE60D0D10;Finish.list(layout.availableList,panel);Finish.list(layout.selectedList,panel);
        List<Object> rows=availableRows();clampScroll(rows.size());PackRecord hovered=null;int hx=0,hy=0;enableClip(layout.availableList);int visible=layout.availableList.height()/FastPacksLayout.ROW_HEIGHT+2;
        int right=rowsRight(layout.availableList,rows.size());
        for(int i=availableScroll;i<Math.min(rows.size(),availableScroll+visible);i++){int y=layout.availableList.top+(i-availableScroll)*FastPacksLayout.ROW_HEIGHT;drawAvailable(rows.get(i),i,layout.availableList.left,y,right);if(rows.get(i)instanceof PackRecord&&mx<right&&insideRow(mx,my,layout.availableList,y)){hovered=(PackRecord)rows.get(i);hx=layout.availableList.left;hy=y;}}drawBar(layout.availableList,rows.size(),mx,my);disableClip();
        enableClip(layout.selectedList);synchronized(selected){right=rowsRight(layout.selectedList,selected.size());for(int i=selectedScroll;i<Math.min(selected.size(),selectedScroll+visible);i++){int y=layout.selectedList.top+(i-selectedScroll)*FastPacksLayout.ROW_HEIGHT;PackRecord p=selected.get(i);drawPack(p,i,layout.selectedList.left,y,right,i==selectedChoice,true);if(mx<right&&insideRow(mx,my,layout.selectedList,y)){hovered=p;hx=layout.selectedList.left;hy=y;}}drawBar(layout.selectedList,selected.size(),mx,my);}disableClip();
        drawStatus(status());super.drawScreen(mx,my,partial);if(dragging)drawDrag(mx,my);else if(barHeld==null){drawIconTips(mx,my);updateAndDrawPreview(hovered,hx,hy);}
    }catch(Throwable t){fail("drawing",t);}}
    /** What the screen is busy with: right end of the title line, where nothing else is. */
    private void drawStatus(String text){if(text==null)return;int from=(width+fontRendererObj.getStringWidth("Resource Packs"))/2+8,room=layout.title.right-from;drawClippedAt(text,Math.max(from,layout.title.right-fontRendererObj.getStringWidth(text)),layout.title.top,room,0xffff55);}
    /** Whether a line of text at this height still shows in the lists; the rest of a row that runs over the edge is not drawn. */
    private boolean lineShows(int y){return y+fontRendererObj.FONT_HEIGHT<=layout.availableList.bottom;}
    private void drawRowText(String value,int x,int y,int pixels,int color){if(lineShows(y))drawClippedAt(value,x,y,pixels,color);}
    private boolean insideRow(int mx,int my,FastPacksLayout.Rect list,int y){return mx>=list.left&&mx<list.right&&my>=y&&my<y+FastPacksLayout.ROW_HEIGHT&&my<list.bottom;}
    private void drawFastBackground(){if(!config.transparentBackground){drawBackground(0);return;}if(mc.theWorld!=null){drawDefaultBackground();return;}drawRect(0,0,width,height,0xff181818);drawGradientRect(0,0,width,height,0x99101010,0x77101010);}
    private void drawAvailable(Object row,int i,int x,int y,int right){if(row instanceof FolderRow){Finish.row(x+3,y+2,right-3,y+39,i==availableChoice,rowUnder(x,y,right));drawFolderIcon(x+8,y+7);String path=((FolderRow)row).path;drawRowText(LegacyText.clean(nameOf(path)),x+44,y+7,right-x-50,0xffff55);Integer n=packsIn(path);drawRowText("Folder, "+(n==null?"...":n+" packs"),x+44,y+21,right-x-50,0xaaaaaa);}else drawPack((PackRecord)row,i,x,y,right,i==availableChoice,false);}
    /** Whether the pointer is on the row drawn at this place. */
    private boolean rowUnder(int x,int y,int right){return !dragging&&barHeld==null&&hoverX>=x&&hoverX<right&&hoverY>=y&&hoverY<y+FastPacksLayout.ROW_HEIGHT&&hoverY>=layout.availableList.top&&hoverY<layout.availableList.bottom;}
    private void drawFolderIcon(int x,int y){drawRect(x,y+4,x+28,y+27,0xffc79b45);drawRect(x+3,y,x+15,y+7,0xffdfb65d);drawRect(x+2,y+7,x+26,y+24,0xffffcf6a);}
    private void drawPack(PackRecord p,int i,int x,int y,int right,boolean chosen,boolean active){Finish.row(x+3,y+2,right-3,y+39,chosen,rowUnder(x,y,right));drawIcon(p,x+6,y+5);int controls=active?CTRL_WIDTH+3:22,textRight=right-controls;String title=LegacyText.cleanName(p.name)+(p.exists()?"":" [missing]");drawRowText(title,x+44,y+7,textRight-x-46,p.exists()?0xffffff:0xff5555);PackMetadata m=index.metadata(p).getNow(null);String desc=m==null?"Loading metadata...":LegacyText.clean(m.description)+(m.format!=1&&m.format>=0?" [format "+m.format+"]":"");if(!search.getText().trim().isEmpty())desc=p.folderPath+(p.folderPath.isEmpty()?"":" - ")+desc;if(!previewShows(p))drawRowText(desc,x+44,y+21,textRight-x-46,0xaaaaaa);if(active)drawRowControls(i,y,right);else if(lineShows(y+15))drawString(fontRendererObj,"+",right-16,y+15,0x77ff77);drawInlinePreview(p,x+44,y,textRight,chosen?0x88557799:0x33222222);}
    private void drawIcon(PackRecord p,int x,int y){ResourceLocation loc=iconOf(p);if(loc==null){if(!Finish.plate(x,y,x+32,y+32,false,0))drawRect(x,y,x+32,y+32,0xff555555);if(lineShows(y+12))drawCenteredString(fontRendererObj,"?",x+16,y+12,0xffffff);return;}if(Finish.picture(loc,x,y,32))return;mc.getTextureManager().bindTexture(loc);GlStateManager.color(1,1,1,1);drawModalRectWithCustomSizedTexture(x,y,0,0,32,32,32,32);}
    private static final int PREVIEW_DELAY = 0, GROUP_MS = 1100, FADE_MS = 220, PREVIEW_ICON = 18;

    /** Tracks which pack the mouse rests on and starts reading its textures; the slideshow itself is drawn inside the row. */
    private void updateAndDrawPreview(PackRecord p, int rowX, int rowY) {
        if (!config.previews || p == null) { clearHover(); return; }
        String key = p.relativePath;
        if (!key.equals(hoveredKey)) { hoveredKey = key; hoverSince = System.currentTimeMillis(); previewBase = 0; previewClock = hoverSince - FADE_MS; }
        if (System.currentTimeMillis() - hoverSince < PREVIEW_DELAY) return;
        if (previewCache.get(key) == null) {
            previewCache.put(key, new PreviewEntry(index.submit(() -> PackPreviewReader.read(p.file))));
            evictPreviews();
        }
    }

    /** Whether the row of this pack shows its pictures in place of its description. */
    private boolean previewShows(PackRecord p){return config.previews&&p.relativePath.equals(hoveredKey)&&previewCache.get(p.relativePath)!=null;}

    /** Replaces the description line of the hovered pack's row with a row of icons that cycles swords, armor, tools, blocks and so on. */
    private void drawInlinePreview(PackRecord p, int x, int y, int textRight, int rowColour) {
        if (!config.previews || !p.relativePath.equals(hoveredKey)) return;
        long now = System.currentTimeMillis();
        if (now - hoverSince < PREVIEW_DELAY) return;
        PreviewEntry e = previewCache.get(p.relativePath);
        if (e == null) return;
        int lineY = y + 19;
        PackPreview data = e.future.getNow(null);
        if (data == null) { drawString(fontRendererObj, "Loading preview...", x, lineY + 5, 0x999999); return; }
        if (data.items.isEmpty()) { drawString(fontRendererObj, "No item or block textures in this pack", x, lineY + 5, 0x999999); return; }
        upload(e, data, p.relativePath);
        long elapsed = Math.max(0, now - previewClock);
        int slot = previewBase + (int) (elapsed / GROUP_MS);
        int group = data.groups.get(slot % data.groups.size());
        long t = elapsed % GROUP_MS;
        float alpha = Math.min(1f, Math.min(t, GROUP_MS - t) / (float) FADE_MS);
        if (data.groups.size() == 1) alpha = 1f;
        int shown = 0;
        for (int i = 0; i < data.items.size(); i++) {
            if (data.items.get(i).group != group) continue;
            int dx = x + shown * (PREVIEW_ICON + 4);
            if (dx + PREVIEW_ICON > textRight) break;
            drawPreviewItem(e, data, i, dx, lineY, alpha);
            shown++;
        }
        int labelX = x + shown * (PREVIEW_ICON + 4) + 2;
        if (labelX + 30 < textRight) {
            int a = Math.max(4, (int) (alpha * 255)) << 24;
            drawString(fontRendererObj, PackPreviewReader.GROUP_LABELS[group], labelX, lineY + 5, 0x00888888 | a);
        }
        GlStateManager.color(1, 1, 1, 1);
    }

    private void upload(PreviewEntry e, PackPreview data, String key) {
        if (!e.locations.isEmpty()) return;
        for (int i = 0; i < data.items.size(); i++) {
            DynamicTexture texture = new DynamicTexture(data.items.get(i).image);
            texture.setBlurMipmapDirect(false, false);
            e.locations.add(mc.getTextureManager().getDynamicTextureLocation("fastpacks/preview/" + Integer.toHexString((key + "/" + i).hashCode()), texture));
        }
    }

    private void drawPreviewItem(PreviewEntry e, PackPreview data, int i, int x, int y, float alpha) {
        if (alpha <= 0 || i >= e.locations.size()) return;
        drawRect(x, y, x + PREVIEW_ICON, y + PREVIEW_ICON, (int) (alpha * 40) << 24 | 0xffffff);
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        GlStateManager.color(1, 1, 1, alpha);
        mc.getTextureManager().bindTexture(e.locations.get(i));
        // the textures are 16..64 px squares drawn into an 18 px slot, so scale the whole texture rather than tile it
        net.minecraft.client.renderer.Tessellator tessellator = net.minecraft.client.renderer.Tessellator.getInstance();
        net.minecraft.client.renderer.WorldRenderer wr = tessellator.getWorldRenderer();
        wr.begin(7, net.minecraft.client.renderer.vertex.DefaultVertexFormats.POSITION_TEX);
        wr.pos(x, y + PREVIEW_ICON, 0).tex(0, 1).endVertex();
        wr.pos(x + PREVIEW_ICON, y + PREVIEW_ICON, 0).tex(1, 1).endVertex();
        wr.pos(x + PREVIEW_ICON, y, 0).tex(1, 0).endVertex();
        wr.pos(x, y, 0).tex(0, 0).endVertex();
        tessellator.draw();
        GlStateManager.color(1, 1, 1, 1);
    }
    private void evictPreviews(){while(previewCache.size()>16){Iterator<Map.Entry<String,PreviewEntry>>it=previewCache.entrySet().iterator();PreviewEntry e=it.next().getValue();it.remove();release(e);}}
    private int previewBase;
    private long previewClock;

    /** Right click: jump straight to the next group of the hovered pack's preview (swords, armor, tools...), shown at full strength at once. */
    private void nextPreviewGroup() {
        if (hoveredKey == null || !config.previews) return;
        previewBase++;
        previewClock = System.currentTimeMillis() - FADE_MS;
    }

    private void clearHover(){hoveredKey=null;hoverSince=0;}
    private void release(PreviewEntry e){for(ResourceLocation r:e.locations)try{mc.getTextureManager().deleteTexture(r);}catch(Throwable ignored){}e.locations.clear();}
    private void releaseTextures(){for(ResourceLocation r:icons.values())try{mc.getTextureManager().deleteTexture(r);}catch(Throwable ignored){}icons.clear();for(PreviewEntry e:previewCache.values())release(e);previewCache.clear();}
    /**
     * The game keeps only packs it knows from its last scan of the pack folders: a pack added while the game runs is not
     * known yet, and the game drops it from the list it is given (2026-11-29: packs dragged in mid-game, applied, did
     * nothing). Vanilla's pack screen scans again every time it opens; this screen scans only when a chosen pack is new,
     * then uses the game's own entries and closes the ones made here.
     */
    private static List<ResourcePackRepository.Entry> knownEntries(ResourcePackRepository repo,List<ResourcePackRepository.Entry> built){
        List<ResourcePackRepository.Entry> all=repo.getRepositoryEntriesAll();boolean missing=false;
        for(ResourcePackRepository.Entry e:built)if(!all.contains(e)){missing=true;break;}
        if(!missing)return built;
        repo.updateRepositoryEntriesAll();
        Map<String,ResourcePackRepository.Entry> byName=new HashMap<>();
        for(ResourcePackRepository.Entry k:repo.getRepositoryEntriesAll())byName.put(k.getResourcePackName(),k);
        List<ResourcePackRepository.Entry> out=new ArrayList<>();
        for(ResourcePackRepository.Entry e:built){ResourcePackRepository.Entry k=byName.get(e.getResourcePackName());
            if(k!=null&&k!=e){try{e.closeResourcePack();}catch(Throwable ignored){}out.add(k);}else out.add(e);}
        return out;
    }
    private void applyAndClose(){applying=true;final List<PackRecord>wanted;synchronized(selected){wanted=new ArrayList<>(selected);}index.submit(()->{List<ResourcePackRepository.Entry>entries=new ArrayList<>();ResourcePackRepository repo=mc.getResourcePackRepository();Map<String,ResourcePackRepository.Entry> known=new HashMap<>();for(ResourcePackRepository.Entry k:new ArrayList<>(repo.getRepositoryEntriesAll()))known.put(k.getResourcePackName(),k);for(int i=wanted.size()-1;i>=0;i--){PackRecord p=wanted.get(i);if(!p.exists())continue;ResourcePackRepository.Entry e=known.get(p.relativePath);if(e==null){e=ResourcePackEntryInvoker.fastpacks$create(repo,p.file);e.updateResourcePack();}entries.add(e);}return entries;}).whenComplete((entries,error)->mc.addScheduledTask(()->{try{if(error!=null)throw new RuntimeException(error);ResourcePackRepository repo=mc.getResourcePackRepository();repo.setRepositories(knownEntries(repo,entries));mc.gameSettings.resourcePacks.clear();mc.gameSettings.incompatibleResourcePacks.clear();for(int i=wanted.size()-1;i>=0;i--){PackRecord p=wanted.get(i);if(!p.exists())continue;mc.gameSettings.resourcePacks.add(p.relativePath);PackMetadata m=index.metadata(p).getNow(PackMetadata.MISSING);if(m.format!=1)mc.gameSettings.incompatibleResourcePacks.add(p.relativePath);}mc.gameSettings.saveOptions();List<File>below=new ArrayList<>();for(PackRecord p:wanted)if(p.exists())below.add(p.file);dev.fastpacks.LiveMix.chosen(below,()->{dev.fastpacks.LivePacks.apply();leaving=true;mc.displayGuiScreen(parent);});}catch(Throwable t){applying=false;fail("apply",t);}}));}
    private void drawBreadcrumb(){drawClippedAt("/resourcepacks/"+(folder.isEmpty()?"":folder+"/"),layout.breadcrumb.left,layout.breadcrumb.top,layout.breadcrumb.width(),0xdddddd);}
    private void clickCrumb(int x){String root="/resourcepacks/";int pos=layout.breadcrumb.left+fontRendererObj.getStringWidth(root);if(x<pos){setFolder("");return;}String built="";for(String part:folder.split("/")){built=built.isEmpty()?part:built+"/"+part;pos+=fontRendererObj.getStringWidth(part+"/");if(x<pos){setFolder(built);return;}}}
    private void clampScroll(int count){int cap=Math.max(0,count-Math.max(1,layout.availableList.height()/FastPacksLayout.ROW_HEIGHT));availableScroll=Math.min(availableScroll,cap);synchronized(selected){selectedScroll=Math.min(selectedScroll,Math.max(0,selected.size()-Math.max(1,layout.selectedList.height()/FastPacksLayout.ROW_HEIGHT)));}}
    private void drawClipped(String s,FastPacksLayout.Rect r,int color){drawClippedAt(s,r.left,r.top,r.width(),color);}
    private void drawClippedAt(String value,int x,int y,int pixels,int color){String s=LegacyText.clean(value);if(pixels<=0)return;if(fontRendererObj.getStringWidth(s)>pixels){String dots="...";int dotWidth=fontRendererObj.getStringWidth(dots);s=dotWidth>pixels?fontRendererObj.trimStringToWidth(dots,pixels):fontRendererObj.trimStringToWidth(s,pixels-dotWidth)+dots;}drawString(fontRendererObj,s,x,y,color);}
    private static String parentOf(String p){int i=p.lastIndexOf('/');return i<0?"":p.substring(0,i);}private static String nameOf(String p){int i=p.lastIndexOf('/');return i<0?p:p.substring(i+1);}private static String label(Object o){return o instanceof FolderRow?((FolderRow)o).path:((PackRecord)o).relativePath;}
    private static final class FolderRow{final String path;FolderRow(String p){path=p;}}
    private static final class PreviewEntry{final CompletableFuture<PackPreview>future;final List<ResourceLocation>locations=new ArrayList<>();PreviewEntry(CompletableFuture<PackPreview>f){future=f;}}
    private static void enableClip(FastPacksLayout.Rect r){Minecraft m=Minecraft.getMinecraft();double sx=(double)m.displayWidth/Math.max(1,m.currentScreen.width),sy=(double)m.displayHeight/Math.max(1,m.currentScreen.height);GL11.glEnable(GL11.GL_SCISSOR_TEST);int x0=(int)Math.floor(r.left*sx),x1=(int)Math.ceil(r.right*sx),y0=(int)Math.floor(r.top*sy),y1=(int)Math.ceil(r.bottom*sy);GL11.glScissor(x0,m.displayHeight-y1,Math.max(0,x1-x0),Math.max(0,y1-y0));}private static void disableClip(){GL11.glDisable(GL11.GL_SCISSOR_TEST);}
    private void saveConfig(){config.lastFolder=folder;config.save(mc.mcDataDir);}
    private void fail(String where,Throwable t){try{leaving=true;FastPacks.openVanilla(mc,parent,where,t);}catch(Throwable ignored){FastPacks.reportOnce(where,t);}}
    @Override public void onGuiClosed(){Keyboard.enableRepeatEvents(false);releaseTextures();saveConfig();if(leaving&&index!=null)index.close();}
}
