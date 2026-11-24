package s3d.tools;

import s3d.core.*;
import s3d.math.*;

/**
 * Portable Java 17 core test suite with zero proprietary Starsector/LWJGL dependencies.
 * Runs in CI across Linux, Windows, and macOS ARM64 (Apple Silicon).
 */
public final class CoreSuite {
	private static int failures;

	private static void check(String name, boolean ok, String detail) {
		System.out.printf("%-38s %s  %s%n", name, ok ? "PASS" : "FAIL", detail);
		if (!ok) failures++;
	}

	public static void main(String[] args) {
		testHardwareProfile();
		testSpatialHashGrid();
		testFrustum();
		testArmorAndShield();
		testParallelAiDeterminism();
		testOverkillAvoidance();
		System.out.println(failures == 0 ? "CORE SUITE PASS" : failures + " FAILURE(S)");
		if (failures > 0) System.exit(1);
	}

	private static void testHardwareProfile() {
		check("hardware: profile summary", HardwareProfile.CPU_CORES >= 1 && !HardwareProfile.OS_NAME.isEmpty(),
				HardwareProfile.summary());
		check("hardware: gpu tier classification",
				HardwareProfile.classifyGpu("Intel(R) UHD Graphics", "Intel") == HardwareProfile.GpuTier.LOW
						&& HardwareProfile.classifyGpu("Apple M2 Pro", "Apple") == HardwareProfile.GpuTier.MEDIUM
						&& HardwareProfile.classifyGpu("NVIDIA GeForce RTX 3050", "NVIDIA") == HardwareProfile.GpuTier.HIGH,
				"LOW=UHD, MEDIUM=AppleM2, HIGH=RTX3050");
	}

	private static void testSpatialHashGrid() {
		int n = 400;
		SpatialHashGrid3D grid = new SpatialHashGrid3D(500f, n);
		float[] x = new float[n], y = new float[n], z = new float[n];
		java.util.Random rnd = new java.util.Random(7);
		for (int i = 0; i < n; i++) {
			x[i] = (rnd.nextFloat() - 0.5f) * 6000f;
			y[i] = (rnd.nextFloat() - 0.5f) * 2000f;
			z[i] = (rnd.nextFloat() - 0.5f) * 6000f;
			grid.insert(i, x[i], y[i], z[i]);
		}
		int[] buf = new int[n];
		float qx = 120f, qy = -50f, qz = 300f, qr = 900f;
		int found = grid.querySphere(qx, qy, qz, qr, buf);
		int expected = 0, matched = 0;
		boolean[] seen = new boolean[n];
		for (int i = 0; i < found; i++) seen[buf[i]] = true;
		for (int i = 0; i < n; i++) {
			float dx = x[i] - qx, dy = y[i] - qy, dz = z[i] - qz;
			if (dx * dx + dy * dy + dz * dz <= qr * qr) {
				expected++;
				if (seen[i]) matched++;
			}
		}
		check("spatial: zero false negatives", expected > 0 && matched == expected,
				"expected=" + expected + " matched=" + matched + " candidates=" + found);
	}

	private static void testFrustum() {
		Mat4 proj = new Mat4().perspective((float) Math.toRadians(70), 16f / 9f, 10f, 5000f);
		Mat4 view = new Mat4().view(new Quat(), new Vec3(0f, 0f, 0f));
		Mat4 vp = new Mat4().mul(proj, view);
		Frustum f = new Frustum();
		f.update(vp);
		check("frustum: sphere culling",
				f.testSphere(0f, 0f, -500f, 20f)
						&& !f.testSphere(0f, 0f, 200f, 20f)
						&& !f.testSphere(5000f, 0f, -500f, 20f),
				"ahead=true behind=false farSide=false");
	}

	private static void testArmorAndShield() {
		Tuning t = new Tuning();
		ShieldFlux sf = new ShieldFlux();
		sf.type = ShieldFlux.Type.FRONT;
		sf.halfAngleMax = ShieldFlux.coverageHalfAngle(180f);
		sf.radius = 100f;
		sf.maxFlux = 1000f;
		sf.dissipation = 100f;
		sf.fluxPerDamage = 0.8f;
		sf.upkeep = 10f;
		sf.unfoldTime = 1f;
		sf.toggleShield();
		sf.step(2f, null, t);
		boolean blocked = sf.shieldUp();
		sf.absorb(200f, false, new Vec3(0f, 0f, -1f), t);
		boolean hasHard = sf.hardFlux > 100f && sf.flux == sf.hardFlux;
		check("shield: front unfold + hard flux", blocked && hasHard,
				String.format("up=%s hard=%.1f", blocked, sf.hardFlux));
	}

	private static void testParallelAiDeterminism() {
		Tuning t = new Tuning();
		double[] a = runSyntheticBattle(t, false);
		double[] b = runSyntheticBattle(t, true);
		boolean eq = true;
		for (int i = 0; i < a.length; i++) {
			if (Double.compare(a[i], b[i]) != 0) eq = false;
		}
		check("core: parallel AI deterministic", eq,
				String.format("posSum=(%.2f vs %.2f) hullSum=(%.2f vs %.2f)", a[0], b[0], a[1], b[1]));
	}

	private static double[] runSyntheticBattle(Tuning t, boolean parallel) {
		boolean prevP = t.parallelAi;
		boolean prevF = ParallelAIExecutor.forceForTest;
		boolean prevTwo = ParallelAIExecutor.forceTwoPhase;
		try {
			t.parallelAi = parallel;
			ParallelAIExecutor.forceForTest = parallel;
			ParallelAIExecutor.forceTwoPhase = true;
			Sim sim = new Sim(t);
			sim.combat.seed(12345L);
			WeaponSpec3D gun = new WeaponSpec3D();
			gun.id = "test_gun";
			gun.name = "Test Gun";
			gun.kind = WeaponSpec3D.Kind.PROJECTILE;
			gun.type = "KINETIC";
			gun.size = "MEDIUM";
			gun.damage = 50f;
			gun.range = 800f;
			gun.projectileSpeed = 900f;
			gun.cooldown = 0.35f;
			gun.fluxPerShot = 25f;
			gun.supported = true;

			for (int side = 0; side < 2; side++) {
				for (int i = 0; i < 12; i++) {
					Ship3D s = new Ship3D("ship_" + side + "_" + i);
					s.name = "Ship " + i;
					s.owner = side;
					s.sizeClass = (i % 3 == 0) ? "destroyer" : "frigate";
					s.hull = s.hullMax = 2000f;
					s.radius = 60f;
					s.mass = 300f;
					s.params = new FlightParams(140f, 180f, 120f, 90f, 120f).derive(t);
					ShieldFlux sf = new ShieldFlux();
					sf.type = ShieldFlux.Type.FRONT;
					sf.halfAngleMax = ShieldFlux.coverageHalfAngle(180f);
					sf.radius = 70f;
					sf.maxFlux = 3000f;
					sf.dissipation = 200f;
					sf.fluxPerDamage = 0.8f;
					sf.upkeep = 30f;
					sf.unfoldTime = 0.8f;
					s.flux = sf;
					s.weapons.add(new WeaponMount("WS0", gun, new Vec3(0f, 4f, -30f), new Vec3(0f, 0f, -1f), 90f, false));
					s.pos.set(-1500f + i * 260f, (i % 3 - 1) * 120f, side == 0 ? 1200f : -1200f);
					if (side == 1) s.rot.setAxisAngle(0f, 1f, 0f, (float) Math.PI);
					s.ai = new ShipAI3D(i + side * 100);
					s.ai.homeDir.set(0f, 0f, side == 0 ? 1f : -1f);
					sim.addShip(s);
				}
			}
			PilotInput in = new PilotInput();
			in.screenW = 1280;
			in.screenH = 720;
			for (int f = 0; f < 600; f++) {
				sim.update(in, 1f / 60f, 1f / 60f);
			}
			double posSum = 0, hullSum = 0, fluxSum = 0;
			for (Ship3D s : sim.ships) {
				posSum += s.pos.x + s.pos.y + s.pos.z;
				hullSum += s.hull;
				if (s.flux != null) fluxSum += s.flux.flux;
			}
			return new double[] {posSum, hullSum, fluxSum, sim.combat.projectiles.size()};
		} finally {
			t.parallelAi = prevP;
			ParallelAIExecutor.forceForTest = prevF;
			ParallelAIExecutor.forceTwoPhase = prevTwo;
		}
	}

	private static void testOverkillAvoidance() {
		Tuning t = new Tuning();
		Sim sim = new Sim(t);
		WeaponSpec3D gun = new WeaponSpec3D();
		gun.id = "test_gun";
		gun.kind = WeaponSpec3D.Kind.PROJECTILE;
		gun.type = "KINETIC";
		gun.damage = 50f;
		gun.range = 1000f;
		gun.projectileSpeed = 900f;
		gun.cooldown = 0.4f;
		gun.supported = true;

		// Two enemy frigates equidistant ahead; 2 friendly ships are already focusing enemy0
		Ship3D enemy0 = new Ship3D("e0");
		enemy0.owner = 1; enemy0.sizeClass = "frigate"; enemy0.hull = enemy0.hullMax = 1500f; enemy0.radius = 50f;
		enemy0.pos.set(-100f, 0f, -600f);
		Ship3D enemy1 = new Ship3D("e1");
		enemy1.owner = 1; enemy1.sizeClass = "frigate"; enemy1.hull = enemy1.hullMax = 1500f; enemy1.radius = 50f;
		enemy1.pos.set(100f, 0f, -600f);
		sim.addShip(enemy0);
		sim.addShip(enemy1);

		for (int i = 0; i < 2; i++) {
			Ship3D ally = new Ship3D("ally" + i);
			ally.owner = 0; ally.sizeClass = "frigate"; ally.hull = ally.hullMax = 1500f; ally.radius = 50f;
			ally.params = new FlightParams(140f, 180f, 120f, 90f, 120f).derive(t);
			ally.weapons.add(new WeaponMount("WS0", gun, new Vec3(0, 4, -20), new Vec3(0, 0, -1), 90f, false));
			ally.pos.set(-150f + i * 30f, 0f, 0f);
			ally.ai = new ShipAI3D(i + 1);
			ally.ai.target = enemy0;
			sim.addShip(ally);
		}
		Ship3D shooter = new Ship3D("shooter");
		shooter.owner = 0; shooter.sizeClass = "frigate"; shooter.hull = shooter.hullMax = 1500f; shooter.radius = 50f;
		shooter.params = new FlightParams(140f, 180f, 120f, 90f, 120f).derive(t);
		shooter.weapons.add(new WeaponMount("WS0", gun, new Vec3(0, 4, -20), new Vec3(0, 0, -1), 90f, false));
		shooter.pos.set(0f, 0f, 0f);
		shooter.ai = new ShipAI3D(99);
		sim.addShip(shooter);

		ShipAI3D.precomputeGroups(sim);
		shooter.ai.decide(sim, shooter, 1f / 60f);
		check("AI: overkill avoidance splits fire", shooter.ai.target == enemy1,
				"picked=" + (shooter.ai.target != null ? shooter.ai.target.id : "null") + " (expected e1)");
	}
}
