package dev.cbui.hud;

/** Clicks in the last second. {@link #LEFT} and {@link #RIGHT} are the game's own counts, read by the CPS box and keystrokes. */
public final class CpsCounter {
    /** Left clicks in the world (each attack press; see MinecraftMixin.clickMouse). */
    public static final CpsCounter LEFT = new CpsCounter(64);
    /** Right clicks in the world (each use-item press; see CpsKeyBindingMixin). */
    public static final CpsCounter RIGHT = new CpsCounter(64);

    private final long[] clicks; private int next,count;
    public CpsCounter(int capacity){clicks=new long[capacity];}
    public void click(long now){clicks[next]=now;next=(next+1)%clicks.length;if(count<clicks.length)count++;}
    public int count(long now){int active=0;for(int i=0;i<count;i++)if(now-clicks[i]<1000L)active++;return active;}
}
