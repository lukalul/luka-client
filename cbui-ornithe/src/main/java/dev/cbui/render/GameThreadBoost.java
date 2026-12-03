package dev.cbui.render;

import dev.cbui.Cbui;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.nio.charset.Charset;
import java.util.Locale;
import java.util.Optional;

/**
 * Registers the game's render thread with the Windows multimedia scheduler (MMCSS) as a "Games" task, the way games and
 * audio programs ask Windows to run a time-critical thread on time. Per thread, no administrator rights, no Windows
 * setting changed; switching it off (or the game ending) gives the thread back. Goes through java.lang.foreign by
 * reflection because this mod is compiled for Java 8. Must be called on the render thread.
 */
public final class GameThreadBoost {
  private static boolean initialised;
  private static MethodHandle setCharacteristics, revert;
  private static Object taskName, taskIndex, nullPointer;
  private static Object handle;
  private static Thread boosted;

  private GameThreadBoost() {}

  /** On: registers the calling thread (once); off: reverts it. Safe to call every tick; does nothing off Windows. */
  public static synchronized void apply(boolean on) {
    try {
      if (!initialised) {
        initialised = true;
        if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) init();
      }
      if (setCharacteristics == null) return;
      if (on && handle == null) {
        Object result = setCharacteristics.invokeWithArguments(taskName, taskIndex);
        long address = (Long) result.getClass().getMethod("address").invoke(result);
        if (address != 0) {
          handle = result;
          boosted = Thread.currentThread();
        } else {
          setCharacteristics = null; // Windows refused (MMCSS service off): do not ask again
          System.out.println("[CBUI] game thread boost: Windows refused the Games task");
        }
      } else if (!on && handle != null && boosted == Thread.currentThread()) {
        revert.invokeWithArguments(handle);
        handle = null;
        boosted = null;
      }
    } catch (Throwable error) {
      setCharacteristics = null;
      Cbui.reportOnce("game thread boost", error);
    }
  }

  public static boolean active() {
    return handle != null;
  }

  private static void init() throws Throwable {
    Class<?> linkerType, arenaType, lookupType, descriptorType, layoutType, valueLayoutType, segmentType, optionType;
    try {
      linkerType = Class.forName("java.lang.foreign.Linker");
    } catch (ClassNotFoundException olderJava) {
      return;
    }
    arenaType = Class.forName("java.lang.foreign.Arena");
    lookupType = Class.forName("java.lang.foreign.SymbolLookup");
    descriptorType = Class.forName("java.lang.foreign.FunctionDescriptor");
    layoutType = Class.forName("java.lang.foreign.MemoryLayout");
    valueLayoutType = Class.forName("java.lang.foreign.ValueLayout");
    segmentType = Class.forName("java.lang.foreign.MemorySegment");
    optionType = Class.forName("java.lang.foreign.Linker$Option");

    Object linker = linkerType.getMethod("nativeLinker").invoke(null);
    Object arena = arenaType.getMethod("global").invoke(null);
    Object avrt = lookupType.getMethod("libraryLookup", String.class, arenaType).invoke(null, "avrt", arena);
    Method find = lookupType.getMethod("find", String.class);
    Object address = valueLayoutType.getField("ADDRESS").get(null);
    Object javaInt = valueLayoutType.getField("JAVA_INT").get(null);
    Method describe = descriptorType.getMethod("of", layoutType, Array.newInstance(layoutType, 0).getClass());
    Object noOptions = Array.newInstance(optionType, 0);
    Method downcall = linkerType.getMethod("downcallHandle", segmentType, descriptorType, noOptions.getClass());

    Object twoPointers = Array.newInstance(layoutType, 2);
    Array.set(twoPointers, 0, address);
    Array.set(twoPointers, 1, address);
    Object onePointer = Array.newInstance(layoutType, 1);
    Array.set(onePointer, 0, address);

    setCharacteristics = (MethodHandle) downcall.invoke(linker, ((Optional<?>) find.invoke(avrt, "AvSetMmThreadCharacteristicsW")).get(),
        describe.invoke(null, address, twoPointers), noOptions);
    revert = (MethodHandle) downcall.invoke(linker, ((Optional<?>) find.invoke(avrt, "AvRevertMmThreadCharacteristics")).get(),
        describe.invoke(null, javaInt, onePointer), noOptions);

    // "Games" as a zero-terminated UTF-16 string and a zeroed DWORD for the task index, in memory that lives as long as the game
    Method allocate = arenaType.getMethod("allocate", long.class);
    taskName = allocate.invoke(arena, 32L);
    segmentType.getMethod("setString", long.class, String.class, Charset.class).invoke(taskName, 0L, "Games", Charset.forName("UTF-16LE"));
    taskIndex = allocate.invoke(arena, 8L);
    nullPointer = segmentType.getField("NULL").get(null);
  }
}
