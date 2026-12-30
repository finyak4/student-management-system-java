package com.finyak4.sms.exception;

import java.util.function.BiConsumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Installs a JVM-wide {@link Thread.UncaughtExceptionHandler} so unexpected
 * errors on
 * background threads or the Swing Event Dispatch Thread are logged and
 * optionally
 * forwarded to a UI error callback.
 */
public final class GlobalExceptionHandler implements Thread.UncaughtExceptionHandler {

    /** Logger receiving all uncaught exceptions. */
    private static final Logger LOGGER = Logger.getLogger(GlobalExceptionHandler.class.getName());

    /**
     * Optional callback notified after logging (e.g., to display a GUI error
     * dialog).
     */
    private final BiConsumer<Thread, Throwable> uiCallback;

    /**
     * Creates a handler that logs uncaught exceptions and optionally invokes a
     * callback.
     *
     * @param uiCallback optional callback invoked on uncaught exceptions, or
     *                   {@code null}
     */
    public GlobalExceptionHandler(BiConsumer<Thread, Throwable> uiCallback) {
        this.uiCallback = uiCallback;
    }

    /**
     * Installs a default uncaught exception handler that logs all uncaught
     * throwables.
     *
     * @return the installed handler
     */
    public static GlobalExceptionHandler install() {
        return install(null);
    }

    /**
     * Installs a default uncaught exception handler with an optional UI
     * notification callback.
     *
     * @param uiCallback callback invoked after logging, or {@code null}
     * @return the installed handler
     */
    public static GlobalExceptionHandler install(BiConsumer<Thread, Throwable> uiCallback) {
        GlobalExceptionHandler handler = new GlobalExceptionHandler(uiCallback);
        Thread.setDefaultUncaughtExceptionHandler(handler);
        return handler;
    }

    /**
     * Logs the uncaught exception and notifies the optional callback.
     *
     * @param thread    the thread that terminated with an uncaught exception
     * @param throwable the uncaught exception or error
     */
    @Override
    public void uncaughtException(Thread thread, Throwable throwable) {
        String threadName = (thread != null) ? thread.getName() : "unknown";
        LOGGER.log(Level.SEVERE, "Uncaught exception on thread '" + threadName + "'", throwable);
        if (uiCallback != null) {
            try {
                uiCallback.accept(thread, throwable);
            } catch (RuntimeException callbackFailure) {
                LOGGER.log(Level.SEVERE, "Error callback failed while handling uncaught exception", callbackFailure);
            }
        }
    }
}