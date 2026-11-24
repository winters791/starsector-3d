package s3d.core;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Persistent bounded daemon worker pool for dependency-safe parallel AI decision passes.
 * Falls back cleanly to serial execution on <= 2-core CPUs or small ship counts.
 */
public final class ParallelAIExecutor {
	private static final int WORKERS = Math.min(4, HardwareProfile.recommendedWorkerThreads());
	private static final int PARALLEL_THRESHOLD = 96;
	public static volatile boolean forceForTest;
	public static volatile boolean forceTwoPhase;

	private static volatile ExecutorService pool;
	private static volatile boolean runningParallel;

	private ParallelAIExecutor() {}

	public static boolean inParallel() {
		return runningParallel;
	}

	public static boolean shouldRunParallel(Sim sim) {
		return WORKERS > 1 && sim.tuning.parallelAi && (forceForTest || sim.ships.size() >= PARALLEL_THRESHOLD);
	}

	public static int workerCount() {
		return WORKERS;
	}

	private static ExecutorService pool() {
		ExecutorService p = pool;
		if (p != null) return p;
		synchronized (ParallelAIExecutor.class) {
			p = pool;
			if (p == null) {
				AtomicInteger seq = new AtomicInteger(1);
				ThreadFactory tf = r -> {
					Thread t = new Thread(r, "S3D-AI-" + seq.getAndIncrement());
					t.setDaemon(true);
					return t;
				};
				p = Executors.newFixedThreadPool(WORKERS, tf);
				pool = p;
			}
		}
		return p;
	}

	/**
	 * Runs AI decision phase across all active AI ships in parallel chunks, blocking until all
	 * worker tasks complete. Main thread participates in the last chunk to avoid idle wait.
	 */
	public static void decideAll(Sim sim, float simDt) {
		List<Ship3D> ships = sim.ships;
		int n = ships.size();
		if (WORKERS <= 1 || (!forceForTest && n < PARALLEL_THRESHOLD) || !sim.tuning.parallelAi) {
			for (int i = 0; i < n; i++) {
				Ship3D s = ships.get(i);
				if (canParallelDecide(sim, s)) {
					s.ai.decide(sim, s, simDt * s.timeMult);
				}
			}
			return;
		}
		int tasks = Math.min(WORKERS, (n + 3) / 4);
		int chunk = (n + tasks - 1) / tasks;
		CountDownLatch latch = new CountDownLatch(tasks - 1);
		ExecutorService exec = pool();
		runningParallel = true;
		try {
			for (int t = 0; t < tasks - 1; t++) {
				final int start = t * chunk;
				final int end = Math.min(n, start + chunk);
				exec.execute(() -> {
					try {
						for (int i = start; i < end; i++) {
							Ship3D s = ships.get(i);
							if (canParallelDecide(sim, s)) {
								s.ai.decide(sim, s, simDt * s.timeMult);
							}
						}
					} finally {
						latch.countDown();
					}
				});
			}
			int mainStart = (tasks - 1) * chunk;
			for (int i = mainStart; i < n; i++) {
				Ship3D s = ships.get(i);
				if (canParallelDecide(sim, s)) {
					s.ai.decide(sim, s, simDt * s.timeMult);
				}
			}
			try {
				latch.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		} finally {
			runningParallel = false;
		}
	}

	public static boolean canParallelDecide(Sim sim, Ship3D s) {
		if (s.destroyed || s.carriedBy != null || s.ai == null) return false;
		if (s == sim.player && !sim.autopilot()) return false;
		return s.behaviour == null && !s.drone && !s.fighter && !s.fixedPart();
	}
}
