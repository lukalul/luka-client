package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.integrated.IntegratedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Leaving a singleplayer world could freeze the game for good: the client hands the server a last job and waits for it,
 * but a server that saw the player go first has left its loop already (it is saving) and runs no more jobs. The job only
 * logs the players out, which the stopping server does itself, so the wait ends with the server's loop.
 */
@Mixin(IntegratedServer.class)
public abstract class LeaveFreezeMixin {
  @WrapOperation(method = "initiateShutdown", at = @At(value = "INVOKE",
      target = "Lcom/google/common/util/concurrent/Futures;getUnchecked(Ljava/util/concurrent/Future;)Ljava/lang/Object;", remap = false), require = 0)
  private Object cbui$endWithServer(Future<?> job, Operation<Object> wait) {
    MinecraftServer server = (MinecraftServer) (Object) this;
    boolean interrupted = false;
    try {
      while (!job.isDone()) {
        try {
          job.get(20, TimeUnit.MILLISECONDS);
        } catch (TimeoutException stillWaiting) {
          if (!server.isServerRunning()) return null;
        } catch (InterruptedException wakeUp) {
          interrupted = true;
        } catch (java.util.concurrent.ExecutionException failed) {
          break; // the original reports it
        }
      }
    } finally {
      if (interrupted) Thread.currentThread().interrupt();
    }
    return wait.call(job);
  }
}
