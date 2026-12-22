package s3d.render;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;

/**
 * Allocation-free streaming VBO batcher for dynamic 3D quads and lines using fxShader.
 * Replaces thousands of immediate-mode glBegin/glVertex/glColor JNI calls with a single
 * GL_STREAM_DRAW vertex buffer upload and draw call per batch.
 *
 * Vertex layout (13 floats = 52 bytes):
 *   pos (3): x, y, z
 *   uv  (2): u, v
 *   col (4): r, g, b, a
 *   col2(4): r2, g2, b2, a2
 */
public final class DynamicBatch {
	private static final int FLOATS_PER_VERTEX = 13;
	private static final int STRIDE_BYTES = FLOATS_PER_VERTEX * 4;
	private static final int INITIAL_QUADS = 2048;

	private int vbo;
	private int quadIbo;
	private int maxQuads;
	private FloatBuffer buffer;
	private int vertexCount;
	private int primitiveMode = GL11.GL_QUADS;
	private float curR = 1f, curG = 1f, curB = 1f, curA = 1f;
	private float curR2 = 0f, curG2 = 0f, curB2 = 0f;

	public void init() {
		if (vbo != 0) return;
		vbo = GL15.glGenBuffers();
		quadIbo = GL15.glGenBuffers();
		ensureCapacity(INITIAL_QUADS * 4);
	}

	private void ensureCapacity(int neededVertices) {
		int neededQuads = Math.max(INITIAL_QUADS, (neededVertices + 3) / 4);
		if (neededQuads <= maxQuads && buffer != null) return;
		maxQuads = Math.max(neededQuads, maxQuads * 2);
		buffer = BufferUtils.createFloatBuffer(maxQuads * 4 * FLOATS_PER_VERTEX);

		IntBuffer ib = BufferUtils.createIntBuffer(maxQuads * 6);
		for (int q = 0; q < maxQuads; q++) {
			int base = q * 4;
			ib.put(base).put(base + 1).put(base + 2);
			ib.put(base).put(base + 2).put(base + 3);
		}
		ib.flip();
		GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, quadIbo);
		GL15.glBufferData(GL15.GL_ELEMENT_ARRAY_BUFFER, ib, GL15.GL_STATIC_DRAW);
		GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, 0);
	}

	public void beginQuads() {
		init();
		primitiveMode = GL11.GL_QUADS;
		vertexCount = 0;
		buffer.clear();
	}

	public void beginLines() {
		init();
		primitiveMode = GL11.GL_LINES;
		vertexCount = 0;
		buffer.clear();
	}

	public void beginTriangles() {
		init();
		primitiveMode = GL11.GL_TRIANGLES;
		vertexCount = 0;
		buffer.clear();
	}

	public void quad2d(float x0, float y0, float x1, float y1, float x2, float y2, float x3, float y3) {
		quad(x0, y0, 0f, 0f, 0f, x1, y1, 0f, 0f, 0f, x2, y2, 0f, 0f, 0f, x3, y3, 0f, 0f, 0f);
	}

	public void line2d(float x0, float y0, float x1, float y1) {
		if (vertexCount + 2 > maxQuads * 4) flush();
		buffer.put(x0).put(y0).put(0f).put(0f).put(0f).put(curR).put(curG).put(curB).put(curA).put(curR2).put(curG2).put(curB2).put(1f);
		buffer.put(x1).put(y1).put(0f).put(0f).put(0f).put(curR).put(curG).put(curB).put(curA).put(curR2).put(curG2).put(curB2).put(1f);
		vertexCount += 2;
	}

	public void tri2d(float x0, float y0, float x1, float y1, float x2, float y2) {
		if (vertexCount + 3 > maxQuads * 4) flush();
		buffer.put(x0).put(y0).put(0f).put(0f).put(0f).put(curR).put(curG).put(curB).put(curA).put(curR2).put(curG2).put(curB2).put(1f);
		buffer.put(x1).put(y1).put(0f).put(0f).put(0f).put(curR).put(curG).put(curB).put(curA).put(curR2).put(curG2).put(curB2).put(1f);
		buffer.put(x2).put(y2).put(0f).put(0f).put(0f).put(curR).put(curG).put(curB).put(curA).put(curR2).put(curG2).put(curB2).put(1f);
		vertexCount += 3;
	}

	public void polygon2d(float[] px, float[] py) {
		for (int k = 1; k + 1 < px.length; k++) tri2d(px[0], py[0], px[k], py[k], px[k + 1], py[k + 1]);
	}

	public void fan2d(float cx, float cy, java.util.List<float[]> outline) {
		int n = outline.size();
		for (int i = 0; i < n; i++) {
			float[] p = outline.get(i), q = outline.get((i + 1) % n);
			tri2d(cx, cy, p[0], p[1], q[0], q[1]);
		}
	}

	public void color(float r, float g, float b, float a) {
		curR = r;
		curG = g;
		curB = b;
		curA = a;
	}

	public void secondaryColor(float r, float g, float b) {
		curR2 = r;
		curG2 = g;
		curB2 = b;
	}

	public void vertex(float x, float y, float z, float u, float v) {
		if (vertexCount + 1 > maxQuads * 4) {
			flush();
		}
		buffer.put(x).put(y).put(z);
		buffer.put(u).put(v);
		buffer.put(curR).put(curG).put(curB).put(curA);
		buffer.put(curR2).put(curG2).put(curB2).put(1f);
		vertexCount++;
	}

	public void quad(float x0, float y0, float z0, float u0, float v0,
			float x1, float y1, float z1, float u1, float v1,
			float x2, float y2, float z2, float u2, float v2,
			float x3, float y3, float z3, float u3, float v3) {
		if (vertexCount + 4 > maxQuads * 4) {
			flush();
		}
		buffer.put(x0).put(y0).put(z0).put(u0).put(v0).put(curR).put(curG).put(curB).put(curA).put(curR2).put(curG2).put(curB2).put(1f);
		buffer.put(x1).put(y1).put(z1).put(u1).put(v1).put(curR).put(curG).put(curB).put(curA).put(curR2).put(curG2).put(curB2).put(1f);
		buffer.put(x2).put(y2).put(z2).put(u2).put(v2).put(curR).put(curG).put(curB).put(curA).put(curR2).put(curG2).put(curB2).put(1f);
		buffer.put(x3).put(y3).put(z3).put(u3).put(v3).put(curR).put(curG).put(curB).put(curA).put(curR2).put(curG2).put(curB2).put(1f);
		vertexCount += 4;
	}

	public void billboardQuad(float cx, float cy, float cz, float rx, float ry, float rz, float ux, float uy, float uz, float s) {
		float rsx = rx * s, rsy = ry * s, rsz = rz * s;
		float usx = ux * s, usy = uy * s, usz = uz * s;
		quad(
				cx - rsx - usx, cy - rsy - usy, cz - rsz - usz, 0f, 0f,
				cx + rsx - usx, cy + rsy - usy, cz + rsz - usz, 1f, 0f,
				cx + rsx + usx, cy + rsy + usy, cz + rsz + usz, 1f, 1f,
				cx - rsx + usx, cy - rsy + usy, cz - rsz + usz, 0f, 1f
		);
	}

	public void line(float x0, float y0, float z0, float r0, float g0, float b0, float a0,
			float x1, float y1, float z1, float r1, float g1, float b1, float a1) {
		if (vertexCount + 2 > maxQuads * 4) {
			flush();
		}
		buffer.put(x0).put(y0).put(z0).put(0f).put(0f).put(r0).put(g0).put(b0).put(a0).put(curR2).put(curG2).put(curB2).put(1f);
		buffer.put(x1).put(y1).put(z1).put(0f).put(0f).put(r1).put(g1).put(b1).put(a1).put(curR2).put(curG2).put(curB2).put(1f);
		vertexCount += 2;
	}

	public void end() {
		flush();
	}

	public void flush() {
		if (vertexCount == 0) return;
		buffer.flip();
		GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
		GL15.glBufferData(GL15.GL_ARRAY_BUFFER, (long) maxQuads * 4 * STRIDE_BYTES, GL15.GL_STREAM_DRAW);
		GL15.glBufferSubData(GL15.GL_ARRAY_BUFFER, 0L, buffer);

		GL11.glEnableClientState(GL11.GL_VERTEX_ARRAY);
		GL11.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
		GL11.glEnableClientState(GL11.GL_COLOR_ARRAY);
		GL11.glEnableClientState(GL14.GL_SECONDARY_COLOR_ARRAY);

		GL11.glVertexPointer(3, GL11.GL_FLOAT, STRIDE_BYTES, 0L);
		GL11.glTexCoordPointer(2, GL11.GL_FLOAT, STRIDE_BYTES, 3L * 4L);
		GL11.glColorPointer(4, GL11.GL_FLOAT, STRIDE_BYTES, 5L * 4L);
		GL14.glSecondaryColorPointer(3, GL11.GL_FLOAT, STRIDE_BYTES, 9L * 4L);

		if (primitiveMode == GL11.GL_QUADS) {
			int quads = vertexCount / 4;
			if (quads > 0) {
				GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, quadIbo);
				GL11.glDrawElements(GL11.GL_TRIANGLES, quads * 6, GL11.GL_UNSIGNED_INT, 0L);
				GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, 0);
			}
		} else {
			GL11.glDrawArrays(primitiveMode, 0, vertexCount);
		}

		GL11.glDisableClientState(GL14.GL_SECONDARY_COLOR_ARRAY);
		GL11.glDisableClientState(GL11.GL_COLOR_ARRAY);
		GL11.glDisableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
		GL11.glDisableClientState(GL11.GL_VERTEX_ARRAY);
		GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);

		buffer.clear();
		vertexCount = 0;
	}

	public void release() {
		if (vbo != 0) GL15.glDeleteBuffers(vbo);
		if (quadIbo != 0) GL15.glDeleteBuffers(quadIbo);
		vbo = quadIbo = 0;
	}
}
