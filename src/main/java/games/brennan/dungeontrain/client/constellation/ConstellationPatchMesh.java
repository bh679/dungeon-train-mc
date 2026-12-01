package games.brennan.dungeontrain.client.constellation;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexBuffer;
import net.minecraft.client.renderer.ShaderInstance;
import org.joml.Matrix4f;

/**
 * One mesh on the patch's plane, kept on the GPU between frames: built in patch radii
 * ({@code (x, y, 0)}) and drawn through {@link ConstellationGeometry#patchMatrix}, so it stays right
 * however the patch is aimed or sized, and its strength comes from the shader colour, so one mesh serves
 * every pass at its own alpha. Rebuilt only when its {@linkplain #matches key} changes.
 *
 * <p>Render thread only. A GPU buffer, so {@link #close()} it when the patch lets go.</p>
 */
final class ConstellationPatchMesh {

    private static final Matrix4f PATCH = new Matrix4f(), MODEL_VIEW = new Matrix4f();

    private final VertexBuffer.Usage usage;
    private VertexBuffer buffer;
    private boolean empty = true;
    private float[] key = new float[0];
    private int keyLength = -1;
    private Object owner;

    ConstellationPatchMesh(VertexBuffer.Usage usage) {
        this.usage = usage;
    }

    /** Was this mesh last built from the first {@code length} values of {@code values}? */
    boolean matches(float[] values, int length) {
        if (buffer == null || length != keyLength) return false;
        for (int i = 0; i < length; i++) {
            if (Float.floatToRawIntBits(values[i]) != Float.floatToRawIntBits(key[i])) return false;
        }
        return true;
    }

    /** Was this mesh last built for {@code o} (compared by identity)? */
    boolean builtFor(Object o) {
        return buffer != null && owner == o;
    }

    /** Upload {@code bb}'s vertices, remembering the first {@code length} of {@code values} as the key. */
    void upload(BufferBuilder bb, float[] values, int length) {
        if (key.length < length) key = new float[length];
        System.arraycopy(values, 0, key, 0, length);
        keyLength = length;
        owner = null;
        upload(bb);
    }

    /** Upload {@code bb}'s vertices as the mesh for {@code o}. */
    void upload(BufferBuilder bb, Object o) {
        keyLength = -1;
        owner = o;
        upload(bb);
    }

    private void upload(BufferBuilder bb) {
        MeshData mesh = bb.build();
        if (buffer == null) buffer = new VertexBuffer(usage);
        empty = mesh == null;
        if (mesh == null) return;
        buffer.bind();
        buffer.upload(mesh);
        VertexBuffer.unbind();
    }

    /**
     * Draw at {@code alpha} (the shader colour; vertex colours carry each vertex's own share) with
     * {@code shader}, the level's rotation {@code view} and the current projection. The caller sets blend,
     * cull, stencil and textures as for any patch draw.
     */
    void draw(Matrix4f view, ShaderInstance shader, float alpha) {
        if (buffer == null || empty || shader == null || alpha <= 0f) return;
        MODEL_VIEW.set(view).mul(ConstellationGeometry.patchMatrix(PATCH));
        RenderSystem.setShaderColor(1f, 1f, 1f, alpha);
        buffer.bind();
        buffer.drawWithShader(MODEL_VIEW, RenderSystem.getProjectionMatrix(), shader);
        VertexBuffer.unbind();
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
    }

    /** Free the GPU buffer; the next build makes a new one. */
    void close() {
        if (buffer != null) buffer.close();
        buffer = null;
        empty = true;
        keyLength = -1;
        owner = null;
    }
}
