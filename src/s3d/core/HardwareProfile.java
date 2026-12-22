package s3d.core;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.Locale;

/**
 * Runtime CPU, OS, architecture, Rosetta, SIMD and GPU tier detection.
 * Pure Java 17 (no LWJGL dependency) so headless tests and tools can query it directly;
 * GLCaps populates the GPU fields once an OpenGL context is active.
 */
public final class HardwareProfile {
	public enum GpuTier { UNKNOWN, LOW, MEDIUM, HIGH }

	public static final String OS_NAME = System.getProperty("os.name", "unknown");
	public static final String OS_ARCH = System.getProperty("os.arch", "unknown");
	public static final boolean IS_MAC = OS_NAME.toLowerCase(Locale.ROOT).contains("mac");
	public static final boolean IS_WINDOWS = OS_NAME.toLowerCase(Locale.ROOT).contains("win");
	public static final boolean IS_LINUX = OS_NAME.toLowerCase(Locale.ROOT).contains("nux");
	public static final boolean IS_ARM64 = OS_ARCH.toLowerCase(Locale.ROOT).contains("aarch64")
			|| OS_ARCH.toLowerCase(Locale.ROOT).contains("arm64");
	public static final int CPU_CORES = Math.max(1, Runtime.getRuntime().availableProcessors());
	public static final long MAX_HEAP_MB = Runtime.getRuntime().maxMemory() / (1024L * 1024L);
	public static final boolean IS_ROSETTA = detectRosetta();
	public static final boolean VECTOR_API_AVAILABLE = detectVectorApi();

	private static volatile GpuTier gpuTier = GpuTier.UNKNOWN;
	private static volatile String gpuRenderer = "unknown";
	private static volatile String gpuVendor = "unknown";
	private static volatile boolean glComputeSupported;

	private HardwareProfile() {}

	private static boolean detectRosetta() {
		if (!IS_MAC || IS_ARM64) return false;
		try {
			Process p = new ProcessBuilder("sysctl", "-n", "sysctl.proc_translated").start();
			try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
				String line = r.readLine();
				p.waitFor();
				return "1".equals(line != null ? line.trim() : "");
			}
		} catch (Throwable ignored) {
			return false;
		}
	}

	private static boolean detectVectorApi() {
		try {
			Class.forName("jdk.incubator.vector.FloatVector", false, HardwareProfile.class.getClassLoader());
			return true;
		} catch (Throwable ignored) {
			return false;
		}
	}

	/** Called by GLCaps after OpenGL capability detection. */
	public static void setGpuInfo(String renderer, String vendor, boolean computeSupported) {
		gpuRenderer = renderer != null ? renderer : "unknown";
		gpuVendor = vendor != null ? vendor : "unknown";
		glComputeSupported = computeSupported;
		gpuTier = classifyGpu(gpuRenderer, gpuVendor);
	}

	public static GpuTier classifyGpu(String renderer, String vendor) {
		String r = (renderer != null ? renderer : "").toLowerCase(Locale.ROOT);
		String v = (vendor != null ? vendor : "").toLowerCase(Locale.ROOT);
		if (r.contains("llvmpipe") || r.contains("swiftshader") || r.contains("microsoft basic")
				|| r.contains("uhd graphics") || r.contains("hd graphics") || r.contains("gma ")
				|| r.contains("vega 3") || r.contains("vega 6")) {
			return GpuTier.LOW;
		}
		if (r.contains("iris") || r.contains("apple m") || r.contains("radeon graphics")
				|| r.contains("radeon(tm) graphics") || v.contains("intel")) {
			return GpuTier.MEDIUM;
		}
		if (r.contains("rtx") || r.contains("gtx") || r.contains("rx ") || r.contains("radeon pro")
				|| r.contains("quadro") || v.contains("nvidia")) {
			return GpuTier.HIGH;
		}
		return CPU_CORES <= 2 ? GpuTier.LOW : GpuTier.MEDIUM;
	}

	public static GpuTier gpuTier() {
		return gpuTier;
	}

	public static String gpuRenderer() {
		return gpuRenderer;
	}

	public static boolean glComputeSupported() {
		return glComputeSupported;
	}

	/** Hardware-adaptive MSAA sample count: disables costly MSAA resolve on weak iGPUs/software renderers. */
	public static int adaptiveMsaa(int requested) {
		if (requested <= 0) return 0;
		return switch (gpuTier) {
			case LOW -> 0;
			case MEDIUM -> Math.min(requested, 2);
			case HIGH, UNKNOWN -> requested;
		};
	}

	/** Skybox texture width: 512 on low-tier iGPUs, 1024 on medium/high. */
	public static int adaptiveSkyWidth() {
		return gpuTier == GpuTier.LOW ? 512 : 1024;
	}

	/** Worker thread count for coarse parallel simulation phases (1 = serial). */
	public static int recommendedWorkerThreads() {
		if (CPU_CORES <= 2) return 1;
		return Math.min(8, CPU_CORES - 1);
	}

	public static String summary() {
		return String.format(Locale.ROOT,
				"os=%s arch=%s%s cores=%d heap=%dMB simd=%s gpu=%s tier=%s glCompute=%s workers=%d",
				OS_NAME, OS_ARCH, IS_ROSETTA ? "(Rosetta)" : "", CPU_CORES, MAX_HEAP_MB,
				VECTOR_API_AVAILABLE, gpuRenderer, gpuTier, glComputeSupported, recommendedWorkerThreads());
	}
}
