package s3d.math;

import java.util.Arrays;

/**
 * Allocation-free 3D spatial hash grid for fast broadphase proximity queries.
 * Uses flat primitive int arrays to eliminate pointer indirection and GC overhead.
 */
public final class SpatialHashGrid3D {
	private final float cellSize;
	private final float invCellSize;
	private final int tableSize;
	private final int[] head;
	private final int[] next;
	private final int maxEntities;
	private int count;

	public SpatialHashGrid3D(float cellSize, int maxEntities, int tableSize) {
		this.cellSize = cellSize;
		this.invCellSize = 1f / cellSize;
		this.maxEntities = maxEntities;
		this.tableSize = tableSize;
		this.head = new int[tableSize];
		this.next = new int[maxEntities];
		Arrays.fill(head, -1);
	}

	public SpatialHashGrid3D(float cellSize, int maxEntities) {
		this(cellSize, maxEntities, Math.max(64, Integer.highestOneBit(maxEntities * 4)));
	}

	public void clear() {
		Arrays.fill(head, -1);
		count = 0;
	}

	public int count() {
		return count;
	}

	public int capacity() {
		return maxEntities;
	}

	private int hash(int cx, int cy, int cz) {
		int h = (cx * 73856093) ^ (cy * 19349663) ^ (cz * 83492791);
		int mask = tableSize - 1;
		return (h ^ (h >>> 16)) & mask;
	}

	public void insert(int id, float x, float y, float z) {
		if (id < 0 || id >= maxEntities) return;
		int cx = (int) Math.floor(x * invCellSize);
		int cy = (int) Math.floor(y * invCellSize);
		int cz = (int) Math.floor(z * invCellSize);
		int bucket = hash(cx, cy, cz);
		next[id] = head[bucket];
		head[bucket] = id;
		count++;
	}

	/**
	 * Queries entities whose cells overlap the bounding sphere [x, y, z, radius].
	 * Fills out with entity indices up to out.length and returns the count.
	 */
	public int querySphere(float x, float y, float z, float radius, int[] out) {
		int minX = (int) Math.floor((x - radius) * invCellSize);
		int maxX = (int) Math.floor((x + radius) * invCellSize);
		int minY = (int) Math.floor((y - radius) * invCellSize);
		int maxY = (int) Math.floor((y + radius) * invCellSize);
		int minZ = (int) Math.floor((z - radius) * invCellSize);
		int maxZ = (int) Math.floor((z + radius) * invCellSize);

		int found = 0;
		int limit = out.length;
		for (int cz = minZ; cz <= maxZ; cz++) {
			for (int cy = minY; cy <= maxY; cy++) {
				for (int cx = minX; cx <= maxX; cx++) {
					int bucket = hash(cx, cy, cz);
					int curr = head[bucket];
					while (curr != -1) {
						if (found < limit) {
							out[found++] = curr;
						} else {
							return found;
						}
						curr = next[curr];
					}
				}
			}
		}
		return found;
	}
}
