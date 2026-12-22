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
		testStationGridIsolation();
		testRvoCrossingWaves();
		testBankAndPullSteering();
		testDirectionalArmorCycling();
		testDynamicWeaponReprofiling();
		testFighterCarrierReturnException();
		testMirroredMultiSeedDeterminism();
		testHardwareProfileAdaptive();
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

	private static double[] runSyntheticBattle(Tuning t, boolean parallel, long seed) {
		boolean prevP = t.parallelAi;
		boolean prevF = ParallelAIExecutor.forceForTest;
		boolean prevTwo = ParallelAIExecutor.forceTwoPhase;
		try {
			t.parallelAi = parallel;
			ParallelAIExecutor.forceForTest = parallel;
			ParallelAIExecutor.forceTwoPhase = true;
			Sim sim = new Sim(t);
			sim.combat.seed(seed);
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

	private static void testStationGridIsolation() {
		Tuning t = new Tuning();
		t.parallelAi = false;
		t.collisions = false;
		Sim sim = new Sim(t);
		Ship3D station = new Ship3D("st0");
		station.owner = 0; station.sizeClass = "station"; station.anchored = true;
		station.baseRadius = 2000f; station.hull = station.hullMax = 1e6f;
		sim.addShip(station);
		for (int i = 0; i < 140; i++) {
			Ship3D s = new Ship3D("m_" + i);
			s.owner = 0; s.sizeClass = "destroyer"; s.baseRadius = 50f; s.hull = s.hullMax = 1000f;
			s.pos.set((i % 12) * 300f, 0f, (i / 12) * 300f);
			sim.addShip(s);
		}
		sim.rebuildShipGrid();
		check("spatial: station isolated from grid",
				sim.fixedShips.size() == 1 && sim.shipGrid.count() == 140 && sim.maxShipRadius > 40f && sim.maxShipRadius <= 60f,
				String.format("fixed=%d gridCount=%d maxR=%.1f", sim.fixedShips.size(), sim.shipGrid.count(), sim.maxShipRadius));
	}

	private static void testRvoCrossingWaves() {
		Tuning t = new Tuning();
		t.collisions = true;
		t.parallelAi = false;
		Sim sim = new Sim(t);
		HullVolume hull = boxHull(50f, 22f, 55f, 5f);
		FlightParams fp = new FlightParams(200f, 260f, 180f, 110f, 150f).derive(t);
		java.util.List<Ship3D> ships = new java.util.ArrayList<>();
		java.util.List<Vec3> goals = new java.util.ArrayList<>();
		int idx = 0;
		for (int wave = 0; wave < 2; wave++) {
			float zStart = wave == 0 ? 750f : -750f;
			float zGoal = -zStart;
			for (int row = -1; row <= 1; row++) {
				for (int col = -1; col <= 1; col++) {
					Ship3D s = new Ship3D("w_" + idx);
					s.owner = 0; s.sizeClass = (idx % 2 == 0) ? "destroyer" : "frigate";
					s.baseRadius = (idx % 2 == 0) ? 55f : 48f;
					s.mass = 300f; s.hull = s.hullMax = 2000f;
					s.armor = new ArmorShell(300f);
					s.volume = hull; s.params = fp;
					s.pos.set(col * 115f, row * 100f, zStart);
					Vec3 dir = new Vec3(0f, 0f, wave == 0 ? -1f : 1f);
					s.rot.setLookRotation(dir, new Vec3(0f, 1f, 0f));
					s.vel.set(dir).scale(160f);
					Order3D ord = new Order3D(Order3D.Kind.HOLD);
					ord.point.set(col * 115f, row * 100f, zGoal);
					ord.radius = 10f;
					s.order = ord;
					s.ai = new ShipAI3D(7 + wave);
					sim.addShip(s);
					ships.add(s);
					goals.add(new Vec3(col * 115f, row * 100f, zGoal));
					idx++;
				}
			}
		}
		PilotInput in = new PilotInput();
		in.screenW = 1280; in.screenH = 720;
		float minRatio = Float.MAX_VALUE;
		for (int f = 0; f < 1200; f++) {
			sim.update(in, 1f / 60f, 1f / 60f);
			for (int i = 0; i < ships.size(); i++) {
				for (int j = i + 1; j < ships.size(); j++) {
					Ship3D a = ships.get(i), b = ships.get(j);
					float r = a.pos.distance(b.pos) / (a.radius + b.radius);
					if (r < minRatio) minRatio = r;
				}
			}
		}
		float dmg = 0f;
		int reached = 0;
		for (int i = 0; i < ships.size(); i++) {
			Ship3D s = ships.get(i);
			dmg += (s.hullMax - s.hull) + s.armor.rating * (1f - s.armor.averageFraction());
			if (s.pos.distance(goals.get(i)) < 350f) reached++;
		}
		check("AI: RVO crossing waves zero damage",
				dmg == 0f && minRatio > 0.75f && reached == ships.size(),
				String.format("dmg=%.1f minRatio=%.2f reached=%d/%d", dmg, minRatio, reached, ships.size()));
	}

	private static void testBankAndPullSteering() {
		Tuning t = new Tuning();
		t.parallelAi = false;
		Sim sim = new Sim(t);
		Ship3D s = new Ship3D("banker");
		s.owner = 0; s.sizeClass = "frigate"; s.hull = s.hullMax = 1500f; s.baseRadius = 40f;
		s.params = new FlightParams(150f, 180f, 120f, 90f, 150f).derive(t);
		s.pos.set(0f, 0f, 0f);
		Order3D ord = new Order3D(Order3D.Kind.HOLD);
		ord.point.set(800f, 600f, -400f); // starboard & above -> bank right (negative angVel.z)
		ord.radius = 50f;
		s.order = ord;
		s.ai = new ShipAI3D(1);
		sim.addShip(s);
		PilotInput in = new PilotInput();
		in.screenW = 1280; in.screenH = 720;
		for (int f = 0; f < 10; f++) sim.update(in, 1f / 60f, 1f / 60f);
		check("AI: 6-DOF bank-and-pull rolls right",
				s.angVel.z < -0.05f,
				String.format("angVel.z=%.3f rad/s", s.angVel.z));
	}

	private static void testDirectionalArmorCycling() {
		Tuning t = new Tuning();
		t.parallelAi = false;
		Sim sim = new Sim(t);
		Ship3D s = new Ship3D("peeler");
		s.owner = 0; s.sizeClass = "cruiser"; s.hull = s.hullMax = 5000f; s.baseRadius = 80f;
		s.params = new FlightParams(80f, 90f, 80f, 30f, 60f).derive(t);
		s.armor = new ArmorShell(1000f);
		// Strip dorsal (top, surface=0) armor completely while keeping sides & ventral intact
		for (int a = 0; a < ArmorShell.AZ; a++) s.armor.frac[a] = 0.0f;
		s.pos.set(0f, 0f, 0f);
		Order3D hold = new Order3D(Order3D.Kind.HOLD);
		hold.point.set(0f, 0f, -1500f);
		hold.radius = 50f;
		s.order = hold;
		s.ai = new ShipAI3D(2);
		sim.addShip(s);
		// Incoming enemy projectile directly above heading straight down into stripped dorsal armor
		Ship3D foe = new Ship3D("foe");
		foe.owner = 1; foe.sizeClass = "frigate"; foe.hull = foe.hullMax = 1000f; foe.baseRadius = 40f;
		foe.pos.set(0f, 600f, 0f);
		sim.addShip(foe);
		WeaponSpec3D ws = new WeaponSpec3D();
		ws.id = "k"; ws.kind = WeaponSpec3D.Kind.PROJECTILE; ws.damage = 200f; ws.shieldMult = 1f;
		Projectile p = new Projectile();
		p.source = foe; p.spec = ws;
		p.pos.set(0f, 250f, 0f); p.prev.set(0f, 260f, 0f); p.origin.set(0f, 600f, 0f);
		p.vel.set(0f, -500f, 0f); p.dir.set(0f, -1f, 0f); p.maxRange = 1200f;
		sim.combat.projectiles.add(p);
		PilotInput in = new PilotInput();
		in.screenW = 1280; in.screenH = 720;
		for (int f = 0; f < 6; f++) sim.update(in, 1f / 60f, 1f / 60f);
		check("AI: directional armor cycling rolls",
				Math.abs(s.angVel.z) > 0.02f,
				String.format("angVel.z=%.3f rad/s", s.angVel.z));
	}

	private static HullVolume boxHull(float hx, float hy, float hz, float cell) {
		int nx = Math.max(3, (int) Math.ceil(2f * hx / cell) + 3);
		int nz = Math.max(3, (int) Math.ceil(2f * hz / cell) + 3);
		float ox = -(nx - 1) * 0.5f * cell, oz = -(nz - 1) * 0.5f * cell;
		float[] sdf = new float[nx * nz], top = new float[nx * nz], bot = new float[nx * nz];
		for (int iz = 0; iz < nz; iz++) {
			float z = oz + iz * cell;
			for (int ix = 0; ix < nx; ix++) {
				float x = ox + ix * cell;
				int i = iz * nx + ix;
				sdf[i] = Math.min(hx - Math.abs(x), hz - Math.abs(z));
				top[i] = hy;
				bot[i] = -hy;
			}
		}
		return new HullVolume(ox, oz, cell, nx, nz, sdf, top, bot);
	}

	private static void testDynamicWeaponReprofiling() {
		Tuning t = new Tuning();
		Sim sim = new Sim(t);
		WeaponSpec3D heavy = new WeaponSpec3D();
		heavy.id = "heavy"; heavy.kind = WeaponSpec3D.Kind.PROJECTILE; heavy.type = "KINETIC";
		heavy.damage = 200f; heavy.range = 900f; heavy.projectileSpeed = 900f; heavy.cooldown = 1f; heavy.supported = true;
		WeaponSpec3D med = new WeaponSpec3D();
		med.id = "med"; med.kind = WeaponSpec3D.Kind.PROJECTILE; med.type = "KINETIC";
		med.damage = 100f; med.range = 800f; med.projectileSpeed = 900f; med.cooldown = 1f; med.supported = true;

		Ship3D c = new Ship3D("asym");
		c.owner = 0; c.sizeClass = "cruiser"; c.baseRadius = 80f; c.hull = c.hullMax = 5000f;
		c.params = new FlightParams(70f, 80f, 70f, 25f, 50f).derive(t);
		WeaponMount port = new WeaponMount("P1", heavy, new Vec3(-30f, 0f, 0f), new Vec3(-1f, 0f, 0f), 60f, false);
		WeaponMount stbd = new WeaponMount("S1", med, new Vec3(30f, 0f, 0f), new Vec3(1f, 0f, 0f), 60f, false);
		c.weapons.add(port);
		c.weapons.add(stbd);
		c.ai = new ShipAI3D(11);
		sim.addShip(c);

		c.ai.decide(sim, c, 1f / 60f);
		ShipAI3D.Axis a0 = c.ai.axis;
		port.disabledFor = 10f;
		c.ai.decide(sim, c, 1f / 60f);
		ShipAI3D.Axis a1 = c.ai.axis;
		port.disabledFor = 0f;
		c.ai.decide(sim, c, 1f / 60f);
		ShipAI3D.Axis a2 = c.ai.axis;

		check("AI: dynamic mount re-profiling",
				a0 == ShipAI3D.Axis.PORT && a1 == ShipAI3D.Axis.STARBOARD && a2 == ShipAI3D.Axis.PORT,
				"axes=" + a0 + "->" + a1 + "->" + a2);
	}

	private static void testFighterCarrierReturnException() {
		Tuning t = new Tuning();
		t.parallelAi = false;
		Sim sim = new Sim(t);
		Ship3D carrier = new Ship3D("cv");
		carrier.owner = 0; carrier.sizeClass = "cruiser"; carrier.baseRadius = 90f; carrier.hull = carrier.hullMax = 8000f;
		carrier.params = new FlightParams(50f, 60f, 50f, 15f, 30f).derive(t);
		carrier.pos.set(0f, 0f, 0f);
		sim.addShip(carrier);

		Ship3D ftr = new Ship3D("bomber");
		ftr.owner = 0; ftr.fighter = true; ftr.wingRole = "BOMBER"; ftr.carrier = carrier;
		ftr.sizeClass = "fighter"; ftr.baseRadius = 15f; ftr.hullMax = 500f; ftr.hull = 100f; // <40% -> returns
		ftr.params = new FlightParams(250f, 350f, 250f, 180f, 360f).derive(t);
		ftr.pos.set(0f, 0f, -400f);
		ftr.ai = new ShipAI3D(3);
		sim.addShip(ftr);

		PilotInput in = new PilotInput();
		in.screenW = 1280; in.screenH = 720;
		for (int f = 0; f < 900 && !ftr.landed; f++) sim.update(in, 1f / 60f, 1f / 60f);
		check("AI: returning fighter lands on carrier", ftr.landed,
				String.format("landed=%s dist=%.1f", ftr.landed, ftr.pos.distance(carrier.pos)));
	}

	private static void testMirroredMultiSeedDeterminism() {
		Tuning t = new Tuning();
		long[] seeds = {12345L, 999L, 20261222L};
		boolean allEq = true;
		StringBuilder sb = new StringBuilder();
		for (long seed : seeds) {
			double[] a = runSyntheticBattle(t, false, seed);
			double[] b = runSyntheticBattle(t, true, seed);
			for (int i = 0; i < a.length; i++) {
				if (Double.compare(a[i], b[i]) != 0) allEq = false;
			}
			if (sb.length() > 0) sb.append(" ");
			sb.append(seed).append(":").append(String.format("%.2f=%.2f", a[0], b[0]));
		}
		check("core: 3-seed parallel determinism", allEq, sb.toString());
	}

	private static double[] runSyntheticBattle(Tuning t, boolean parallel) {
		return runSyntheticBattle(t, parallel, 12345L);
	}

	private static void testHardwareProfileAdaptive() {
		String prevR = HardwareProfile.gpuRenderer();
		boolean prevC = HardwareProfile.glComputeSupported();
		try {
			HardwareProfile.setGpuInfo("Intel(R) UHD Graphics", "Intel", false);
			boolean lowOk = HardwareProfile.adaptiveMsaa(4) == 0 && HardwareProfile.adaptiveSkyWidth() == 512;
			HardwareProfile.setGpuInfo("Apple M2 Pro", "Apple", false);
			boolean medOk = HardwareProfile.adaptiveMsaa(4) == 2 && HardwareProfile.adaptiveSkyWidth() == 1024;
			HardwareProfile.setGpuInfo("NVIDIA GeForce RTX 3050", "NVIDIA", true);
			boolean highOk = HardwareProfile.adaptiveMsaa(4) == 4 && HardwareProfile.adaptiveSkyWidth() == 1024;
			check("hardware: adaptive MSAA & skybox", lowOk && medOk && highOk && HardwareProfile.recommendedWorkerThreads() >= 1,
					"LOW=0/512 MED=2/1024 HIGH=4/1024");
		} finally {
			HardwareProfile.setGpuInfo(prevR, "unknown", prevC);
		}
	}
}
