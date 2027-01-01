// Copyright (c) 2027 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package org.cef.browser;

import java.awt.Point;
import java.awt.dnd.DnDConstants;

/**
 * Finds the page's answer that belongs to a drop. CEF asks the page in each dragEnter and
 * dragOver if it accepts a drop. The answers come later, in order, and don't say which
 * question they belong to, so they are counted. All actions are DnDConstants actions.
 */
class CefDropAnswers {
    private static final int NOT_ANSWERED = -1;
    private static final long LOST_ANSWER_NANOS = 10_000_000_000L;

    // The last question, and the answer to it.
    private Point location_ = null;
    private int action_ = DnDConstants.ACTION_NONE;
    private int answer_ = NOT_ANSWERED;

    // Of the |pending_| answers that are still to come, the first |stale_| are for an older
    // location, action or drag. An answer never comes if, for example,
    // CefDragHandler.onDragEnter() cancels the drag. An extra one comes when the drag enters a
    // frame of another site.
    private int pending_ = 0;
    private int stale_ = 0;
    private long lastQuestionTime_ = 0;

    synchronized void startDrag() {
        // The page may still answer the previous drag. Stop waiting for that after a pause,
        // because a lost answer makes every later answer look old and every move fail.
        if (System.nanoTime() - lastQuestionTime_ > LOST_ANSWER_NANOS) pending_ = 0;
        location_ = null;
    }

    synchronized void changeAction() {
        location_ = null;
    }

    /**
     * Call before the page is asked. |sent| is false if the question does not reach the page.
     */
    synchronized void ask(Point location, int action, boolean sent) {
        action_ = action;
        // AWT can repeat the last dragOver just before a drop. The answer stays valid then.
        if (!location.equals(location_)) {
            location_ = location;
            answer_ = NOT_ANSWERED;
            stale_ = pending_;
        }
        if (!sent) return;
        ++pending_;
        lastQuestionTime_ = System.nanoTime();
    }

    synchronized void answer(int action) {
        if (pending_ > 0) --pending_;
        if (stale_ > 0) {
            --stale_;
        } else {
            answer_ = action;
        }
    }

    /**
     * Returns the action to report to the source of a drop, or ACTION_NONE to reject the drop.
     */
    synchronized int getResult(Point location, int action) {
        if (answer_ != NOT_ANSWERED && location.equals(location_) && action == action_)
            return answer_;
        // Waiting for the answer could block the EDT. The page may still refuse, and the source
        // deletes its data after a move, so reject that. Nothing is lost otherwise.
        return action_ == DnDConstants.ACTION_MOVE ? DnDConstants.ACTION_NONE : action_;
    }
}
