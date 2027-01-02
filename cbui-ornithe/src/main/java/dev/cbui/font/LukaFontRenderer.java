package dev.cbui.font;

import dev.cbui.Cbui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

public final class LukaFontRenderer {
    private static final int COUNT=256; private final ResourceLocation source; private final float requestedSize;
    private final Glyph[] glyphs=new Glyph[COUNT]; private DynamicTexture texture; private int lineHeight=10;
    /** Raster multiplier the atlas was built for: glyphs are rasterised at size x built so text stays sharp when the GUI scale magnifies it. */
    private int built; private boolean failed;
    private int cacheW,cacheH,cacheGui,cacheM=2,cacheFactor=2;
    private final Map<String,Integer> widthCache=new HashMap<String,Integer>(512);
    public LukaFontRenderer(ResourceLocation source,float size){this.source=source;this.requestedSize=size;}
    private int rasterScale(){
        Minecraft mc=Minecraft.getMinecraft();int w=mc.displayWidth,h=mc.displayHeight,gui=mc.gameSettings.guiScale;
        if(w!=cacheW||h!=cacheH||gui!=cacheGui){cacheW=w;cacheH=h;cacheGui=gui;cacheFactor=new ScaledResolution(mc).getScaleFactor();cacheM=Math.max(2,Math.min(4,cacheFactor));}
        return cacheM;
    }
    private void ensure(){
        if(failed)return;int m=rasterScale();if(texture!=null&&m==built)return;
        try{release();build(m);}catch(Throwable error){failed=true;Cbui.reportOnce("font atlas "+source,error);}
    }
    /** Drops the atlas and everything compiled from it (display lists hold atlas coordinates). */
    private void release(){
        if(texture!=null){GlStateManager.deleteTexture(texture.getGlTextureId());texture=null;}
        for(int i=0;i<9;i++)dropSharp(i);
        for(ListEntry e:lists.values())GL11.glDeleteLists(e.id,1);
        lists.clear();widthCache.clear();lastText=null;
    }
    /** Frees the atlas of a size that is no longer used. */
    void close(){try{release();}catch(Throwable error){Cbui.reportOnce("font close",error);}}
    private void build(int m)throws Exception{texture=raster(m,glyphs);built=m;}
    /**
     * Rasterises the 256 glyphs at size x m into {@code into}; returns the atlas texture. Big multipliers (a HUD box scaled
     * up) get a bigger atlas.
     */
    private DynamicTexture raster(int m,Glyph[] into)throws Exception{
        int atlas=(m<=2&&requestedSize*m<=26)?512:requestedSize*m<=48?1024:2048;
        Font font;try(InputStream in=Minecraft.getMinecraft().getResourceManager().getResource(source).getInputStream()){font=Font.createFont(Font.TRUETYPE_FONT,in).deriveFont(requestedSize*m);}
        BufferedImage image=new BufferedImage(atlas,atlas,BufferedImage.TYPE_INT_ARGB);Graphics2D g=image.createGraphics();
        // transparent white, not transparent black: bilinear filtering then never blends a dark fringe into glyph edges
        g.setComposite(AlphaComposite.Src);g.setColor(new Color(255,255,255,0));g.fillRect(0,0,atlas,atlas);g.setComposite(AlphaComposite.SrcOver);
        g.setFont(font);g.setColor(Color.WHITE);g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS,RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        FontMetrics metrics=g.getFontMetrics();if(into==glyphs)lineHeight=(int)Math.ceil(metrics.getHeight()/(float)m);AtlasPacker packer=new AtlasPacker(atlas,atlas,1);
        for(int i=0;i<COUNT;i++){char c=(char)i;int advance=Math.max(1,metrics.charWidth(c)),w=Math.max(1,advance+2),h=metrics.getHeight();int[] p=packer.place(w,h);if(p==null)throw new IllegalStateException("Glyph atlas full at "+i);g.drawString(String.valueOf(c),p[0]+1,p[1]+metrics.getAscent());into[i]=new Glyph(p[0],p[1],w,h,advance,atlas,m);}
        g.dispose();DynamicTexture made=new DynamicTexture(image);
        GlStateManager.bindTexture(made.getGlTextureId());GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,GL11.GL_LINEAR);GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,GL11.GL_LINEAR);
        return made;
    }
    /**
     * luka (scaled-up HUD elements such as keystrokes had blurry text): the atlas is made
     * for the GUI scale, so a HUD box at 2x or 3x stretched each letter and linear filtering blurred it. When the text is
     * drawn bigger on screen than the atlas holds, a second atlas at that size is made once (the last one is kept) and
     * used instead; layout widths still come from the normal atlas, so nothing moves.
     */
    private final DynamicTexture[] sharpTex=new DynamicTexture[9];private final Glyph[][] sharpGlyphs=new Glyph[9][];private final long[] sharpUsed=new long[9];private long sharpClock;private boolean sharpFailed;
    /** Rig switch: false = always the GUI-scale atlas (the old, stretched look). */
    public static volatile boolean sharpScaled=true;
    private int sharpFor(float screenScale){
        if(!sharpScaled||sharpFailed||screenScale<=0)return built;
        int want=Math.round(screenScale);
        want=Math.min(want,Math.max(2,(int)(96/Math.max(1f,requestedSize)))); // a glyph at most ~96 pixels tall: the atlas stays 2048 or smaller
        want=Math.min(want,8);
        if(want<=built)return built;
        sharpUsed[want]=++sharpClock;
        if(sharpTex[want]!=null)return want;
        try{
            // at most three sizes kept (boxes at different scales would otherwise rebuild every frame); the oldest goes
            int kept=0,oldest=-1;for(int i=0;i<9;i++)if(sharpTex[i]!=null){kept++;if(oldest<0||sharpUsed[i]<sharpUsed[oldest])oldest=i;}
            if(kept>=3)dropSharp(oldest);
            Glyph[] g=new Glyph[COUNT];sharpTex[want]=raster(want,g);sharpGlyphs[want]=g;return want;
        }catch(Throwable error){sharpFailed=true;Cbui.reportOnce("sharp font atlas "+source,error);return built;}
    }
    private void dropSharp(int i){if(sharpTex[i]!=null){GlStateManager.deleteTexture(sharpTex[i].getGlTextureId());sharpTex[i]=null;sharpGlyphs[i]=null;}}
    /**
     * luka draws all its text with Minecraft's own font: every LukaFontRenderer forwards to it
     * at a whole-number scale (1x, 2x for the big brand text), snapped to whole pixels so the pixel font stays crisp. Bold
     * faces use Minecraft's bold style. False brings back the Roboto glyph atlas below. Measured: no FPS cost (HUD A/B).
     */
    public static volatile boolean minecraft=true;
    /**
     * luka V2 (text in the ClickGUI vertically centred): the menu lays rows out for a
     * 9-pixel line, where Minecraft's letters sit 1 pixel high and luka's a little low. While the menu draws its own text
     * this is true and both are moved to the middle; HUD boxes drawn inside the menu switch it off, so they keep their spot.
     */
    public static volatile boolean menuText;
    /**
     * True while a HUD module whose own "Minecraft font" switch is off draws or measures its text (2026-12-03, UI review:
     * the switch did nothing while the client font was Minecraft): that text uses the Roboto atlas whatever the client
     * font is. Render thread only.
     */
    public static boolean moduleRoboto;
    private boolean vanilla(){return minecraft&&!moduleRoboto&&Minecraft.getMinecraft().fontRendererObj!=null;}
    /**
     * Text with a letter the Roboto atlas does not have (it holds the first 256 characters: Cyrillic, Greek, CJK and the
     * rest came out as "?"): the whole text is drawn and measured with Minecraft's font, which has them.
     */
    private boolean vanilla(String text){
        if(vanilla())return true;
        if(text==null||Minecraft.getMinecraft().fontRendererObj==null)return false;
        for(int i=0,n=text.length();i<n;i++)if(text.charAt(i)>=COUNT)return true;
        return false;
    }
    private int vanillaScale(){return requestedSize>=15?2:1;}
    private String vanillaText(String text){return source.getResourcePath().contains("Bold")?"§l"+text:text;}
    private float drawVanilla(String text,float x,float y,int color,boolean shadow){
        net.minecraft.client.gui.FontRenderer f=Minecraft.getMinecraft().fontRendererObj;int s=vanillaScale();
        GlStateManager.pushMatrix();GlStateManager.translate(Math.round(x),Math.round(y)+(menuText?1:0),0);if(s!=1)GlStateManager.scale(s,s,1);
        float end;
        try{end=shadow?f.drawStringWithShadow(vanillaText(text),0,0,color):f.drawString(vanillaText(text),0,0,color,false);}
        finally{GlStateManager.popMatrix();GlStateManager.color(1,1,1,1);}
        return Math.round(x)+end*s;
    }
    public float drawString(String text,float x,float y,int color){if(text!=null&&!text.isEmpty()&&vanilla(text))return drawVanilla(text,x,y,color,false);return draw(text,x,y,color,false);}
    public float drawStringWithShadow(String text,float x,float y,int color){if(text!=null&&!text.isEmpty()&&vanilla(text))return drawVanilla(text,x,y,color,true);return draw(text,x,y,color,true);}
    public float drawCentered(String text,float center,float y,int color){return drawString(text,center-getStringWidth(text)/2f,y,color);}
    public float drawCenteredWithShadow(String text,float center,float y,int color){return drawStringWithShadow(text,center-getStringWidth(text)/2f,y,color);}
    private float draw(String text,float x,float y,int baseColor,boolean shadow){
        if(text==null||text.isEmpty())return x;ensure();if(texture==null)return x;if(menuText)y-=requestedSize*0.08f;
        place(x,y);float startX=x;x=placedX;y=placedY;
        int m=sharpFor(placedScale);Glyph[] use=m==built?glyphs:sharpGlyphs[m];DynamicTexture tex=m==built?texture:sharpTex[m];
        GlStateManager.enableBlend();GlStateManager.tryBlendFuncSeparate(770,771,1,0);GlStateManager.enableTexture2D();GlStateManager.bindTexture(tex.getGlTextureId());
        if(listsOk){
            try{
                // HUD text barely changes between frames: the quads are compiled once into a display list (colours baked in) and replayed at (x, y)
                String key=(m==built?"":"x"+m+"/")+(shadow?"s"+Float.floatToIntBits(shadowOffset())+"/"+shadowAlpha:"n")+baseColor+'|'+text;ListEntry e=lists.get(key);
                if(e==null){e=compile(use,text,baseColor,shadow);lists.put(key,e);}
                GlStateManager.pushMatrix();GlStateManager.translate(x,y,0);GL11.glCallList(e.id);GlStateManager.popMatrix();
                white();return startX+e.width;
            }catch(Throwable error){listsOk=false;Cbui.reportOnce("font display lists (switched to immediate drawing)",error);}
        }
        return drawImmediate(use,text,x,y,baseColor,shadow)-(x-startX);
    }
    private static final class ListEntry{final int id;final float width;ListEntry(int id,float width){this.id=id;this.width=width;}}
    private boolean listsOk=true;
    private final LinkedHashMap<String,ListEntry> lists=new LinkedHashMap<String,ListEntry>(256,.75f,true){@Override protected boolean removeEldestEntry(Map.Entry<String,ListEntry> e){if(size()>192){GL11.glDeleteLists(e.getValue().id,1);return true;}return false;}};
    private ListEntry compile(Glyph[] use,String text,int baseColor,boolean shadow){
        int id=GL11.glGenLists(1);float end;
        GL11.glNewList(id,GL11.GL_COMPILE);
        try{
            WorldRenderer wr=Tessellator.getInstance().getWorldRenderer();wr.begin(GL11.GL_QUADS,DefaultVertexFormats.POSITION_TEX_COLOR);
            if(shadow)emit(use,wr,text,shadowOffset(),shadowOffset(),shadowColor(baseColor),true);
            end=emit(use,wr,text,0,0,baseColor,false);
            Tessellator.getInstance().draw();
        }finally{GL11.glEndList();}
        return new ListEntry(id,end);
    }
    private float drawImmediate(Glyph[] use,String text,float x,float y,int baseColor,boolean shadow){
        WorldRenderer wr=Tessellator.getInstance().getWorldRenderer();wr.begin(GL11.GL_QUADS,DefaultVertexFormats.POSITION_TEX_COLOR);
        // shadow and text share one batch (one draw call): the shadow pass is emitted first so the text lands on top
        if(shadow)emit(use,wr,text,x+shadowOffset(),y+shadowOffset(),shadowColor(baseColor),true);
        float end=emit(use,wr,text,x,y,baseColor,false);
        Tessellator.getInstance().draw();white();return end;
    }
    /**
     * The last letter leaves its colour set in OpenGL, which GlStateManager does not know: its color(1,1,1,1) alone was
     * skipped, and after a text that ends in grey everything drawn next without a colour of its own came out grey.
     */
    private static void white(){GL11.glColor4f(1,1,1,1);GlStateManager.color(1,1,1,1);}
    /**
     * The smooth font's shadow (on the FPS box text it looked like a background): Minecraft's shadow is
     * one GUI pixel down-right at a quarter of the colour, which suits its blocky letters but drew a second, offset copy
     * of these smooth ones. Here it is one screen pixel (the atlas is rasterised for the GUI scale, so 1 / that scale)
     * and about half as opaque, whatever the GUI scale and the HUD module's own size (a resized box used to blow
     * the shadow up with it). The offset is part of the display-list key, so compiled shadows follow it.
     */
    private float shadowOffset(){return pixel;}
    /**
     * Whole screen pixels (the FPS box text looked like it had artifacts). The atlas holds each
     * letter for exact screen pixels, but text often starts between two (centred text, padding, a module's position or
     * size), and linear filtering then smeared every letter differently. The start is moved onto the nearest pixel, read
     * from the current model-view matrix (GUI units times the GUI scale = screen pixels), and the shadow is one screen
     * pixel at whatever scale the matrix holds.
     */
    private void place(float x,float y){
        placedX=x;placedY=y;int f=Math.max(1,cacheFactor);pixel=1f/f;placedScale=f;
        try{
            float sx=knownScale,sy=knownScale,tx=knownX,ty=knownY;
            if(sx<=0f){
                MATRIX.clear();GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX,MATRIX);
                sx=MATRIX.get(0);sy=MATRIX.get(5);tx=MATRIX.get(12);ty=MATRIX.get(13);
                if(Math.abs(sx)<1e-4f||Math.abs(sy)<1e-4f||MATRIX.get(1)!=0f||MATRIX.get(4)!=0f)return; // rotated or flat: leave it
            }
            pixel=1f/(f*Math.abs(sx));placedScale=f*Math.min(Math.abs(sx),Math.abs(sy));
            if(!snap)return;
            placedX=(Math.round((sx*x+tx)*f)/(float)f-tx)/sx;placedY=(Math.round((sy*y+ty)*f)/(float)f-ty)/sy;
        }catch(Throwable ignored){/* no matrix to read: draw where asked */}
    }
    private static final java.nio.FloatBuffer MATRIX=org.lwjgl.BufferUtils.createFloatBuffer(16);
    /** The matrix's scale and place when the caller knows them (scale 0 = read it): reading it back for every text makes the graphics driver wait. */
    public static float knownScale,knownX,knownY;
    private float pixel=0.5f,placedX,placedY,placedScale;
    /** Rig switches: snap to whole pixels, shadow opacity (0-255 of the text's own). */
    public static volatile boolean snap=true;
    public static volatile int shadowAlpha=140;
    /** The HUD module's own scale while it draws (AbstractHudModule.renderAt), 1 elsewhere. Render thread only. */
    public static float moduleScale=1f;
    private static int shadowColor(int base){int a=base>>>24;if(a==0)a=255;return (a*shadowAlpha/255)<<24|((base&0xFCFCFC)>>2);}
    private float emit(Glyph[] glyphs,WorldRenderer wr,String text,float x,float y,int baseColor,boolean flat){
        float cursor=x;int color=baseColor;int a=color>>>24&255;if(a==0)a=255;int r=color>>>16&255,gr=color>>>8&255,b=color&255;
        for(int i=0,n=text.length();i<n;i++){
            char c=text.charAt(i);if(c=='§'&&i+1<n){i++;if(!flat&&"klmnoKLMNO".indexOf(text.charAt(i))<0){color=formatColor(text.charAt(i),baseColor);a=color>>>24&255;if(a==0)a=255;r=color>>>16&255;gr=color>>>8&255;b=color&255;}continue;}if(c>=COUNT)c='?';Glyph q=glyphs[c];if(q==null)continue;
            float left=cursor-q.pad,x2=left+q.w2,y2=y+q.h2;
            wr.pos(left,y,0).tex(q.u,q.v).color(r,gr,b,a).endVertex();wr.pos(left,y2,0).tex(q.u,q.v2).color(r,gr,b,a).endVertex();wr.pos(x2,y2,0).tex(q.u2,q.v2).color(r,gr,b,a).endVertex();wr.pos(x2,y,0).tex(q.u2,q.v).color(r,gr,b,a).endVertex();cursor+=q.adv2;
        }
        return cursor;
    }
    private String lastText;private int lastWidth;
    // Minecraft-font widths, kept per text (a settings-menu profile: measuring every card label every
    // frame was 5 % of the frame); cleared every second and on a scale change, so a font change from a pack shows soon
    private final java.util.HashMap<String,Integer> vanillaWidths=new java.util.HashMap<String,Integer>();private long vanillaWidthsAt;private int vanillaWidthsScale;
    private int vanillaWidth(String text){int scale=vanillaScale();long now=System.currentTimeMillis();if(now-vanillaWidthsAt>1000L||scale!=vanillaWidthsScale||vanillaWidths.size()>2048){vanillaWidths.clear();vanillaWidthsAt=now;vanillaWidthsScale=scale;}Integer w=vanillaWidths.get(text);if(w==null){w=Minecraft.getMinecraft().fontRendererObj.getStringWidth(vanillaText(text))*scale;vanillaWidths.put(text,w);}return w;}
    public int getStringWidth(String text){if(text==null)return 0;if(vanilla(text))return vanillaWidth(text);if(text==lastText)return lastWidth;int w=measure(text);lastText=text;lastWidth=w;return w;}
    private int measure(String text){Integer cached=widthCache.get(text);if(cached!=null)return cached;ensure();int width=0;for(int i=0;i<text.length();i++){char c=text.charAt(i);if(c=='\u00a7'&&i+1<text.length()){i++;continue;}if(c>=COUNT)c='?';Glyph g=glyphs[c];if(g!=null)width+=g.advance;}width=(int)Math.ceil(width/(float)built);if(widthCache.size()>1024)widthCache.clear();widthCache.put(text,width);return width;}
    /** As {@link #getStringWidth} without rounding up to a whole unit. */
    public float exactWidth(String text){
        if(text==null)return 0;if(vanilla(text))return vanillaWidth(text);ensure();float width=0;
        for(int i=0,n=text.length();i<n;i++){char c=text.charAt(i);if(c=='\u00a7'&&i+1<n){i++;continue;}if(c>=COUNT)c='?';Glyph g=glyphs[c];if(g!=null)width+=g.adv2;}
        return width;
    }
    public int lineHeight(){if(vanilla())return Minecraft.getMinecraft().fontRendererObj.FONT_HEIGHT*vanillaScale();ensure();return lineHeight;}
    private static int formatColor(char c,int fallback){int i="0123456789abcdef".indexOf(Character.toLowerCase(c));if(i<0)return c=='r'?fallback:fallback;int dark=(i>>3)*85,r=(i>>2&1)*170+dark,g=(i>>1&1)*170+dark,b=(i&1)*170+dark;if(i==6)r+=85;return (fallback&0xFF000000)|(r<<16)|(g<<8)|b;}
    private static final class Glyph{final int x,y,w,h,advance;final float u,v,u2,v2,w2,h2,adv2,/** The empty pixel left of the letter in the atlas. */pad;Glyph(int x,int y,int w,int h,int advance,int atlas,int m){this.x=x;this.y=y;this.w=w;this.h=h;this.advance=advance;u=x/(float)atlas;v=y/(float)atlas;u2=(x+w)/(float)atlas;v2=(y+h)/(float)atlas;w2=w/(float)m;h2=h/(float)m;adv2=advance/(float)m;pad=1f/m;}}
}
