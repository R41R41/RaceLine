package io.github.r41r41.raceline.client.world;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.r41r41.raceline.RaceLineMod;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.world.TrackListener;
import io.github.r41r41.raceline.world.mesh.TrackMesh;
import io.github.r41r41.raceline.world.mesh.TrackMesher;
import io.github.r41r41.raceline.world.mesh.Supports;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 道の帯を描く。
 *
 * <ul>
 *   <li>メッシュ（{@link TrackMesh}）は、道が届いた・変わった時だけ別のスレッドで作る。毎フレームは作らない。</li>
 *   <li>毎フレームは、カメラの前・描画距離の中の区間だけを選び、Mojang の「submit」（カスタムの形）へ頂点を渡す。
 *       描画そのものは Mojang の RenderType（entity_solid）と描画パイプラインに任せるので、OpenGL でも Vulkan でも同じ。</li>
 *   <li>光は、断面ごとにワールドの明るさ（空・ブロック）を 0.5 秒ごとに引き直す。加速床だけ自分で光る。</li>
 * </ul>
 */
final class TrackRenderer {
    private static final int FULL_BRIGHT = 0xF000F0;
    private static final int DEFAULT_LIGHT = 15 << 20; // 空の光だけ（光が分かるまで）

    private record Key(String dimension, String id) {}

    private static final class Entry {
        final Track track;
        volatile TrackMesh mesh;
        volatile int[] light;
        final SupportState support = new SupportState();

        Entry(Track t) { track = t; }
    }

    /** 支柱の足元の高さ（世界から調べる）と、それで作った形。メインのスレッドだけが触る。 */
    private static final class SupportState {
        TrackMesh forMesh;
        double[] ground;
        volatile TrackMesh.Section section;
        int scanClock;
    }

    private static final Map<Key, Entry> ENTRIES = new ConcurrentHashMap<>();
    private static final ExecutorService MESHER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "RaceLine-Mesher");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });
    private static int lightClock;

    /** 下書き・試し描き（エディタ用）。key ごとに 1 つ。光は固定（明るい）で、道の保存とは関係なく描く。 */
    private static final class Preview {
        volatile TrackMesh mesh;
        final SupportState support = new SupportState();
        volatile boolean translucent;
        volatile int tint = 0xFFFFFFFF;
        Track pending;
        boolean building;
    }

    private static final Map<String, Preview> PREVIEWS = new ConcurrentHashMap<>();
    /** 下書きに差し替えられている保存済みの道（描かない）。 */
    private static final java.util.Set<Key> HIDDEN = ConcurrentHashMap.newKeySet();

    private TrackRenderer() {}

    /** 手元の道が変わった時（{@link TrackListener}）。 */
    static void onChange(String dimension, String id, TrackListener.Change change, Track track) {
        Key key = new Key(dimension, id);
        if (change == TrackListener.Change.REMOVED) {
            ENTRIES.remove(key);
            return;
        }
        Entry e = new Entry(track);
        ENTRIES.put(key, e);
        MESHER.execute(() -> {
            try {
                TrackMesh m = TrackMesher.build(track);
                int[] light = new int[m.stationCount];
                java.util.Arrays.fill(light, DEFAULT_LIGHT);
                e.light = light;
                e.mesh = m; // 光を先に入れてから見せる
            } catch (RuntimeException ex) {
                RaceLineMod.LOGGER.error("道 {} のメッシュを作れない", id, ex);
            }
        });
    }

    static void clear() {
        ENTRIES.clear();
        PREVIEWS.clear();
        HIDDEN.clear();
    }

    /** 試し描きを置く・差し替える（track が null なら消す）。メッシュは別のスレッドで作り、作っている間は前のものを描く。 */
    static void setPreview(String key, Track track, boolean translucent, int tint) {
        if (track == null) {
            PREVIEWS.remove(key);
            return;
        }
        Preview p = PREVIEWS.computeIfAbsent(key, k -> new Preview());
        p.translucent = translucent;
        p.tint = tint;
        synchronized (p) {
            p.pending = track;
            if (!p.building) startBuild(key, p);
        }
    }

    private static void startBuild(String key, Preview p) { // p のロックを持って呼ぶ
        Track t = p.pending;
        p.pending = null;
        p.building = true;
        MESHER.execute(() -> {
            TrackMesh m = null;
            try {
                m = TrackMesher.build(t);
            } catch (RuntimeException ex) {
                RaceLineMod.LOGGER.warn("試し描き {} のメッシュを作れない: {}", key, ex.toString());
            }
            synchronized (p) {
                if (m != null && PREVIEWS.get(key) == p) p.mesh = m;
                p.building = false;
                if (p.pending != null) startBuild(key, p);
            }
        });
    }

    static void setHidden(String dimension, String id, boolean hidden) {
        if (hidden) HIDDEN.add(new Key(dimension, id)); else HIDDEN.remove(new Key(dimension, id));
    }

    /** 作り済みのメッシュの数（確かめ用）。 */
    static int readyCount() {
        int n = 0;
        for (Entry e : ENTRIES.values()) if (e.mesh != null) n++;
        return n;
    }

    // ---------------------------------------------------------------- 光（クライアントの tick）

    static void tick(Minecraft mc) {
        ClientLevel level = mc.level;
        if (level == null || (ENTRIES.isEmpty() && PREVIEWS.isEmpty())) return;
        if (++lightClock % 10 != 0) return;
        String dim = level.dimension().identifier().toString();
        for (Preview pv : PREVIEWS.values()) {
            TrackMesh pm = pv.mesh;
            if (pm != null) updateSupports(level, pm, pv.support);
        }
        BlockPos.MutableBlockPos bp = new BlockPos.MutableBlockPos();
        for (var en : ENTRIES.entrySet()) {
            if (!en.getKey().dimension().equals(dim)) continue;
            TrackMesh m = en.getValue().mesh;
            int[] light = en.getValue().light;
            if (m == null || light == null) continue;
            updateSupports(level, m, en.getValue().support);
            for (int i = 0; i < m.stationCount; i++) {
                int block = -1, sky = -1;
                for (int side = -1; side <= 1; side += 2) { // 面の上と下のどちらか明るい方（面が地形の中にあっても暗くならない）
                    bp.set(Math.floor(m.stX[i] + side * 0.6 * m.stNx[i]), Math.floor(m.stY[i] + side * 0.6 * m.stNy[i]),
                            Math.floor(m.stZ[i] + side * 0.6 * m.stNz[i]));
                    if (!level.hasChunkAt(bp)) continue;
                    block = Math.max(block, level.getBrightness(LightLayer.BLOCK, bp));
                    sky = Math.max(sky, level.getBrightness(LightLayer.SKY, bp));
                }
                if (block >= 0) light[i] = (block << 4) | (sky << 20); // 読み込まれていない所は前のまま
            }
        }
    }

    /**
     * 支柱の足元を、柱の上から下へ地面（空気・水・葉でないブロック）まで探して決める。読み込まれていない所は決めない（描かない）。
     * 地面が見つからなければ {@link Supports#MAX_DEPTH} の長さの柱にする。メッシュが変わった時と、約 6 秒ごとに引き直す。
     */
    private static void updateSupports(ClientLevel level, TrackMesh m, SupportState st) {
        if (m.supports.length == 0) return;
        boolean fresh = st.forMesh != m;
        if (!fresh && ++st.scanClock % 12 != 0) return;
        double[] g = new double[m.supports.length];
        boolean changed = fresh;
        if (fresh) { st.forMesh = m; st.ground = null; }
        BlockPos.MutableBlockPos bp = new BlockPos.MutableBlockPos();
        for (int i = 0; i < g.length; i++) {
            TrackMesh.Support s = m.supports[i];
            int bx = (int) Math.floor(s.cx()), bz = (int) Math.floor(s.cz());
            int top = (int) Math.floor(s.cy() - 0.1);
            double res = Double.NaN;
            bp.set(bx, top, bz);
            if (level.hasChunkAt(bp)) {
                int minY = level.getMinY();
                int lowest = Math.max(minY, top - (int) Supports.MAX_DEPTH);
                res = s.cy() - Supports.MAX_DEPTH;
                for (int y = top; y >= lowest; y--) {
                    bp.set(bx, y, bz);
                    var bs = level.getBlockState(bp);
                    if (bs.isAir() || !bs.getFluidState().isEmpty() || bs.is(net.minecraft.tags.BlockTags.LEAVES)) continue;
                    res = y + 1;
                    break;
                }
            }
            g[i] = res;
            if (st.ground == null || Double.compare(st.ground[i], res) != 0) changed = true;
        }
        if (changed) {
            st.ground = g;
            st.section = Supports.build(m, g);
        }
    }

    // ---------------------------------------------------------------- 描く

    private record Visible(TrackMesh.Section section, TrackMesh.Batch batch, int[] light) {}

    /** 一緒に submit する束。路面（テクスチャ）・半透明か・色の掛け合わせ。 */
    private record Group(SurfaceType surface, TrackMesh.Part part, boolean translucent, int tint) {}

    private static int mulArgb(int a, int b) {
        int ra = (a >>> 24) & 255, rr = (a >>> 16) & 255, rg = (a >>> 8) & 255, rb = a & 255;
        int sa = (b >>> 24) & 255, sr = (b >>> 16) & 255, sg = (b >>> 8) & 255, sb = b & 255;
        return ((ra * sa / 255) << 24) | ((rr * sr / 255) << 16) | ((rg * sg / 255) << 8) | (rb * sb / 255);
    }

    /**
     * 毎フレーム 1 回。見える区間を選んで、路面ごとに 1 回 submit する。
     * cam はカメラの位置、orientation はカメラの向き（四元数）。
     */
    static void collect(OrderedSubmitNodeCollector collector, PoseStack poseStack, Vec3 cam, Quaternionf orientation) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || (ENTRIES.isEmpty() && PREVIEWS.isEmpty())) return;
        String dim = level.dimension().identifier().toString();

        Vector3f fwd = new Vector3f(0, 0, -1).rotate(orientation);
        double maxDist = (mc.options.getEffectiveRenderDistance() + 2) * 16.0;
        // 視錐台の外を捨てる円錐。fov は縦。縦横の対角より少し広めに取る
        double aspect = (double) mc.getWindow().getWidth() / Math.max(1, mc.getWindow().getHeight());
        double tanV = Math.tan(Math.toRadians(mc.options.fov().get() / 2.0) * 1.35); // 走ると fov が広がる分
        double tanDiag = tanV * Math.sqrt(1 + aspect * aspect) * 1.1;

        Map<Group, List<Visible>> visible = new java.util.LinkedHashMap<>();
        for (var en : ENTRIES.entrySet()) {
            if (!en.getKey().dimension().equals(dim) || HIDDEN.contains(en.getKey())) continue;
            TrackMesh m = en.getValue().mesh;
            int[] light = en.getValue().light;
            if (m == null || light == null) continue;
            select(m, en.getValue().support.section, light, cam, fwd, maxDist, tanDiag, visible, 0xFFFFFFFF, false);
        }
        for (Preview pv : PREVIEWS.values()) {
            TrackMesh m = pv.mesh;
            if (m == null) continue;
            select(m, pv.support.section, null, cam, fwd, maxDist, tanDiag, visible, pv.tint, pv.translucent);
        }
        for (var v : visible.entrySet()) {
            Group g = v.getKey();
            SurfaceType surface = g.surface();
            List<Visible> list = v.getValue();
            Identifier tex = textureOf(surface, g.part());
            var type = g.translucent() ? RenderTypes.entityTranslucent(tex) : RenderTypes.entitySolid(tex);
            collector.submitCustomGeometry(poseStack, type, (pose, consumer) -> {
                for (Visible vis : list) {
                    TrackMesh.Section s = vis.section();
                    TrackMesh.Batch b = vis.batch();
                    int fixedLight = vis.light() == null || (surface == SurfaceType.BOOST && g.part() == TrackMesh.Part.ROAD) ? FULL_BRIGHT : -1;
                    float bx = (float) (s.ox - cam.x), by = (float) (s.oy - cam.y), bz = (float) (s.oz - cam.z);
                    for (int q = 0; q < b.quads; q++) {
                        float nx = b.nrm[q * 3], ny = b.nrm[q * 3 + 1], nz = b.nrm[q * 3 + 2];
                        int color = g.tint() == 0xFFFFFFFF ? b.color[q] : mulArgb(b.color[q], g.tint());
                        for (int k = 0; k < 4; k++) {
                            int idx = q * 4 + k;
                            int light = fixedLight >= 0 ? fixedLight : vis.light()[b.st[idx]];
                            consumer.addVertex(pose, bx + b.pos[idx * 3], by + b.pos[idx * 3 + 1], bz + b.pos[idx * 3 + 2])
                                    .setColor(color)
                                    .setUv(b.uv[idx * 2], b.uv[idx * 2 + 1])
                                    .setOverlay(OverlayTexture.NO_OVERLAY)
                                    .setLight(light)
                                    .setNormal(pose, nx, ny, nz);
                        }
                    }
                }
            });
        }
    }

    /** メッシュのうち、カメラの前・描画距離の中の区間を visible へ入れる。light が null なら固定の明るさ（試し描き）。 */
    private static void select(TrackMesh m, TrackMesh.Section supports, int[] light, Vec3 cam, Vector3f fwd, double maxDist, double tanDiag,
                               Map<Group, List<Visible>> visible, int tint, boolean translucent) {
        java.util.List<TrackMesh.Section> all = new ArrayList<>(java.util.Arrays.asList(m.sections));
        if (supports != null) all.add(supports);
        for (TrackMesh.Section s : all) {
            double dx = s.cx - cam.x, dy = s.cy - cam.y, dz = s.cz - cam.z;
            double dist2 = dx * dx + dy * dy + dz * dz;
            double r = s.radius;
            if (dist2 > (maxDist + r) * (maxDist + r)) continue;
            if (dist2 > r * r) { // カメラが球の中にいる時は必ず描く
                double along = dx * fwd.x + dy * fwd.y + dz * fwd.z;
                if (along < -r) continue;
                double lateral = Math.sqrt(Math.max(0, dist2 - along * along));
                if (lateral - r > Math.max(0, along + r) * tanDiag) continue;
            }
            for (TrackMesh.Batch b : s.batches) {
                visible.computeIfAbsent(new Group(b.surface, b.part, translucent, tint), k -> new ArrayList<>())
                        .add(new Visible(s, b, light));
            }
        }
    }

    /** 面の使い道ごとのバニラのブロックのテクスチャ。路面は動かない絵だけ（動く絵は帯に縦に並んで見えてしまう）。 */
    static Identifier textureOf(SurfaceType s, TrackMesh.Part part) {
        String name = switch (part) {
            case WALL -> "stone_bricks";
            case STRIPE -> "white_concrete";
            case SUPPORT -> "polished_andesite";
            case ROAD -> switch (s) {
                case ICE -> "ice";
                case BLUE_ICE -> "blue_ice";
                case NORMAL -> "smooth_stone";
                case BOOST -> "glowstone";
                case MAGNET -> "amethyst_block";
            };
        };
        return Identifier.withDefaultNamespace("textures/block/" + name + ".png");
    }
}
