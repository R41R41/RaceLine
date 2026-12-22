package io.github.r41r41.raceline.client.editor;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.r41r41.raceline.core.math.Vec3;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

/**
 * エディタの表示用の色つきの面を集めて、1 回の submit で描く（球・線・帯）。座標はワールドで渡し、カメラとの差へ直して出す。
 * 半透明のエンティティ用の型に、真っ白なブロックの絵を貼って色を掛ける。
 */
final class Quads {
    private static final Identifier WHITE = Identifier.withDefaultNamespace("textures/block/white_concrete.png");
    private static final int FULL_BRIGHT = 0xF000F0;

    private final double cx, cy, cz;
    private final Vec3 cam;
    private final List<float[]> quads = new ArrayList<>(); // 12 座標 + 3 法線
    private final List<Integer> colors = new ArrayList<>();
    private final List<float[]> normals = new ArrayList<>();

    Quads(net.minecraft.world.phys.Vec3 camPos) {
        this.cx = camPos.x;
        this.cy = camPos.y;
        this.cz = camPos.z;
        this.cam = new Vec3(cx, cy, cz);
    }

    int count() { return quads.size(); }

    /** 4 頂点（反時計回りが表）。両面を描く時は both = true。 */
    void quad(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int argb, boolean both) {
        Vec3 n = b.sub(a).cross(d.sub(a)).normalizeOr(Vec3.Y);
        add(a, b, c, d, argb, n);
        if (both) add(d, c, b, a, argb, n.neg());
    }

    private void add(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int argb, Vec3 n) {
        quads.add(new float[]{
                (float) (a.x() - cx), (float) (a.y() - cy), (float) (a.z() - cz),
                (float) (b.x() - cx), (float) (b.y() - cy), (float) (b.z() - cz),
                (float) (c.x() - cx), (float) (c.y() - cy), (float) (c.z() - cz),
                (float) (d.x() - cx), (float) (d.y() - cy), (float) (d.z() - cz)});
        colors.add(argb);
        normals.add(new float[]{(float) n.x(), (float) n.y(), (float) n.z()});
    }

    /** カメラの方を向いた細い帯（太さは世界の長さ）。 */
    void line(Vec3 a, Vec3 b, double width, int argb) {
        Vec3 mid = a.add(b).scale(0.5);
        Vec3 dir = b.sub(a);
        Vec3 side = dir.cross(cam.sub(mid)).normalizeOr(Vec3.Y).scale(width / 2);
        quad(a.sub(side), a.add(side), b.add(side), b.sub(side), argb, true);
    }

    /** 球（detail 0 = 粗い、1 = 細かい）。 */
    void sphere(Vec3 c, double r, int argb, int detail) {
        int lon = detail == 0 ? 6 : 10, lat = detail == 0 ? 4 : 6;
        for (int i = 0; i < lat; i++) {
            double p0 = Math.PI * i / lat, p1 = Math.PI * (i + 1) / lat;
            for (int j = 0; j < lon; j++) {
                double t0 = 2 * Math.PI * j / lon, t1 = 2 * Math.PI * (j + 1) / lon;
                Vec3 a = pt(c, r, p0, t0), b = pt(c, r, p0, t1), cc = pt(c, r, p1, t1), d = pt(c, r, p1, t0);
                // 外から見て反時計回り: 上の輪 a-b、下の輪 d-cc
                addSmooth(a, d, cc, b, c, argb);
            }
        }
    }

    private static Vec3 pt(Vec3 c, double r, double phi, double theta) {
        double s = Math.sin(phi);
        return new Vec3(c.x() + r * s * Math.cos(theta), c.y() + r * Math.cos(phi), c.z() + r * s * Math.sin(theta));
    }

    private void addSmooth(Vec3 a, Vec3 b, Vec3 c, Vec3 d, Vec3 center, int argb) {
        Vec3 mid = a.add(b).add(c).add(d).scale(0.25);
        Vec3 n = mid.sub(center).normalizeOr(Vec3.Y);
        Vec3 fn = b.sub(a).cross(d.sub(a));
        if (fn.dot(n) < 0) add(d, c, b, a, argb, n); else add(a, b, c, d, argb, n);
    }

    /** 箱（軸に平行な小さな目印用）。 */
    void box(Vec3 c, double r, int argb) {
        sphere(c, r, argb, 0);
    }

    void submit(OrderedSubmitNodeCollector collector, PoseStack poseStack) {
        if (quads.isEmpty()) return;
        collector.submitCustomGeometry(poseStack, RenderTypes.entityTranslucent(WHITE), (pose, consumer) -> {
            for (int q = 0; q < quads.size(); q++) {
                float[] v = quads.get(q);
                float[] n = normals.get(q);
                int color = colors.get(q);
                for (int k = 0; k < 4; k++) {
                    vertex(consumer, pose, v[k * 3], v[k * 3 + 1], v[k * 3 + 2], color, k, n);
                }
            }
        });
    }

    private static void vertex(VertexConsumer consumer, PoseStack.Pose pose, float x, float y, float z, int color, int k, float[] n) {
        consumer.addVertex(pose, x, y, z)
                .setColor(color)
                .setUv((k == 0 || k == 3) ? 0f : 1f, (k < 2) ? 0f : 1f)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(FULL_BRIGHT)
                .setNormal(pose, n[0], n[1], n[2]);
    }
}
