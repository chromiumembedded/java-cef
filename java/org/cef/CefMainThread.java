// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

package org.cef;

import org.cef.callback.CefCommandLine;
import org.cef.handler.CefAppHandler;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * The thread that starts CEF and shuts it down if CEF has its own UI thread. CEF requires the
 * same thread for both. The event dispatch thread (EDT) can't do it, because Java ends an idle
 * EDT after a second if no window is open.
 *
 * The EDT waits for this thread without dispatching events. When CEF calls the application
 * handler on this thread, the waiting EDT runs the handler, as if it had started CEF itself.
 */
final class CefMainThread {
    // One of the two threads. It runs its tasks while the other thread waits.
    private static class Side {
        final BlockingQueue<Runnable> tasks = new LinkedBlockingQueue<>();
        final Thread thread;

        Side(Thread thread) {
            this.thread = thread;
        }
    }

    private final Side edt_ = new Side(Thread.currentThread());
    private final Side cef_ = new Side(new Thread(this::runTasks, "CEF main"));

    /**
     * Must be called on the EDT, like all other methods.
     */
    CefMainThread() {
        cef_.thread.setDaemon(true);
        cef_.thread.start();
    }

    /**
     * Runs |runnable| on this thread and waits for it.
     */
    void run(Runnable runnable) {
        FutureTask<Void> task = new FutureTask<>(runnable, null);
        runTask(task, edt_, cef_);
        try {
            getResult(task);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException(e); // A Runnable has no other exceptions.
        }
    }

    /**
     * Returns a handler that runs |handler| on the EDT when it is called on this thread.
     */
    CefAppHandler runOnEdt(CefAppHandler handler) {
        return handler == null ? null : redirect(CefAppHandler.class, handler, cef_, edt_);
    }

    private void runTasks() {
        while (true) takeTask(cef_).run();
    }

    // Returns an object that calls |target| on thread |to| when it is called on thread |from|.
    private <T> T redirect(Class<T> type, T target, Side from, Side to) {
        InvocationHandler handler = (proxy, method, args) -> {
            FutureTask<Object> task = new FutureTask<>(() -> method.invoke(target, args));
            if (Thread.currentThread() != from.thread) {
                task.run();
                return getResult(task);
            }
            for (int i = 0; args != null && i < args.length; i++) {
                // A Debug build of CEF aborts if another thread changes its command line.
                if (args[i] instanceof CefCommandLine)
                    args[i] = redirect(CefCommandLine.class, (CefCommandLine) args[i], to, from);
            }
            runTask(task, from, to);
            return getResult(task);
        };
        return type.cast(
                Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
    }

    // Runs |task| on thread |to|. Meanwhile thread |from|, the current one, runs the calls that
    // |to| passes back.
    private static void runTask(FutureTask<?> task, Side from, Side to) {
        to.tasks.add(() -> {
            task.run();
            from.tasks.add(() -> {}); // Ends the wait below.
        });
        do {
            takeTask(from).run();
        } while (!task.isDone());
    }

    // The native code can't be interrupted, so the wait for it can't be either.
    private static Runnable takeTask(Side side) {
        boolean interrupted = false;
        try {
            while (true) {
                try {
                    return side.tasks.take();
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    private static Object getResult(FutureTask<?> task) throws Throwable {
        try {
            return task.get();
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            throw cause instanceof InvocationTargetException ? cause.getCause() : cause;
        }
    }
}
