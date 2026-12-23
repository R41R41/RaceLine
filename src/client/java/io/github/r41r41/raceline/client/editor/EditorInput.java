package io.github.r41r41.raceline.client.editor;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.editor.EditorItems;
import io.github.r41r41.raceline.editor.model.Draft;
import io.github.r41r41.raceline.editor.model.PartKind;
import io.github.r41r41.raceline.ride.RideRuntime;
import io.github.r41r41.raceline.ride.RideSession;
import io.github.r41r41.raceline.world.TrackLookups;
import net.minecraft.client.Minecraft;

/**
 * 入力と、毎フレームの更新。杖を持っている間は、左右のクリックをバニラに渡さずここで受ける
 * （tick の先頭で consumeClick するので、ブロックを壊す・物を使う処理には届かない）。
 */
final class EditorInput {
    private EditorInput() {}

    static boolean wasActive;

    static boolean shiftHeld(Minecraft mc) { return mc.hasShiftDown(); }

    static boolean ctrlHeld(Minecraft mc) { return mc.hasControlDown(); }

    static boolean altHeld(Minecraft mc) { return mc.hasAltDown(); }

    static boolean holdingWand(Minecraft mc) {
        return mc.player != null && mc.level != null && EditorItems.WAND != null
                && mc.player.getMainHandItem().getItem() == EditorItems.WAND;
    }

    // ================================================================== tick

    static void tick(Minecraft mc) {
        EditorState s = EditorState.I;
        boolean holding = holdingWand(mc) && !io.github.r41r41.raceline.client.race.RaceClientState.inRace();
        if (!holding) {
            if (wasActive) {
                wasActive = false;
                s.cancelMode();
                s.releaseDraftVisuals();
            }
            if (!io.github.r41r41.raceline.client.hoop.HoopEditor.holding(mc)) EditorKeys.drain(); // the hoop wand uses the same keys
            return;
        }
        if (!wasActive) {
            wasActive = true;
            s.refreshPreview();
        }
        if (s.toastTicks > 0) s.toastTicks--;
        // 左右のクリックを横取りする（バニラへ渡さない）
        int attacks = 0, uses = 0;
        while (mc.options.keyAttack.consumeClick()) attacks++;
        while (mc.options.keyUse.consumeClick()) uses++;

        if (s.recording) sampleRecording(mc, s);
        if (s.trial) {
            tickTrial(mc, s);
            if (EditorKeys.TRIAL.consumeClick()) s.stopTrial();
            EditorKeys.drain();
            return;
        }
        if (Ui.screen(mc) != null) {
            EditorKeys.drain();
            return;
        }

        keys(mc, s);

        if (s.mode == EditorState.Mode.GRAB && s.grabDrag && !mc.options.keyAttack.isDown()) finishGrab(s);
        for (int i = 0; i < attacks; i++) onLeftClick(mc, s);
        for (int i = 0; i < uses; i++) onRightClick(mc, s);
    }

    private static void keys(Minecraft mc, EditorState s) {
        boolean ctrl = ctrlHeld(mc);
        while (EditorKeys.UNDO.consumeClick()) if (ctrl) s.undo();
        while (EditorKeys.REDO.consumeClick()) if (ctrl) s.redo();
        while (EditorKeys.PALETTE.consumeClick()) Ui.setScreen(mc, new PaletteScreen());
        while (EditorKeys.HELP.consumeClick()) s.helpOpen = !s.helpOpen;
        while (EditorKeys.PART_NEXT.consumeClick()) if (s.mode != EditorState.Mode.GRAB) s.cyclePart(1);
        while (EditorKeys.PART_PREV.consumeClick()) if (s.mode != EditorState.Mode.GRAB) s.cyclePart(-1);
        while (EditorKeys.GRAB.consumeClick()) {
            if (s.mode == EditorState.Mode.GRAB) cancelGrab(s);
            else if (s.sel >= 0 && s.draft != null) startGrab(s, 0, s.sel, false);
            else if (EditorView.hover.kind() == EditorView.Kind.NODE) {
                s.sel = EditorView.hover.index();
                startGrab(s, 0, s.sel, false);
            } else s.toast("raceline.editor.msg.select_first");
        }
        while (EditorKeys.INSERT.consumeClick()) if (s.mode != EditorState.Mode.GRAB) s.insertAfterSelected();
        while (EditorKeys.DELETE.consumeClick()) if (s.mode != EditorState.Mode.GRAB) s.deleteSelected();
        double step = shiftHeld(mc) ? 1 : 5;
        while (EditorKeys.BANK_LEFT.consumeClick()) s.bankSelected(-step);
        while (EditorKeys.BANK_RIGHT.consumeClick()) s.bankSelected(step);
        while (EditorKeys.TRIAL.consumeClick()) s.startTrial();
        while (EditorKeys.RECORD.consumeClick()) s.toggleRecording(mc);
        while (EditorKeys.CLOSE.consumeClick()) if (s.draft != null) s.setClosed(!s.draft.closed());
        while (EditorKeys.PORTAL.consumeClick()) s.connectPortal();
        while (EditorKeys.NEW.consumeClick()) s.newTrack();
        while (EditorKeys.SAVE.consumeClick()) if (s.draft != null) s.save(s.draft.id());
    }

    // ================================================================== クリック

    static void onLeftClick(Minecraft mc, EditorState s) {
        EditorView.Hover h = EditorView.hover;
        if (s.mode == EditorState.Mode.GRAB) {
            if (!s.grabDrag) finishGrab(s);
            return;
        }
        switch (h.kind()) {
            case NODE -> {
                if (s.mode == EditorState.Mode.PART) s.cancelMode();
                s.sel = h.index();
                startGrab(s, 0, h.index(), true);
            }
            case HANDLE_OUT -> startGrab(s, 1, h.index(), true);
            case HANDLE_IN -> startGrab(s, 2, h.index(), true);
            case OTHER_NODE -> {
                for (Track t : TrackLookups.client().tracks(s.dimension())) {
                    if (t.id().equals(h.trackId())) {
                        s.cancelMode();
                        s.selectTrack(t);
                        s.sel = Math.min(h.index(), s.draft.size() - 1);
                        s.toast("raceline.editor.msg.selected_track", t.id());
                        break;
                    }
                }
            }
            default -> {
                if (s.mode == EditorState.Mode.PART) s.cancelMode();
                s.sel = -1;
            }
        }
    }

    static void onRightClick(Minecraft mc, EditorState s) {
        switch (s.mode) {
            case GRAB -> finishGrab(s);
            case PART -> s.confirmPart();
            default -> {
                if (!EditorView.haveRay) return;
                EditorView.computeTarget(mc, s.placeDist);
                s.placePoint(EditorView.target, EditorView.camDir);
            }
        }
    }

    // ================================================================== つかむ

    static void startGrab(EditorState s, int kind, int index, boolean drag) {
        if (s.draft == null || index < 0 || index >= s.draft.size() || !EditorView.haveRay) return;
        s.cancelMode();
        s.mode = EditorState.Mode.GRAB;
        s.grabKind = kind;
        s.grabIndex = index;
        s.grabDrag = drag;
        s.grabBefore = s.draft;
        Vec3 p = s.draft.nodes().get(index).pos();
        s.grabOrigin = p;
        Vec3 point = p;
        if (kind != 0 && !s.draft.broken()) {
            Vec3[] h = s.draft.handlesAt(index);
            point = p.add(kind == 1 ? h[1] : h[0]);
        }
        s.grabPoint = point;
        s.grabDist = Math.max(1.5, point.distance(EditorView.camPos));
        s.grabOffset = point.sub(EditorView.camPos.add(EditorView.camDir.scale(s.grabDist)));
        lastGrab = null;
    }

    static void finishGrab(EditorState s) {
        if (s.mode != EditorState.Mode.GRAB) return;
        Draft result = s.draft, before = s.grabBefore;
        s.mode = EditorState.Mode.IDLE;
        s.grabIndex = -1;
        if (result == null || before == null || result == before) return;
        s.draft = before;
        s.change(result);
    }

    static void cancelGrab(EditorState s) {
        if (s.mode != EditorState.Mode.GRAB) return;
        s.draft = s.grabBefore;
        s.mode = EditorState.Mode.IDLE;
        s.grabIndex = -1;
        s.refreshPreview();
        s.toast("raceline.editor.msg.grab_cancel");
    }

    // ================================================================== 毎フレーム

    private static Vec3 lastGhostTarget = Vec3.ZERO;

    /** 描画の前に 1 回。視線から、置く先・指している点・つかんだ点の位置を決める。 */
    static void onFrame(Minecraft mc, EditorState s) {
        if (!EditorView.haveRay || s.trial) return;
        if (Ui.screen(mc) != null) return;
        if (s.mode == EditorState.Mode.GRAB) {
            updateGrab(mc, s);
            EditorView.hover = EditorView.Hover.NONE;
            return;
        }
        EditorView.computeTarget(mc, s.placeDist);
        EditorView.computeHover(s, mc);
        if (s.mode == EditorState.Mode.PART && (s.draft == null || s.draft.size() == 0)) {
            // 道がまだ無い時は、置く先に部品の下書きを出す
            Vec3 t = EditorView.target;
            if (t.distance(lastGhostTarget) > 0.3) {
                lastGhostTarget = t;
                s.fallbackPos = t;
                s.fallbackFwd = EditorView.camDir;
                s.updateGhost();
            }
        }
    }

    private static Vec3 lastGrab = null;

    private static void updateGrab(Minecraft mc, EditorState s) {
        Draft base = s.grabBefore;
        if (base == null || s.grabIndex < 0) return;
        Vec3 p = EditorView.camPos.add(EditorView.camDir.scale(s.grabDist)).add(s.grabOffset);
        Vec3 o = s.grabOrigin;
        boolean shift = shiftHeld(mc), ctrl = ctrlHeld(mc);
        Vec3 pos = p;
        if (s.grabKind == 0 && shift) {
            Vec3 w0 = new Vec3(EditorView.camPos.x() - o.x(), EditorView.camPos.y(), EditorView.camPos.z() - o.z());
            Vec3 dir = EditorView.camDir;
            double den = 1 - dir.y() * dir.y();
            double y = den < 1e-6 ? o.y() : (w0.y() - dir.y() * dir.dot(w0)) / den;
            pos = new Vec3(o.x(), y, o.z());
        }
        if (ctrl) {
            pos = new Vec3(
                    shift && s.grabKind == 0 ? pos.x() : Math.round(pos.x()),
                    Math.round(pos.y()),
                    shift && s.grabKind == 0 ? pos.z() : Math.round(pos.z()));
        }
        if (lastGrab != null && pos.distance(lastGrab) < 0.01 && s.draft != base) return;
        lastGrab = pos;
        Draft next;
        if (s.grabKind == 0) {
            next = base.move(s.grabIndex, pos);
        } else {
            Vec3 np = base.nodes().get(s.grabIndex).pos();
            Vec3 off = pos.sub(np);
            if (off.length() < 0.5) off = off.normalizeOr(Vec3.Z).scale(0.5);
            next = base.setHandle(s.grabIndex, s.grabKind == 1 ? off : off.neg());
        }
        s.draft = next;
        s.refreshPreview();
    }

    // ================================================================== ホイール

    /** ホイール（Mixin から）。杖を持ってエディタの操作中なら true（バニラのホットバー切り替えを止める）。 */
    static boolean onScroll(Minecraft mc, double dy) {
        EditorState s = EditorState.I;
        if (!holdingWand(mc) || Ui.screen(mc) != null || dy == 0) return false;
        if (s.trial) return false;
        int dir = dy > 0 ? 1 : -1;
        if (s.mode == EditorState.Mode.PART) {
            PartKind.Param[] ps = s.part.params();
            double[] v = s.values(s.part);
            int idx = shiftHeld(mc) && ps.length > 1 ? 1 : (altHeld(mc) && ps.length > 2 ? 2 : 0);
            v[idx] = ps[idx].snap(v[idx] + dir * ps[idx].step() * (ctrlHeld(mc) ? 4 : 1));
            s.updateGhost();
            return true;
        }
        if (altHeld(mc) && s.sel >= 0 && s.draft != null) {
            s.bankSelected(dir * (shiftHeld(mc) ? 1 : 5));
            return true;
        }
        if (s.mode == EditorState.Mode.GRAB) {
            s.grabDist = clamp(s.grabDist + dir * Math.max(0.5, s.grabDist * 0.08), 1.5, 160);
            return true;
        }
        s.placeDist = clamp(s.placeDist + dir * Math.max(0.5, s.placeDist * 0.08), 1.5, 120);
        return true;
    }

    private static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }

    // ================================================================== 記録・試走

    private static void sampleRecording(Minecraft mc, EditorState s) {
        Vec3 p = new Vec3(mc.player.getX(), mc.player.getY(), mc.player.getZ());
        if (!s.recPts.isEmpty() && p.distance(s.recPts.get(s.recPts.size() - 1)) < 1.0) return;
        Vec3 up = Vec3.Y;
        RideSession rs = RideRuntime.carrier(mc.player);
        if (rs != null && rs.state != null && rs.state.onTrack) {
            p = rs.state.track.frameAt(rs.state.s).at(rs.state.u, 0.0);
            up = rs.state.track.frameAt(rs.state.s).n();
        } else {
            p = p.add(new Vec3(0, 0.1, 0));
        }
        s.recPts.add(p);
        s.recUps.add(up);
    }

    private static void tickTrial(Minecraft mc, EditorState s) {
        s.trialTicks++;
        if (s.trialTicks > 40 && mc.player.getVehicle() == null) s.stopTrial();
    }
}
