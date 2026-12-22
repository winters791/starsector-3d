package s3d.math;

/**
 * View-frustum culling using normalised Gribb-Hartmann extraction from the view-projection matrix.
 * Tests bounding spheres in O(1) time without allocations.
 */
public final class Frustum {
	private final float[] planes = new float[24];

	public void update(Mat4 vp) {
		float[] m = vp.m;
		// Left: row 3 + row 0
		setPlane(0, m[3] + m[0], m[7] + m[4], m[11] + m[8], m[15] + m[12]);
		// Right: row 3 - row 0
		setPlane(4, m[3] - m[0], m[7] - m[4], m[11] - m[8], m[15] - m[12]);
		// Bottom: row 3 + row 1
		setPlane(8, m[3] + m[1], m[7] + m[5], m[11] + m[9], m[15] + m[13]);
		// Top: row 3 - row 1
		setPlane(12, m[3] - m[1], m[7] - m[5], m[11] - m[9], m[15] - m[13]);
		// Near: row 3 + row 2
		setPlane(16, m[3] + m[2], m[7] + m[6], m[11] + m[10], m[15] + m[14]);
		// Far: row 3 - row 2
		setPlane(20, m[3] - m[2], m[7] - m[6], m[11] - m[10], m[15] - m[14]);
	}

	private void setPlane(int offset, float a, float b, float c, float d) {
		float lenSq = a * a + b * b + c * c;
		float invLen = lenSq > 1e-8f ? 1f / (float) Math.sqrt(lenSq) : 0f;
		planes[offset] = a * invLen;
		planes[offset + 1] = b * invLen;
		planes[offset + 2] = c * invLen;
		planes[offset + 3] = d * invLen;
	}

	/** Returns true if the sphere intersects or is inside the view frustum. */
	public boolean testSphere(float x, float y, float z, float r) {
		for (int i = 0; i < 24; i += 4) {
			if (planes[i] * x + planes[i + 1] * y + planes[i + 2] * z + planes[i + 3] < -r) {
				return false;
			}
		}
		return true;
	}

	public boolean testSphere(Vec3 pos, float r) {
		return testSphere(pos.x, pos.y, pos.z, r);
	}
}
