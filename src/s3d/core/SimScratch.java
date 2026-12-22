package s3d.core;

import s3d.math.Vec3;

/**
 * Thread-local scratch vectors for read-only Sim queries (autofireAim, threat) so multiple
 * AI worker threads can query the world concurrently with zero heap allocation or data races.
 */
final class SimScratch {
	final Vec3 aimMount = new Vec3();
	final Vec3 aimLead = new Vec3();
	final Vec3 aimTmp = new Vec3();
	final Vec3 shieldTmp = new Vec3();
	final Vec3 threatRel = new Vec3();
	final Vec3 threatRv = new Vec3();

	static final ThreadLocal<SimScratch> LOCAL = ThreadLocal.withInitial(SimScratch::new);
}
