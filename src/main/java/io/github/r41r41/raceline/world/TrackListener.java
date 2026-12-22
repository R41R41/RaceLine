package io.github.r41r41.raceline.world;

import io.github.r41r41.raceline.core.track.Track;

/**
 * 道が増えた・変わった・消えた時の通知。サーバー側は {@link TrackWorld#addServerListener}、
 * 手元（クライアント）側は {@code TrackWorldClient.addListener} で登録する。
 * サーバー側はサーバーのスレッド、手元側は描画（ゲーム）のスレッドで呼ばれる。
 */
@FunctionalInterface
public interface TrackListener {
    enum Change { ADDED, CHANGED, REMOVED }

    /** REMOVED の時 track は消える前の道（手元側で、消えた事しか分からない時は null）。 */
    void onTrackChanged(String dimension, String trackId, Change change, Track track);
}
