package com.cerium.campaigns.core.scheduler;

/**
 * Handle to a scheduled task allowing individual cancellation and inspection.
 */
public interface TaskHandle {

    TaskScope scope();

    boolean isCancelled();

    void cancel();
}
