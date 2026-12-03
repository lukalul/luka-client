package dev.luka.perf;

import dev.luka.Luka;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Locale;
import java.util.Optional;

/**
 * Windows scheduling for the game (luka 1.21.11, 2026-12-03; the 1.8.9 client's GamePriority idea plus MMCSS).
 * <ul>
 * <li>Above normal process priority (SetPriorityClass): ordinary background programs no longer take CPU time from the game.
 * <li>MMCSS (avrt.dll AvSetMmThreadCharacteristicsW("Games")): the render thread joins Windows' multimedia class scheduler
 * as a game; AvRevertMmThreadCharacteristics undoes it. Per thread, ends with the process; needs no admin rights and
 * changes no system setting.
 * </ul>
 * Calls go through java.lang.foreign by reflection (the mod is compiled for Java 21, where that API is still a preview).
 * {@link #apply()} runs on the render thread (luka's client tick) and only acts when a switch changed.
 */
public final class GamePriority {
    private GamePriority() { }

    private static final int NORMAL_PRIORITY_CLASS = 0x20;
    private static final int ABOVE_NORMAL_PRIORITY_CLASS = 0x8000;

    public static volatile boolean wantAboveNormal = true;
    public static volatile boolean wantMmcss;
    private static Boolean appliedAboveNormal, appliedMmcss;

    private static boolean initialised;
    private static MethodHandle setPriorityClass, avSet, avRevert;
    private static Object currentProcess, mmcssHandle, taskName, taskIndex;
    private static Object nullAddress;
    public static String lastState = "not applied";

    /** On the render thread: applies switch changes. */
    public static void apply() {
        boolean above = wantAboveNormal, mm = wantMmcss;
        if (appliedAboveNormal != null && appliedAboveNormal == above && appliedMmcss != null && appliedMmcss == mm) return;
        try {
            if (!initialised) {
                initialised = true;
                if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) init();
            }
            if (setPriorityClass != null && (appliedAboveNormal == null || appliedAboveNormal != above)) {
                setPriorityClass.invokeWithArguments(currentProcess, above ? ABOVE_NORMAL_PRIORITY_CLASS : NORMAL_PRIORITY_CLASS);
            }
            if (avSet != null && (appliedMmcss == null || appliedMmcss != mm)) {
                if (mm && mmcssHandle == null) {
                    Object handle = avSet.invokeWithArguments(taskName, taskIndex);
                    if (handle != null && !handle.equals(nullAddress)) mmcssHandle = handle;
                } else if (!mm && mmcssHandle != null) {
                    avRevert.invokeWithArguments(mmcssHandle);
                    mmcssHandle = null;
                }
            }
            lastState = "aboveNormal " + above + " mmcss " + (mmcssHandle != null) + " (wanted " + mm + ")";
        } catch (Throwable t) {
            setPriorityClass = null;
            avSet = null;
            lastState = "failed: " + t;
            Luka.report("process priority", t);
        }
        appliedAboveNormal = above;
        appliedMmcss = mm;
    }

    private static void init() throws Throwable {
        Class<?> linkerType;
        try {
            linkerType = Class.forName("java.lang.foreign.Linker");
        } catch (ClassNotFoundException olderJava) {
            return;
        }
        Class<?> arenaType = Class.forName("java.lang.foreign.Arena");
        Class<?> lookupType = Class.forName("java.lang.foreign.SymbolLookup");
        Class<?> descriptorType = Class.forName("java.lang.foreign.FunctionDescriptor");
        Class<?> layoutType = Class.forName("java.lang.foreign.MemoryLayout");
        Class<?> valueLayoutType = Class.forName("java.lang.foreign.ValueLayout");
        Class<?> segmentType = Class.forName("java.lang.foreign.MemorySegment");
        Class<?> optionType = Class.forName("java.lang.foreign.Linker$Option");

        Object linker = linkerType.getMethod("nativeLinker").invoke(null);
        Object arena = arenaType.getMethod("global").invoke(null);
        Method find = lookupType.getMethod("find", String.class);
        Method libraryLookup = lookupType.getMethod("libraryLookup", String.class, arenaType);
        Object address = valueLayoutType.getField("ADDRESS").get(null);
        Object javaInt = valueLayoutType.getField("JAVA_INT").get(null);
        Method describe = descriptorType.getMethod("of", layoutType, Array.newInstance(layoutType, 0).getClass());
        Object noOptions = Array.newInstance(optionType, 0);
        Method downcall = linkerType.getMethod("downcallHandle", segmentType, descriptorType, noOptions.getClass());
        nullAddress = segmentType.getField("NULL").get(null);

        Object kernel32 = libraryLookup.invoke(null, "kernel32", arena);
        MethodHandle getCurrentProcess = (MethodHandle) downcall.invoke(linker, ((Optional<?>) find.invoke(kernel32, "GetCurrentProcess")).get(),
                describe.invoke(null, address, layouts(layoutType)), noOptions);
        setPriorityClass = (MethodHandle) downcall.invoke(linker, ((Optional<?>) find.invoke(kernel32, "SetPriorityClass")).get(),
                describe.invoke(null, javaInt, layouts(layoutType, address, javaInt)), noOptions);
        currentProcess = getCurrentProcess.invokeWithArguments();

        Object avrt;
        try {
            avrt = libraryLookup.invoke(null, "avrt", arena);
        } catch (Throwable noAvrt) {
            return; // priority still works
        }
        avSet = (MethodHandle) downcall.invoke(linker, ((Optional<?>) find.invoke(avrt, "AvSetMmThreadCharacteristicsW")).get(),
                describe.invoke(null, address, layouts(layoutType, address, address)), noOptions);
        avRevert = (MethodHandle) downcall.invoke(linker, ((Optional<?>) find.invoke(avrt, "AvRevertMmThreadCharacteristics")).get(),
                describe.invoke(null, javaInt, layouts(layoutType, address)), noOptions);
        // "Games\0" in UTF-16LE and a DWORD for the task index, in global (never freed) memory
        Method allocate = arenaType.getMethod("allocate", long.class, long.class);
        Method asByteBuffer = segmentType.getMethod("asByteBuffer");
        taskName = allocate.invoke(arena, 16L, 8L);
        ByteBuffer name = ((ByteBuffer) asByteBuffer.invoke(taskName)).order(ByteOrder.LITTLE_ENDIAN);
        for (char c : "Games\0".toCharArray()) name.putChar(c);
        taskIndex = allocate.invoke(arena, 8L, 8L);
    }

    private static Object layouts(Class<?> layoutType, Object... items) {
        Object array = Array.newInstance(layoutType, items.length);
        for (int i = 0; i < items.length; i++) Array.set(array, i, items[i]);
        return array;
    }
}
