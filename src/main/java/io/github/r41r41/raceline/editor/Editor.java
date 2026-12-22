package io.github.r41r41.raceline.editor;

/**
 * Common (server + client) entry point of the editor layer. Called once from RaceLineMod.
 *
 * <p>The editor itself (what you see and do with the course wand) lives on the client
 * ({@code client.editor.EditorClient}); this side registers the wand item, the payloads, and checks and stores what a
 * client sends (permission level 2 required): {@link EditorServer}.
 */
public final class Editor {
    private Editor() {}

    public static void init() {
        EditorItems.register();
        EditorNet.register();
        EditorServer.init();
    }
}
