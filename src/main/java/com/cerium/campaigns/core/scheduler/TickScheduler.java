package com.cerium.campaigns.core.scheduler;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Deterministic, single-threaded server-tick scheduler with scope-based bulk cancellation.
 * Safe against re-entrant scheduling and cancellation from within running task callbacks.
 */
public final class TickScheduler {

    private final List<ScheduledEntry> activeTasks = new ArrayList<>();
    private final List<ScheduledEntry> pendingAdditions = new ArrayList<>();
    private final Consumer<Throwable> errorHandler;

    private long currentTick = 0L;
    private boolean ticking = false;

    public TickScheduler() {
        this(Throwable::printStackTrace);
    }

    public TickScheduler(Consumer<Throwable> errorHandler) {
        this.errorHandler = Objects.requireNonNull(errorHandler, "errorHandler");
    }

    public long currentTick() {
        return currentTick;
    }

    public int activeTaskCount() {
        int count = 0;
        for (ScheduledEntry entry : activeTasks) {
            if (!entry.cancelled) {
                count++;
            }
        }
        for (ScheduledEntry entry : pendingAdditions) {
            if (!entry.cancelled) {
                count++;
            }
        }
        return count;
    }

    public TaskHandle scheduleOnce(TaskScope scope, long delayTicks, Runnable action) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(action, "action");
        if (delayTicks < 0) {
            throw new IllegalArgumentException("delayTicks must be >= 0");
        }
        ScheduledEntry entry = new ScheduledEntry(scope, currentTick + delayTicks, 0L, action);
        enqueue(entry);
        return entry;
    }

    public TaskHandle scheduleRepeating(TaskScope scope, long initialDelayTicks, long periodTicks, Runnable action) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(action, "action");
        if (initialDelayTicks < 0) {
            throw new IllegalArgumentException("initialDelayTicks must be >= 0");
        }
        if (periodTicks <= 0) {
            throw new IllegalArgumentException("periodTicks must be > 0");
        }
        ScheduledEntry entry = new ScheduledEntry(scope, currentTick + initialDelayTicks, periodTicks, action);
        enqueue(entry);
        return entry;
    }

    public int cancelScope(TaskScope scope) {
        Objects.requireNonNull(scope, "scope");
        int cancelledCount = 0;
        for (ScheduledEntry entry : activeTasks) {
            if (!entry.cancelled && entry.scope.equals(scope)) {
                entry.cancel();
                cancelledCount++;
            }
        }
        for (ScheduledEntry entry : pendingAdditions) {
            if (!entry.cancelled && entry.scope.equals(scope)) {
                entry.cancel();
                cancelledCount++;
            }
        }
        if (!ticking) {
            activeTasks.removeIf(ScheduledEntry::isCancelled);
            pendingAdditions.removeIf(ScheduledEntry::isCancelled);
        }
        return cancelledCount;
    }

    public void cancelAll() {
        for (ScheduledEntry entry : activeTasks) {
            entry.cancel();
        }
        for (ScheduledEntry entry : pendingAdditions) {
            entry.cancel();
        }
        if (!ticking) {
            activeTasks.clear();
            pendingAdditions.clear();
        }
    }

    public void tick() {
        currentTick++;
        flushPending();

        ticking = true;
        try {
            for (int i = 0; i < activeTasks.size(); i++) {
                ScheduledEntry entry = activeTasks.get(i);
                if (entry.cancelled) {
                    continue;
                }
                if (currentTick >= entry.nextRunTick) {
                    if (entry.periodTicks > 0L) {
                        entry.nextRunTick = currentTick + entry.periodTicks;
                    } else {
                        entry.cancelled = true;
                    }
                    try {
                        entry.action.run();
                    } catch (Throwable t) {
                        errorHandler.accept(t);
                    }
                }
            }
        } finally {
            ticking = false;
        }

        Iterator<ScheduledEntry> it = activeTasks.iterator();
        while (it.hasNext()) {
            if (it.next().cancelled) {
                it.remove();
            }
        }
        flushPending();
    }

    private void enqueue(ScheduledEntry entry) {
        if (ticking) {
            pendingAdditions.add(entry);
        } else {
            activeTasks.add(entry);
        }
    }

    private void flushPending() {
        if (!pendingAdditions.isEmpty()) {
            for (ScheduledEntry entry : pendingAdditions) {
                if (!entry.cancelled) {
                    activeTasks.add(entry);
                }
            }
            pendingAdditions.clear();
        }
    }

    private static final class ScheduledEntry implements TaskHandle {
        private final TaskScope scope;
        private long nextRunTick;
        private final long periodTicks;
        private final Runnable action;
        private boolean cancelled;

        private ScheduledEntry(TaskScope scope, long nextRunTick, long periodTicks, Runnable action) {
            this.scope = scope;
            this.nextRunTick = nextRunTick;
            this.periodTicks = periodTicks;
            this.action = action;
        }

        @Override
        public TaskScope scope() {
            return scope;
        }

        @Override
        public boolean isCancelled() {
            return cancelled;
        }

        @Override
        public void cancel() {
            this.cancelled = true;
        }
    }
}
