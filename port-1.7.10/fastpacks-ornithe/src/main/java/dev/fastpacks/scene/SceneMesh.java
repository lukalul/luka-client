package dev.fastpacks.scene;

/** World units are blocks. At depth z the visible height is z. */
public final class SceneMesh {
    private static final String[] WOOL={"wool_light_blue","wool_purple","wool_black","wool_yellow","wool_lime","wool_orange","wool_white","wool_red","wool_blue"};
    private static final String[] ITEMS={"sword","rod","bow","pearl","potion","potion","potion","potion","gapple"};
    private SceneArt art;
    private SkyMesh.Sink sink;
    private double day,aspect,time;
    private int[] edges;
    private int count;
    /** Where the part being built stands: three rows of a turn and a place. Null for what is given in the world already. */
    private double[] at;
    private int shade(int c,double light){
        return 0xff000000|(int)((c>>16&255)*light*(.39+.61*day))<<16|
            (int)((c>>8&255)*light*(.49+.51*day))<<8|(int)((c&255)*light*(.78+.22*day));
    }
    private void quad(String key,double x,double y,double z,double w,double h,double dz,double u,double v,double uw,double vh,int color){
        SceneArt.Area a=art.area(key);if(a==null)return;
        double u0=(a.x+a.w*u+.005)/art.width,u1=(a.x+a.w*(u+uw)-.005)/art.width;
        double v0=(a.y+a.h*v+.005)/art.height,v1=(a.y+a.h*(v+vh)-.005)/art.height;
        point(x,y,z,u0,v0,color);point(x,y-h,z+(h==0?dz:0),u0,v1,color);
        point(x+w,y-h,z+dz,u1,v1,color);point(x+w,y,z+(h==0?0:dz),u1,v0,color);
    }
    private void point(double x,double y,double z,double u,double v,int c){
        double[] m=at;
        if(m==null)sink.vertex(x,y,z,u,v,c);
        else sink.vertex(m[0]*x+m[1]*y+m[2]*z+m[3],m[4]*x+m[5]*y+m[6]*z+m[7],m[8]*x+m[9]*y+m[10]*z+m[11],u,v,c);
    }
    private void move(double x,double y,double z){
        for(int r=0;r<12;r+=4)at[r+3]+=at[r]*x+at[r+1]*y+at[r+2]*z;
    }
    private void size(double x,double y,double z){
        for(int r=0;r<12;r+=4){at[r]*=x;at[r+1]*=y;at[r+2]*=z;}
    }
    /** Turns as the game does, in degrees: around x (0), y (1) or z (2). */
    private void turn(int axis,double degrees){
        double a=Math.toRadians(degrees),c=Math.cos(a),s=Math.sin(a);
        int i=(axis+1)%3,j=(axis+2)%3;
        for(int r=0;r<12;r+=4){
            double p=at[r+i],q=at[r+j];
            at[r+i]=p*c+q*s;at[r+j]=q*c-p*s;
        }
    }
    private void block(String key,double x,double y,double z){
        boolean grass=key.equals("grass_top");
        quad(key,x,y,z,1,0,1,0,0,1,1,shade(grass?art.grass:-1,1));
        quad(grass?"grass_side":key,x,y,z,1,1,0,0,0,1,1,shade(-1,.8));
        if(grass)quad("grass_overlay",x,y,z-.001,1,1,0,0,0,1,1,shade(art.grass,.8));
        quad(grass?"grass_side":key,x<-.5?x+1:x,y,z,0,1,1,0,0,1,1,shade(-1,.6));
    }
    /** A box of the player's model in its own units (sixteenths, y down), its picture laid out as on a skin. */
    private void box(String key,double x,double y,double z,int w,int h,int d,int u,int v,boolean mirror,double pad){
        SceneArt.Area a=art.area(key);if(a==null)return;
        double X=x-pad,Y=y-pad,Z=z-pad,W=w+2*pad,H=h+2*pad,D=d+2*pad,t=64.0*a.h/a.w;
        double f=mirror?(u+d+w)/64.:(u+d)/64.,b=mirror?(u+2*d+2*w)/64.:(u+2*d+w)/64.,g=(mirror?-w:w)/64.;
        quad(key,X,Y,Z,W,-H,0,f,(v+d)/t,g,h/t,shade(-1,.8));
        quad(key,X+W,Y,Z+D,-W,-H,0,b,(v+d)/t,g,h/t,shade(-1,.8));
        quad(key,X,Y,Z+D,0,-H,-D,(mirror?u+d+w:u)/64.,(v+d)/t,d/64.,h/t,shade(-1,.6));
        quad(key,X+W,Y,Z,0,-H,D,(mirror?u:u+d+w)/64.,(v+d)/t,d/64.,h/t,shade(-1,.6));
        quad(key,X,Y,Z+D,W,0,-D,f,v/t,g,d/t,shade(-1,1));
        quad(key,X,Y+H,Z+D,W,0,-D,f+g*(mirror?-1:1),v/t,g,d/t,shade(-1,.5));
    }
    /** A limb at its joint, swung forward by so many degrees, with what is worn over it. */
    private void limb(double x,double y,double swing,double out,boolean arm,boolean mirror){
        move(x,y,0);turn(2,out);turn(0,swing);
        double l=arm?(mirror?-1:-3):-2,t=arm?-2:0;
        int u=arm?40:0;
        box("skin",l,t,-2,4,12,4,u,16,mirror,0);
        if(!arm)box("armor_2",l,t,-2,4,12,4,u,16,mirror,.5);
        box("armor_1",l,t,-2,4,12,4,u,16,mirror,1);
    }
    private void player(){
        double step=Math.sin(time*2.6),sway=Math.sin(time*1.3);
        double[] body={1/16.,0,0,-.12, 0,-1/16.,0,.18, 0,0,1/16.,4.45};
        at=body;turn(1,14);
        double[] still=body.clone();
        turn(1,-10+3*sway);
        box("skin",-4,-8,-4,8,8,8,0,0,false,0);
        box("armor_1",-4,-8,-4,8,8,8,0,0,false,1);
        at=still.clone();
        box("skin",-4,0,-2,8,12,4,16,16,false,0);
        box("armor_2",-4,0,-2,8,12,4,16,16,false,.5);
        box("armor_1",-4,0,-2,8,12,4,16,16,false,1.01);
        at=still.clone();limb(-2,12,26*step,0,false,false);
        at=still.clone();limb(2,12,-26*step,0,false,true);
        at=still.clone();limb(5,2,22*step,-3-sway,true,true);
        // the sword in the hand as the game holds it there
        at=still.clone();limb(-5,2,-18-11*step,3+sway,true,false);
        move(-1,7,1);move(0,3,0);size(10,-10,10);turn(0,-100);turn(1,45);
        held(true);
        at=null;
    }
    /** What the game does with every flat thing in a hand, seen from outside and from behind the eyes. */
    private void held(boolean lit){
        move(0,-.3,0);size(1.5,1.5,1.5);turn(1,50);turn(2,335);move(-.9375,-.0625,0);
        SceneArt.Area a=art.area("sword");if(a==null)return;
        quad("sword",1,1,0,-1,1,0,0,0,1,1,lit?shade(-1,1):-1);
        quad("sword",1,1,-.0625,-1,1,0,0,0,1,1,lit?shade(-1,.8):0xffcccccc);
        for(int j=0;j<count;j++){
            int i=edges[j]%4,p=edges[j]/4,u=p%a.w,v=p/a.w;
            double l=1-(u+(i==1?1:0))/(double)a.w,t=1-(v+(i==3?1:0))/(double)a.h;
            double light=i==2?.9:i==3?.5:.65;
            quad("sword",l,t,0,i<2?0:-1./a.w,i<2?1./a.h:0,-.0625,u/(double)a.w,v/(double)a.h,1./a.w,1./a.h,lit?shade(-1,light):0xff000000|(int)(255*light)*0x10101);
        }
    }
    private boolean pixel(SceneArt.Area a,int x,int y){
        return x>=0&&y>=0&&x<a.w&&y<a.h&&(art.argb[(a.y+y)*art.width+a.x+x]>>>24)>25;
    }
    private void outline(){
        SceneArt.Area a=art.area("sword");count=0;if(a==null)return;
        edges=new int[a.w*a.h*4];
        for(int y=0;y<a.h;y++)for(int x=0;x<a.w;x++)if(pixel(a,x,y))
            for(int i=0;i<4;i++)if(!pixel(a,x+(i==0?-1:i==1?1:0),y+(i==2?-1:i==3?1:0)))
                edges[count++]=(y*a.w+x)*4+i;
    }
    private void sword(){
        // as the game holds it, moved in and turned a little so that all of it fits beside the player;
        // the hand has its own angle of view: 70 degrees from top to bottom
        double k=1/1.4004;
        at=new double[]{k,0,0,0, 0,k,0,0, 0,0,-1,0};
        move(.16+(aspect-.74)*.5,-.58+.004*Math.sin(time*1.4),-.72);turn(1,60);turn(2,-22);size(.4,.4,.4);
        held(false);
        at=null;
    }
    public void solid(SkyMesh.Sink out,SceneArt sheet,double seconds,float clock,double ratio){
        sink=out;time=seconds;day=SkyMesh.daylight(clock);aspect=ratio;
        if(art!=sheet){art=sheet;outline();letters();}
        for(int j=1;j<=14;j++)for(int i=-10;i<10;i++){
            String key=i<-1?((i+j)%3==0?"stone":"cobblestone"):i>0&&j%4!=0?"dirt":"grass_top";
            quad(key,i-.35,-1.32,j,1,0,1,0,0,1,1,shade(key.equals("grass_top")?art.grass:-1,1));
        }
        double wall=Math.min(1.5,aspect*5.5-3.02);
        for(int i=0;i<9;i++)block(WOOL[i],wall+i%3,-.32+i/3,11);
        for(int i=0;i<3;i++)for(int j=0;j<3-i;j++)block((j+i)%2==0?"stone":"cobblestone",-aspect*5-.1+i*1.0,j-.32,10+i*.5);
        block("cobblestone",-aspect*4.2-.3,-.32,8.4);
        for(int i=0;i<2;i++)block("dirt",-1.35,i-.32,12);
        for(int i=-6;i<6;i++)block("grass_top",i-.35,-.32,13);
        player();sword();
    }
    /** How wide the letters of the pack's own font are, found as the game does: up to the last column that is not empty. */
    private final int[] wide=new int[128];
    private void letters(){
        SceneArt.Area a=art.area("font");if(a==null)return;
        int w=a.w/16,h=a.h/16;
        for(int c=0;c<128;c++){
            int last=w;
            for(boolean empty=true;empty&&last>0;)for(int y=0;y<h&&empty;y++)
                if((art.argb[(a.y+c/16*h+y)*art.width+a.x+c%16*w+last-1]>>>24)!=0)empty=false;else if(y==h-1)last--;
            wide[c]=c==' '?4:(int)(.5+last*8./w)+1;
        }
    }
    public double width(String text){
        int w=0;
        for(int i=0;i<text.length();i++)w+=wide[text.charAt(i)&127];
        return w;
    }
    /** Text at depth z with its upper left corner at x, y; k is one pixel of the font. */
    private void text(String text,double x,double y,double z,double k,int color){
        for(int i=0;i<text.length();i++){
            int c=text.charAt(i)&127;
            quad("font",x*z,y*z,z,8*k*z,8*k*z,0,c%16/16.,c/16/16.,.0625,.0625,color);
            x+=wide[c]*k;
        }
    }
    private static final double NAME_Z=4.3,NAME_Y=.243;
    private double nameScale(String name){return Math.min(.0058,(aspect-.06)/Math.max(1,width(name)+4));}
    /** The ground of the name above the player; drawn without a picture. */
    public void plate(SkyMesh.Sink out,String name){
        double k=nameScale(name),w=width(name)/2+1,x=-.027-w*k,z=NAME_Z+.02,X=-.027+w*k,y=NAME_Y+k,Y=NAME_Y-8*k;
        int c=0x40000000;
        out.vertex(x*z,y*z,z,0,0,c);out.vertex(x*z,Y*z,z,0,0,c);out.vertex(X*z,Y*z,z,0,0,c);out.vertex(X*z,y*z,z,0,0,c);
    }
    public void name(String name){
        double k=nameScale(name);
        text(name,-.027-width(name)/2*k,NAME_Y,NAME_Z,k,-1);
    }
    /** How many of an item there are, right under its picture's corner as in the game. */
    private void amount(String n,int slot){
        double k=scale(aspect),x=(slot*20-88+17-width(n))*k,y=-.5+12*k;
        text(n,x+k,y-k,.507,k,0xff3f3f3f);text(n,x,y,.505,k,-1);
    }
    public static double scale(double ratio){return Math.min(.0034,ratio/198);}
    private void hud(String key,double x,double y,double w,double h,int u,int v,double z,int color){
        double k=scale(aspect);
        quad(key,x*k*z,(-.5+y*k)*z,z,w*k*z,h*k*z,0,u/256.,v/256.,w/256,h/256,color);
    }
    public void blended(){
        for(int i=0;i<32;i++){
            double t=(time*.82+i*.618034)%1,r=.3+.5*(i*.7548%1)+.7*t,a=i*2.41;
            int c=(int)(255*Math.min(1,Math.min(t*7,(1-t)*3)))<<24 | (i%2==0?0xffffff:0x4cccff);
            quad("particles",-.21+r*Math.cos(a),-.15+.73*r*Math.sin(a)-.25*t,3.69+.23*Math.cos(i),.17,.17,0,(1+i%2)/16.,.25,.0625,.0625,c);
        }
        hud("widgets",-91,24,182,22,0,0,.55,-1);
        hud("widgets",-92,25,24,22,0,22,.54,-1);
        hud("icons",-91,30,182,5,0,64,.55,-1);
        hud("icons",-91,30,107,5,0,69,.54,-1);
        for(int i=0;i<10;i++){
            hud("icons",-91+i*8,40,9,9,16,0,.55,-1);
            hud("icons",-91+i*8,40,9,9,52,0,.54,-1);
            hud("icons",-91+i*8,49,9,9,34,9,.55,-1);
            hud("icons",82-i*8,40,9,9,16,27,.55,-1);
            hud("icons",82-i*8,40,9,9,52,27,.54,-1);
        }
        double k=scale(aspect);
        for(int i=0;i<9;i++){
            double x=(i*20-88)*k,y=-.5+21*k;
            if(i>=4&&i<=7)quad("potion_liquid",x*.52,y*.52,.52,16*k*.52,16*k*.52,0,0,0,1,1,0xffff3030);
            quad(ITEMS[i],x*.51,y*.51,.51,16*k*.51,16*k*.51,0,0,0,1,1,-1);
        }
        amount("16",3);amount("64",8);
    }
    /** The game turns the picture under the crosshair around instead of covering it, so a black ground does not show. */
    public void crosshair(){
        hud("icons",-8,.5/scale(aspect)+8,16,16,0,0,.5,-1);
    }
}
