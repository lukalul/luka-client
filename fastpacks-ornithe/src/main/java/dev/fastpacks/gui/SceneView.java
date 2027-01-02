package dev.fastpacks.gui;

import dev.fastpacks.scene.*;
import java.nio.FloatBuffer;
import java.util.IdentityHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import static net.minecraft.client.renderer.GlStateManager.*;

/** One instance per screen. Sky tiles share this cache until close. */
public final class SceneView implements SkyMesh.Sink {
    private final FloatBuffer matrix=BufferUtils.createFloatBuffer(16);
    private final SceneMesh mesh=new SceneMesh();
    private final SkyMesh sky=new SkyMesh();
    private final IdentityHashMap<Object,DynamicTexture> textures=new IdentityHashMap<>();
    private final Minecraft mc=Minecraft.getMinecraft();
    private WorldRenderer buffer;
    private boolean textured;
    private double aspect;
    private SceneArt sheet;
    private SkyArt active;
    private void bind(Object key,int w,int h,int[] pixels){
        DynamicTexture t=textures.get(key);
        if(t==null){
            t=new DynamicTexture(w,h);
            System.arraycopy(pixels,0,t.getTextureData(),0,pixels.length);
            t.updateDynamicTexture();textures.put(key,t);
        }
        bindTexture(t.getGlTextureId());
    }
    private void bind(SkyArt.Picture p){bind(p,p.width,p.height,p.argb);}
    private void discard(Object key){
        DynamicTexture t=textures.remove(key);if(t!=null)t.deleteGlTexture();
    }
    public void close(){
        for(DynamicTexture t:textures.values())t.deleteGlTexture();
        textures.clear();sheet=null;active=null;
    }
    private void begin(boolean texture){
        textured=texture;
        if(texture)enableTexture2D();else disableTexture2D();
        buffer=Tessellator.getInstance().getWorldRenderer();
        buffer.begin(7,texture?DefaultVertexFormats.POSITION_TEX_COLOR:DefaultVertexFormats.POSITION_COLOR);
    }
    public void vertex(double x,double y,double z,double u,double v,int c){
        buffer.pos(x,y,z);if(textured)buffer.tex(u,v);
        buffer.color(c>>16&255,c>>8&255,c&255,c>>>24).endVertex();
    }
    private void end(){Tessellator.getInstance().draw();}
    private void start(FastPacksLayout.Rect r,FastPacksLayout.Rect clip){start(r.left,r.top,r.right,r.bottom,clip.left,clip.top,clip.right,clip.bottom);}
    private void start(float x0,float y0,float x1,float y1,float cx0,float cy0,float cx1,float cy1){
        float w=mc.currentScreen.width,h=mc.currentScreen.height;
        aspect=(double)(x1-x0)/(y1-y0);
        int l=Math.round(Math.max(x0,cx0)*mc.displayWidth/w),b=mc.displayHeight-Math.round(Math.min(y1,cy1)*mc.displayHeight/h);
        int right=Math.round(Math.min(x1,cx1)*mc.displayWidth/w),top=mc.displayHeight-Math.round(Math.max(y0,cy0)*mc.displayHeight/h);
        GL11.glEnable(GL11.GL_SCISSOR_TEST);GL11.glScissor(l,b,Math.max(0,right-l),Math.max(0,top-b));
        matrixMode(5889);pushMatrix();loadIdentity();
        matrix.clear();
        matrix.put(2*(y1-y0)/w).put(0).put(0).put(0);
        matrix.put(0).put(2*(y1-y0)/h).put(0).put(0);
        matrix.put((x0+x1)/w-1).put(1-(y0+y1)/h).put(1.005f).put(1);
        matrix.put(0).put(0).put(-.2f).put(0);matrix.flip();multMatrix(matrix);
        matrixMode(5888);pushMatrix();loadIdentity();
        disableLighting();disableCull();disableDepth();disableAlpha();disableBlend();
        depthMask(false);color(1,1,1,1);shadeModel(7425);
    }
    private void finish(){
        bindTexture(0);depthMask(true);enableTexture2D();enableAlpha();alphaFunc(516,.1f);enableCull();disableDepth();
        tryBlendFuncSeparate(770,771,1,0);disableBlend();shadeModel(7424);color(1,1,1,1);
        popMatrix();matrixMode(5889);popMatrix();matrixMode(5888);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
    }
    private void background(SkyArt art,float clock){
        begin(false);sky.gradient(this,clock);end();
        if(art==null)return;
        for(int i=0;i<art.layers.size();i++){
            SkyArt.Layer layer=art.layers.get(i);
            if(!sky.prepare(layer,clock))continue;
            if(sky.src<0)disableBlend();else{enableBlend();blendFunc(sky.src,sky.dst);}
            bind(layer.sides);begin(true);sky.layer(this,layer,clock);end();
        }
        enableBlend();blendFunc(770,1);
        if(art.sun!=null){bind(art.sun);begin(true);sky.body(this,clock,false,aspect);end();}
        if(art.moon!=null){bind(art.moon);begin(true);sky.body(this,clock,true,aspect);end();}
    }
    /** Only the sky, in a box of GUI units cut off above and below. */
    void drawSky(SkyArt art,float clock,float x0,float y0,float x1,float y1,float top,float bottom){
        if(y1<=top||y0>=bottom)return;
        start(x0,y0,x1,y1,x0,top,x1,bottom);try{background(art,clock);}finally{finish();}
    }
    /** Lets go of the pictures of a sky that is not shown any more. */
    void forget(SkyArt art){
        for(SkyArt.Layer l:art.layers)discard(l.sides);
        discard(art.sun);discard(art.moon);
    }
    void draw(SceneSource.Scene scene,float clock,double seconds,FastPacksLayout.Rect r){
        if(sheet!=scene.art){discard(sheet);sheet=scene.art;}
        if(active!=scene.sky){
            if(active!=null){
                for(SkyArt.Layer l:active.layers)discard(l.sides);
                if(scene.sky==null||active.sun!=scene.sky.sun)discard(active.sun);
                if(scene.sky==null||active.moon!=scene.sky.moon)discard(active.moon);
            }
            active=scene.sky;
        }
        String name=mc.getSession().getUsername();
        start(r,r);
        try{
            background(active,clock);
            depthMask(true);GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
            enableDepth();depthFunc(515);enableAlpha();alphaFunc(516,.1f);disableBlend();
            bind(sheet,sheet.width,sheet.height,sheet.argb);
            begin(true);mesh.solid(this,sheet,seconds,clock,aspect);end();
            enableBlend();tryBlendFuncSeparate(770,771,1,0);depthMask(false);
            begin(false);mesh.plate(this,name);end();
            begin(true);mesh.name(name);mesh.blended();end();
            tryBlendFuncSeparate(775,769,1,0);
            begin(true);mesh.crosshair();end();
        }finally{finish();}
    }
}
