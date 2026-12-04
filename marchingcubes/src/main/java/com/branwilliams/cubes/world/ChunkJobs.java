package com.branwilliams.cubes.world;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * The worker pool for generating and meshing, and the queue its results come back through.
 * <br/><br/>
 * Workers are daemon platform threads named {@code cubes-worker-N}: the work is CPU bound, which virtual threads
 * don't help with. Jobs run by priority, lowest first; {@code urgent} jobs (edits the player is looking at) run ahead
 * of all streaming work. Results are drained on the main thread with {@link #pollResult()}.
 * <br/><br/>
 * {@link #inline()} runs each job on the submitting thread instead, for tests and for running without workers.
 */
public final class ChunkJobs {

    private static final Logger log = LoggerFactory.getLogger(ChunkJobs.class);

    public static final String THREAD_PREFIX = "cubes-worker-";

    private final ThreadPoolExecutor executor;

    private final Queue<Object> results = new ConcurrentLinkedQueue<>();

    private final AtomicInteger inFlight = new AtomicInteger();

    private final AtomicLong sequence = new AtomicLong();

    private final int threads;

    private volatile boolean shutdown;

    private ChunkJobs(int threads) {
        this.threads = threads;
        if (threads <= 0) {
            this.executor = null;
            return;
        }
        AtomicInteger threadNumber = new AtomicInteger();
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable, THREAD_PREFIX + threadNumber.getAndIncrement());
            thread.setDaemon(true);
            thread.setPriority(Thread.NORM_PRIORITY - 1);
            return thread;
        };
        this.executor = new ThreadPoolExecutor(threads, threads, 0L, TimeUnit.MILLISECONDS,
                new PriorityBlockingQueue<>(), factory);
    }

    /**
     * @return A pool with the given number of worker threads.
     * */
    public static ChunkJobs withThreads(int threads) {
        if (threads < 1) {
            throw new IllegalArgumentException("A pool needs at least one thread");
        }
        return new ChunkJobs(threads);
    }

    /**
     * @return A pool sized for this machine: all processors but two (for the main thread and the driver), at least
     * one.
     * */
    public static ChunkJobs forThisMachine() {
        return withThreads(Math.max(1, Runtime.getRuntime().availableProcessors() - 2));
    }

    /**
     * @return Jobs that run immediately on the submitting thread.
     * */
    public static ChunkJobs inline() {
        return new ChunkJobs(0);
    }

    /**
     * Runs a job and queues what it returns (unless it returns null). A job that throws queues a
     * {@link JobFailure} instead.
     *
     * @param priority Lower runs first.
     * @param urgent True to run ahead of every job that isn't.
     * @param job The work; must not touch anything another thread writes to.
     * @param onFailure Turns an exception into the result to queue (e.g. to say which column failed).
     * */
    public void submit(double priority, boolean urgent, Supplier<?> job,
                       java.util.function.Function<Throwable, ?> onFailure) {
        if (shutdown) {
            return;
        }
        inFlight.incrementAndGet();
        Task task = new Task(urgent, priority, sequence.getAndIncrement(), () -> {
            try {
                Object result;
                try {
                    result = job.get();
                } catch (Throwable throwable) {
                    log.warn("A chunk job failed", throwable);
                    result = onFailure.apply(throwable);
                }
                if (result != null && !shutdown) {
                    results.add(result);
                }
            } finally {
                inFlight.decrementAndGet();
            }
        });
        if (executor == null) {
            task.run();
        } else {
            executor.execute(task);
        }
    }

    /**
     * Queues a result produced elsewhere (e.g. by the IO thread), to be drained with the jobs' results. Ignored after
     * shutdown.
     * */
    public void post(Object result) {
        if (!shutdown) {
            results.add(result);
        }
    }

    /**
     * @return The next finished result, or null.
     * */
    public Object pollResult() {
        return results.poll();
    }

    /**
     * @return The next finished result without taking it, or null.
     * */
    public Object peekResult() {
        return results.peek();
    }

    /**
     * @return Jobs submitted whose results haven't been queued yet.
     * */
    public int getInFlight() {
        return inFlight.get();
    }

    /**
     * @return Jobs waiting for a worker.
     * */
    public int getQueued() {
        return executor == null ? 0 : executor.getQueue().size();
    }

    public int getPendingResults() {
        return results.size();
    }

    public int getThreads() {
        return threads;
    }

    public boolean isShutdown() {
        return shutdown;
    }

    /**
     * Stops the workers, interrupting running jobs, waits for them to finish, and discards pending results.
     * */
    public void shutdown() {
        shutdown = true;
        if (executor != null) {
            executor.shutdownNow();
            try {
                if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                    log.warn("Chunk workers didn't stop within 5 seconds");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        results.clear();
    }

    /**
     * What a job that threw becomes, if its failure handler doesn't say otherwise.
     * */
    public record JobFailure(Throwable error) {}

    /**
     * A result that applies itself on the main thread when it is drained, for jobs other than the streamer's own
     * (e.g. grass) that share its workers.
     */
    public interface Completion {
        void complete();
    }

    private record Task(boolean urgent, double priority, long sequence, Runnable work)
            implements Runnable, Comparable<Task> {

        @Override
        public void run() {
            work.run();
        }

        @Override
        public int compareTo(Task other) {
            if (urgent != other.urgent) {
                return urgent ? -1 : 1;
            }
            int byPriority = Double.compare(priority, other.priority);
            return byPriority != 0 ? byPriority : Long.compare(sequence, other.sequence);
        }
    }
}
