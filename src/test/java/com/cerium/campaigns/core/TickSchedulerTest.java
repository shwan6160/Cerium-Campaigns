package com.cerium.campaigns.core;

import com.cerium.campaigns.core.scheduler.TaskHandle;
import com.cerium.campaigns.core.scheduler.TaskScope;
import com.cerium.campaigns.core.scheduler.TickScheduler;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class TickSchedulerTest {

    @Test
    void runsOnceAndRepeatingTasksAtExpectedTicks() {
        TickScheduler scheduler = new TickScheduler();
        AtomicInteger onceRuns = new AtomicInteger();
        AtomicInteger repeatRuns = new AtomicInteger();

        scheduler.scheduleOnce(TaskScope.GLOBAL, 3, onceRuns::incrementAndGet);
        scheduler.scheduleRepeating(TaskScope.GLOBAL, 2, 2, repeatRuns::incrementAndGet);

        for (int i = 0; i < 6; i++) {
            scheduler.tick();
        }

        assertEquals(1, onceRuns.get());
        assertEquals(3, repeatRuns.get()); // ticks 2, 4, 6
        assertEquals(1, scheduler.activeTaskCount());
    }

    @Test
    void cancelScopeCancelsOnlyMatchingScope() {
        TickScheduler scheduler = new TickScheduler();
        TaskScope scopeA = TaskScope.campaign("a");
        TaskScope scopeB = TaskScope.campaign("b");

        AtomicInteger countA = new AtomicInteger();
        AtomicInteger countB = new AtomicInteger();

        scheduler.scheduleRepeating(scopeA, 1, 1, countA::incrementAndGet);
        scheduler.scheduleRepeating(scopeB, 1, 1, countB::incrementAndGet);

        scheduler.tick();
        assertEquals(1, countA.get());
        assertEquals(1, countB.get());

        assertEquals(1, scheduler.cancelScope(scopeA));
        scheduler.tick();
        scheduler.tick();

        assertEquals(1, countA.get());
        assertEquals(3, countB.get());
    }

    @Test
    void reentrantScheduleAndCancelInsideTickIsSafe() {
        List<Throwable> errors = new ArrayList<>();
        TickScheduler scheduler = new TickScheduler(errors::add);
        TaskScope scope = TaskScope.poi("c1", "p1");
        AtomicInteger chainedRuns = new AtomicInteger();

        TaskHandle[] holder = new TaskHandle[1];
        holder[0] = scheduler.scheduleRepeating(scope, 1, 1, () -> {
            holder[0].cancel();
            scheduler.scheduleOnce(scope, 1, chainedRuns::incrementAndGet);
        });

        scheduler.tick(); // tick 1: runs repeating, cancels self, queues chained for tick 2
        scheduler.tick(); // tick 2: runs chained once
        scheduler.tick(); // tick 3: nothing left

        assertTrue(errors.isEmpty());
        assertEquals(1, chainedRuns.get());
        assertEquals(0, scheduler.activeTaskCount());
    }

    @Test
    void taskExceptionDoesNotBreakOtherTasks() {
        List<Throwable> errors = new ArrayList<>();
        TickScheduler scheduler = new TickScheduler(errors::add);
        AtomicInteger healthyRuns = new AtomicInteger();

        scheduler.scheduleOnce(TaskScope.GLOBAL, 1, () -> {
            throw new IllegalStateException("boom");
        });
        scheduler.scheduleOnce(TaskScope.GLOBAL, 1, healthyRuns::incrementAndGet);

        scheduler.tick();

        assertEquals(1, errors.size());
        assertEquals(1, healthyRuns.get());
    }
}
