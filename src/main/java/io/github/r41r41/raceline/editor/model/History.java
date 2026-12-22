package io.github.r41r41.raceline.editor.model;

import java.util.ArrayDeque;
import java.util.Deque;

/** 元に戻す・やり直す。下書きは不変なので、そのまま積む。 */
public final class History {
    private static final int MAX = 200;
    private final Deque<Draft> undo = new ArrayDeque<>();
    private final Deque<Draft> redo = new ArrayDeque<>();

    /** 変更の前の下書きを積む。やり直しは消える。 */
    public void push(Draft before) {
        undo.addLast(before);
        if (undo.size() > MAX) undo.removeFirst();
        redo.clear();
    }

    public boolean canUndo() { return !undo.isEmpty(); }

    public boolean canRedo() { return !redo.isEmpty(); }

    /** 今の下書きを渡すと、戻した先を返す（無ければ null）。 */
    public Draft undo(Draft current) {
        if (undo.isEmpty()) return null;
        redo.addLast(current);
        return undo.removeLast();
    }

    public Draft redo(Draft current) {
        if (redo.isEmpty()) return null;
        undo.addLast(current);
        return redo.removeLast();
    }

    public void clear() {
        undo.clear();
        redo.clear();
    }
}
