package dimblend.asyncsave;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.Util;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.slf4j.Logger;

/**
 * 自动存档后台写线程：主线程序列化出 NBT 快照后，把「压缩 + 写临时文件 + safeReplaceFile」
 * 投递到这里。每次提交分配序号，单线程按序写盘，同一路径尚未开始的快照只保留最新序号。
 *
 * 屏障语义见 {@link #drain()}：手动 /save-all、/save-all flush、关服与玩家数据读取前
 * 由 mixin 触发，保证「同步存档返回 = 数据已落盘」的原版语义不被破坏。
 */
public final class AsyncSaveQueue {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String SERVER_THREAD_NAME = "Server thread";
    private static final Object LOCK = new Object();

    private static volatile Thread writerThread;
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "dimblend-asyncsave-io");
        thread.setDaemon(true);
        writerThread = thread;
        return thread;
    });
    private static Map<Path, Long> latestPending = new HashMap<>();
    private static long nextSequence;
    private static int pending;
    private static long failures;
    private static long completed;
    private static String lastFailure;

    @FunctionalInterface
    public interface IoWrite {
        void run() throws Exception;
    }

    /**
     * 是否把当前调用点上的文件写挪到后台：只在服务器线程上、且不在同步存档窗口内才异步。
     * 世界创建界面等其它线程触发的写保持原版同步行为。
     */
    public static boolean shouldRunAsync() {
        return Thread.currentThread().getName().equals(SERVER_THREAD_NAME) && !SaveMode.isSync();
    }

    public static void submit(Path target, IoWrite write) {
        Path key = target.toAbsolutePath().normalize();
        synchronized (LOCK) {
            long sequence = ++nextSequence;
            Map<Path, Long> batch = latestPending;
            if (batch.put(key, sequence) == null) {
                pending++;
            }
            EXECUTOR.execute(() -> writeIfLatest(batch, key, sequence, write));
        }
    }

    /** Enqueue a compressed NBT snapshot using vanilla's backup and replacement policy. */
    public static void submitNbt(Path target, Path backup, String tempPrefix, CompoundTag snapshot) {
        Path destination = target.toAbsolutePath().normalize();
        submit(destination, () -> {
            Path temp = Files.createTempFile(destination.getParent(), tempPrefix, ".dat");
            NbtIo.writeCompressed(snapshot, temp);
            if (!Util.safeReplaceOrMoveFile(destination, temp, backup, false)) {
                throw new IOException("Could not replace save file with " + temp);
            }
        });
    }

    /** Retained for callers of the previous failure metric. */
    public static long failedWriteCount() {
        return failureCount();
    }

    public static long failureCount() {
        synchronized (LOCK) {
            return failures;
        }
    }

    /** Path and error for the last failed write, or null before the first failure. */
    public static String lastFailureMessage() {
        synchronized (LOCK) {
            return lastFailure;
        }
    }

    /** Number of pending snapshots after coalescing, including a write in progress. */
    public static int pendingCount() {
        synchronized (LOCK) {
            return pending;
        }
    }

    /** Number of successful background writes since the process started. */
    public static long completedCount() {
        synchronized (LOCK) {
            return completed;
        }
    }

    /** Totals as of the drain barrier, including any older failures. */
    public record DrainResult(boolean reachedBarrier, long completedCount, long failureCount,
                              String lastFailureMessage) {
    }

    /** Waits for work submitted before the barrier; preserves interrupt status. */
    public static DrainResult drain() {
        CompletableFuture<DrainResult> barrier = new CompletableFuture<>();
        synchronized (LOCK) {
            if (Thread.currentThread() == writerThread) {
                return new DrainResult(false, completed, failures, lastFailure);
            }
            // A post-barrier submission must not supersede the snapshot a caller is waiting to read.
            latestPending = new HashMap<>();
            EXECUTOR.execute(() -> {
                synchronized (LOCK) {
                    barrier.complete(new DrainResult(true, completed, failures, lastFailure));
                }
            });
        }
        return barrier.join();
    }

    private static void writeIfLatest(Map<Path, Long> batch, Path target, long sequence, IoWrite write) {
        synchronized (LOCK) {
            if (!batch.remove(target, sequence)) {
                return;
            }
        }
        try {
            write.run();
            synchronized (LOCK) {
                completed++;
            }
        } catch (Throwable error) {
            long failureCount;
            synchronized (LOCK) {
                failureCount = ++failures;
                lastFailure = target + " (write #" + sequence + "): " + error;
            }
            LOGGER.error("Async save write #{} failed for {} ({} total failures)",
                    sequence, target, failureCount, error);
        } finally {
            synchronized (LOCK) {
                pending--;
            }
        }
    }

    private AsyncSaveQueue() {
    }
}
