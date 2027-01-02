package dev.fastpacks.scene;

/** Camera looks along positive Z. Cube UV order follows CustomSky. */
public final class SkyMesh {
    public interface Sink {
        void vertex(double x,double y,double z,double u,double v,int argb);
    }
    private static final int[][] CUBE={
        {-1,-1,-1,-1,-1,1,1,-1,1,1,-1,-1},
        {-1,1,1,-1,1,-1,1,1,-1,1,1,1},
        {1,1,1,1,-1,1,-1,-1,1,-1,1,1},
        {-1,1,1,-1,-1,1,-1,-1,-1,-1,1,-1},
        {-1,1,-1,-1,-1,-1,1,-1,-1,1,1,-1},
        {1,1,-1,1,-1,-1,1,-1,1,1,1,1}
    };
    public int src,dst;
    public static double daylight(double clock){return Math.max(0,Math.min(1,.5-1.6*Math.cos(clock*Math.PI/12000)));}
    public static int mix(int a,int b,double t){
        return 0xff000000 | (int)((a>>16&255)*(1-t)+(b>>16&255)*t)<<16 |
            (int)((a>>8&255)*(1-t)+(b>>8&255)*t)<<8 | (int)((a&255)*(1-t)+(b&255)*t);
    }
    public void gradient(Sink out,double clock){
        double t=daylight(clock);
        int a=mix(0x050918,0x598feb,t), b=mix(0x182445,0xc4e2ff,t);
        out.vertex(-6,1,1,0,0,a);out.vertex(-6,-1,1,0,0,b);
        out.vertex(6,-1,1,0,0,b);out.vertex(6,1,1,0,0,a);
    }
    public boolean prepare(SkyArt.Layer layer,float clock){
        if(layer.strength(clock)<.0001)return false;
        src=770;dst=1;
        switch(layer.blend){
            case "alpha":dst=771;break;
            case "subtract":src=775;dst=0;break;
            case "multiply":src=774;dst=771;break;
            case "dodge":src=1;break;
            case "burn":src=0;dst=769;break;
            case "screen":src=1;dst=769;break;
            case "overlay":src=774;dst=768;break;
            case "replace":src=-1;break;
        }
        return true;
    }
    public void layer(Sink out,SkyArt.Layer l,float clock){
        int f=(int)(255*l.strength(clock));
        int color=((src==770||src==-1||dst==771?f:255)<<24)|(src==770||src==-1?0xffffff:f*65793);
        double phase=clock/24000.0-.5;
        phase-=Math.floor(phase);
        double angle=(2*phase+.5-.5*Math.cos(phase*Math.PI))*Math.PI*2/3*l.speed;
        double x=-l.axisZ,y=l.axisY,z=l.axisX,n=Math.sqrt(x*x+y*y+z*z);
        if(!l.turns||n==0){angle=0;n=1;}
        x/=n;y/=n;z/=n;
        double c=Math.cos(angle),s=Math.sin(angle),du=.5/l.sides.width,dv=.5/l.sides.height;
        for(int i=0;i<6;i++)for(int j=0;j<4;j++){
            int[] p=CUBE[i];double a=p[3*j],b=p[3*j+1],d=p[3*j+2],k=(x*a+y*b+z*d)*(1-c);
            out.vertex(c*a+s*(y*d-z*b)+x*k,c*b+s*(z*a-x*d)+y*k,c*d+s*(x*b-y*a)+z*k,
                i%3/3.0+(j<2?du:1.0/3-du),i/3*.5+(j==0||j==3?dv:.5-dv),color);
        }
    }
    public void body(Sink out,float clock,boolean moon,double aspect){
        double t=(clock-(moon?21000:9000))*Math.PI/12000;
        double x=-.19*aspect+t*.65,y=.335-.5*t*t,r=moon?.125:.18;
        out.vertex(x-r,y+r,1,0,0,-1);out.vertex(x-r,y-r,1,0,1,-1);
        out.vertex(x+r,y-r,1,1,1,-1);out.vertex(x+r,y+r,1,1,0,-1);
    }
}
