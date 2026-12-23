package io.github.r41r41.raceline.client.editor;

import io.github.r41r41.raceline.core.fit.PathFitter;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.motion.Validator;
import io.github.r41r41.raceline.core.motion.VehicleProfile;
import io.github.r41r41.raceline.core.piece.Piece;
import io.github.r41r41.raceline.core.piece.Pose;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.client.world.TrackWorldClient;
import io.github.r41r41.raceline.editor.model.Draft;
import io.github.r41r41.raceline.editor.model.History;
import io.github.r41r41.raceline.editor.model.PartKind;
import io.github.r41r41.raceline.world.DemoTracks;
import io.github.r41r41.raceline.world.Ground;
import io.github.r41r41.raceline.world.TrackLookups;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 手元のエディタの状態と操作（描画・入力・画面は別のクラスがここを読み書きする）。ゲームのスレッドだけで触る
 * （確かめの結果だけ別のスレッドから volatile で渡る）。
 *
 * <p>下書き（{@link Draft}）が正で、確定のたびに道を丸ごとサーバーへ送る。サーバーから戻ってくる道は無視して、
 * 下書きを描く（保存済みの同じ名前の道は描かない）。
 */
final class EditorState {
    static final EditorState I = new EditorState();

    enum Mode { IDLE, GRAB, PART }

    /** 試し描きのキー。 */
    static final String PREVIEW_DRAFT = "editor.draft";
    static final String PREVIEW_GHOST = "editor.ghost";

    // ---- 道
    Draft draft;
    /** サーバーにあると確かめた名前（開いた時の名前、または保存できたと返事が来た名前。保存の時、名前が変わっていたら古い名前を消してもらう）。 */
    String serverId = "";
    /** serverId がある次元。 */
    private String serverDim = "";
    /** 下書きの番号（道を開く・始めるたびに変わる。{@code EditorNet.SaveC2S#line}）。 */
    private long line;
    /** この下書きで送った名前（返事がどの下書きの物かを見分ける）。 */
    private final java.util.Set<String> sentNames = new java.util.HashSet<>();
    private String beforeRename;
    /** 消した直後の道（「元に戻す」で下書きに戻す）。 */
    private Draft deleted;
    private String deletedDim = "";
    final History history = new History();
    int sel = -1;
    Mode mode = Mode.IDLE;

    // ---- 置く・つかむ
    double placeDist = 10;
    /** 0 = 点、1 = 出る側のハンドル、2 = 入る側のハンドル */
    int grabKind;
    int grabIndex = -1;
    boolean grabDrag;
    Draft grabBefore;
    double grabDist;
    Vec3 grabOrigin;
    Vec3 grabPoint;
    /** つかんだ点と視線の先の差（つかんだ時のまま保つ。点が急に跳ばない）。 */
    Vec3 grabOffset = Vec3.ZERO;

    // ---- 部品
    PartKind part = PartKind.STRAIGHT;
    final Map<PartKind, double[]> partValues = new EnumMap<>(PartKind.class);
    Piece ghostPiece;

    // ---- ペン（新しい点・部品の路面と幅）
    SurfaceType penSurface = SurfaceType.ICE;
    /** 新しい点・適用で使う縁の壁（左・右）。 */
    io.github.r41r41.raceline.core.track.Rails penRails = io.github.r41r41.raceline.core.track.Rails.BOTH;
    double penWidth = 6;

    // ---- 確かめ
    boolean validate = true;
    /** 入口の速さ（ブロック/秒）。上限もブロック/秒。 */
    double entrySpeedMps = 20;
    double speedLimitMps = 70;
    /** fullThrottle: 速さを保つだけでは行けず、アクセルを踏み続けた時の結果。 */
    record ValResult(Track track, Validator.Report report, boolean fullThrottle) {}
    volatile ValResult validation;
    private int valTicket;
    private static final ExecutorService VAL = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "RaceLine-EditorValidate");
        t.setDaemon(true);
        return t;
    });

    // ---- 記録
    boolean recording;
    final List<Vec3> recPts = new ArrayList<>();
    final List<Vec3> recUps = new ArrayList<>();

    // ---- 試走
    boolean trial;
    int trialTicks;

    // ---- 知らせ
    Component toast;
    int toastTicks;
    boolean lastSavedOk;

    private EditorState() {
        for (PartKind k : PartKind.values()) partValues.put(k, k.defaults());
    }

    // ================================================================== 基本

    String dimension() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level == null ? "" : mc.level.dimension().identifier().toString();
    }

    void toast(String key, Object... args) {
        toast = Component.translatable(key, args);
        toastTicks = 100;
    }

    boolean hasTrack() { return draft != null && draft.size() > 0; }

    /** 手元の道で使われていない名前（course_1, course_2 ...）。 */
    String freshId() { return freshId("course"); }

    private String freshId(String base) {
        var have = new java.util.HashSet<String>();
        for (Track t : TrackLookups.client().tracks(dimension())) have.add(t.id());
        for (int i = 1; i < 1000; i++) if (!have.contains(base + "_" + i)) return base + "_" + i;
        return base + "_" + System.nanoTime();
    }

    static String sanitize(String raw) {
        StringBuilder sb = new StringBuilder();
        for (char c : raw.trim().toCharArray()) {
            if (Character.isLetterOrDigit(c) && c < 128 || c == '_' || c == '-' || c == '.') sb.append(c);
            else if (c == ' ') sb.append('_');
        }
        String s = sb.toString();
        while (!s.isEmpty() && !Character.isLetterOrDigit(s.charAt(0))) s = s.substring(1);
        return s.length() > 48 ? s.substring(0, 48) : s;
    }

    // ================================================================== 道を選ぶ・始める

    /** 世界を出た。 */
    void forget() {
        draft = null;
        startLine("");
    }

    /** 下書きが入れ替わる。known はサーバーにある名前（新しい道は空）。 */
    private void startLine(String known) {
        line = java.util.concurrent.ThreadLocalRandom.current().nextLong();
        serverId = known;
        serverDim = dimension();
        sentNames.clear();
        beforeRename = null;
        deleted = null;
    }

    void newTrack() {
        releaseDraftVisuals();
        draft = Draft.empty(freshId());
        startLine("");
        history.clear();
        sel = -1;
        mode = Mode.IDLE;
        ghostPiece = null;
        validation = null;
        refreshPreview();
    }

    /** 見本を出した時の知らせ（走り方）を、すぐ後に来る「保存しました」で消さない。 */
    boolean saysHowToRide;

    /** 見本のコースを、立っている所から見ている向きへ出す（地形に突っ込む時は、その分だけ上に）。自分の道と同じように試走・編集・削除できる。 */
    void placeSample(Minecraft mc) {
        var p = mc.player.position();
        var look = mc.player.getLookAngle();
        Track t = DemoTracks.build(freshId("sample"), new Vec3(p.x, p.y + 0.4, p.z), new Vec3(look.x, 0, look.z), Ground.of(mc.level));
        releaseDraftVisuals();
        draft = Draft.of(t);
        startLine("");
        history.clear();
        sel = -1;
        mode = Mode.IDLE;
        ghostPiece = null;
        afterCommit();
        saysHowToRide = true;
        long up = Math.round(t.nodes().get(0).pos().y() - p.y);
        if (up < 1) toast("raceline.editor.msg.sample", EditorKeys.name(EditorKeys.TRIAL));
        else toast("raceline.editor.msg.sample_above", up, EditorKeys.name(EditorKeys.TRIAL));
    }

    /** 保存済みの道を編集する。 */
    void selectTrack(Track t) {
        if (draft != null && draft.id().equals(t.id())) return;
        releaseDraftVisuals();
        draft = Draft.of(t);
        startLine(t.id());
        history.clear();
        sel = -1;
        mode = Mode.IDLE;
        ghostPiece = null;
        validation = null;
        refreshPreview();
        requestValidation();
    }

    /** 杖をしまった時・やめる時。下書きは覚えておき、表示だけ消す。 */
    void releaseDraftVisuals() {
        TrackWorldClient.setPreview(PREVIEW_DRAFT, null, false, 0xFFFFFFFF);
        TrackWorldClient.setPreview(PREVIEW_GHOST, null, true, 0x80FFFFFF);
        if (draft != null) TrackWorldClient.setHidden(dimension(), draft.id(), false);
        if (!serverId.isEmpty()) TrackWorldClient.setHidden(dimension(), serverId, false);
    }

    private String hiddenId = "";

    void refreshPreview() {
        String dim = dimension();
        if (!hiddenId.isEmpty() && (draft == null || !hiddenId.equals(draft.id()))) {
            TrackWorldClient.setHidden(dim, hiddenId, false);
            hiddenId = "";
        }
        if (draft == null) {
            TrackWorldClient.setPreview(PREVIEW_DRAFT, null, false, 0xFFFFFFFF);
            return;
        }
        Track t = draft.build();
        TrackWorldClient.setPreview(PREVIEW_DRAFT, t, false, 0xFFFFFFFF);
        TrackWorldClient.setHidden(dim, draft.id(), true);
        hiddenId = draft.id();
    }

    // ================================================================== 変更（確定）

    /** 下書きを新しくして確定する（元に戻せる・サーバーへ送る・確かめ直す）。 */
    void change(Draft next) {
        if (next == draft) return;
        if (draft != null) history.push(draft);
        draft = next;
        afterCommit();
    }

    void afterCommit() {
        if (sel >= (draft == null ? 0 : draft.size())) sel = draft == null ? -1 : draft.size() - 1;
        refreshPreview();
        sendDraft();
        requestValidation();
        updateGhost();
    }

    void sendDraft() {
        if (draft == null) return;
        Track t = draft.build();
        if (t == null) return;
        EditorSender.sendTrack(t, dimension(), serverDim.equals(dimension()) ? serverId : "", line);
        sentNames.add(draft.id());
    }

    /** サーバーが保存した。 */
    void onSaved(String id) {
        if (draft == null || !sentNames.contains(id)) return;
        serverId = id;
        serverDim = dimension();
    }

    /** その名前の道が既にあって保存されなかった。下書きは残し、名前を元へ戻す。 */
    void onNameTaken(String id) {
        sentNames.remove(id);
        if (draft == null || !draft.id().equals(id) || (id.equals(serverId) && serverDim.equals(dimension()))) return;
        boolean own = !serverId.isEmpty() && serverDim.equals(dimension());
        boolean typed = beforeRename != null && !beforeRename.equals(id);
        draft = draft.withId(own ? serverId : typed ? beforeRename : freshId());
        refreshPreview();
        if (!own && !typed) sendDraft(); // 仮の名前が他の人の道と重なった: 別の仮の名前で送り直す
    }

    void undo() {
        if (draft == null && deleted != null) {
            restoreDeleted();
            return;
        }
        Draft d = history.undo(draft);
        if (d == null) { toast("raceline.editor.msg.nothing_to_undo"); return; }
        draft = d;
        mode = mode == Mode.GRAB ? Mode.IDLE : mode;
        afterCommit();
        toast("raceline.editor.msg.undone");
    }

    void redo() {
        Draft d = history.redo(draft);
        if (d == null) { toast("raceline.editor.msg.nothing_to_redo"); return; }
        draft = d;
        afterCommit();
        toast("raceline.editor.msg.redone");
    }

    // ================================================================== 点の操作

    /** 視線の先 pos に点を足す。末尾へつなぐ（周回の道では、選んだ点の次へ挟む）。道が無ければ新しく始める。 */
    void placePoint(Vec3 pos, Vec3 forward) {
        if (draft == null) newTrack();
        Track.Node n;
        if (draft.size() == 0) {
            Vec3 f = new Vec3(forward.x(), 0, forward.z()).normalizeOr(Vec3.Z);
            n = new Track.Node(pos, null, f.scale(3), Vec3.Y, penWidth, penSurface, penRails); // 向きの目安（2 つ目を置いたら捨てる）
        } else {
            Track.Node base = draft.last();
            n = Track.Node.auto(pos, base.up(), penWidth, penSurface).withRails(penRails);
        }
        if (draft.closed()) {
            int at = (sel >= 0 ? sel : draft.size() - 1) + 1;
            change(draft.insert(at, n));
            sel = at;
        } else {
            Draft next = draft.append(n);
            if (next == draft) { toast("raceline.editor.msg.too_close"); return; }
            change(next);
            sel = draft.size() - 1;
        }
    }

    void deleteSelected() {
        if (draft == null || sel < 0 || sel >= draft.size()) { toast("raceline.editor.msg.select_first"); return; }
        change(draft.remove(sel));
        sel = Math.min(sel, draft.size() - 1);
    }

    /** 選んだ点と次の点の間（曲線の真ん中）に点を足す。 */
    void insertAfterSelected() {
        if (draft == null || sel < 0) { toast("raceline.editor.msg.select_first"); return; }
        Track t = draft.build();
        int n = draft.size();
        int next = sel + 1;
        if (t == null || (!draft.closed() && next >= n)) { toast("raceline.editor.msg.no_next"); return; }
        double s0 = t.nodeArc(sel), s1 = next >= n ? t.length() : t.nodeArc(next);
        var f = t.frameAt((s0 + s1) / 2);
        double half = (s1 - s0) / 2.0 / 3.0;
        Track.Node nn = new Track.Node(f.pos(), f.t().scale(-half), f.t().scale(half), f.n(), f.width(), draft.nodes().get(sel).surface(), draft.nodes().get(sel).rails());
        change(draft.insert(sel + 1, nn));
        sel = sel + 1;
    }

    void bankSelected(double deltaDeg) {
        if (draft == null || sel < 0 || sel >= draft.size()) { toast("raceline.editor.msg.select_first"); return; }
        change(draft.bank(sel, Math.toRadians(deltaDeg)));
    }

    void setClosed(boolean c) {
        if (draft == null) return;
        if (c == draft.closed()) return;
        Draft d = draft.withClosed(c);
        if (d == draft) { toast("raceline.editor.msg.cannot_close"); return; }
        mode = Mode.IDLE;
        ghostPiece = null;
        change(d);
        toast(c ? "raceline.editor.msg.closed" : "raceline.editor.msg.opened");
    }

    // ================================================================== 路面・幅

    void setPenSurface(SurfaceType s) { penSurface = s; }

    void applySurfaceToSelected() {
        if (draft == null || sel < 0) { toast("raceline.editor.msg.select_first"); return; }
        change(draft.setSurface(sel, penSurface));
    }

    void applySurfaceToAll() {
        if (draft == null) return;
        change(draft.setAllSurface(penSurface));
    }

    void toggleRail(boolean left) {
        var r = penRails;
        penRails = io.github.r41r41.raceline.core.track.Rails.of(left ? !r.left : r.left, left ? r.right : !r.right);
    }

    void applyRailsToSelected() {
        if (draft == null || sel < 0) { toast("raceline.editor.msg.select_first"); return; }
        change(draft.setRails(sel, penRails));
    }

    void applyRailsToAll() {
        if (draft == null) return;
        change(draft.setAllRails(penRails));
    }

    void applyWidthToSelected() {
        if (draft == null || sel < 0) { toast("raceline.editor.msg.select_first"); return; }
        change(draft.setWidth(sel, penWidth));
    }

    void applyWidthToAll() {
        if (draft == null) return;
        change(draft.setAllWidth(penWidth));
    }

    // ================================================================== 部品

    double[] values(PartKind k) { return partValues.get(k); }

    void startPart(PartKind k) {
        if (draft == null) newTrack();
        if (draft.closed()) { toast("raceline.editor.msg.open_first"); return; }
        part = k;
        mode = Mode.PART;
        sel = -1;
        updateGhost();
    }

    /** 案内の詳しい版を出しているか。 */
    boolean helpOpen;

    /**
     * パレットを開かずに部品を選ぶ。置き始めていなければ前に使った部品（初めては直線）で始め、
     * 置き始めていれば dir 個先（前）の部品へ変える。続けて右クリックで置ける。
     */
    void cyclePart(int dir) {
        PartKind[] ks = PartKind.values();
        PartKind k = mode == Mode.PART ? ks[(part.ordinal() + dir + ks.length) % ks.length] : part;
        startPart(k);
    }

    void cancelMode() {
        mode = Mode.IDLE;
        grabIndex = -1;
        ghostPiece = null;
        TrackWorldClient.setPreview(PREVIEW_GHOST, null, true, 0x80FFFFFF);
    }

    /** 部品の姿勢（道の終わり）。点が無い道は、見ている向きの足元から。 */
    Pose partStartPose(Vec3 fallbackPos, Vec3 forward) {
        Pose p = draft == null ? null : draft.tailPose();
        if (p != null) return p;
        Vec3 f = new Vec3(forward.x(), 0, forward.z()).normalizeOr(Vec3.Z);
        return Pose.start(fallbackPos, f, Vec3.Y);
    }

    Vec3 fallbackPos = Vec3.ZERO, fallbackFwd = Vec3.Z;

    /** 下書きの末尾に、半透明の部品を出す。 */
    void updateGhost() {
        if (mode != Mode.PART || draft == null) {
            ghostPiece = null;
            TrackWorldClient.setPreview(PREVIEW_GHOST, null, true, 0x80FFFFFF);
            return;
        }
        try {
            Piece p = part.build(partStartPose(fallbackPos, fallbackFwd), values(part), penWidth, penSurface);
            ghostPiece = p;
            Track t = new Track("ghost", false, p.nodes(), List.of());
            TrackWorldClient.setPreview(PREVIEW_GHOST, t, true, 0x90FFFFFF);
        } catch (RuntimeException e) {
            ghostPiece = null;
            TrackWorldClient.setPreview(PREVIEW_GHOST, null, true, 0x80FFFFFF);
        }
    }

    void confirmPart() {
        if (mode != Mode.PART || draft == null || ghostPiece == null) return;
        Draft d;
        if (draft.size() == 0) {
            d = draft.appendPiece(ghostPiece);
        } else {
            d = draft.appendPiece(ghostPiece);
        }
        if (d.build() == null) { toast("raceline.editor.msg.part_failed"); return; }
        change(d);
        sel = draft.size() - 1;
        updateGhost();
    }

    // ================================================================== 確かめ

    /** 入口の速さを氷の上で保つ程度のアクセル（全開だと速くなり続けて必ず落ち、離すと止まるため）。 */
    private static double holdThrottle(double entryPerTick, Track t) {
        VehicleProfile p = VehicleProfile.ICE_BOAT;
        double ret = 0;
        for (Track.Node n : t.nodes()) ret += p.retention(n.surface());
        ret /= Math.max(1, t.nodes().size());
        double loss = entryPerTick * (1.0 - ret);
        return Math.max(0.0, Math.min(1.0, loss / p.thrust()));
    }

    void requestValidation() {
        if (!validate || draft == null) { validation = null; return; }
        Track t = draft.build();
        if (t == null) { validation = null; return; }
        final int ticket = ++valTicket;
        final double entry = entrySpeedMps / 20.0, limit = speedLimitMps / 20.0;
        VAL.execute(() -> {
            try {
                int ticks = 4000 + (int) (t.length() * 4); // 長い道でも時間切れにしない
                Validator.Report r = Validator.run(t, VehicleProfile.ICE_BOAT, entry, 0, holdThrottle(entry, t), limit, ticks);
                // 登りや輪は、速さを保つだけのアクセルでは足りない。走る人は踏み続けるので、それでも行けない時だけ「落ちる・止まる」と出す
                boolean full = !Validator.passes(r);
                if (full) r = Validator.run(t, VehicleProfile.ICE_BOAT, entry, 0, 1, limit, ticks);
                if (ticket == valTicket) validation = new ValResult(t, r, full);
            } catch (RuntimeException e) {
                if (ticket == valTicket) validation = null;
            }
        });
    }

    void setValidate(boolean on) {
        validate = on;
        if (on) requestValidation(); else { validation = null; valTicket++; }
    }

    // ================================================================== 保存・削除

    void save(String rawName) {
        if (draft == null || draft.build() == null) { toast("raceline.editor.msg.nothing_to_save"); return; }
        String name = sanitize(rawName);
        if (name.isEmpty()) { toast("raceline.editor.msg.bad_name", rawName); return; }
        if (!name.equals(draft.id())) {
            beforeRename = draft.id();
            Draft renamed = draft.withId(name);
            history.push(draft);
            draft = renamed;
        }
        refreshPreview();
        sendDraft();
        toast("raceline.editor.msg.saving", draft.id());
    }

    void deleteTrack() {
        if (draft == null) return;
        // サーバーにある自分の道だけを消す（まだ保存できていない下書きは、同じ名前の別の道を巻き込まない）
        String id = !serverId.isEmpty() ? serverId : sentNames.contains(draft.id()) ? draft.id() : "";
        if (!serverId.isEmpty() && !serverDim.equals(dimension())) {
            toast("raceline.editor.msg.missing", serverId);
            return;
        }
        if (!id.isEmpty()) EditorSender.sendDelete(id);
        else toast("raceline.editor.msg.deleted", draft.id());
        releaseDraftVisuals();
        deleted = id.isEmpty() ? draft : draft.withId(id);
        deletedDim = dimension();
        draft = null;
        serverId = "";
        sel = -1;
        mode = Mode.IDLE;
        ghostPiece = null;
        validation = null;
        refreshPreview();
    }

    /** 消した道を下書きに戻す（サーバーへは、保存した時や次の変更で送る）。 */
    private void restoreDeleted() {
        if (!deletedDim.equals(dimension())) {
            toast("raceline.editor.msg.nothing_to_undo");
            return;
        }
        Draft back = deleted;
        startLine("");
        draft = back;
        refreshPreview();
        requestValidation();
        toast("raceline.editor.msg.restored");
    }

    // ================================================================== 走った線から作る

    void toggleRecording(Minecraft mc) {
        if (!recording) {
            recording = true;
            recPts.clear();
            recUps.clear();
            toast("raceline.editor.msg.rec_start");
            return;
        }
        recording = false;
        if (recPts.size() < 4) { toast("raceline.editor.msg.rec_short"); return; }
        try {
            boolean closed = recPts.get(0).distance(recPts.get(recPts.size() - 1)) < 8 && recPts.size() > 40;
            Track t = PathFitter.fromPath(freshId(), new ArrayList<>(recPts), new ArrayList<>(recUps), 0.6, 24,
                    penWidth, penSurface, closed);
            releaseDraftVisuals();
            draft = Draft.of(t);
            startLine("");
            history.clear();
            sel = -1;
            mode = Mode.IDLE;
            afterCommit();
            toast(closed ? "raceline.editor.msg.rec_done_closed" : "raceline.editor.msg.rec_done", draft.size());
        } catch (RuntimeException e) {
            toast("raceline.editor.msg.rec_failed", String.valueOf(e.getMessage()));
        }
    }

    /** 今の道を保存して、その終わりを近くのポータルへつなぐようサーバーへ頼む（結果はサーバーからの知らせで出る）。 */
    void connectPortal() {
        if (draft == null || draft.build() == null) { toast("raceline.editor.msg.nothing_to_save"); return; }
        sendDraft();
        EditorSender.sendTrial(io.github.r41r41.raceline.editor.EditorNet.TrialC2S.PORTAL_CONNECT, draft.id());
        toast("raceline.editor.msg.portal_asked", draft.id());
    }

    // ================================================================== 試走

    void startTrial() {
        if (draft == null || draft.build() == null) { toast("raceline.editor.msg.nothing_to_save"); return; }
        sendDraft();
        EditorSender.sendTrial(io.github.r41r41.raceline.editor.EditorNet.TrialC2S.START, draft.id());
        trial = true;
        trialTicks = 0;
        mode = Mode.IDLE;
    }

    void stopTrial() {
        EditorSender.sendTrial(io.github.r41r41.raceline.editor.EditorNet.TrialC2S.STOP, "");
        trial = false;
    }
}
